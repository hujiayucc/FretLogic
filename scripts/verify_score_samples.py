#!/usr/bin/env python3
"""Compare private score images with printed references using the installed instrumentation APK."""
import argparse
import re
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = "com.hujiayucc.fretlogic"

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--device", default="127.0.0.1:33445")
    parser.add_argument("--report", type=Path, required=True, help="Local path for per-measure differences")
    args = parser.parse_args()
    adb = ["/usr/bin/adb", "-s", args.device]

    def command(*parts, **kwargs):
        return subprocess.run([*adb, *parts], check=True, **kwargs)

    runner = f"{PACKAGE}.test/androidx.test.runner.AndroidJUnitRunner"
    installed = command("shell", "pm", "list", "instrumentation", capture_output=True, text=True).stdout
    if runner not in installed:
        sys.exit("Install the current app and AndroidTest APKs before running the score audit.")
    with tempfile.TemporaryDirectory(prefix="fret-score-audit-") as local:
        relative = f"cache/{Path(local).name}"
        if args.report.exists():
            sys.exit(f"Select a new report path. {args.report} already exists.")
        try:
            # File names reflect download order. Number the staged files in printed page order.
            collections = (("漂流瓶", (0, 1)), ("冷雨夜", (1, 0, 2)),
                           ("恋人", (2, 0, 1)), ("你离开的事实", (3, 0, 1, 2, 4)))
            for index, (name, pages) in enumerate(collections):
                target = f"{relative}/s{index}"
                command("shell", "run-as", PACKAGE, "mkdir", "-p", target)
                files = sorted((ROOT / "Sample" / name).glob("*.jpg"))
                if len(files) != len(pages):
                    raise ValueError(f"Unexpected number of source images for {name}: {len(files)}")
                inputs = [(files[page], f"{i}.jpg") for i, page in enumerate(pages)]
                if index:
                    inputs.append((ROOT / "Sample" / "核验" / f"{name}.tabref", "reference.txt"))
                for source, filename in inputs:
                    with source.open("rb") as stream:
                        command("exec-in", "run-as", PACKAGE, "dd", f"of={target}/{filename}",
                                "bs=65536", stdin=stream, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
            command("shell", "input", "keyevent", "KEYCODE_WAKEUP")
            command("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
            result = command("shell", "am", "instrument", "-w", "-e", "class",
                             f"{PACKAGE}.SampleScoreAuditTest", "-e", "sampleDir", Path(local).name,
                             runner, capture_output=True, text=True)
            print(result.stdout)
            if not re.search(r"^OK \(1 test\)|^FAILURES!!!", result.stdout, re.M):
                sys.exit("Device instrumentation stopped before the comparison finished.")
            report = command("shell", "run-as", PACKAGE, "cat", f"{relative}/differences.txt",
                             capture_output=True).stdout
            args.report.write_bytes(report)
            return 0 if re.search(r"^OK \(1 test\)", result.stdout, re.M) and not report else 1
        finally:
            command("shell", "run-as", PACKAGE, "rm", "-rf", relative)

if __name__ == "__main__":
    sys.exit(main())
