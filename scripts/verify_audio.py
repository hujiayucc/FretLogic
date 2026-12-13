#!/usr/bin/env python3
"""Verify the WAV fixtures exported by :core:audio:testDebugUnitTest using only Python stdlib."""

import math
import sys
import wave
from array import array
from dataclasses import dataclass
from pathlib import Path


RATES = (22050, 44100, 96000)
STEEL, NYLON = "ACOUSTIC_STEEL", "NYLON_CLASSICAL"
CLEAN, DRIVE, BASS = "ELECTRIC_CLEAN", "ELECTRIC_OVERDRIVE", "FINGERSTYLE_BASS"
BANKS = (STEEL, NYLON, CLEAN, DRIVE, BASS)


def read_pcm(path: Path, channels: int, rate=None):
    with wave.open(str(path), "rb") as wf:
        sr = wf.getframerate()
        if wf.getsampwidth() != 2 or wf.getnchannels() != channels or rate not in (None, sr):
            raise AssertionError(f"{path.name}: unexpected PCM format or sample clock")
        frames = wf.getnframes()
        pcm = array("h", wf.readframes(frames))
    if sys.byteorder != "little":
        pcm.byteswap()
    if len(pcm) != channels * frames or frames < sr // 2:
        raise AssertionError(f"{path.name}: missing or truncated PCM")
    for ch in range(channels):
        samples = pcm[ch::channels]
        peak = max(max(samples), -min(samples)) / 32768
        dc = sum(samples) / (frames * 32768)
        if not 0.001 < peak <= 10 ** (-1 / 20):
            raise AssertionError(f"{path.name} ch{ch}: silent or insufficient headroom, peak={peak}")
        if abs(dc) > 0.001:
            raise AssertionError(f"{path.name} ch{ch}: DC offset={dc}")
        if max(abs(samples[0]), abs(samples[-1])) > 0.002 * 32768:
            raise AssertionError(f"{path.name} ch{ch}: boundary step into silence")
    return pcm, sr


def load_wav_mono(path: Path):
    pcm, sr = read_pcm(path, 1)
    return [v / 32768.0 for v in pcm], sr


def rms(samples):
    if not samples:
        return 0.0
    return math.sqrt(sum(s * s for s in samples) / len(samples))


def estimate_f0_hz(samples, sr, f_min, f_max, window=(.15, .75)):
    """Refined Goertzel spectral scan around expected band."""
    start = round(window[0] * sr)
    end = min(len(samples), round(window[1] * sr))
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

    # A coarse search catches detuning outside the five-cent tolerance. Refine near the peak.
    steps = math.ceil((f_max - f_min) / 0.6)
    best = max((f_min + (f_max - f_min) * i / steps for i in range(steps + 1)), key=goertzel_mag)
    lo, hi = max(f_min, best - .6), min(f_max, best + .6)
    for _ in range(15):
        left, right = (2 * lo + hi) / 3, (lo + 2 * hi) / 3
        if goertzel_mag(left) > goertzel_mag(right):
            hi = right
        else:
            lo = left
    hz = (lo + hi) / 2
    if goertzel_mag(hz) < n * rms(seg) * 0.003 or rms(seg) < 1e-5:
        raise AssertionError(f"No reliable fundamental near {hz:.2f} Hz")
    return hz


def check_pitch(label, actual, target):
    cents = 1200 * math.log2(actual / target)
    if not math.isfinite(cents) or abs(cents) > 5:
        raise AssertionError(f"{label}: {actual:.3f} Hz vs {target:.3f} Hz ({cents:+.2f} cents)")
    return cents


def spectrum(samples, sr):
    """120 ms Hann window and radix-2 FFT, same 20 Hz to 10 kHz band for every rate."""
    n = round(.12 * sr)
    size = 1 << (n - 1).bit_length()
    bins = [0j] * size
    j = 0
    for i in range(n):
        bins[j] = samples[i] * (.5 - .5 * math.cos(2 * math.pi * i / (n - 1)))
        bit = size >> 1
        while j & bit:
            j ^= bit
            bit >>= 1
        j ^= bit
    half = 1
    while half < size:
        for k in range(half):
            phase = -math.pi * k / half
            twiddle = complex(math.cos(phase), math.sin(phase))
            for i in range(k, size, 2 * half):
                a, b = bins[i], twiddle * bins[i + half]
                bins[i], bins[i + half] = a + b, a - b
        half *= 2
    total = weighted = power = high = 0.0
    for i in range(math.ceil(20 * size / sr), math.floor(10000 * size / sr) + 1):
        freq, magnitude = i * sr / size, abs(bins[i])
        total += magnitude
        weighted += freq * magnitude
        power += magnitude ** 2
        if freq >= 3000:
            high += magnitude ** 2
    if not power:
        raise AssertionError("Empty attack spectrum")
    return weighted / total, high / power


def decay(pcm, sr, channels):
    """Time from peak 50 ms RMS to the final threshold crossing in 5 ms steps."""
    frames = len(pcm) // channels
    energy = [0]
    for i in range(1, frames * 200 // sr + 1):
        chunk = pcm[round((i - 1) * sr / 200) * channels:round(i * sr / 200) * channels]
        energy.append(energy[-1] + sum(x * x for x in chunk))
    envelope = [b - a for a, b in zip(energy, energy[10:])]
    peak = max(envelope)
    start = envelope.index(peak)

    def crossing(ratio):
        last = max(i for i, x in enumerate(envelope) if x >= peak * ratio)
        if last == len(envelope) - 1:
            raise AssertionError("Decay window ended before the threshold was reached")
        return (last - start) / 200

    return crossing(.01), crossing(.0001)


@dataclass(frozen=True)
class Note:
    cents: float
    centroid: float
    treble: float
    t20: float
    t40: float


def measure(path, sr, channels, midi):
    pcm, _ = read_pcm(path, channels, sr)
    # Keep only the first second for spectral work, measure decay on the full stereo recording.
    segment = pcm[:channels * sr]
    mono = ([x / 32768 for x in segment] if channels == 1 else
            [(a + b) / 65536 for a, b in zip(segment[0::2], segment[1::2])])
    target = 440 * 2 ** ((midi - 69) / 12)
    span = max(3, target * .012)
    hz = estimate_f0_hz(mono, sr, target - span, target + span)
    cents = check_pitch(path.name, hz, target)
    return Note(cents, *spectrum(mono, sr), *decay(pcm, sr, channels))


def verify_matrix(directory):
    notes = {}
    for sr in RATES:
        measure(directory / f"bass_E1_{sr}.wav", sr, 2, 28)
        # Inspect the onset specifically. A long window hides the detuned bass attack.
        attack, _ = read_pcm(directory / f"bass_staccato_{sr}.wav", 2, sr)
        mono = [(a + b) / 65536 for a, b in zip(attack[::2], attack[1::2])]
        target = 440 * 2 ** ((48 - 69) / 12)
        hz = estimate_f0_hz(mono, sr, target - 9, target + 9, (.008, .115))
        check_pitch(f"bass staccato {sr}", hz, target)
        for route, channels in (("preview", 1), ("score", 2)):
            for midi in range(43, 48):
                path = directory / f"{route}_{STEEL}_{sr}_{midi}.wav"
                pcm, _ = read_pcm(path, channels, sr)
                mono = [x / 32768 for x in pcm[::channels]]
                target = 440 * 2 ** ((midi - 69) / 12)
                check_pitch(path.name, estimate_f0_hz(mono, sr, target - 6, target + 6), target)
        for bank in BANKS:
            for route, channels in (("preview", 1), ("score", 2)):
                for midi in (40, 60, 79):
                    path = directory / f"{route}_{bank}_{sr}_{midi}.wav"
                    notes[route, bank, sr, midi] = measure(path, sr, channels, midi)
            for route, channels in (("timeline", 1), ("score", 2)):
                prefix = f"{route}_{bank}_{sr}"
                harmonic, _ = read_pcm(directory / f"{prefix}_HARMONIC.wav", channels, sr)
                mono = [x / 32768 for x in harmonic[::channels]]
                target = 440 * 2 ** (7 / 12)
                check_pitch(prefix + " harmonic", estimate_f0_hz(mono, sr, target - 16, target + 16), target)
                muted, _ = read_pcm(directory / f"{prefix}_PALM_MUTE.wav", channels, sr)
                normal = notes["score" if channels == 2 else "preview", bank, sr, 60]
                if decay(muted, sr, channels)[0] > .35 * normal.t20:
                    raise AssertionError(f"{prefix}: palm mute rings too long")
        print(f"[PASS] {sr} Hz, all five banks, preview, score, harmonics, palm mute, "
              "wound strings, bass E1 and staccato attack")

    for route in ("score", "preview"):
        for sr in RATES:
            for bank in BANKS:
                low, mid, high = (notes[route, bank, sr, m] for m in (40, 60, 79))
                if not (low.t20 > high.t20 and low.t40 > high.t40):
                    raise AssertionError(f"{route} {bank} {sr}: high note outlasts low note")
                for midi, note in zip((40, 60, 79), (low, mid, high)):
                    ref = notes[route, bank, 44100, midi]
                    if (abs(note.cents - ref.cents) > 2 or abs(note.centroid / ref.centroid - 1) > .15 or
                            max(abs(note.t20 / ref.t20 - 1), abs(note.t40 / ref.t40 - 1)) > .10):
                        raise AssertionError(f"{route} {bank} {sr} MIDI {midi}: {note} vs 44100 Hz {ref}")
            for midi in (40, 60, 79):
                steel, nylon, clean, drive, bass = (notes[route, b, sr, midi] for b in BANKS)
                if not (nylon.centroid < steel.centroid and nylon.treble < steel.treble):
                    raise AssertionError(f"{route} {sr} MIDI {midi}: nylon brighter than steel")
                if not (drive.t20 > clean.t20 > max(steel.t20, nylon.t20) and
                        drive.t40 > clean.t40 > max(steel.t40, nylon.t40)):
                    raise AssertionError(f"{route} {sr} MIDI {midi}: electric sustain ordering")
                if midi == 40 and not bass.centroid < min(steel.centroid, nylon.centroid, clean.centroid, drive.centroid):
                    raise AssertionError(f"{route} {sr}: bass attack is too bright")
                if midi == 79 and not drive.treble < clean.treble:
                    raise AssertionError(f"{route} {sr}: cabinet high-frequency roll-off")
    print("[PASS] ±5 cents, sample-rate drift, instrument spectra and decay ordering")


def verify_ensemble(directory):
    # Six half-second bars and a one-second release. Inspect both channels at each change.
    for rate in (22050, 44100, 48000, 96000):
        path = directory / f"changes_{rate}.wav"
        pcm, _ = read_pcm(path, 2, rate)
        if len(pcm) != 8 * rate:
            raise AssertionError(f"{path.name}: incorrect score duration")
        for channel in range(2):
            samples = pcm[channel::2]
            for bar in range(1, 6):
                i = bar * rate // 2
                if rms(samples[i:i + rate // 4]) < 30:
                    raise AssertionError(f"{path.name}: silent bar {bar + 1}")
                def delta(j):
                    return abs(samples[j] - samples[j - 1])
                edge = max(delta(j) for j in range(i - 1, i + 2))
                reference = max(delta(j) for j in range(i - rate // 50, i + rate // 50) if abs(i - j) > 2)
                if edge > max(.02 * 32768, 2.5 * reference):
                    raise AssertionError(f"{path.name} ch{channel}: step at bar {bar + 1}")
    print("[PASS] Stereo ensembles, slides, tied bends, fallback and transitions at four rates")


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
    check_pitch("A4_440.wav", f0_a4, 440.0)
    print(f"[PASS] A4_440.wav          sr={sr_a4}Hz f0={f0_a4:.2f}Hz (err={err_a4:.2f}Hz) peak={peak_a4:.4f}")

    # 3. high_fret_sustain.wav (MIDI 79 = 783.99 Hz)
    s_hi, sr_hi, peak_hi, _ = check_file_basics(audio_dir / "high_fret_sustain.wav")
    expected_g5 = 440.0 * (2.0 ** ((79 - 69) / 12.0))
    f0_hi = estimate_f0_hz(s_hi, sr_hi, expected_g5 - 12.0, expected_g5 + 12.0)
    err_hi = abs(f0_hi - expected_g5)
    check_pitch("high_fret_sustain.wav", f0_hi, expected_g5)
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
    window = round(sr_sw * .001)
    seam_max_delta = max(abs(s_sw[i] - s_sw[i - 1]) for i in range(sw_idx - window, sw_idx + window))
    if seam_max_delta > max(0.02, pre_max_delta * 2.5):
        raise AssertionError(f"rapid_switch_fade.wav click/pop detected at switch seam: seam_delta={seam_max_delta:.4f}, pre={pre_max_delta:.4f}")
    print(f"[PASS] rapid_switch_fade.wav sr={sr_sw}Hz seam_delta={seam_max_delta:.4f} (pre={pre_max_delta:.4f}) peak={peak_sw:.4f}")

    # 5. low_power_22k.wav (22,050 Hz, 440 Hz)
    s_lp, sr_lp, peak_lp, _ = check_file_basics(audio_dir / "low_power_22k.wav")
    if sr_lp != 22050:
        raise AssertionError(f"low_power_22k.wav expected 22050Hz, got {sr_lp}")
    f0_lp = estimate_f0_hz(s_lp, sr_lp, 430.0, 450.0)
    err_lp = abs(f0_lp - 440.0)
    check_pitch("low_power_22k.wav", f0_lp, 440.0)
    print(f"[PASS] low_power_22k.wav   sr={sr_lp}Hz f0={f0_lp:.2f}Hz (err={err_lp:.2f}Hz) peak={peak_lp:.4f}")

    verify_matrix(audio_dir / "matrix")
    verify_ensemble(audio_dir / "ensemble")
    print("\nALL AUDIO VERIFICATION CHECKS PASSED.")


if __name__ == "__main__":
    main()
