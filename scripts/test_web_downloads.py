"""Offline browser tests for the download dialog.

Run python3 -m pip install 'playwright>=1.45', then python3 -B scripts/test_web_downloads.py.
Use system Chrome/Chromium or install a browser with python3 -m playwright install chromium.
"""
import json
from pathlib import Path
import shutil
import unittest

from playwright.sync_api import sync_playwright


WEB = Path(__file__).resolve().parents[1] / "websize"
SITE = "https://example.test/FretLogic/"
RELEASES = "https://github.com/hujiayucc/FretLogic/releases"
PUBLISHED = json.loads((WEB / "latest.json").read_text(encoding="utf-8"))
GITHUB = RELEASES + "/download/42-1.2.3/"
OSS = "https://mirror.example.test/releases/42-1.2.3/"
FILE = dict(arch="universal", file="app-release-universal.apk", size=12345, sha256="ab" * 32)
MANIFEST = dict(version="1.2.3", versionCode=42, tag="42-1.2.3", githubBase=GITHUB, files=[FILE])


class DownloadDialog(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        playwright = sync_playwright().start()
        cls.addClassCleanup(playwright.stop)
        chrome = shutil.which("google-chrome") or shutil.which("chromium")
        cls.browser = playwright.chromium.launch(executable_path=chrome)
        cls.addClassCleanup(cls.browser.close)

    def setUp(self):
        self.page = self.browser.new_page(locale="en", color_scheme="light", reduced_motion="reduce")
        self.addCleanup(self.page.close)
        self.errors = []
        self.page.on("pageerror", lambda error: self.errors.append(error))
        self.page.route("**/*", self.serve)
        self.requests = 0
        self.trigger = self.page.locator("main [data-download]").first
        self.dialog = self.page.locator("#downloads")
        self.retry = self.dialog.locator("#retryDownload")
        self.latest = self.dialog.locator(f'a[href="{RELEASES}/latest"]')
        self.builds = self.dialog.locator("#builds")

    def tearDown(self):
        self.assertEqual(self.errors, [])

    def serve(self, route):
        url = route.request.url
        if url == SITE + "latest.json":
            self.requests += 1
            self.respond(route)
        elif url == SITE:
            route.fulfill(path=WEB / "index.html")
        elif url.startswith(SITE + "assets/") and route.request.resource_type in ("stylesheet", "script", "font"):
            route.fulfill(path=WEB / url.removeprefix(SITE))
        else:
            route.abort()  # No external requests or media downloads.

    def open_dialog(self, respond):
        self.respond = respond
        self.page.goto(SITE)
        self.trigger.click()

    def links(self, selector):
        return self.page.locator(selector).evaluate_all("links => links.map(a => a.href)")

    def assert_ready(self):
        self.builds.locator(".version").wait_for()
        self.assertFalse(self.latest.is_visible())
        self.assertFalse(self.retry.is_visible())
        self.assertEqual(self.dialog.locator("#downloadStatus").inner_text(), "")

    def assert_fallback(self):
        self.retry.wait_for()
        self.assertTrue(self.latest.is_visible())
        self.assertTrue(self.dialog.locator(f'a[href="{RELEASES}"]').is_visible())
        self.assertEqual(self.builds.locator("*").count(), 0)

    def test_published_release(self):
        self.open_dialog(lambda route: route.fulfill(path=WEB / "latest.json"))
        self.assert_ready()
        self.assertIn("v" + PUBLISHED["version"], self.builds.inner_text())
        files = PUBLISHED["files"]
        main = next((file for file in files if file.get("recommended")), files[0])
        sections = self.builds.locator("section")
        self.assertEqual(sections.count(), len(files))
        self.assertIn(main["arch"], sections.first.locator("h3").inner_text())
        for file in files:
            section = sections.filter(has=self.page.locator(f'a[href$="/{file["file"]}"]'))
            self.assertEqual(section.locator("code").text_content(), file["sha256"])
            self.assertEqual(section.locator('a[href^="https://github.com/"]').get_attribute("href"),
                             PUBLISHED["githubBase"] + file["file"])
        if PUBLISHED.get("certSha256"):
            self.assertEqual(self.builds.locator(":scope > details > .digest code").text_content(),
                             PUBLISHED["certSha256"])
        self.assertIn(PUBLISHED["githubBase"] + "SHA256SUMS.txt", self.links('#builds a[href$="SHA256SUMS.txt"]'))

    def test_independent_checksums_and_apk_mirrors(self):
        data = dict(MANIFEST, githubBase=GITHUB.rstrip("/"), ossBase=OSS.rstrip("/"))
        self.open_dialog(lambda route: route.fulfill(json=data))
        self.assert_ready()
        self.assertEqual(self.links("#builds section a"), [OSS + FILE["file"], GITHUB + FILE["file"]])
        checksums = '#builds a[href$="SHA256SUMS.txt"]'
        self.assertEqual(self.links(checksums), [GITHUB + "SHA256SUMS.txt", OSS + "SHA256SUMS.txt"])
        for link, source in zip(self.page.locator(checksums).all(), ("GitHub", "OSS")):
            self.assertTrue(link.is_visible())
            self.assertIn(source, link.inner_text())
            self.assertIn("SHA256SUMS.txt", link.inner_text())

    def test_missing_unsafe_or_duplicate_mirror_keeps_github_only(self):
        for mirror in (None, "", "http://example.test/", "https://user@host.test/", OSS + "?key=1",
                       OSS + "#", GITHUB.rstrip("/")):
            with self.subTest(mirror=mirror):
                data = MANIFEST if mirror is None else dict(MANIFEST, ossBase=mirror)
                self.open_dialog(lambda route: route.fulfill(json=data))
                self.assert_ready()
                self.assertEqual(self.links("#builds a"), [GITHUB + FILE["file"], GITHUB + "SHA256SUMS.txt"])
                self.assertTrue(self.builds.locator("section a.primary").is_visible())

    def test_invalid_manifests_use_fixed_release_page(self):
        for response in (
            dict(status=503, json=MANIFEST),
            dict(body="{", content_type="application/json"),
            dict(json=dict(MANIFEST, githubBase="https://github.com.invalid/releases/download/42-1.2.3/")),
            dict(json=dict(MANIFEST, tag="41-1.2.2")),
            dict(json=dict(MANIFEST, files=[dict(FILE, sha256="broken")])),
        ):
            with self.subTest(response=response):
                self.open_dialog(lambda route: route.fulfill(**response))
                self.assert_fallback()

    def test_timeout(self):
        self.page.clock.install()
        pending = []
        self.open_dialog(pending.append)
        self.assertEqual(len(pending), 1)
        self.assertFalse(self.retry.is_visible())
        self.page.clock.fast_forward(5000)
        self.assert_fallback()
        pending[0].abort()

    def test_fallback_navigates_to_latest_release(self):
        self.open_dialog(lambda route: route.fulfill(status=404))
        self.assert_fallback()
        self.follow_latest(self.latest)

    def test_missing_abort_controller(self):
        self.page.add_init_script("window.AbortController = undefined")
        self.open_dialog(lambda route: route.abort())
        self.assert_fallback()

    def test_network_failure_reopen_and_explicit_retry(self):
        self.open_dialog(lambda route: route.abort("failed"))
        self.assert_fallback()
        self.dialog.locator(".close").click()
        self.trigger.click()
        self.assert_fallback()
        self.assertEqual(self.requests, 1)

        pending = []
        self.respond = pending.append
        with self.page.expect_request(SITE + "latest.json"):
            self.retry.click()
        self.retry.evaluate("button => button.click()")  # Ignore a duplicate activation during loading.
        self.assertFalse(self.retry.is_visible())
        self.assertFalse(self.latest.is_visible())
        self.assertEqual(self.builds.locator("*").count(), 0)
        self.assertEqual(self.dialog.locator("#downloadStatus").inner_text(), "Loading downloads…")
        self.assertEqual(len(pending), 1)
        pending[0].fulfill(json=MANIFEST)
        self.assert_ready()
        self.assertEqual(self.requests, 2)
        self.assertEqual(self.links("#builds a"), [GITHUB + FILE["file"], GITHUB + "SHA256SUMS.txt"])

    def test_languages_and_mobile_layout(self):
        self.page.set_viewport_size({"width": 320, "height": 640})
        self.open_dialog(lambda route: route.fulfill(status=404))
        self.retry.wait_for()
        for i, lang in enumerate(("zh-CN", "zh-TW", "ja", "ko", "es", "en")):
            with self.subTest(lang=lang):
                self.dialog.locator(".close").click()
                self.page.locator("#language").click()
                self.page.locator(f'#langs button[lang="{lang}"]').click()
                self.page.locator("#theme").click()
                self.trigger.click()
                self.assert_fallback()
                self.assertEqual(self.page.locator("html").get_attribute("data-theme"), ("dark", "light")[i % 2])
                strings = self.page.evaluate("lang => locales[lang]", lang)
                for node, key in ((self.latest, "dm_latest"), (self.retry, "dm_retry"),
                                  (self.dialog.locator("#downloadStatus"), "dm_unavailable")):
                    self.assertTrue(strings[key].strip())
                    self.assertEqual(node.inner_text(), strings[key])
                self.assertIn("GitHub", self.latest.inner_text())
                self.assertTrue(self.dialog.evaluate("d => d.scrollWidth <= d.clientWidth"))
        self.assertEqual(self.requests, 1)

    def test_native_links_without_dialog_support(self):
        self.page.add_init_script("HTMLDialogElement.prototype.showModal = undefined")
        self.respond = lambda route: route.abort()
        self.page.goto(SITE)
        self.assertEqual(self.links("[data-download]"), [RELEASES + "/latest"] * 3)
        self.follow_latest(self.trigger)

    def follow_latest(self, link):
        self.page.route(RELEASES + "/latest", lambda route: route.fulfill(body="Latest release"))
        link.click()
        self.page.wait_for_url(RELEASES + "/latest")


if __name__ == "__main__":
    unittest.main(verbosity=2)
