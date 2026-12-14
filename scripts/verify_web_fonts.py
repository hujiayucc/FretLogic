#!/usr/bin/env python3
"""Verify the localized headings and the web fonts actually used to render them."""
from html.parser import HTMLParser
import json
from pathlib import Path
import re

from fontTools.ttLib import TTFont

WEB = Path(__file__).resolve().parents[1] / "websize"
GROUPS = {"zh-CN": "sc", "zh-TW": "sc", "ja": "jp", "ko": "kr"}
FONTS = {
    "sc": "assets/fonts/song.woff",
    "jp": "assets/fonts/noto-serif-jp-400.woff2",
    "kr": "assets/fonts/noto-serif-kr-400.woff2",
}
# Latin glyphs in .tag and h2 use Georgia/Times. Body copy uses system fonts.
CJK = re.compile(r"[\u3000-\u30ff\u3400-\u9fff\uac00-\ud7af\uf900-\ufaff\uff00-\uffef\U00020000-\U000323af]")


class Page(HTMLParser):
    def __init__(self):
        super().__init__()
        self.in_heading = False
        self.brand_tag = None
        self.brand = set()
        self.headings = set()
        self.keys = set()

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        classes = attrs.get("class", "").split()
        if tag == "h1" or "logo" in classes:
            self.brand_tag = tag
        if tag == "h2":
            self.in_heading = True
        if self.in_heading or "tag" in classes:
            if "data-t" in attrs:
                self.headings.add(attrs["data-t"])
        for name in ("data-label", "data-t"):
            if name in attrs:
                self.keys.add(attrs[name])

    def handle_endtag(self, tag):
        if tag == "h2":
            self.in_heading = False
        if tag == self.brand_tag:
            self.brand_tag = None

    def handle_data(self, text):
        if self.brand_tag:
            self.brand.update(map(ord, text.strip()))


def required(web=WEB):
    js = (web / "assets/js/locales.js").read_text(encoding="utf-8")
    translations, _ = json.JSONDecoder().raw_decode(re.split(r"\bconst locales\s*=\s*", js, maxsplit=1)[1])
    if set(translations) != set(GROUPS) | {"en", "es"}:
        raise ValueError("Unexpected website locales")
    page = Page()
    page.feed((web / "index.html").read_text(encoding="utf-8"))
    if not page.brand or not page.headings:
        raise ValueError("No brand or localized headings found")
    result = {"brand": {("shared", "brand"): page.brand}, "sc": {}, "jp": {}, "kr": {}}
    for lang, strings in translations.items():
        different = (set(strings) ^ set(translations["en"])) | (page.keys - strings.keys())
        if different:
            raise ValueError(f"{lang}: inconsistent translation keys: {sorted(different)}")
        if lang in GROUPS:
            for key in sorted(page.headings):
                result[GROUPS[lang]][lang, key] = set(map(ord, CJK.findall(strings[key])))
    return result


def check(web=WEB):
    requirements = required(web)
    problems = []
    for license_file in ("assets/fonts/OFL.txt", "assets/fonts/Noto-LICENSE.txt", "assets/fonts/Cormorant-OFL.txt"):
        path = web / license_file
        if not path.is_file() or not path.read_bytes().strip():
            problems.append(f"Missing font license: {license_file}")
    css = web / "assets/css/style.css"
    referenced = {(css.parent / url).resolve() for url in re.findall(r"""url\(['"]?([^'")]+)""", css.read_text())}
    for group, filename in {"brand": "assets/fonts/brand.woff", **FONTS}.items():
        path = web / filename
        if not path.is_file() or path.resolve() not in referenced:
            problems.append(f"Missing or unreferenced font: {filename}")
            continue
        with TTFont(path) as font:
            family = font["name"].getDebugName(1)
            expected = "Cormorant Garamond" if group == "brand" else f"Noto Serif {group.upper()}"
            weight = 700 if group == "brand" else 400
            if (font.flavor != path.suffix[1:] or font["OS/2"].usWeightClass != weight or
                    family.replace(" CJK ", " ") != expected):
                problems.append(f"{filename}: wrong format, family or weight")
            coverage = set(font.getBestCmap())
        for (lang, key), points in requirements[group].items():
            missing = points - coverage
            if missing:
                detail = ", ".join(f"{chr(c)} U+{c:04X}" for c in sorted(missing))
                problems.append(f"{filename} [{lang}/{key}] missing {detail}")
    return problems


if __name__ == "__main__":
    failures = check()
    if failures:
        raise SystemExit("\n".join(failures))
    print("Six locales, brand and Chinese, Japanese and Korean heading fonts verified.")
