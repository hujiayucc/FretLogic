#!/usr/bin/env python3
"""Check that all three Android string catalogs have matching keys and placeholders."""

import re
import sys
import xml.etree.ElementTree as ET
from collections import Counter
from pathlib import Path


PLACEHOLDER = re.compile(
    r"%(?:(?P<index>\d+)\$)?(?P<flags>[-#+ 0,(<]*)\d*(?:\.(?P<precision>\d+))?"
    r"(?P<conversion>[tT][A-Za-z]|[A-Za-z%])"
)


def signature(value):
    arguments = Counter()
    index = 0
    previous = None
    for match in PLACEHOLDER.finditer(value):
        conversion = match["conversion"]
        if conversion in {"%", "n"}:
            continue
        if "<" in match["flags"]:
            if previous is None:
                raise ValueError("placeholder reuses a missing argument")
            position = previous
        elif match["index"]:
            position = int(match["index"])
        else:
            index += 1
            position = index
        previous = position
        arguments[position, conversion, match["precision"]] += 1
    return arguments


def load(file):
    strings = {}
    for element in ET.parse(file).getroot().findall("string"):
        name = element.attrib["name"]
        if name in strings:
            raise ValueError(f"{file}: duplicate string {name}")
        value = "".join(element.itertext())
        if not value.strip():
            raise ValueError(f"{file}: empty string {name}")
        formatted = element.get("formatted", "true")
        strings[name] = (formatted, signature(value) if formatted != "false" else Counter())
    return strings


def main():
    res = Path(__file__).resolve().parents[1] / "app/src/main/res"
    base = load(res / "values/strings.xml")
    errors = []
    for locale in ("values-b+zh+Hans", "values-b+zh+Hant", "values-ja", "values-es", "values-ko"):
        translated = load(res / locale / "strings.xml")
        errors.extend(f"{locale}: missing {key}" for key in sorted(base.keys() - translated.keys()))
        errors.extend(f"{locale}: extra {key}" for key in sorted(translated.keys() - base.keys()))
        for key in sorted(base.keys() & translated.keys()):
            if base[key] != translated[key]:
                errors.append(f"{locale}: mismatched placeholder signature for {key}")
    if errors:
        print("\n".join(errors), file=sys.stderr)
        return 1
    print(f"All {len(base)} string keys and format signatures match across en, zh-Hans, zh-Hant, ja, es and ko.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
