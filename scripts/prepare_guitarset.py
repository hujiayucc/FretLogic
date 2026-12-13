"""Prepare offline GuitarSet v1.1.0 regression clips from the two official ZIPs.

Requires scipy and numpy. See the test corpus README for provenance and usage.
"""
import argparse
import hashlib
import io
import json
from pathlib import Path
import wave
import zipfile

import numpy as np
from scipy.signal import resample_poly

DEFAULT_DIR = Path(__file__).resolve().parents[1] / "core/transcribe/src/test/resources/guitarset"
TUNING = [40, 45, 50, 55, 59, 64]
PIECES = ["Funk1-114-Ab", "SS2-88-F", "BN3-119-G", "Rock2-142-D", "Jazz2-110-Bb", "Rock3-117-Bb"]
TRACKS = [f"{i:02}_{piece}_{style}" for i, piece in enumerate(PIECES) for style in ["solo", "comp"]]
# Published annotation errors in marl/GuitarSet issues 4 and 5.
EXCLUDE = {"04_BN3-154-E_comp", "04_Jazz1-200-B_comp", "02_Funk2-119-G_comp"}
SECONDS = 10


def archive(directory, name, checksum):
    file = directory / name
    with file.open("rb") as source:
        if hashlib.file_digest(source, "md5").hexdigest() != checksum:
            raise ValueError(f"Wrong GuitarSet 1.1.0 archive: {name}")
    return zipfile.ZipFile(file)


def extract(track, mic, annotations, output):
    with wave.open(io.BytesIO(mic.read(track + "_mic.wav"))) as audio:
        if (audio.getnchannels(), audio.getframerate(), audio.getsampwidth()) != (1, 44100, 2):
            raise ValueError(track)
        pcm = np.frombuffer(audio.readframes(44100 * SECONDS), dtype="<i2")
        if len(pcm) != 44100 * SECONDS:
            raise ValueError(f"Short recording: {track}")
    samples = resample_poly(pcm.astype(float), 1, 2).round().clip(-32768, 32767).astype("<i2")
    wav = output / (track + ".wav")
    with wave.open(str(wav), "wb") as audio:
        audio.setparams((1, 2, 22050, 0, "NONE", "not compressed"))
        audio.writeframes(samples.tobytes())
    annotations = json.loads(annotations.read(track + ".jams"))["annotations"]
    notes = []
    for layer in annotations:
        if layer["namespace"] != "note_midi":
            continue
        index = int(layer["annotation_metadata"]["data_source"])
        for event in layer["data"]:
            onset = event["time"]
            if not 0 <= onset < SECONDS:
                continue
            pitch = round(event["value"])
            notes.append([round(onset, 6), round(min(SECONDS, onset + event["duration"]), 6),
                          pitch, 6 - index, pitch - TUNING[index]])
    chords = next(layer["data"] for layer in annotations if layer["namespace"] == "chord")
    return dict(track=track, start=0, seconds=SECONDS, sha256=hashlib.sha256(wav.read_bytes()).hexdigest(),
                bpm=int(track.split("-")[1]), notes=sorted(notes),
                chords=[[round(e["time"], 6), e["value"]] for e in chords if e["time"] < SECONDS])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archives", type=Path)
    parser.add_argument("--output", type=Path, default=DEFAULT_DIR)
    parser.add_argument("--all", action="store_true", help="use all eligible recordings in a separate output directory")
    args = parser.parse_args()
    if args.all and args.output.resolve() == DEFAULT_DIR.resolve():
        parser.error("--all requires a separate --output directory")
    args.output.mkdir(parents=True, exist_ok=True)
    with archive(args.archives, "annotation.zip", "b39b78e63d3446f2e54ddb7a54df9b10") as annotations, \
            archive(args.archives, "audio_mono-mic.zip", "275966d6610ac34999b58426beb119c3") as mic:
        tracks = sorted(Path(n).stem for n in annotations.namelist() if n.endswith(".jams")) if args.all else TRACKS
        records = [extract(track, mic, annotations, args.output) for track in tracks if track not in EXCLUDE]
    (args.output / "manifest.json").write_text(json.dumps(records, separators=(",", ":")) + "\n", encoding="utf8")
    print(f"Prepared {len(records)} clips, {sum(len(r['notes']) for r in records)} notes")


if __name__ == "__main__":
    main()
