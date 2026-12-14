"""Regression cases for the packaged license and website font checks."""
from io import BytesIO
import json
import re
from pathlib import Path
import shutil
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile

from verify_audio_licenses import CATALOG, check_apk, source_assets, validate_catalog
from verify_web_fonts import WEB, check


class AssetChecks(unittest.TestCase):
    def test_catalog_rejects_missing_duplicate_and_invalid_paths(self):
        sources = source_assets()
        catalog = json.loads(sources.pop(CATALOG))
        for broken in (catalog[:-1], catalog + [catalog[0]], [*catalog[:-1], dict(catalog[-1], asset="../bad")]):
            with self.subTest(entry=broken[-1]), self.assertRaises(ValueError):
                validate_catalog(broken, sources)

    def test_apk_must_include_unmodified_licenses(self):
        sources = source_assets()
        key = "licenses/LIBUSB_LICENSE.txt"
        for replacement in (None, b"", b"truncated"):
            with self.subTest(replacement=replacement), ZipFile(BytesIO(), "w") as apk:
                for path, data in sources.items():
                    if path != key or replacement is not None:
                        apk.writestr("assets/" + path, replacement if path == key else data)
                with self.assertRaisesRegex(ValueError, key):
                    check_apk(apk, sources)


class WebAssetChecks(unittest.TestCase):
    def test_localized_heading_reports_the_affected_font_and_translation(self):
        with TemporaryDirectory() as tmp:
            web = Path(tmp)
            shutil.copytree(WEB / "assets/fonts", web / "assets/fonts")
            shutil.copytree(WEB / "assets/css", web / "assets/css")
            shutil.copy(WEB / "index.html", web)
            (web / "assets/js").mkdir()
            js = (WEB / "assets/js/locales.js").read_text(encoding="utf-8")
            path = web / "assets/js/locales.js"
            for lang, filename in (("zh-CN", "song.woff"), ("ja", "jp-400.woff2"), ("ko", "kr-400.woff2")):
                with self.subTest(lang=lang):
                    start = js.index(f'"{lang}":')
                    path.write_text(js[:start] + js[start:].replace('"tag": "', '"tag": "𠀀', 1), encoding="utf-8")
                    problems = check(web)
                    self.assertEqual(len(problems), 1)
                    self.assertIn(filename, problems[0])
                    self.assertIn(f"[{lang}/tag]", problems[0])
                    self.assertIn("U+20000", problems[0])
            path.write_text(js.replace('"dm_copy":', '"dm_missing":', 1), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "dm_copy"):
                check(web)

    def test_assets_resolve_relative_to_the_pages_project(self):
        html = (WEB / "index.html").read_text(encoding="utf-8")
        for url in re.findall(r'(?:src|href)="([^"]+)"', html):
            if not url.startswith(("#", "https://", "mailto:")):
                self.assertTrue((WEB / url).is_file(), url)
        css = WEB / "assets/css/style.css"
        for url in re.findall(r"""url\(['"]?([^'")]+)""", css.read_text(encoding="utf-8")):
            path = (css.parent / url).resolve()
            self.assertTrue(path.is_relative_to(WEB) and path.is_file(), url)
        for script in (WEB / "assets/js").glob("*.js"):
            self.assertNotRegex(script.read_text(encoding="utf-8"), r"""['"]/assets/""")
        for theme in ("dark", "light"):
            for shot in ("chords", "harmony", "transpose", "progression", "tab", "transcribe"):
                self.assertTrue((WEB / f"assets/images/{shot}-{theme}.webp").is_file())
            self.assertTrue((WEB / f"assets/videos/audio-to-tab-{theme}.mp4").is_file())

    def test_readme_screenshots_and_videos_exist(self):
        for readme in WEB.parent.glob("README*.md"):
            text = readme.read_text(encoding="utf-8")
            for url in re.findall(r'src="(websize/[^"]+)"', text):
                self.assertTrue((WEB.parent / url).is_file(), f"{readme.name}: {url}")
            for url in re.findall(r'href="https://fretlogic\.hujiayucc\.cn/([^"]+\.mp4)"', text):
                self.assertTrue((WEB / url).is_file(), f"{readme.name}: {url}")


if __name__ == "__main__":
    unittest.main()
