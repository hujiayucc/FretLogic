#!/usr/bin/env python3
"""Check all 12 Noto subsets offline. Install scripts/web_fonts_requirements.txt first."""
from collections import defaultdict
from html.parser import HTMLParser
import json
from pathlib import Path
import re
from fontTools.ttLib import TTFont

WEB = Path(__file__).resolve().parents[1] / "websize"
GROUPS = {"zh-CN": "sc", "zh-TW": "sc", "ja": "jp", "ko": "kr"}
WEIGHTS = {"sans": (400, 500), "serif": (600, 800)}


class Text(HTMLParser):
    """Read visible text, retaining provenance for missing-glyph reports."""
    def __init__(self, default):
        super().__init__()
        self.stack = [("", default)]
        self.chars = defaultdict(set)

    def handle_starttag(self, tag, attrs):
        if tag in ("br", "img", "input", "link", "meta", "hr", "source", "wbr", "area", "base", "col", "embed", "track"):
            return
        attrs = dict(attrs)
        lang, key = self.stack[-1][1]
        if tag in ("script", "style") or attrs.get("id") == "th":
            lang = None  # Theme icons use system glyphs.
        elif "data-lang" in attrs:
            lang, key = attrs["data-lang"], "language menu"
        elif "data-i" in attrs:
            lang, key = "zh-CN", "index.html/" + attrs["data-i"]
        self.stack.append((tag, (lang, key)))

    def handle_endtag(self, tag):
        if self.stack[-1][0] == tag:
            self.stack.pop()

    def handle_data(self, data):
        lang, key = self.stack[-1][1]
        if lang:
            self.chars[lang, key].update(ord(c) for c in data if not c.isspace())


def required(web=WEB):
    js = (web / "js/app.js").read_text(encoding="utf-8")
    translations, _ = json.JSONDecoder().raw_decode(re.split(r"\bvar D\s*=\s*", js, maxsplit=1)[1])
    if set(translations) != set(GROUPS) | {"en", "es"}:
        raise ValueError("Unexpected website locales")
    html = Text(("shared", "index.html"))
    html.feed((web / "index.html").read_text(encoding="utf-8"))
    result = html.chars
    for lang in GROUPS:
        for key, value in translations[lang].items():
            fragment = Text((lang, key))
            fragment.feed(value)
            result[lang, key].update(fragment.chars[lang, key])
    for lang, name, tag in re.findall(r"'?(zh-CN|zh-TW|ja|ko)'?:\{name:'([^']+)',tag:'([^']+)'", js):
        result[lang, "language menu"].update(map(ord, name + tag))
    return result


def fonts(web=WEB):
    for group in sorted(set(GROUPS.values())):
        for family, weights in WEIGHTS.items():
            for weight in weights:
                yield group, family, weight, web / "fonts" / f"noto-{family}-{group}-{weight}.woff2"


def relevant(chars, group):
    return {source: points for source, points in chars.items()
            if source[0] == "shared" or GROUPS.get(source[0]) == group}


def check(web=WEB):
    chars = required(web)
    problems = []
    if not (web / "fonts/OFL.txt").read_bytes().strip():
        raise ValueError("Missing OFL license")
    for group, family, weight, path in fonts(web):
        with TTFont(path) as font:
            if (font.flavor != "woff2" or font["OS/2"].usWeightClass != weight or
                    not font["name"].getDebugName(1).startswith(f"Noto {family.title()} {group.upper()}")):
                problems.append(f"{path.name}: wrong format, family or weight")
            coverage = set(font.getBestCmap())
            if ord(" ") not in coverage:
                problems.append(f"{path.name}: missing space U+0020")
        for (lang, key), points in relevant(chars, group).items():
            missing = points - coverage
            if missing:
                detail = ", ".join(f"{chr(c)} U+{c:04X}" for c in sorted(missing))
                problems.append(f"{path.name} [{lang}/{key}] missing {detail}")
    return problems


if __name__ == "__main__":
    failures = check()
    if failures:
        raise SystemExit("\n".join(failures))
    print("All 12 WOFF2 subsets cover the localized website text.")
