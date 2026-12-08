#!/usr/bin/env python3
from __future__ import annotations

import json
import math
import pathlib
import sys
from typing import List, Tuple

import numpy as np
import onnxruntime as ort
from scipy.io import wavfile
from scipy.signal import argrelmax, resample_poly

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]
GOLDEN_DIR = REPO_ROOT / "core/transcribe/src/test/resources/golden"
ONNX_PATH = REPO_ROOT / "core/transcribe/src/main/assets/models/basic_pitch_nmp.onnx"

AUDIO_SAMPLE_RATE = 22050
FFT_HOP = 256
AUDIO_N_SAMPLES = 43844
ANNOT_N_FRAMES = 172
N_OVERLAPPING_FRAMES = 30
HALF_OVERLAP = N_OVERLAPPING_FRAMES // 2
OVERLAP_LEN = N_OVERLAPPING_FRAMES * FFT_HOP
HOP_SIZE = AUDIO_N_SAMPLES - OVERLAP_LEN
MIDI_OFFSET = 21
MAX_FREQ_IDX = 87
MAGIC_ALIGNMENT_OFFSET = 0.0018


def _load_mono_22050(wav_path: pathlib.Path) -> np.ndarray:
    sr, data = wavfile.read(str(wav_path))
    if data.dtype == np.int16:
        audio = data.astype(np.float32) / 32768.0
    elif data.dtype == np.int32:
        audio = data.astype(np.float32) / 2147483648.0
    elif data.dtype == np.uint8:
        audio = (data.astype(np.float32) - 128.0) / 128.0
    else:
        audio = data.astype(np.float32)

    if audio.ndim == 2:
        audio = np.mean(audio, axis=1)
    if sr != AUDIO_SAMPLE_RATE:
        g = math.gcd(sr, AUDIO_SAMPLE_RATE)
        audio = resample_poly(audio, AUDIO_SAMPLE_RATE // g, sr // g).astype(np.float32)
    return audio.astype(np.float32)


def _model_frames_to_time(n_frames: int) -> np.ndarray:
    idx = np.arange(n_frames)
    original_times = idx * (FFT_HOP / AUDIO_SAMPLE_RATE)
    window_numbers = np.floor(idx / ANNOT_N_FRAMES)
    window_offset = (FFT_HOP / AUDIO_SAMPLE_RATE) * (ANNOT_N_FRAMES - (AUDIO_N_SAMPLES / FFT_HOP)) + MAGIC_ALIGNMENT_OFFSET
    return original_times - (window_offset * window_numbers)


def _get_inferred_onsets(onsets: np.ndarray, frames: np.ndarray, n_diff: int = 2) -> np.ndarray:
    diffs = []
    for n in range(1, n_diff + 1):
        frames_appended = np.concatenate([np.zeros((n, frames.shape[1]), dtype=np.float32), frames])
        diffs.append(frames_appended[n:, :] - frames_appended[:-n, :])
    frame_diff = np.min(diffs, axis=0)
    frame_diff[frame_diff < 0] = 0
    frame_diff[:n_diff, :] = 0
    max_diff = np.max(frame_diff)
    if max_diff > 0:
        frame_diff = np.max(onsets) * frame_diff / max_diff
    return np.maximum(onsets, frame_diff)


def _predict_with_onnx(
    wav_path: pathlib.Path,
    onset_threshold: float = 0.50,
    frame_threshold: float = 0.30,
    min_note_length_ms: float = 60.0,
    melodia_trick: bool = True,
    energy_tol: int = 11,
) -> List[Tuple[float, float, int, float, None]]:
    sess = ort.InferenceSession(str(ONNX_PATH), providers=["CPUExecutionProvider"])
    input_name = sess.get_inputs()[0].name

    audio_original = _load_mono_22050(wav_path)
    original_length = audio_original.shape[0]
    padded = np.concatenate([np.zeros((OVERLAP_LEN // 2,), dtype=np.float32), audio_original])

    note_batches = []
    onset_batches = []
    for i in range(0, padded.shape[0], HOP_SIZE):
        window = padded[i : i + AUDIO_N_SAMPLES]
        if len(window) < AUDIO_N_SAMPLES:
            window = np.pad(window, (0, AUDIO_N_SAMPLES - len(window)))
        x = window[np.newaxis, :, np.newaxis]
        outs = sess.run(
            ["StatefulPartitionedCall:1", "StatefulPartitionedCall:2"],
            {input_name: x},
        )
        note_batches.append(outs[0])
        onset_batches.append(outs[1])

    def unwrap(batched: np.ndarray) -> np.ndarray:
        cropped = batched[:, HALF_OVERLAP:-HALF_OVERLAP, :]
        flat = cropped.reshape(-1, cropped.shape[2])
        n_expected_windows = original_length / HOP_SIZE
        n_frames_per_window = ANNOT_N_FRAMES - N_OVERLAPPING_FRAMES
        return flat[: int(n_expected_windows * n_frames_per_window), :]

    frames = unwrap(np.concatenate(note_batches, axis=0))
    onsets = unwrap(np.concatenate(onset_batches, axis=0))
    onsets = _get_inferred_onsets(onsets, frames)

    n_frames = frames.shape[0]
    min_note_len = int(round(min_note_length_ms / 1000.0 * (AUDIO_SAMPLE_RATE / FFT_HOP)))

    peak_thresh_mat = np.zeros_like(onsets)
    peaks = argrelmax(onsets, axis=0)
    peak_thresh_mat[peaks] = onsets[peaks]
    onset_idx = np.where(peak_thresh_mat >= onset_threshold)
    onset_time_idx = onset_idx[0][::-1]
    onset_freq_idx = onset_idx[1][::-1]

    remaining_energy = frames.copy()
    note_events = []
    for note_start_idx, freq_idx in zip(onset_time_idx, onset_freq_idx):
        if note_start_idx >= n_frames - 1:
            continue
        i = note_start_idx + 1
        k = 0
        while i < n_frames - 1 and k < energy_tol:
            if remaining_energy[i, freq_idx] < frame_threshold:
                k += 1
            else:
                k = 0
            i += 1
        i -= k
        if i - note_start_idx <= min_note_len:
            continue

        remaining_energy[note_start_idx:i, freq_idx] = 0
        if freq_idx < MAX_FREQ_IDX:
            remaining_energy[note_start_idx:i, freq_idx + 1] = 0
        if freq_idx > 0:
            remaining_energy[note_start_idx:i, freq_idx - 1] = 0

        amp = float(np.mean(frames[note_start_idx:i, freq_idx]))
        note_events.append((int(note_start_idx), int(i), int(freq_idx + MIDI_OFFSET), amp))

    if melodia_trick:
        energy_shape = remaining_energy.shape
        while np.max(remaining_energy) > frame_threshold:
            i_mid, freq_idx = np.unravel_index(np.argmax(remaining_energy), energy_shape)
            remaining_energy[i_mid, freq_idx] = 0

            i = i_mid + 1
            k = 0
            while i < n_frames - 1 and k < energy_tol:
                if remaining_energy[i, freq_idx] < frame_threshold:
                    k += 1
                else:
                    k = 0
                remaining_energy[i, freq_idx] = 0
                if freq_idx < MAX_FREQ_IDX:
                    remaining_energy[i, freq_idx + 1] = 0
                if freq_idx > 0:
                    remaining_energy[i, freq_idx - 1] = 0
                i += 1
            i_end = i - 1 - k

            i = i_mid - 1
            k = 0
            while i > 0 and k < energy_tol:
                if remaining_energy[i, freq_idx] < frame_threshold:
                    k += 1
                else:
                    k = 0
                remaining_energy[i, freq_idx] = 0
                if freq_idx < MAX_FREQ_IDX:
                    remaining_energy[i, freq_idx + 1] = 0
                if freq_idx > 0:
                    remaining_energy[i, freq_idx - 1] = 0
                i -= 1
            i_start = i + 1 + k

            if i_end - i_start <= min_note_len:
                continue

            amp = float(np.mean(frames[i_start:i_end, freq_idx]))
            note_events.append((int(i_start), int(i_end), int(freq_idx + MIDI_OFFSET), amp))

    times_s = _model_frames_to_time(n_frames)
    return [
        (float(times_s[s]), float(times_s[e]), pitch, amp, None)
        for (s, e, pitch, amp) in note_events
    ]


def generate_for_wav(wav_path: pathlib.Path) -> None:
    try:
        from basic_pitch.inference import predict

        _, _, note_events = predict(
            str(wav_path),
            onset_threshold=0.50,
            frame_threshold=0.30,
            minimum_note_length=60.0,
            melodia_trick=True,
        )
    except ImportError:
        note_events = _predict_with_onnx(
            wav_path,
            onset_threshold=0.50,
            frame_threshold=0.30,
            min_note_length_ms=60.0,
            melodia_trick=True,
        )

    payload = {
        "sourceWav": wav_path.name,
        "onsetThreshold": 0.50,
        "frameThreshold": 0.30,
        "minNoteDurationMs": 60,
        "notes": [
            {
                "startTimeSec": round(float(start), 6),
                "endTimeSec": round(float(end), 6),
                "midiPitch": int(pitch),
                "confidence": round(float(amp), 6),
            }
            for (start, end, pitch, amp, _bends) in note_events
        ],
    }

    GOLDEN_DIR.mkdir(parents=True, exist_ok=True)
    out_file = GOLDEN_DIR / f"{wav_path.stem}.golden.json"
    out_file.write_text(json.dumps(payload, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"[OK] {wav_path.name} -> {out_file} ({len(payload['notes'])} notes)")


def main() -> None:
    if len(sys.argv) < 2:
        print("Usage: python3 scripts/generate_golden_tests.py <wav_dir_or_file>")
        sys.exit(1)
    target = pathlib.Path(sys.argv[1])
    wavs = [target] if target.is_file() else sorted(target.glob("*.wav"))
    if not wavs:
        print(f"[WARN] No WAV files found: {target}")
        sys.exit(1)
    for w in wavs:
        generate_for_wav(w)


if __name__ == "__main__":
    main()
