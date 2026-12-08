#!/usr/bin/env python3
"""Check that all Android string and plurals catalogs have matching keys, quantities, and placeholders."""

import re
import sys
import xml.etree.ElementTree as ET
from collections import Counter
from pathlib import Path


PLACEHOLDER = re.compile(
    r"%(?:(?P<index>\d+)\$)?(?P<flags>[-#+ 0,(<]*)\d*(?:\.(?P<precision>\d+))?"
    r"(?P<conversion>[tT][A-Za-z]|[A-Za-z%])"
)

LOCALE_QUANTITIES = {
    "values": {"one", "other"},
    "values-es": {"one", "many", "other"},
    "values-b+zh+Hans": {"other"},
    "values-b+zh+Hant": {"other"},
    "values-ja": {"other"},
    "values-ko": {"other"},
}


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


def load(file, required_quantities):
    root = ET.parse(file).getroot()
    strings = {}
    for element in root.findall("string"):
        name = element.attrib["name"]
        if name in strings:
            raise ValueError(f"{file}: duplicate string {name}")
        value = "".join(element.itertext())
        if not value.strip():
            raise ValueError(f"{file}: empty string {name}")
        formatted = element.get("formatted", "true")
        strings[name] = (formatted, signature(value) if formatted != "false" else Counter())

    plurals = {}
    for element in root.findall("plurals"):
        name = element.attrib["name"]
        if name in plurals:
            raise ValueError(f"{file}: duplicate plurals {name}")
        items = {}
        for item in element.findall("item"):
            quantity = item.attrib["quantity"]
            if quantity in items:
                raise ValueError(f"{file}: duplicate quantity {quantity} in plurals {name}")
            value = "".join(item.itertext())
            if not value.strip():
                raise ValueError(f"{file}: empty plurals {name}[{quantity}]")
            items[quantity] = signature(value)
        missing_q = required_quantities - items.keys()
        if missing_q:
            raise ValueError(f"{file}: plurals {name} missing quantities {sorted(missing_q)}")
        ref_sig = items["other"]
        for quantity, sig in items.items():
            if sig != ref_sig:
                raise ValueError(f"{file}: plurals {name}[{quantity}] placeholder signature differs from [other]")
        plurals[name] = ref_sig

    return strings, plurals


def check_module(res: Path, label: str):
    base_strings, base_plurals = load(res / "values/strings.xml", LOCALE_QUANTITIES["values"])
    errors = []
    for locale in ("values-b+zh+Hans", "values-b+zh+Hant", "values-ja", "values-es", "values-ko"):
        locale_file = res / locale / "strings.xml"
        if not locale_file.exists():
            errors.append(f"{label}/{locale}: missing strings.xml")
            continue
        tr_strings, tr_plurals = load(locale_file, LOCALE_QUANTITIES[locale])
        errors.extend(f"{label}/{locale}: missing string {key}" for key in sorted(base_strings.keys() - tr_strings.keys()))
        errors.extend(f"{label}/{locale}: extra string {key}" for key in sorted(tr_strings.keys() - base_strings.keys()))
        for key in sorted(base_strings.keys() & tr_strings.keys()):
            if base_strings[key] != tr_strings[key]:
                errors.append(f"{label}/{locale}: mismatched string placeholder signature for {key}")

        errors.extend(f"{label}/{locale}: missing plurals {key}" for key in sorted(base_plurals.keys() - tr_plurals.keys()))
        errors.extend(f"{label}/{locale}: extra plurals {key}" for key in sorted(tr_plurals.keys() - base_plurals.keys()))
        for key in sorted(base_plurals.keys() & tr_plurals.keys()):
            if base_plurals[key] != tr_plurals[key]:
                errors.append(f"{label}/{locale}: mismatched plurals placeholder signature for {key}")
    return len(base_strings), len(base_plurals), errors


def main():
    repo = Path(__file__).resolve().parents[1]
    modules = (
        ("app/src/main/res", "app"),
        ("core/score/src/main/res", "core:score"),
    )
    all_errors = []
    summaries = []
    for rel_path, label in modules:
        n_strings, n_plurals, errors = check_module(repo / rel_path, label)
        all_errors.extend(errors)
        summaries.append(f"{label} ({n_strings} strings, {n_plurals} plurals)")

    if all_errors:
        print("\n".join(all_errors), file=sys.stderr)
        return 1
    print(
        f"All keys match across en, zh-Hans, zh-Hant, ja, es and ko: "
        + ", ".join(summaries)
        + "."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
