package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.data.AppUpdateChecker
import com.hujiayucc.fretlogic.data.AppUpdateEndpoints
import com.hujiayucc.fretlogic.data.UpdateSource
import com.hujiayucc.fretlogic.data.formatApkSize
import com.hujiayucc.fretlogic.data.formatPublishedTimestamp
import com.hujiayucc.fretlogic.data.inferArchFromFileName
import com.hujiayucc.fretlogic.data.isUpdateAvailable
import com.hujiayucc.fretlogic.data.parseGitHubLatestRelease
import com.hujiayucc.fretlogic.data.parseReleaseTag
import com.hujiayucc.fretlogic.data.parseWebsiteManifest
import com.hujiayucc.fretlogic.data.selectBestAsset
import com.hujiayucc.fretlogic.ui.settings.updateSourceLabelRes
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.time.ZoneId
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppUpdateCheckerTest {
    private val sampleWebsiteManifest = """
        {
          "version": "1.0.1",
          "versionCode": 2,
          "tag": "2-1.0.1",
          "publishedAt": "2026-12-08T10:15:30Z",
          "certSha256": "303829fde3deec84679c1fbf8c91e7806c7a2986dbc43b33d5a132316087a91e",
          "githubBase": "https://github.com/hujiayucc/FretLogic/releases/download/2-1.0.1/",
          "ossBase": "https://hujiayucc1.oss-cn-shenzhen.aliyuncs.com/fretlogic/releases/2-1.0.1/",
          "files": [
            {"arch": "arm64-v8a", "file": "app-release-arm64-v8a.apk", "size": 21743368, "sha256": "aaa", "recommended": true},
            {"arch": "universal", "file": "app-release-universal.apk", "size": 51829706, "sha256": "bbb", "recommended": false},
            {"arch": "x86_64", "file": "app-release-x86_64.apk", "size": 22304943, "sha256": "ccc", "recommended": false},
            {"arch": "x86", "file": "app-release-x86.apk", "size": 22239854, "sha256": "ddd", "recommended": false},
            {"arch": "arm64-v8a", "file": "../bad.apk", "size": 10},
            {"arch": "doc", "file": "SHA256SUMS.txt", "size": 100}
          ]
        }
    """.trimIndent()

    private val sampleGitHubRelease = """
        {
          "tag_name": "2-1.0.1",
          "name": "v1.0.1",
          "published_at": "2026-12-08T10:15:30Z",
          "html_url": "https://github.com/hujiayucc/FretLogic/releases/tag/2-1.0.1",
          "body": "Added Japanese localization.",
          "assets": [
            {"name": "SHA256SUMS.txt", "size": 453, "browser_download_url": "https://github.com/hujiayucc/FretLogic/releases/download/2-1.0.1/SHA256SUMS.txt"},
            {"name": "latest.json", "size": 1459, "browser_download_url": "https://github.com/hujiayucc/FretLogic/releases/download/2-1.0.1/latest.json"},
            {"name": "app-release-arm64-v8a.apk", "size": 21743368, "browser_download_url": "https://github.com/hujiayucc/FretLogic/releases/download/2-1.0.1/app-release-arm64-v8a.apk"},
            {"name": "app-release-armeabi-v7a.apk", "size": 17460770, "browser_download_url": "https://github.com/hujiayucc/FretLogic/releases/download/2-1.0.1/app-release-armeabi-v7a.apk"},
            {"name": "app-release-universal.apk", "size": 51829706, "browser_download_url": "https://github.com/hujiayucc/FretLogic/releases/download/2-1.0.1/app-release-universal.apk"},
            {"name": "app-release-x86.apk", "size": 22239854, "browser_download_url": "http://insecure.example/bad.apk"}
          ]
        }
    """.trimIndent()

    @Test
    fun websiteManifestParsesAndMatchesDeviceAbi() {
        val info = parseWebsiteManifest(
            sampleWebsiteManifest,
            UpdateSource.WEBSITE,
            AppUpdateEndpoints.WEBSITE_HOME_URL
        )
        assertEquals("1.0.1", info.versionName)
        assertEquals(2, info.versionCode)
        assertEquals("2-1.0.1", info.tag)
        assertEquals(AppUpdateEndpoints.WEBSITE_HOME_URL, info.releasePageUrl)
        assertEquals(4, info.files.size)

        val arm64 = selectBestAsset(info.files, listOf("arm64-v8a", "armeabi-v7a"))
        assertEquals("app-release-arm64-v8a.apk", arm64?.fileName)
        assertEquals(
            "https://hujiayucc1.oss-cn-shenzhen.aliyuncs.com/fretlogic/releases/2-1.0.1/app-release-arm64-v8a.apk",
            arm64?.ossUrl
        )
        assertEquals(
            "https://github.com/hujiayucc/FretLogic/releases/download/2-1.0.1/app-release-arm64-v8a.apk",
            arm64?.githubUrl
        )

        val x8664 = selectBestAsset(info.files, listOf("x86_64", "x86"))
        assertEquals("app-release-x86_64.apk", x8664?.fileName)

        val fallback = selectBestAsset(info.files, listOf("riscv64"))
        assertEquals("app-release-universal.apk", fallback?.fileName)
    }

    @Test
    fun websiteManifestAllowsEmptyOssBaseFallback() {
        val noOss = sampleWebsiteManifest.replace(
            "https://hujiayucc1.oss-cn-shenzhen.aliyuncs.com/fretlogic/releases/2-1.0.1/",
            ""
        )
        val info = parseWebsiteManifest(noOss, UpdateSource.WEBSITE, AppUpdateEndpoints.WEBSITE_HOME_URL)
        val asset = selectBestAsset(info.files, listOf("arm64-v8a"))
        assertNull(asset?.ossUrl)
        assertTrue(asset?.githubUrl?.startsWith("https://") == true)
    }

    @Test
    fun websiteManifestParsesOptionalReleaseNotes() {
        val withoutNotes = parseWebsiteManifest(
            sampleWebsiteManifest,
            UpdateSource.WEBSITE,
            AppUpdateEndpoints.WEBSITE_HOME_URL
        )
        assertNull(withoutNotes.releaseNotes)

        val withBlankNotes = sampleWebsiteManifest.replace(
            "\"files\": [",
            "\"releaseNotes\": \"   \\n  \",\n  \"files\": ["
        )
        assertNull(
            parseWebsiteManifest(
                withBlankNotes,
                UpdateSource.WEBSITE,
                AppUpdateEndpoints.WEBSITE_HOME_URL
            ).releaseNotes
        )

        val withNotes = sampleWebsiteManifest.replace(
            "\"files\": [",
            "\"releaseNotes\": \"### Features\\n\\n- **transcribe**: offline audio-to-tab\",\n  \"files\": ["
        )
        val parsed = parseWebsiteManifest(
            withNotes,
            UpdateSource.WEBSITE,
            AppUpdateEndpoints.WEBSITE_HOME_URL
        )
        assertEquals(
            "### Features\n\n- **transcribe**: offline audio-to-tab",
            parsed.releaseNotes
        )
    }

    @Test
    fun githubReleaseFiltersApkAndRejectsInsecureUrls() {
        val info = parseGitHubLatestRelease(sampleGitHubRelease)
        assertEquals(UpdateSource.GITHUB, info.source)
        assertEquals("1.0.1", info.versionName)
        assertEquals(2, info.versionCode)
        assertEquals("Added Japanese localization.", info.releaseNotes)
        assertEquals(3, info.files.size)
        assertEquals("app-release-armeabi-v7a.apk", selectBestAsset(info.files, listOf("armeabi-v7a"))?.fileName)
    }

    @Test
    fun githubReleaseExtractsMarkedChangelogSection() {
        val markedBody = """
            <!-- fretlogic:changelog:begin -->
            ### Features
            - **transcribe** Offline audio-to-tab pipeline
            <!-- fretlogic:changelog:end -->

            <div align="center">
            [![Release Downloads](https://img.shields.io/github/downloads/hujiayucc/FretLogic/2-1.0.1/total)](https://github.com/hujiayucc/FretLogic/releases/tag/2-1.0.1)
            </div>

            <details>
            <summary><strong>Checksums</strong></summary>
            </details>
        """.trimIndent()
        val escapedBody = markedBody
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
        val markedRelease = sampleGitHubRelease.replace(
            "\"body\": \"Added Japanese localization.\"",
            "\"body\": \"$escapedBody\""
        )
        val info = parseGitHubLatestRelease(markedRelease)
        assertEquals(
            "### Features\n- **transcribe** Offline audio-to-tab pipeline",
            info.releaseNotes
        )
    }

    @Test
    fun websiteManifestResolvesLocalizedReleaseNotes() {
        val localizedManifest = sampleWebsiteManifest.replace(
            "\"files\": [",
            """
            "releaseNotes": "### Features\n- English fallback",
            "releaseNotesI18n": {
              "en": "### Features\n- English note",
              "zh-Hans": "### 新功能\n- 简体中文说明",
              "zh-Hant": "### 新功能\n- 繁體中文說明",
              "ja": "### 新機能\n- 日本語ノート",
              "es": "### Novedades\n- Nota en español",
              "ko": "### 새로운 기능\n- 한국어 노트"
            },
            "files": [
            """.trimIndent()
        )
        assertEquals(
            "### 新功能\n- 简体中文说明",
            parseWebsiteManifest(localizedManifest, UpdateSource.WEBSITE, AppUpdateEndpoints.WEBSITE_HOME_URL, "zh-CN").releaseNotes
        )
        assertEquals(
            "### 新功能\n- 繁體中文說明",
            parseWebsiteManifest(localizedManifest, UpdateSource.WEBSITE, AppUpdateEndpoints.WEBSITE_HOME_URL, "zh-TW").releaseNotes
        )
        assertEquals(
            "### 新機能\n- 日本語ノート",
            parseWebsiteManifest(localizedManifest, UpdateSource.WEBSITE, AppUpdateEndpoints.WEBSITE_HOME_URL, "ja-JP").releaseNotes
        )
        assertEquals(
            "### Novedades\n- Nota en español",
            parseWebsiteManifest(localizedManifest, UpdateSource.WEBSITE, AppUpdateEndpoints.WEBSITE_HOME_URL, "es-MX").releaseNotes
        )
        assertEquals(
            "### 새로운 기능\n- 한국어 노트",
            parseWebsiteManifest(localizedManifest, UpdateSource.WEBSITE, AppUpdateEndpoints.WEBSITE_HOME_URL, "ko-KR").releaseNotes
        )
        assertEquals(
            "### Features\n- English note",
            parseWebsiteManifest(localizedManifest, UpdateSource.WEBSITE, AppUpdateEndpoints.WEBSITE_HOME_URL, "fr-FR").releaseNotes
        )
    }

    @Test
    fun githubReleaseExtractsLocaleSpecificChangelogSection() {
        val multilingualBody = """
            <!-- fretlogic:changelog:en:begin -->
            ### Features
            - **transcribe** Offline audio-to-tab pipeline
            <!-- fretlogic:changelog:en:end -->

            <details>
            <summary><strong>简体中文</strong></summary>

            <!-- fretlogic:changelog:zh-Hans:begin -->
            ### 新功能
            - **transcribe** 离线音频转六线谱管线
            <!-- fretlogic:changelog:zh-Hans:end -->

            </details>

            <details>
            <summary><strong>日本語</strong></summary>

            <!-- fretlogic:changelog:ja:begin -->
            ### 新機能
            - **transcribe** オフライン音声→TAB譜変換
            <!-- fretlogic:changelog:ja:end -->

            </details>
        """.trimIndent()
        val escapedBody = multilingualBody
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
        val releaseJson = sampleGitHubRelease.replace(
            "\"body\": \"Added Japanese localization.\"",
            "\"body\": \"$escapedBody\""
        )
        assertEquals(
            "### 新功能\n- **transcribe** 离线音频转六线谱管线",
            parseGitHubLatestRelease(releaseJson, "zh-CN").releaseNotes
        )
        assertEquals(
            "### 新機能\n- **transcribe** オフライン音声→TAB譜変換",
            parseGitHubLatestRelease(releaseJson, "ja-JP").releaseNotes
        )
        assertEquals(
            "### Features\n- **transcribe** Offline audio-to-tab pipeline",
            parseGitHubLatestRelease(releaseJson, "ko-KR").releaseNotes
        )
    }

    @Test
    fun versionComparisonHandlesTagsCodesAndPrereleases() {
        assertEquals(2 to "1.0.1", parseReleaseTag("2-1.0.1").let { it.versionCode to it.versionName })
        assertEquals(null to "1.2.0", parseReleaseTag("v1.2.0").let { it.versionCode to it.versionName })

        assertFalse(isUpdateAvailable(1, "1.0.0", 1, "1.0.0"))
        assertTrue(isUpdateAvailable(1, "1.0.0", 2, "1.0.1"))
        assertTrue(isUpdateAvailable(1, "1.0.0", 2, "1.0.0"))
        assertTrue(isUpdateAvailable(1, "1.0.0", null, "v1.0.1"))
        assertFalse(isUpdateAvailable(2, "1.0.1", 1, "1.0.0"))
        assertTrue(isUpdateAvailable(1, "1.0.0-beta.1", null, "1.0.0"))
        assertFalse(isUpdateAvailable(1, "1.0.0", null, "1.0.0-rc.1"))
    }

    @Test
    fun checkerUsesSelectedNodeAndFallsBackOnGitHubRateLimit() {
        val requestedUrls = mutableListOf<String>()
        val checker = AppUpdateChecker(
            currentVersionCode = 1,
            currentVersionName = "1.0.0",
            supportedAbis = listOf("arm64-v8a"),
            fetchUrl = { url, _ ->
                requestedUrls += url
                when (url) {
                    AppUpdateEndpoints.WEBSITE_MANIFEST_URL ->
                        AppUpdateChecker.HttpResponsePayload(200, sampleWebsiteManifest)
                    AppUpdateEndpoints.GITHUB_LATEST_RELEASE_API_URL ->
                        AppUpdateChecker.HttpResponsePayload(403, """{"message":"rate limit"}""")
                    AppUpdateEndpoints.GITHUB_PAGES_MANIFEST_URL ->
                        AppUpdateChecker.HttpResponsePayload(200, sampleWebsiteManifest)
                    else -> error("Unexpected url $url")
                }
            }
        )

        val webResult = checker.checkForUpdate(UpdateSource.WEBSITE)
        assertEquals(listOf(AppUpdateEndpoints.WEBSITE_MANIFEST_URL), requestedUrls)
        assertTrue(webResult.updateAvailable)
        assertEquals(UpdateSource.WEBSITE, webResult.info.source)

        requestedUrls.clear()
        val ghResult = checker.checkForUpdate(UpdateSource.GITHUB)
        assertEquals(
            listOf(AppUpdateEndpoints.GITHUB_LATEST_RELEASE_API_URL, AppUpdateEndpoints.GITHUB_PAGES_MANIFEST_URL),
            requestedUrls
        )
        assertTrue(ghResult.updateAvailable)
        assertEquals(UpdateSource.GITHUB, ghResult.info.source)
        assertEquals("https://github.com/hujiayucc/FretLogic/releases/tag/2-1.0.1", ghResult.info.releasePageUrl)
    }

    @Test
    fun checkerFetchesOverHttpEndToEnd() {
        ServerSocket(0, 4, InetAddress.getLoopbackAddress()).use { server ->
            val worker = thread(start = true) {
                repeat(2) {
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)
                        val requestLine = reader.readLine().orEmpty()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val out = socket.getOutputStream()
                        if ("/latest.json" in requestLine) {
                            val body = sampleWebsiteManifest.toByteArray(Charsets.UTF_8)
                            val head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                            out.write(head.toByteArray(Charsets.UTF_8))
                            out.write(body)
                        } else {
                            val head = "HTTP/1.1 500 Internal Server Error\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            out.write(head.toByteArray(Charsets.UTF_8))
                        }
                        out.flush()
                    }
                }
            }
            val base = "http://127.0.0.1:${server.localPort}"
            val checker = AppUpdateChecker(
                currentVersionCode = 1,
                currentVersionName = "1.0.0",
                supportedAbis = listOf("arm64-v8a"),
                websiteManifestUrl = "$base/latest.json",
                githubReleaseApiUrl = "$base/github-err"
            )
            val result = checker.checkForUpdate(UpdateSource.WEBSITE)
            assertTrue(result.updateAvailable)
            assertEquals("1.0.1", result.info.versionName)
            assertFailsWith<IOException> { checker.checkForUpdate(UpdateSource.GITHUB) }
            worker.join(5_000)
        }
    }

    @Test
    fun helpersInferArchAndFormatMetadataCleanly() {
        assertEquals("arm64-v8a", inferArchFromFileName("app-release-arm64-v8a.apk"))
        assertEquals("armeabi-v7a", inferArchFromFileName("app-release-armeabi-v7a.apk"))
        assertEquals("x86_64", inferArchFromFileName("app-release-x86_64.apk"))
        assertEquals("x86", inferArchFromFileName("app-release-x86.apk"))
        assertEquals("universal", inferArchFromFileName("app-release-universal.apk"))
        assertEquals("20.7 MB", formatApkSize(21_743_368))
        assertEquals(
            "2026-12-08 02:24",
            formatPublishedTimestamp("2026-12-07T18:24:19Z", ZoneId.of("Asia/Shanghai"))
        )
        assertEquals(
            "2026-12-08 17:15",
            formatPublishedTimestamp("2026-12-08T10:15:30+02:00", ZoneId.of("Asia/Tokyo"))
        )
        assertEquals(
            "2026-12-07 13:24",
            formatPublishedTimestamp("2026-12-07T18:24:19Z", ZoneId.of("America/New_York"))
        )
        assertEquals("2026-12-08", formatPublishedTimestamp("2026-12-08", ZoneId.of("Asia/Shanghai")))
        assertNull(formatPublishedTimestamp("   "))
        for (source in UpdateSource.entries) {
            assertTrue(updateSourceLabelRes(source) != 0)
        }
    }
}
