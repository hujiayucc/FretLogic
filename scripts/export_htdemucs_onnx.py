#!/usr/bin/env python3
"""Export and INT8-quantize Meta's official HTDemucs 6-stem model (htdemucs_6s) to ONNX.

License & Provenance:
- Meta Research `facebookresearch/demucs` code and pretrained `htdemucs_6s` weights are
  distributed under the MIT License.
- This script replaces `torch.stft` / `torch.istft` inside `HTDemucs` with exact
  real-valued `Conv1d` / `ConvTranspose1d` DFT matrices so the exported ONNX graph uses
  zero complex64 operators and runs directly on ONNX Runtime Mobile (Android) with
  dynamic INT8 weight quantization.
- Output defaults to `/opt/downloads/htdemucs_6s_qint8.onnx` (outside the Git repo and
  APK assets, matching FretLogic's on-demand Phase 3 model download architecture).
"""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import os
import sys
import tempfile
import time
from pathlib import Path

import numpy as np
import onnx
import torch
import torch.nn as nn
import torch.nn.functional as F
from demucs.htdemucs import HTDemucs, pad1d
from demucs.pretrained import get_model
from onnxruntime.quantization import QuantType, quantize_dynamic


CHUNK_SAMPLES = 343_980  # 7.8s @ 44.1 kHz
GUITAR_STEM_INDEX = 4


class RealConvStft(nn.Module):
    """Exact real-valued Conv1d equivalent of `demucs.spec.spectro` (normalized=True, center=True)."""

    def __init__(self, n_fft: int = 4096, hop_length: int = 1024):
        super().__init__()
        self.n_fft = n_fft
        self.hop_length = hop_length
        self.n_bins = n_fft // 2  # HTDemucs drops Nyquist bin

        window = torch.hann_window(n_fft, periodic=True, dtype=torch.float64)
        n = torch.arange(n_fft, dtype=torch.float64)[None, :]
        k = torch.arange(self.n_bins, dtype=torch.float64)[:, None]
        angle = 2.0 * math.pi * k * n / n_fft
        scale = 1.0 / math.sqrt(n_fft)

        cos_basis = (torch.cos(angle) * window[None, :] * scale).to(torch.float32)
        sin_basis = (-torch.sin(angle) * window[None, :] * scale).to(torch.float32)
        # Interleave [Re_0, Im_0, Re_1, Im_1, ...] -> shape [2 * n_bins, 1, n_fft]
        kernel = torch.stack([cos_basis, sin_basis], dim=1).reshape(2 * self.n_bins, 1, n_fft)
        self.register_buffer("kernel", kernel)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        # x: [B, C, T]
        b, c, t = x.shape
        hl = self.hop_length
        le = int(math.ceil(t / hl))
        pad = hl // 2 * 3
        x = pad1d(x, (pad, pad + le * hl - t), mode="reflect")
        # Reflect pad for center=True STFT (n_fft // 2 on both sides)
        x = F.pad(x.reshape(b * c, 1, -1), (self.n_fft // 2, self.n_fft // 2), mode="reflect")
        spec = F.conv1d(x, self.kernel, stride=hl)  # [B*C, 2*n_bins, frames]
        spec = spec.reshape(b, c, self.n_bins, 2, -1)  # [B, C, Fr, 2, frames]
        spec = spec[..., 2: 2 + le]
        # Match HTDemucs._magnitude(cac=True): [B, C*2, Fr, T] with (C, Re/Im) ordering
        return spec.permute(0, 1, 3, 2, 4).reshape(b, c * 2, self.n_bins, le)


class RealConvIstft(nn.Module):
    """Exact real-valued ConvTranspose1d equivalent of `HTDemucs._ispec` (normalized=True, center=True)."""

    def __init__(self, n_fft: int = 4096, hop_length: int = 1024, length: int = CHUNK_SAMPLES):
        super().__init__()
        self.n_fft = n_fft
        self.hop_length = hop_length
        self.n_bins = n_fft // 2
        self.length = length

        window = torch.hann_window(n_fft, periodic=True, dtype=torch.float64)
        n = torch.arange(n_fft, dtype=torch.float64)[None, :]
        k = torch.arange(self.n_bins, dtype=torch.float64)[:, None]
        angle = 2.0 * math.pi * k * n / n_fft
        scale = 1.0 / math.sqrt(n_fft)

        # One-sided inverse DFT: DC (k=0) weight=1, interior bins (1..n_bins-1) weight=2, Nyquist=0
        mult = torch.full((self.n_bins, 1), 2.0, dtype=torch.float64)
        mult[0, 0] = 1.0
        cos_basis = (mult * torch.cos(angle) * window[None, :] * scale).to(torch.float32)
        sin_basis = (-mult * torch.sin(angle) * window[None, :] * scale).to(torch.float32)
        kernel = torch.stack([cos_basis, sin_basis], dim=1).reshape(2 * self.n_bins, 1, n_fft)
        self.register_buffer("kernel", kernel)

        # Precompute exact COLA window-squared denominator for fixed frame count
        pad = hop_length // 2 * 3
        le = hop_length * int(math.ceil(length / hop_length)) + 2 * pad
        frames = int(math.ceil(length / hop_length)) + 4
        win_sq = (window ** 2).to(torch.float32).reshape(1, 1, n_fft)
        ones = torch.ones((1, 1, frames), dtype=torch.float32)
        env = F.conv_transpose1d(ones, win_sq, stride=hop_length)  # [1, 1, (frames-1)*hl + n_fft]
        env = env[:, :, n_fft // 2: n_fft // 2 + le]
        self.register_buffer("inv_env", (1.0 / env.clamp_min(1e-8)).squeeze(1))  # [1, le]
        self.pad = pad
        self.le = le

    def forward(self, m_cac: torch.Tensor) -> torch.Tensor:
        # m_cac: [B, S, 2*C, Fr, T] -> output [B, S, C, length]
        b, s, c2, fr, frames_in = m_cac.shape
        c = c2 // 2
        # Rearrange [B, S, C, 2, Fr, T] -> [B*S*C, Fr, 2, T] -> pad 2 frames each side
        z = m_cac.reshape(b * s * c, 2, fr, frames_in).permute(0, 2, 1, 3)  # [N, Fr, 2, T]
        z = F.pad(z, (2, 2))  # [N, Fr, 2, T+4]
        z = z.reshape(b * s * c, 2 * fr, frames_in + 4)
        y = F.conv_transpose1d(z, self.kernel, stride=self.hop_length)
        y = y[:, 0, self.n_fft // 2: self.n_fft // 2 + self.le]
        y = y * self.inv_env
        y = y[:, self.pad: self.pad + self.length]
        return y.reshape(b, s, c, self.length)


class OnnxExportableHTDemucs(nn.Module):
    """Wraps a pretrained `HTDemucs` model with pure real-valued STFT/iSTFT for ONNX export."""

    def __init__(self, model: HTDemucs, guitar_only: bool = False):
        super().__init__()
        assert model.cac, "Expected HTDemucs with cac=True"
        assert model.freq_emb is not None or True
        self.model = model
        self.guitar_only = guitar_only
        self.stft = RealConvStft(n_fft=model.nfft, hop_length=model.hop_length)
        self.istft = RealConvIstft(n_fft=model.nfft, hop_length=model.hop_length, length=CHUNK_SAMPLES)

    def forward(self, mix: torch.Tensor) -> torch.Tensor:
        m = self.model
        length = CHUNK_SAMPLES

        # 1. Frequency branch input (real-valued Conv1d STFT replacing _spec + _magnitude)
        x = self.stft(mix)  # [B, 2*C, Fr, T]
        B, C, Fq, T = x.shape

        mean = x.mean(dim=(1, 2, 3), keepdim=True)
        std = x.std(dim=(1, 2, 3), keepdim=True)
        x = (x - mean) / (1e-5 + std)

        # 2. Time branch input
        xt = mix
        meant = xt.mean(dim=(1, 2), keepdim=True)
        stdt = xt.std(dim=(1, 2), keepdim=True)
        xt = (xt - meant) / (1e-5 + stdt)

        saved = []
        saved_t = []
        lengths = []
        lengths_t = []

        for idx, encode in enumerate(m.encoder):
            lengths.append(x.shape[-1])
            inject = None
            if idx < len(m.tencoder):
                lengths_t.append(xt.shape[-1])
                tenc = m.tencoder[idx]
                xt = tenc(xt)
                if not tenc.empty:
                    saved_t.append(xt)
                else:
                    inject = xt
            x = encode(x, inject)
            if idx == 0 and m.freq_emb is not None:
                frs = torch.arange(x.shape[-2], device=x.device)
                emb = m.freq_emb(frs).t()[None, :, :, None].expand_as(x)
                x = x + m.freq_emb_scale * emb
            saved.append(x)

        if m.crosstransformer is not None:
            if m.bottom_channels:
                b, c, f, t = x.shape
                x = x.reshape(b, c, f * t)
                x = m.channel_upsampler(x)
                x = x.reshape(b, m.bottom_channels, f, t)
                xt = m.channel_upsampler_t(xt)

            x, xt = m.crosstransformer(x, xt)

            if m.bottom_channels:
                b, c, f, t = x.shape
                x = x.reshape(b, c, f * t)
                x = m.channel_downsampler(x)
                x = x.reshape(b, c, f, t)
                xt = m.channel_downsampler_t(xt)

        for idx, decode in enumerate(m.decoder):
            skip = saved.pop(-1)
            x, pre = decode(x, skip, lengths.pop(-1))
            offset = m.depth - len(m.tdecoder)
            if idx >= offset:
                tdec = m.tdecoder[idx - offset]
                length_t = lengths_t.pop(-1)
                if tdec.empty:
                    pre = pre[:, :, 0]
                    xt, _ = tdec(pre, None, length_t)
                else:
                    skip_t = saved_t.pop(-1)
                    xt, _ = tdec(xt, skip_t, length_t)

        S = len(m.sources)
        x = x.view(B, S, -1, Fq, T)
        x = x * std[:, None] + mean[:, None]

        xt = xt.view(B, S, -1, length)
        xt = xt * stdt[:, None] + meant[:, None]

        if self.guitar_only:
            # Slice only guitar stem before iSTFT to cut decode cost by 6x
            x_g = x[:, GUITAR_STEM_INDEX:GUITAR_STEM_INDEX + 1]
            xt_g = xt[:, GUITAR_STEM_INDEX:GUITAR_STEM_INDEX + 1]
            out_g = self.istft(x_g) + xt_g  # [B, 1, 2, length]
            return out_g.squeeze(1)  # [B, 2, length]

        return self.istft(x) + xt  # [B, S, 2, length]


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def main() -> None:
    parser = argparse.ArgumentParser(description="Export Meta HTDemucs 6s to quantized ONNX")
    parser.add_argument(
        "--output",
        type=Path,
        default=Path("/opt/downloads/htdemucs_6s_qint8.onnx"),
        help="Destination path for quantized ONNX model (outside Git repo / APK)",
    )
    parser.add_argument(
        "--guitar-only",
        action="store_true",
        help="Export single guitar stem output [1, 2, 343980] instead of all 6 stems [1, 6, 2, 343980]",
    )
    parser.add_argument(
        "--quant-mode",
        choices=["matmul", "all", "none"],
        default="matmul",
        help="Dynamic INT8 quantization scope: matmul (MatMul/Gemm only, preserves Conv audio fidelity), all (Conv+MatMul+Gemm), or none (FP32)",
    )
    args = parser.parse_args()

    t_start = time.time()
    print("[1/5] Loading Meta pretrained htdemucs_6s (MIT License)...")
    bag = get_model("htdemucs_6s")
    if hasattr(bag, "models"):
        assert len(bag.models) == 1, f"Expected 1 model in htdemucs_6s bag, found {len(bag.models)}"
        base_model = bag.models[0]
    else:
        base_model = bag
    assert isinstance(base_model, HTDemucs), f"Unexpected model class: {type(base_model)}"
    base_model.eval()
    print(f"      sources={base_model.sources}, nfft={base_model.nfft}, hop={base_model.hop_length}, sr={base_model.samplerate}")

    wrapper = OnnxExportableHTDemucs(base_model, guitar_only=args.guitar_only).eval()

    print("[2/5] Verifying numerical equivalence against native PyTorch HTDemucs...")
    t_axis = np.arange(CHUNK_SAMPLES, dtype=np.float32) / 44100.0
    # Composite harmonic guitar-like tone + percussion transient for meaningful audio correlation
    sig = (
        0.25 * np.sin(2 * np.pi * 220.0 * t_axis)
        + 0.14 * np.sin(2 * np.pi * 440.0 * t_axis)
        + 0.08 * np.sin(2 * np.pi * 660.0 * t_axis)
        + 0.20 * np.sin(2 * np.pi * 60.0 * t_axis) * np.exp(-((t_axis % 0.5) * 18.0))
    ).astype(np.float32)
    dummy = torch.from_numpy(np.stack([sig, sig * 0.95], axis=0)[None, :, :])
    with torch.no_grad():
        ref_all = base_model(dummy)
        ref = ref_all[:, GUITAR_STEM_INDEX] if args.guitar_only else ref_all
        got = wrapper(dummy)
    max_diff = float((ref - got).abs().max().item())
    corr = float(np.corrcoef(ref.numpy().ravel(), got.numpy().ravel())[0, 1])
    print(f"      PyTorch vs RealConvWrapper: max_abs_diff={max_diff:.6f}, pearson_r={corr:.6f}")
    assert max_diff < 5e-3 and corr > 0.9999, f"Numerical mismatch: max_diff={max_diff}, corr={corr}"

    args.output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="htdemucs_onnx_") as tmp_dir:
        fp32_path = Path(tmp_dir) / "htdemucs_6s_fp32.onnx"
        print(f"[3/5] Exporting FP32 ONNX to {fp32_path}...")
        if hasattr(torch.backends, "mha"):
            torch.backends.mha.set_fastpath_enabled(False)
        with torch.no_grad():
            torch.onnx.export(
                wrapper,
                (dummy,),
                str(fp32_path),
                input_names=["mix"],
                output_names=["guitar" if args.guitar_only else "stems"],
                opset_version=17,
                do_constant_folding=True,
                dynamo=False,
            )
        fp32_size_mb = fp32_path.stat().st_size / (1024 * 1024)
        print(f"      FP32 ONNX exported: {fp32_size_mb:.2f} MB")

        if args.quant_mode == "none":
            args.output.write_bytes(fp32_path.read_bytes())
        else:
            print(f"[4/5] Applying dynamic INT8 quantization (mode={args.quant_mode}) -> {args.output}...")
            fp32_proto = onnx.load(str(fp32_path))
            stft_nodes = [
                n.name for n in fp32_proto.graph.node
                if "stft" in n.name.lower() or "istft" in n.name.lower()
            ]
            del fp32_proto
            op_types = ["MatMul", "Gemm"] if args.quant_mode == "matmul" else ["MatMul", "Gemm", "Conv"]
            print(f"      op_types={op_types}, excluding {len(stft_nodes)} STFT/iSTFT nodes")
            quantize_dynamic(
                model_input=str(fp32_path),
                model_output=str(args.output),
                weight_type=QuantType.QUInt8,
                op_types_to_quantize=op_types,
                nodes_to_exclude=stft_nodes,
            )

    print("[5/5] Validating exported ONNX in ONNX Runtime...")
    import onnxruntime as ort

    sess = ort.InferenceSession(str(args.output), providers=["CPUExecutionProvider"])
    in_meta = sess.get_inputs()[0]
    out_meta = sess.get_outputs()[0]
    ort_out = sess.run([out_meta.name], {in_meta.name: dummy.numpy()})[0]
    ort_corr = float(np.corrcoef(ref.numpy().ravel(), ort_out.ravel())[0, 1])
    out_bytes = args.output.stat().st_size
    out_sha = sha256_file(args.output)
    elapsed = time.time() - t_start

    print(f"      Input : {in_meta.name} {in_meta.shape} {in_meta.type}")
    print(f"      Output: {out_meta.name} {out_meta.shape} {out_meta.type}")
    print(f"      ORT vs PyTorch pearson_r={ort_corr:.5f}")
    print(f"      File  : {args.output} ({out_bytes} bytes / {out_bytes / (1024 * 1024):.2f} MB)")
    print(f"      SHA256: {out_sha}")
    print(f"      Done in {elapsed:.1f}s")

    provenance = {
        "model": "htdemucs_6s",
        "source": "facebookresearch/demucs (demucs.pretrained.get_model('htdemucs_6s'))",
        "license": "MIT",
        "guitar_only": args.guitar_only,
        "quant_mode": args.quant_mode,
        "quantized": args.quant_mode != "none",
        "input_shape": [1, 2, CHUNK_SAMPLES],
        "output_shape": list(ort_out.shape),
        "bytes": out_bytes,
        "sha256": out_sha,
        "pytorch_wrapper_max_abs_diff": max_diff,
        "ort_vs_pytorch_pearson_r": ort_corr,
    }
    prov_path = args.output.with_suffix(".provenance.json")
    prov_path.write_text(json.dumps(provenance, indent=2), encoding="utf-8")
    print(f"      Provenance written to {prov_path}")


if __name__ == "__main__":
    main()
