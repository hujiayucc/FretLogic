"""Check audio licenses, native ABI coverage and every ELF load segment in the five debug APKs."""
import argparse
import hashlib
from pathlib import Path
from struct import unpack_from
from zipfile import ZipFile

from verify_audio_licenses import check_apk, source_assets


def check_elf(data, name):
    if data[:4] != b"\x7fELF" or data[5] != 1 or data[4] not in (1, 2):
        raise ValueError(f"{name} has an unexpected ELF header")
    wide = data[4] == 2
    offset = unpack_from("<Q" if wide else "<I", data, 32 if wide else 28)[0]
    size, count = unpack_from("<HH", data, 54 if wide else 42)
    loads = 0
    for i in range(count):
        entry = offset + i * size
        if unpack_from("<I", data, entry)[0] == 1:
            loads += 1
            alignment = unpack_from("<Q" if wide else "<I", data, entry + (48 if wide else 28))[0]
            if alignment < 0x4000 or alignment & (alignment - 1):
                raise ValueError(f"{name} has PT_LOAD alignment {alignment:#x}")
    if not loads:
        raise ValueError(f"{name} has no load segments")


# text-recognition-bundled-common 17.0.0 distributes two 32-bit builds with 4 KiB segments.
# Track only these exact pre-existing binaries. A replacement must pass the standard check.
LEGACY_MLKIT = {
    "lib/armeabi-v7a/libmlkit_google_ocr_pipeline.so":
        "06b9e2f587e401c6446aa0db344bb31b622957a2d04aa4eac03cde8b3a6ed78a",
    "lib/x86/libmlkit_google_ocr_pipeline.so":
        "50b7ee3a7efe130ae236456f5d953bc91fa9c3fbb17a38d78e79148bf3e6c2d7",
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--allow-existing-mlkit", action="store_true",
                        help="report the pinned 32-bit Google binaries as exceptions, fail any regression")
    args = parser.parse_args()
    licenses = source_assets()
    failures = set()
    abis = {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"}
    for split in sorted(abis | {"universal"}):
        apk = Path("app/build/outputs/apk/debug") / f"app-{split}-debug.apk"
        with ZipFile(apk) as package:
            check_apk(package, licenses)
            libraries = [name for name in package.namelist() if name.startswith("lib/") and name.endswith(".so")]
            actual = {name.split("/")[1] for name in libraries}
            expected = abis if split == "universal" else {split}
            if expected != actual:
                raise ValueError(f"Unexpected ABI set in {apk}: {actual}")
            for abi in expected:
                if f"lib/{abi}/libfretlogic_resampler.so" not in libraries:
                    raise ValueError(f"Missing {abi} resampler in {apk}")
            exceptions = 0
            for lib in libraries:
                data = package.read(lib)
                try:
                    check_elf(data, lib)
                except ValueError as error:
                    if args.allow_existing_mlkit and hashlib.sha256(data).hexdigest() == LEGACY_MLKIT.get(lib):
                        exceptions += 1
                        print(f"Known 32-bit ML Kit exception in {apk.name}: {error}")
                    else:
                        failures.add(str(error))
            print(f"{apk.name} validated audio licenses, ABI coverage and inspected {len(libraries)} libraries, {exceptions} exceptions")
    if failures:
        raise SystemExit("\n".join(sorted(failures)))


if __name__ == "__main__":
    main()
