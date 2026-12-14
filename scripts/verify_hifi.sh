#!/usr/bin/env bash
# Linux host check after :core:audio:testDebugUnitTest and :app:assembleDebug.
set -euo pipefail
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
jdk="${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}"
tar -xf core/audio/src/main/cpp/third_party/libusb.tar.bz2 -C "$work" --wildcards '*/libusb/libusb.h'
usb="$(dirname "$(find "$work" -name libusb.h -print -quit)")"
clang++ -std=c++17 -pthread -I"$usb" -I"$jdk/include" -I"$jdk/include/linux" \
    core/audio/src/test/cpp/usb_stream_test.cpp -l:libusb-1.0.so.0 -o "$work/usb-test"
"$work/usb-test"
for file in core/audio/build/hifi/*.wav; do
    ffprobe -v error -select_streams a -show_entries stream=codec_name,sample_rate,channels,duration -of csv=p=0 "$file"
    ffmpeg -v error -xerror -i "$file" -f null -
done
python3 -B - <<'PY'
from pathlib import Path
from zipfile import ZipFile
from scripts.verify_audio import estimate_f0_hz, check_pitch, rms
import array
import subprocess
import struct

for depth, rate in [('PCM24', 192000), ('PCM32', 384000), ('PCM32-768k', 768000)]:
    path = 'core/audio/build/hifi/' + depth + '.wav'
    samples = array.array('f', subprocess.check_output([
        'ffmpeg', '-loglevel', 'error', '-i', path, '-f', 'f32le', '-'
    ]))
    assert len(samples) == rate * 5 // 2
    assert .01 < max(map(abs, samples)) < .9
    for channel in (0, 1):
        pcm = samples[channel::2]
        hz = estimate_f0_hz(pcm, rate, 285, 301, window=(.03, .21))
        cents = check_pitch(depth, hz, 293.6647679)
        assert rms(pcm[-rate//5:]) < rms(pcm[:rate//5]) / 2
        print(f'{rate} Hz, channel {channel + 1}, D4 {cents:+.2f} cents, decay OK')

apks = list(Path('app/build/outputs/apk/debug').glob('*.apk'))
assert len(apks) == 5, apks
for apk in apks:
    with ZipFile(apk) as archive:
        libs = [n for n in archive.namelist() if n.endswith(('/libfretlogic_usb.so','/libfretlogic_hifi.so'))]
        assert len(libs) == (8 if 'universal' in apk.name else 2), apk
        for name in libs:
            blob = archive.read(name)
            wide = blob[4] == 2
            start, = struct.unpack_from('<Q' if wide else '<I', blob, 32 if wide else 28)
            size, count = struct.unpack_from('<HH', blob, 54 if wide else 42)
            headers = [start + i*size for i in range(count)]
            alignments = [struct.unpack_from('<Q' if wide else '<I', blob, p+(48 if wide else 28))[0]
                          for p in headers if struct.unpack_from('<I', blob, p)[0] == 1]
            assert alignments and min(alignments) >= 16384, (name, alignments)
        print(apk.name, '16 KB alignment OK')
PY
