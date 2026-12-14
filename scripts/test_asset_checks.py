"""Regression cases for the packaged license and website font checks."""
from io import BytesIO
import json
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

    def test_new_chinese_character_reports_all_four_affected_weights(self):
        with TemporaryDirectory() as tmp:
            web = Path(tmp)
            shutil.copytree(WEB / "fonts", web / "fonts")
            shutil.copy(WEB / "index.html", web)
            (web / "js").mkdir()
            js = (WEB / "js/app.js").read_text(encoding="utf-8")
            (web / "js/app.js").write_text(js.replace('"k24": "', '"k24": "𠀀', 1), encoding="utf-8")
            problems = check(web)
            self.assertEqual(len(problems), 4)
            for problem in problems:
                self.assertIn("-sc-", problem)
                self.assertIn("[zh-CN/k24]", problem)
                self.assertIn("U+20000", problem)


if __name__ == "__main__":
    unittest.main()
