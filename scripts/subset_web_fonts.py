#!/usr/bin/env python3
"""Rebuild website WOFF2s with python3 -B scripts/subset_web_fonts.py.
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
from verify_web_fonts import WEB, fonts, required, relevant

REVISION = "97b86ff6f36da243cc5de16185f9e82eebec2970"
SHA256 = {
    "NotoSansJP": "c2f3b4d463500a2ddcd3849cded1fceeb9fd6d1c32e6cbecd568453ba50fc68f",
    "NotoSansKR": "194018e6b2b293a7964f037b25c0249ce1418bc9ab3c971060a03aa57861e252",
    "NotoSansSC": "a3041811a78c361b1de50f953c805e0244951c21c5bd412f7232ef0d899af0da",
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
        for group, family, weight, path in fonts():
            points = set.union(*relevant(chars, group).values())
            # Retain glyphs from earlier releases and dynamic labels when refreshing a subset.
            points.add(ord(" "))
            old_size = path.stat().st_size if path.exists() else 0
            if old_size:
                with TTFont(path) as previous:
                    points.update(previous.getBestCmap())
            name = f"Noto{family.title()}{group.upper()}"
            output = Path(tmp) / path.name
            with TTFont(source(cache, name), recalcTimestamp=False) as font:
                options = subset.Options()
                cutter = subset.Subsetter(options=options)
                cutter.populate(unicodes=points)
                cutter.subset(font)
                instantiateVariableFont(font, {"wght": weight}, inplace=True, updateFontNames=True)
                font.flavor = "woff2"
                font.save(output)
            with TTFont(output) as rebuilt:
                if points - set(rebuilt.getBestCmap()) or rebuilt["OS/2"].usWeightClass != weight:
                    raise ValueError(f"{path.name}: glyph loss or wrong weight")
            print(f"{path.name}: {old_size} -> {output.stat().st_size} bytes")
        for _, _, _, path in fonts():
            (Path(tmp) / path.name).replace(path)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", type=Path, default=Path.home() / ".cache/fretlogic/fonts")
    rebuild(parser.parse_args().cache)
