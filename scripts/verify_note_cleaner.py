"""Compare the cleaner against its frozen reference using the project's Gradle toolchain.

Run python3 scripts/verify_note_cleaner.py for the differential and light pipeline tests.
Add --benchmark for three independent JVMs, or select cases with --cases mixed-3m,burst-4096.
Only clean() on synthetic events is timed. No audio decoding, inference or TAB mapping is timed.
"""

import argparse
import csv
import os
import re
import statistics
import subprocess
import sys
import tomllib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def run_gradle(options, *tasks, capture=False):
    wrapper = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    command = [str(wrapper), "--console=plain"]
    if options.offline:
        command.append("--offline")
    if capture:
        command.append("--quiet")
    sdk = os.getenv("ANDROID_HOME") or os.getenv("ANDROID_SDK_ROOT")
    if sdk and sys.platform.startswith("linux") and os.uname().machine == "x86_64":
        with (ROOT / "gradle/libs.versions.toml").open("rb") as catalog:
            version = tomllib.load(catalog)["versions"]["buildTools"]
        aapt2 = Path(sdk) / "build-tools" / version / "aapt2"
        command.append(f"-Pandroid.aapt2FromMavenOverride={aapt2}")
    return subprocess.run(
        command + list(tasks), cwd=ROOT, check=True, text=True,
        stdout=subprocess.PIPE if capture else None,
    ).stdout


def benchmark(options):
    rows = []
    fingerprints = {}
    for fork in range(1, options.forks + 1):
        print(f"Benchmark JVM {fork}/{options.forks}", flush=True)
        args = f"{fork} {options.warmups} {options.iterations}"
        if options.cases:
            args += " " + options.cases
        output = run_gradle(options, ":core:transcribe:benchmarkNoteCleaner", f"--args={args}", capture=True)
        # Keep Gradle diagnostics out of the CSV.
        lines = [line for line in output.splitlines() if line.startswith(("fork,case,", f"{fork},"))]
        samples = list(csv.DictReader(lines))
        if not samples:
            raise RuntimeError(f"No benchmark results from JVM {fork}: {output}")
        for row in samples:
            name = row["case"]
            pair = (row["input_sha256"], row["output_sha256"])
            if fingerprints.setdefault(name, pair) != pair:
                raise RuntimeError(f"Inconsistent input/output hashes for {name}")
        rows.extend(samples)

    cases = options.cases.split(",") if options.cases else list(fingerprints)
    expected = {
        (fork, name, iteration, version)
        for fork in range(1, options.forks + 1) for name in cases
        for iteration in range(options.iterations) for version in ("before", "after")
    }
    actual = {(int(r["fork"]), r["case"], int(r["iteration"]), r["implementation"]) for r in rows}
    if actual != expected or len(rows) != len(expected):
        raise RuntimeError("Missing, duplicate or unexpected benchmark samples")

    options.build_dir.mkdir(parents=True, exist_ok=True)
    path = options.build_dir / "benchmark.csv"
    with path.open("w", newline="", encoding="utf-8") as out:
        writer = csv.DictWriter(out, fieldnames=rows[0].keys())
        writer.writeheader()
        writer.writerows(rows)
    print(f"{len(rows)} samples written to {path}")
    print("case                before (ms)  after (ms)  speedup")
    for name in cases:
        before, after = [
            statistics.median(int(r["elapsed_ns"]) for r in rows
                              if r["case"] == name and r["implementation"] == version) / 1e6
            for version in ("before", "after")
        ]
        print(f"{name:18} {before:12.3f} {after:11.3f} {before / after:7.2f}x")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--offline", action="store_true", help="Use only cached Gradle dependencies")
    parser.add_argument("--benchmark", action="store_true", help="Run benchmarks after tests")
    parser.add_argument("--forks", type=int, default=3)
    parser.add_argument("--warmups", type=int, default=5)
    parser.add_argument("--iterations", type=int, default=7)
    parser.add_argument("--cases", help="Comma-separated benchmark names (default: all)")
    parser.add_argument("--build-dir", type=Path, default=ROOT / "build/note-cleaner")
    options = parser.parse_args()
    if options.forks < 1 or options.warmups < 0 or options.iterations < 1:
        parser.error("forks and iterations must be positive, warmups nonnegative")
    if options.cases is not None and not re.fullmatch(r"[a-z0-9-]+(,[a-z0-9-]+)*", options.cases):
        parser.error("expected comma-separated case names")
    run_gradle(options, ":core:transcribe:testDebugUnitTest", "--rerun",
               "--tests", "*NoteCleanerDifferentialTest", "--tests", "*LightPipelineTest")
    if options.benchmark:
        benchmark(options)


if __name__ == "__main__":
    main()
