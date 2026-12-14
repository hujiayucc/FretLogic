#!/usr/bin/env python3
"""Rebuild website heading fonts with python3 -B scripts/subset_web_fonts.py.
Install scripts/web_fonts_requirements.txt first. Only generation downloads fonts.
"""
import argparse
import hashlib
from pathlib import Path
from tempfile import TemporaryDirectory
from urllib.request import urlopen

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont
from verify_web_fonts import FONTS, WEB, required

REVISION = "97b86ff6f36da243cc5de16185f9e82eebec2970"
SHA256 = {
    "NotoSerifJP": "2fd527ba12b6a44ec30d796d633360da0aeba6c5d4af1304ce12bb4dc15a7dfc",
    "NotoSerifKR": "11f8d5de6f1b79195efba3828aaa2ec95c1178f5ae976fb23c8d53250a9938f3",
    "NotoSerifSC": "050080d9255a86808f2945bffac582b31ef32bc36411ce29563b4961670c66f9",
}


def source(cache, name):
    path = cache / (name + ".ttf")
    if path.exists():
        data = path.read_bytes()
    else:
        url = f"https://raw.githubusercontent.com/google/fonts/{REVISION}/ofl/{name.lower()}/{name}%5Bwght%5D.ttf"
        with urlopen(url, timeout=120) as response:
            data = response.read()
    if hashlib.sha256(data).hexdigest() != SHA256[name]:
        raise ValueError(f"Source checksum mismatch: {path}")
    if not path.exists():
        path.write_bytes(data)
    return path


def rebuild(cache):
    chars = required()
    cache.mkdir(exist_ok=True, parents=True)
    with TemporaryDirectory(dir=WEB.parent) as tmp:
        generated = {}
        for group, filename in FONTS.items():
            path = WEB / filename
            points = set.union(*chars[group].values())
            if not points:
                raise ValueError(f"No localized headings for {group}")
            if path.exists():
                with TTFont(path) as previous:
                    coverage = set(previous.getBestCmap())
                # Keep the supplied Song WOFF intact unless a new Chinese heading needs more glyphs.
                if group == "sc" and points <= coverage:
                    continue
                points.update(coverage)
            name = f"NotoSerif{group.upper()}"
            output = Path(tmp) / path.name
            with TTFont(source(cache, name), recalcTimestamp=False) as font:
                cutter = subset.Subsetter()
                cutter.populate(unicodes=points)
                cutter.subset(font)
                instantiateVariableFont(font, {"wght": 400}, inplace=True, updateFontNames=True)
                font.flavor = path.suffix[1:]
                font.save(output)
            with TTFont(output) as rebuilt:
                missing = points - set(rebuilt.getBestCmap())
                if missing or rebuilt["OS/2"].usWeightClass != 400:
                    raise ValueError(f"{path.name}: wrong weight or missing glyphs {missing}")
            generated[path] = output
        for path, output in generated.items():
            path.parent.mkdir(parents=True, exist_ok=True)
            output.replace(path)
            print(f"{path.name}: {path.stat().st_size} bytes")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", type=Path, default=Path.home() / ".cache/fretlogic/fonts")
    rebuild(parser.parse_args().cache)
