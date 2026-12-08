#!/usr/bin/env python3
from __future__ import annotations

import hashlib
import pathlib
import shutil
import subprocess
import sys

import numpy as np
import onnxruntime as ort
from basic_pitch import ICASSP_2022_MODEL_PATH

REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]
TARGET_ONNX = REPO_ROOT / "core/transcribe/src/main/assets/models/basic_pitch_nmp.onnx"


def resolve_or_export_onnx(out_path: pathlib.Path) -> pathlib.Path:
    model_dir = pathlib.Path(ICASSP_2022_MODEL_PATH)
    bundled_onnx = model_dir.parent / "nmp.onnx"
    out_path.parent.mkdir(parents=True, exist_ok=True)

    if bundled_onnx.exists():
        print(f"[INFO] Using bundled basic-pitch ONNX: {bundled_onnx}")
        shutil.copy2(bundled_onnx, out_path)
        return out_path

    print(f"[INFO] Exporting SavedModel to ONNX via tf2onnx: {model_dir}")
    cmd = [
        sys.executable, "-m", "tf2onnx.convert",
        "--saved-model", str(model_dir),
        "--output", str(out_path),
        "--opset", "15",
    ]
    subprocess.run(cmd, check=True)
    return out_path


def verify_onnx(onnx_path: pathlib.Path) -> None:
    sess = ort.InferenceSession(str(onnx_path), providers=["CPUExecutionProvider"])
    for inp in sess.get_inputs():
        print(f"INPUT : name={inp.name!r}, shape={inp.shape}, type={inp.type}")
    for out in sess.get_outputs():
        print(f"OUTPUT: name={out.name!r}, shape={out.shape}, type={out.type}")

    input_name = sess.get_inputs()[0].name
    dummy = np.zeros((1, 43844, 1), dtype=np.float32)
    outputs = sess.run(None, {input_name: dummy})
    for meta, arr in zip(sess.get_outputs(), outputs):
        print(f"  {meta.name!r} -> shape={arr.shape}, min={arr.min():.4f}, max={arr.max():.4f}")

    sha256 = hashlib.sha256(onnx_path.read_bytes()).hexdigest()
    print(f"[OK] {onnx_path} ({onnx_path.stat().st_size / 1024.0:.1f} KB), SHA-256={sha256}")


if __name__ == "__main__":
    verify_onnx(resolve_or_export_onnx(TARGET_ONNX))
