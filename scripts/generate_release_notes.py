#!/usr/bin/env python3
"""Generate multilingual GitHub Release notes and enrich latest.json with releaseNotesI18n."""

from __future__ import annotations

import argparse
import html
import json
import re
import subprocess
import sys
from pathlib import Path
from typing import Any
from urllib.parse import quote, urlparse

APP_TAG_RE = re.compile(r"^([1-9][0-9]*)-([0-9]+)\.([0-9]+)\.([0-9]+)$")
CONVENTIONAL_RE = re.compile(r"^([a-zA-Z]+)(?:\(([^)]+)\))?(!)?:\s*(.+)$")
SKIP_COMMIT_RE = re.compile(r"^chore\(web\):\s*update release manifest\b", re.IGNORECASE)
CI_SKIP_TAG_RE = re.compile(r"\s*\[(?:skip ci|ci skip)\]\s*$", re.IGNORECASE)
PGP_SIG_MARKER = "-----BEGIN PGP SIGNATURE-----"

LOCALES: list[tuple[str, str]] = [
    ("en", "English"),
    ("zh-Hans", "简体中文"),
    ("zh-Hant", "繁體中文"),
    ("ja", "日本語"),
    ("es", "Español"),
    ("ko", "한국어"),
]

LOCALE_ALIASES: dict[str, str] = {
    "en": "en",
    "en-us": "en",
    "en-gb": "en",
    "zh": "zh-Hans",
    "zh-cn": "zh-Hans",
    "zh-sg": "zh-Hans",
    "zh-hans": "zh-Hans",
    "zh-tw": "zh-Hant",
    "zh-hk": "zh-Hant",
    "zh-mo": "zh-Hant",
    "zh-hant": "zh-Hant",
    "ja": "ja",
    "ja-jp": "ja",
    "es": "es",
    "es-es": "es",
    "es-419": "es",
    "ko": "ko",
    "ko-kr": "ko",
}

SECTION_KEYS: list[str] = ["feat", "fix", "perf", "refactor", "other"]

SECTION_TITLES: dict[str, dict[str, str]] = {
    "en": {
        "highlights": "Highlights",
        "feat": "Features",
        "fix": "Bug Fixes",
        "perf": "Performance",
        "refactor": "Improvements",
        "other": "Other Changes",
    },
    "zh-Hans": {
        "highlights": "版本亮点",
        "feat": "新功能",
        "fix": "问题修复",
        "perf": "性能优化",
        "refactor": "体验改进",
        "other": "其他变更",
    },
    "zh-Hant": {
        "highlights": "版本亮點",
        "feat": "新功能",
        "fix": "問題修復",
        "perf": "效能最佳化",
        "refactor": "體驗改進",
        "other": "其他變更",
    },
    "ja": {
        "highlights": "ハイライト",
        "feat": "新機能",
        "fix": "不具合修正",
        "perf": "パフォーマンス",
        "refactor": "改善",
        "other": "その他の変更",
    },
    "es": {
        "highlights": "Destacados",
        "feat": "Novedades",
        "fix": "Correcciones",
        "perf": "Rendimiento",
        "refactor": "Mejoras",
        "other": "Otros cambios",
    },
    "ko": {
        "highlights": "주요 변경사항",
        "feat": "새로운 기능",
        "fix": "버그 수정",
        "perf": "성능 개선",
        "refactor": "개선 사항",
        "other": "기타 변경사항",
    },
}

TYPE_TO_SECTION: dict[str, str] = {
    "feat": "feat",
    "fix": "fix",
    "perf": "perf",
    "refactor": "refactor",
    "docs": "other",
    "chore": "other",
    "ci": "other",
    "test": "other",
    "build": "other",
    "style": "other",
}

# (badge_message, github_badge_color)
ARCH_BADGE_SPECS: dict[str, tuple[str, str]] = {
    "arm64-v8a": ("ARM64", "168039"),
    "universal": ("Universal", "2d7d9a"),
    "armeabi-v7a": ("ARMv7", "45bf55"),
    "x86_64": ("x86__64", "67b7d1"),
    "x86": ("x86", "96ed89"),
}


def run_git(args: list[str], *, check: bool = True) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        ["git", *args],
        check=check,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
    )


def parse_app_tag(tag: str) -> tuple[int, int, int, int] | None:
    match = APP_TAG_RE.match(tag.strip())
    if not match:
        return None
    return (
        int(match.group(1)),
        int(match.group(2)),
        int(match.group(3)),
        int(match.group(4)),
    )


def find_previous_app_tag(current_tag: str) -> str | None:
    current_key = parse_app_tag(current_tag)
    if current_key is None:
        return None

    result = run_git(["tag", "--list"])
    candidates: list[tuple[tuple[int, int, int, int], str]] = []
    for raw in result.stdout.splitlines():
        tag = raw.strip()
        key = parse_app_tag(tag)
        if key is not None and key < current_key:
            candidates.append((key, tag))

    if not candidates:
        return None
    candidates.sort(key=lambda item: item[0])
    return candidates[-1][1]


def read_annotated_tag_message(tag: str) -> str:
    obj_type = run_git(["cat-file", "-t", tag], check=False)
    if obj_type.returncode != 0 or obj_type.stdout.strip() != "tag":
        return ""
    contents = run_git(["tag", "-l", "--format=%(contents)", tag], check=False)
    if contents.returncode != 0:
        return ""
    text = contents.stdout
    if PGP_SIG_MARKER in text:
        text = text.split(PGP_SIG_MARKER, 1)[0]
    return text.strip()


def read_changelog_highlights(changelog_path: Path, version: str, tag: str) -> str:
    if not changelog_path.is_file():
        return ""
    lines = changelog_path.read_text(encoding="utf-8").splitlines()
    heading_re = re.compile(
        rf"^##\s+\[?(?:v?{re.escape(version)}|{re.escape(tag)})\]?(?:\s|$|\()",
        re.IGNORECASE,
    )
    collecting = False
    collected: list[str] = []
    for line in lines:
        if not collecting:
            if heading_re.match(line.strip()):
                collecting = True
            continue
        if re.match(r"^##\s+", line):
            break
        collected.append(line)
    return "\n".join(collected).strip()


def resolve_highlights(tag: str, version: str, changelog_path: Path) -> str:
    tag_msg = read_annotated_tag_message(tag)
    if tag_msg:
        return tag_msg
    return read_changelog_highlights(changelog_path, version, tag)


def capitalize_first(text: str) -> str:
    if text and "a" <= text[0] <= "z":
        return text[0].upper() + text[1:]
    return text


def collect_commits(prev_tag: str | None, target_ref: str) -> dict[str, list[str]]:
    buckets: dict[str, list[str]] = {key: [] for key in SECTION_KEYS}
    rev_range = f"{prev_tag}..{target_ref}" if prev_tag else target_ref
    log_result = run_git(
        ["log", rev_range, "--no-merges", "--format=%h%x1f%s"],
        check=True,
    )

    for raw_line in log_result.stdout.splitlines():
        if not raw_line.strip():
            continue
        parts = raw_line.split("\x1f", 1)
        if len(parts) != 2:
            continue
        raw_subject = parts[1].strip()
        if not raw_subject or SKIP_COMMIT_RE.match(raw_subject):
            continue

        subject = CI_SKIP_TAG_RE.sub("", raw_subject).strip()
        if not subject:
            continue

        match = CONVENTIONAL_RE.match(subject)
        if match:
            commit_type = match.group(1).lower()
            scope = (match.group(2) or "").strip()
            breaking = bool(match.group(3))
            desc = capitalize_first(match.group(4).strip())
            section_key = TYPE_TO_SECTION.get(commit_type, "other")
            prefix = "**BREAKING** " if breaking else ""
            if scope:
                entry = f"- **{scope}** {prefix}{desc}"
            else:
                entry = f"- {prefix}{desc}"
        else:
            section_key = "other"
            entry = f"- {capitalize_first(subject)}"

        buckets[section_key].append(entry)

    return buckets


def format_locale_sections(
    locale: str,
    highlights: str,
    buckets: dict[str, list[str]],
) -> str:
    titles = SECTION_TITLES.get(locale, SECTION_TITLES["en"])
    parts: list[str] = []
    if highlights.strip():
        parts.append(f"### {titles['highlights']}\n{highlights.strip()}")

    for key in SECTION_KEYS:
        raw_items = buckets.get(key) or []
        formatted: list[str] = []
        for item in raw_items:
            text = str(item).strip()
            if not text:
                continue
            formatted.append(text if text.startswith("- ") else f"- {text}")
        if formatted:
            parts.append(f"### {titles[key]}\n" + "\n".join(formatted))

    return "\n\n".join(parts).strip()


def normalize_locale_key(raw: str) -> str | None:
    cleaned = raw.strip().replace("_", "-").lower()
    return LOCALE_ALIASES.get(cleaned)


def resolve_notes_file(notes_file: str, notes_dir: str, tag: str, version: str) -> Path | None:
    if notes_file:
        candidate = Path(notes_file)
        return candidate if candidate.is_file() else None
    base = Path(notes_dir)
    for name in (f"{tag}.json", f"v{version}.json"):
        candidate = base / name
        if candidate.is_file():
            return candidate
    return None


def load_localized_notes(path: Path) -> dict[str, str]:
    raw = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(raw, dict):
        return {}
    loaded: dict[str, str] = {}
    for raw_key, value in raw.items():
        if not isinstance(raw_key, str):
            continue
        locale = normalize_locale_key(raw_key)
        if locale is None:
            continue
        if isinstance(value, str):
            text = value.strip()
            if text:
                loaded[locale] = text
        elif isinstance(value, dict):
            highlights = str(value.get("highlights") or "").strip()
            buckets: dict[str, list[str]] = {}
            for key in SECTION_KEYS:
                entries = value.get(key)
                if isinstance(entries, list):
                    buckets[key] = [str(e) for e in entries if str(e).strip()]
            text = format_locale_sections(locale, highlights, buckets)
            if text:
                loaded[locale] = text
    return loaded


def format_size_mib(size_bytes: int) -> str:
    if size_bytes >= 1024 * 1024:
        return f"{size_bytes / (1024 * 1024):.2f} MiB"
    if size_bytes >= 1024:
        return f"{size_bytes / 1024:.1f} KiB"
    return f"{size_bytes} B"


def escape_shields_segment(value: str) -> str:
    escaped = value.replace("-", "--").replace("_", "__")
    return quote(escaped, safe="")


def ensure_trailing_slash(url: str) -> str:
    cleaned = url.strip()
    if not cleaned:
        return ""
    return cleaned if cleaned.endswith("/") else f"{cleaned}/"


def build_download_table(manifest: dict[str, Any], repo: str, tag: str) -> str:
    files = manifest.get("files")
    if not isinstance(files, list) or not files:
        return ""

    github_base = ensure_trailing_slash(
        str(manifest.get("githubBase") or f"https://github.com/{repo}/releases/download/{tag}/")
    )
    oss_base = ensure_trailing_slash(str(manifest.get("ossBase") or ""))

    rows: list[str] = []
    for item in files:
        if not isinstance(item, dict):
            continue
        arch = str(item.get("arch") or "").strip()
        file_name = str(item.get("file") or "").strip()
        size = int(item.get("size") or 0)
        if not arch or not file_name:
            continue

        spec = ARCH_BADGE_SPECS.get(arch)
        if spec is not None:
            badge_msg, badge_color = spec
        else:
            badge_msg = escape_shields_segment(arch)
            badge_color = "607d8b"

        alt_arch = html.escape(arch)
        gh_url = html.escape(github_base + file_name, quote=True)
        gh_badge = (
            f"https://img.shields.io/badge/GitHub-{badge_msg}-{badge_color}.svg"
            "?style=flat-square&logo=github&logoColor=white"
        )
        links = [f'<a href="{gh_url}"><img src="{gh_badge}" alt="GitHub {alt_arch}"></a>']

        if oss_base:
            oss_url = html.escape(oss_base + file_name, quote=True)
            oss_badge = (
                f"https://img.shields.io/badge/Aliyun%20OSS-{badge_msg}-FF6A00.svg"
                "?style=flat-square&logo=alibabacloud"
            )
            links.append(
                f'<a href="{oss_url}"><img src="{oss_badge}" alt="Aliyun OSS {alt_arch}"></a>'
            )

        links_html = "\n        ".join(links)
        rows.append(
            "    <tr>\n"
            f"      <td>{html.escape(arch)}</td>\n"
            "      <td>\n"
            f"        {links_html}\n"
            "      </td>\n"
            f"      <td>{format_size_mib(size)}</td>\n"
            "    </tr>"
        )

    if not rows:
        return ""

    return (
        '<div align="left">\n'
        "<table>\n"
        '  <thead align="left">\n'
        "    <tr>\n"
        "      <th>ABI</th>\n"
        "      <th>APK</th>\n"
        "      <th>Size</th>\n"
        "    </tr>\n"
        "  </thead>\n"
        '  <tbody align="left">\n'
        + "\n".join(rows)
        + "\n  </tbody>\n"
        "</table>\n"
        "</div>"
    )


def build_checksums_details(manifest: dict[str, Any]) -> str:
    body_lines: list[str] = []
    cert_sha256 = str(manifest.get("certSha256") or "").strip()
    if cert_sha256:
        body_lines.append(f"- **Cert SHA-256**: `{cert_sha256}`")
        body_lines.append("")

    files = manifest.get("files")
    if isinstance(files, list) and files:
        body_lines.extend([
            "| ABI | File | Size | SHA-256 |",
            "| :--- | :--- | ---: | :--- |",
        ])
        for item in files:
            if not isinstance(item, dict):
                continue
            arch = str(item.get("arch") or "")
            file_name = str(item.get("file") or "")
            size = int(item.get("size") or 0)
            sha256 = str(item.get("sha256") or "")
            body_lines.append(
                f"| `{arch}` | `{file_name}` | {format_size_mib(size)} | `{sha256}` |"
            )

    if not body_lines:
        return ""

    inner = "\n".join(body_lines).strip()
    return (
        "<details>\n"
        "<summary><strong>SHA-256</strong></summary>\n\n"
        f"{inner}\n\n"
        "</details>"
    )


def build_badges_block(repo: str, tag: str, website_url: str) -> str:
    badge_lines = [
        f"[![Release Downloads](https://img.shields.io/github/downloads/{repo}/{tag}/total?style=flat-square&logo=github)]"
        f"(https://github.com/{repo}/releases/tag/{tag})"
    ]
    cleaned_site = website_url.strip()
    if cleaned_site:
        parsed = urlparse(cleaned_site)
        host = parsed.netloc or cleaned_site.removeprefix("https://").removeprefix("http://").strip("/")
        if host:
            host_segment = escape_shields_segment(host)
            badge_lines.append(
                f"[![Website](https://img.shields.io/badge/Website-{host_segment}-76659F"
                f"?style=flat-square&logo=googlechrome&logoColor=white)]({cleaned_site})"
            )
    return '<div align="center">\n\n' + "\n".join(badge_lines) + "\n\n</div>"


def build_full_body(
    *,
    notes_by_locale: dict[str, str],
    manifest: dict[str, Any] | None,
    repo: str,
    tag: str,
    prev_tag: str | None,
    version: str,
    website_url: str,
) -> str:
    en_notes = notes_by_locale.get("en") or f"Release `v{version}`."
    parts: list[str] = [
        f"<!-- fretlogic:changelog:en:begin -->\n{en_notes}\n<!-- fretlogic:changelog:en:end -->"
    ]

    for code, label in LOCALES:
        if code == "en":
            continue
        localized = notes_by_locale.get(code, "").strip()
        if not localized:
            continue
        parts.append(
            "<details>\n"
            f"<summary><strong>{label}</strong></summary>\n\n"
            f"<!-- fretlogic:changelog:{code}:begin -->\n"
            f"{localized}\n"
            f"<!-- fretlogic:changelog:{code}:end -->\n\n"
            "</details>"
        )

    parts.append(build_badges_block(repo, tag, website_url))

    if manifest is not None:
        download_table = build_download_table(manifest, repo, tag)
        if download_table:
            parts.append(download_table)
        checksums = build_checksums_details(manifest)
        if checksums:
            parts.append(checksums)

    if prev_tag:
        changelog_link = f"[{prev_tag}...{tag}](https://github.com/{repo}/compare/{prev_tag}...{tag})"
    else:
        changelog_link = f"[{tag}](https://github.com/{repo}/commits/{tag})"
    parts.append(f"**Full Changelog**: {changelog_link}")

    return "\n\n".join(parts).strip() + "\n"


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Generate multilingual GitHub Release notes and enrich latest.json."
    )
    parser.add_argument("--tag", required=True, help="Current release tag (e.g. 2-1.1.0)")
    parser.add_argument("--version", default="", help="App versionName (e.g. 1.1.0)")
    parser.add_argument("--repo", required=True, help="GitHub repository slug (owner/repo)")
    parser.add_argument(
        "--target-ref",
        default="HEAD",
        help="Git ref representing the target release commit (default: HEAD)",
    )
    parser.add_argument(
        "--manifest",
        default="",
        help="Optional path to latest.json to read checksums from and inject releaseNotes/releaseNotesI18n into",
    )
    parser.add_argument(
        "--changelog",
        default="CHANGELOG.md",
        help="Optional CHANGELOG.md path for manual release highlights (default: CHANGELOG.md)",
    )
    parser.add_argument(
        "--notes-dir",
        default="docs/releases",
        help="Directory searched for <tag>.json or v<version>.json multilingual notes (default: docs/releases)",
    )
    parser.add_argument(
        "--notes-file",
        default="",
        help="Explicit JSON file path containing localized release notes (overrides --notes-dir)",
    )
    parser.add_argument(
        "--website-url",
        default="https://fretlogic.hujiayucc.cn/",
        help="Official website URL for the Website badge (pass empty string to omit)",
    )
    parser.add_argument(
        "--dump-template",
        default="",
        help="Optional path to write a starter 6-language JSON template pre-filled with auto-generated English notes",
    )
    parser.add_argument(
        "--out-body",
        required=True,
        help="Output path for the generated GitHub Release Markdown body",
    )
    return parser.parse_args(argv)


def main(argv: list[str]) -> int:
    args = parse_args(argv)
    tag = args.tag.strip()
    version = args.version.strip()
    if not version:
        parsed = parse_app_tag(tag)
        version = f"{parsed[1]}.{parsed[2]}.{parsed[3]}" if parsed else tag

    prev_tag = find_previous_app_tag(tag)
    highlights = resolve_highlights(tag, version, Path(args.changelog))
    buckets = collect_commits(prev_tag, args.target_ref.strip() or "HEAD")
    auto_en_notes = format_locale_sections("en", highlights, buckets)

    if args.dump_template:
        template_path = Path(args.dump_template)
        template_path.parent.mkdir(parents=True, exist_ok=True)
        template_payload = {
            code: (auto_en_notes if code == "en" else "")
            for code, _ in LOCALES
        }
        template_path.write_text(
            json.dumps(template_payload, indent=2, ensure_ascii=False) + "\n",
            encoding="utf-8",
        )

    notes_path = resolve_notes_file(args.notes_file, args.notes_dir, tag, version)
    loaded = load_localized_notes(notes_path) if notes_path is not None else {}

    notes_by_locale: dict[str, str] = {}
    en_notes = loaded.get("en") or auto_en_notes
    if en_notes:
        notes_by_locale["en"] = en_notes
    for code, _ in LOCALES:
        if code == "en":
            continue
        if loaded.get(code):
            notes_by_locale[code] = loaded[code]

    manifest: dict[str, Any] | None = None
    manifest_path = Path(args.manifest) if args.manifest else None
    if manifest_path is not None and manifest_path.is_file():
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
        if notes_by_locale.get("en"):
            manifest["releaseNotes"] = notes_by_locale["en"]
        if notes_by_locale:
            manifest["releaseNotesI18n"] = notes_by_locale
        manifest_path.write_text(
            json.dumps(manifest, indent=2, ensure_ascii=False) + "\n",
            encoding="utf-8",
        )

    body = build_full_body(
        notes_by_locale=notes_by_locale,
        manifest=manifest,
        repo=args.repo.strip(),
        tag=tag,
        prev_tag=prev_tag,
        version=version,
        website_url=args.website_url,
    )

    out_path = Path(args.out_body)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(body, encoding="utf-8")

    total_commits = sum(len(items) for items in buckets.values())
    print(
        f"Generated release notes for {tag} (prev={prev_tag or 'none'}, "
        f"commits={total_commits}, locales={','.join(notes_by_locale.keys()) or 'none'}) -> {out_path}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
