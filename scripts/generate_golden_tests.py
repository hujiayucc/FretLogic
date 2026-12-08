#!/usr/bin/env python3
from __future__ import annotations

import json
import pathlib
import sys

from basic_pitch.inference import predict

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]
GOLDEN_DIR = REPO_ROOT / "core/transcribe/src/test/resources/golden"


def generate_for_wav(wav_path: pathlib.Path) -> None:
    _, _, note_events = predict(
        str(wav_path),
        onset_threshold=0.50,
        frame_threshold=0.30,
        minimum_note_length=60.0,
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
