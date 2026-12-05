#!/usr/bin/env python3
"""Phase 2: Verify exported WAV files for pitch accuracy, decay, no clipping, and clean transitions."""

import math
import struct
import sys
import wave
from pathlib import Path


def load_wav_mono(path: Path):
    with wave.open(str(path), "rb") as wf:
        channels = wf.getnchannels()
        sampwidth = wf.getsampwidth()
        sr = wf.getframerate()
        nframes = wf.getnframes()
        raw = wf.readframes(nframes)
    if channels != 1 or sampwidth != 2:
        raise AssertionError(f"{path.name}: expected mono 16-bit PCM, got ch={channels}, width={sampwidth}")
    ints = struct.unpack(f"<{nframes}h", raw)
    samples = [v / 32768.0 for v in ints]
    return samples, sr


def rms(samples):
    if not samples:
        return 0.0
    return math.sqrt(sum(s * s for s in samples) / len(samples))


def estimate_f0_hz(samples, sr, f_min, f_max):
    """Refined Goertzel spectral scan around expected band."""
    start = int(0.15 * sr)
    end = min(len(samples), int(0.75 * sr))
    seg = samples[start:end]
    n = len(seg)
    windowed = [seg[i] * 0.5 * (1.0 - math.cos(2.0 * math.pi * i / (n - 1))) for i in range(n)]

    def goertzel_mag(freq):
        omega = 2.0 * math.pi * freq / sr
        coeff = 2.0 * math.cos(omega)
        q1 = 0.0
        q2 = 0.0
        for x in windowed:
            q0 = coeff * q1 - q2 + x
            q2 = q1
            q1 = q0
        real = q1 - q2 * math.cos(omega)
        imag = q2 * math.sin(omega)
        return math.hypot(real, imag)

    best_f = f_min
    best_mag = -1.0
    f = f_min
    while f <= f_max:
        m = goertzel_mag(f)
        if m > best_mag:
            best_mag = m
            best_f = f
        f += 0.25

    fine_best_f = best_f
    fine_best_mag = best_mag
    f = max(f_min, best_f - 0.5)
    hi = min(f_max, best_f + 0.5)
    while f <= hi:
        m = goertzel_mag(f)
        if m > fine_best_mag:
            fine_best_mag = m
            fine_best_f = f
        f += 0.02

    return fine_best_f


def check_file_basics(path: Path):
    if not path.exists():
        raise AssertionError(f"Missing WAV file: {path}")
    samples, sr = load_wav_mono(path)
    peak = max(abs(s) for s in samples)
    energy = rms(samples)
    if peak >= 1.0:
        raise AssertionError(f"{path.name}: clipping detected! peak={peak:.5f}")
    if energy < 0.01:
        raise AssertionError(f"{path.name}: signal too quiet! rms={energy:.5f}")
    return samples, sr, peak, energy


def main():
    audio_dir = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("core/audio/build/test-audio")
    if not audio_dir.exists():
        print(f"ERROR: audio directory not found: {audio_dir}", file=sys.stderr)
        sys.exit(1)

    # 1. C_major_strum.wav
    _, sr_c, peak_c, rms_c = check_file_basics(audio_dir / "C_major_strum.wav")
    print(f"[PASS] C_major_strum.wav   sr={sr_c}Hz peak={peak_c:.4f} rms={rms_c:.4f}")

    # 2. A4_440.wav
    s_a4, sr_a4, peak_a4, _ = check_file_basics(audio_dir / "A4_440.wav")
    f0_a4 = estimate_f0_hz(s_a4, sr_a4, 430.0, 450.0)
    err_a4 = abs(f0_a4 - 440.0)
    if err_a4 > 1.5:
        raise AssertionError(f"A4_440.wav pitch error too high: got {f0_a4:.2f} Hz (err={err_a4:.2f} Hz)")
    print(f"[PASS] A4_440.wav          sr={sr_a4}Hz f0={f0_a4:.2f}Hz (err={err_a4:.2f}Hz) peak={peak_a4:.4f}")

    # 3. high_fret_sustain.wav (MIDI 79 = 783.99 Hz)
    s_hi, sr_hi, peak_hi, _ = check_file_basics(audio_dir / "high_fret_sustain.wav")
    expected_g5 = 440.0 * (2.0 ** ((79 - 69) / 12.0))
    f0_hi = estimate_f0_hz(s_hi, sr_hi, expected_g5 - 12.0, expected_g5 + 12.0)
    err_hi = abs(f0_hi - expected_g5)
    if err_hi > 1.5:
        raise AssertionError(f"high_fret_sustain.wav pitch error too high: got {f0_hi:.2f} Hz vs {expected_g5:.2f} Hz")
    attack_rms = rms(s_hi[int(0.05 * sr_hi):int(0.25 * sr_hi)])
    tail_rms = rms(s_hi[int(0.95 * sr_hi):int(1.25 * sr_hi)])
    sustain_ratio = tail_rms / max(attack_rms, 1e-6)
    if sustain_ratio < 0.08:
        raise AssertionError(f"high_fret_sustain.wav died too quickly: tail/attack={sustain_ratio:.4f}")
    print(f"[PASS] high_fret_sustain.wav sr={sr_hi}Hz f0={f0_hi:.2f}Hz (err={err_hi:.2f}Hz) sustain_1s_ratio={sustain_ratio:.3f} peak={peak_hi:.4f}")

    # 4. rapid_switch_fade.wav (switch at 0.15s)
    s_sw, sr_sw, peak_sw, _ = check_file_basics(audio_dir / "rapid_switch_fade.wav")
    sw_idx = int(0.15 * sr_sw)
    pre_max_delta = max(abs(s_sw[i] - s_sw[i - 1]) for i in range(int(0.06 * sr_sw), int(0.145 * sr_sw)))
    seam_max_delta = max(abs(s_sw[i] - s_sw[i - 1]) for i in range(sw_idx - 20, sw_idx + 20))
    if seam_max_delta > max(0.35, pre_max_delta * 2.5):
        raise AssertionError(f"rapid_switch_fade.wav click/pop detected at switch seam: seam_delta={seam_max_delta:.4f}, pre={pre_max_delta:.4f}")
    print(f"[PASS] rapid_switch_fade.wav sr={sr_sw}Hz seam_delta={seam_max_delta:.4f} (pre={pre_max_delta:.4f}) peak={peak_sw:.4f}")

    # 5. low_power_22k.wav (22,050 Hz, 440 Hz)
    s_lp, sr_lp, peak_lp, _ = check_file_basics(audio_dir / "low_power_22k.wav")
    if sr_lp != 22050:
        raise AssertionError(f"low_power_22k.wav expected 22050Hz, got {sr_lp}")
    f0_lp = estimate_f0_hz(s_lp, sr_lp, 430.0, 450.0)
    err_lp = abs(f0_lp - 440.0)
    if err_lp > 1.5:
        raise AssertionError(f"low_power_22k.wav pitch error too high: got {f0_lp:.2f} Hz (err={err_lp:.2f} Hz)")
    print(f"[PASS] low_power_22k.wav   sr={sr_lp}Hz f0={f0_lp:.2f}Hz (err={err_lp:.2f}Hz) peak={peak_lp:.4f}")

    print("\nALL 5 AUDIO VERIFICATION CHECKS PASSED.")


if __name__ == "__main__":
    main()
