package com.hujiayucc.fretlogic.data

import android.os.Build
import com.hujiayucc.fretlogic.BuildConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
enum class UpdateSource { WEBSITE, GITHUB }

internal data class UpdateAsset(
    val arch: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String? = null,
    val githubUrl: String? = null,
    val ossUrl: String? = null,
    val recommended: Boolean = false
)

internal data class AppUpdateInfo(
    val source: UpdateSource,
    val versionName: String,
    val versionCode: Int?,
    val tag: String,
    val publishedAt: String?,
    val certSha256: String?,
    val releasePageUrl: String,
    val releaseNotes: String? = null,
    val files: List<UpdateAsset> = emptyList()
)

internal data class AppUpdateCheckResult(
    val info: AppUpdateInfo,
    val updateAvailable: Boolean,
    val preferredAsset: UpdateAsset?
)

internal object AppUpdateEndpoints {
    const val WEBSITE_MANIFEST_URL = "https://fretlogic.hujiayucc.cn/latest.json"
    const val WEBSITE_HOME_URL = "https://fretlogic.hujiayucc.cn/"
    const val GITHUB_LATEST_RELEASE_API_URL = "https://api.github.com/repos/hujiayucc/FretLogic/releases/latest"
    const val GITHUB_PAGES_MANIFEST_URL = "https://hujiayucc.github.io/FretLogic/latest.json"
    const val GITHUB_RELEASES_PAGE_URL = "https://github.com/hujiayucc/FretLogic/releases"
    const val GITHUB_RELEASE_TAG_BASE_URL = "https://github.com/hujiayucc/FretLogic/releases/tag/"
}

private const val MAX_UPDATE_RESPONSE_BYTES = 1024 * 1024
private val TAG_VERSION_PATTERN = Regex("^([1-9][0-9]*)-v?([0-9]+(?:\\.[0-9]+)*.*)$")
private val X86_FILE_PATTERN = Regex("(^|[^0-9a-z])x86([^0-9a-z_]|$)")

internal class AppUpdateChecker(
    private val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    private val currentVersionName: String = BuildConfig.VERSION_NAME,
    private val supportedAbis: List<String> = Build.SUPPORTED_ABIS.toList(),
    private val preferredLocaleTag: String = Locale.getDefault().toLanguageTag(),
    private val websiteManifestUrl: String = AppUpdateEndpoints.WEBSITE_MANIFEST_URL,
    private val githubReleaseApiUrl: String = AppUpdateEndpoints.GITHUB_LATEST_RELEASE_API_URL,
    private val githubPagesManifestUrl: String = AppUpdateEndpoints.GITHUB_PAGES_MANIFEST_URL,
    private val fetchUrl: (url: String, acceptHeader: String) -> HttpResponsePayload = ::defaultHttpGet
) {
    internal data class HttpResponsePayload(val statusCode: Int, val body: String)

    fun checkForUpdate(source: UpdateSource): AppUpdateCheckResult {
        val info = when (source) {
            UpdateSource.WEBSITE -> {
                val reply = fetchUrl(websiteManifestUrl, "application/json")
                if (reply.statusCode !in 200..299) {
                    throw IOException("HTTP ${reply.statusCode}")
                }
                parseWebsiteManifest(
                    body = reply.body,
                    source = source,
                    fallbackReleasePage = AppUpdateEndpoints.WEBSITE_HOME_URL,
                    preferredLocaleTag = preferredLocaleTag
                )
            }
            UpdateSource.GITHUB -> fetchGitHubUpdateInfo()
        }
        val available = isUpdateAvailable(
            currentVersionCode = currentVersionCode,
            currentVersionName = currentVersionName,
            remoteVersionCode = info.versionCode,
            remoteVersionName = info.versionName
        )
        val preferredAsset = selectBestAsset(info.files, supportedAbis)
        return AppUpdateCheckResult(info = info, updateAvailable = available, preferredAsset = preferredAsset)
    }

    private fun fetchGitHubUpdateInfo(): AppUpdateInfo {
        val apiReply = runCatching {
            fetchUrl(githubReleaseApiUrl, "application/vnd.github+json")
        }
        apiReply.getOrNull()?.let { reply ->
            if (reply.statusCode in 200..299) {
                return parseGitHubLatestRelease(reply.body, preferredLocaleTag)
            }
            if (reply.statusCode != 403 && reply.statusCode != 429) {
                throw IOException("HTTP ${reply.statusCode}")
            }
            // Fall back to GitHub Pages manifest if GitHub REST API is rate-limited on shared networks.
            val pagesReply = fetchUrl(githubPagesManifestUrl, "application/json")
            if (pagesReply.statusCode in 200..299) {
                return parseWebsiteManifest(
                    body = pagesReply.body,
                    source = UpdateSource.GITHUB,
                    fallbackReleasePage = AppUpdateEndpoints.GITHUB_RELEASES_PAGE_URL,
                    preferredLocaleTag = preferredLocaleTag
                )
            }
            throw IOException("HTTP ${reply.statusCode}")
        }
        throw apiReply.exceptionOrNull() ?: IOException("GitHub update check failed")
    }

    companion object {
        private fun defaultHttpGet(url: String, acceptHeader: String): HttpResponsePayload {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("Accept", acceptHeader)
                connection.setRequestProperty("Cache-Control", "no-cache")
                connection.setRequestProperty(
                    "User-Agent",
                    "FretLogic/${BuildConfig.VERSION_NAME} (Android)"
                )
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.use { readBoundedUtf8(it) }.orEmpty()
                return HttpResponsePayload(status, body)
            } finally {
                connection.disconnect()
            }
        }

        private fun readBoundedUtf8(input: java.io.InputStream): String {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > MAX_UPDATE_RESPONSE_BYTES) {
                    throw IOException("Update response is too large")
                }
                output.write(buffer, 0, count)
            }
            return output.toString(Charsets.UTF_8.name())
        }
    }
}

internal fun parseWebsiteManifest(
    body: String,
    source: UpdateSource,
    fallbackReleasePage: String,
    preferredLocaleTag: String = "en"
): AppUpdateInfo {
    val root = parseJsonObject(body)
    val tag = root.stringOrNull("tag").orEmpty()
    val parsedTag = parseReleaseTag(tag)
    val version = root.stringOrNull("version")?.removePrefix("v")?.takeIf(String::isNotEmpty)
        ?: parsedTag.versionName
        ?: throw IOException("Manifest is missing version")
    val versionCode = (root["versionCode"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }
        ?: parsedTag.versionCode
    val effectiveTag = tag.ifEmpty { version }
    val githubBase = root.stringOrNull("githubBase")?.let(::sanitizeHttpsBaseUrl)
    val ossBase = root.stringOrNull("ossBase")?.let(::sanitizeHttpsBaseUrl)
    val filesArray = root["files"] as? JsonArray ?: JsonArray(emptyList())
    val assets = filesArray.mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        val fileName = obj.stringOrNull("file") ?: return@mapNotNull null
        if (!fileName.endsWith(".apk", ignoreCase = true) || "/" in fileName || "\\" in fileName) {
            return@mapNotNull null
        }
        val arch = obj.stringOrNull("arch") ?: inferArchFromFileName(fileName)
        val size = (obj["size"] as? JsonPrimitive)?.longOrNull ?: 0L
        val sha256 = obj.stringOrNull("sha256")
        val recommended = (obj["recommended"] as? JsonPrimitive)?.booleanOrNull ?: false
        UpdateAsset(
            arch = arch,
            fileName = fileName,
            sizeBytes = size,
            sha256 = sha256,
            githubUrl = githubBase?.let { sanitizeHttpsUrl(it + fileName) },
            ossUrl = ossBase?.let { sanitizeHttpsUrl(it + fileName) },
            recommended = recommended
        )
    }
    val releasePageUrl = if (source == UpdateSource.GITHUB) {
        if (tag.isNotEmpty()) AppUpdateEndpoints.GITHUB_RELEASE_TAG_BASE_URL + tag else fallbackReleasePage
    } else {
        fallbackReleasePage
    }
    return AppUpdateInfo(
        source = source,
        versionName = version,
        versionCode = versionCode,
        tag = effectiveTag,
        publishedAt = root.stringOrNull("publishedAt"),
        certSha256 = root.stringOrNull("certSha256"),
        releasePageUrl = releasePageUrl,
        releaseNotes = resolveManifestReleaseNotes(root, preferredLocaleTag),
        files = assets
    )
}

internal fun parseGitHubLatestRelease(
    body: String,
    preferredLocaleTag: String = "en"
): AppUpdateInfo {
    val root = parseJsonObject(body)
    val tag = root.stringOrNull("tag_name")
        ?: throw IOException("GitHub release is missing tag_name")
    val parsedTag = parseReleaseTag(tag)
    val releaseName = root.stringOrNull("name")?.removePrefix("v")?.takeIf(String::isNotEmpty)
    val version = parsedTag.versionName ?: releaseName ?: tag.removePrefix("v")
    val assetsArray = root["assets"] as? JsonArray ?: JsonArray(emptyList())
    val assets = assetsArray.mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        val fileName = obj.stringOrNull("name") ?: return@mapNotNull null
        if (!fileName.endsWith(".apk", ignoreCase = true)) return@mapNotNull null
        val downloadUrl = obj.stringOrNull("browser_download_url")?.let(::sanitizeHttpsUrl)
            ?: return@mapNotNull null
        val arch = inferArchFromFileName(fileName)
        val size = (obj["size"] as? JsonPrimitive)?.longOrNull ?: 0L
        UpdateAsset(
            arch = arch,
            fileName = fileName,
            sizeBytes = size,
            sha256 = null,
            githubUrl = downloadUrl,
            ossUrl = null,
            recommended = arch == "arm64-v8a"
        )
    }
    val htmlUrl = root.stringOrNull("html_url")?.let(::sanitizeHttpsUrl)
        ?: (AppUpdateEndpoints.GITHUB_RELEASE_TAG_BASE_URL + tag)
    return AppUpdateInfo(
        source = UpdateSource.GITHUB,
        versionName = version,
        versionCode = parsedTag.versionCode,
        tag = tag,
        publishedAt = root.stringOrNull("published_at"),
        certSha256 = null,
        releasePageUrl = htmlUrl,
        releaseNotes = extractChangelogSection(root.stringOrNull("body"), preferredLocaleTag),
        files = assets
    )
}

private const val LEGACY_CHANGELOG_BEGIN_MARKER = "<!-- fretlogic:changelog:begin -->"
private const val LEGACY_CHANGELOG_END_MARKER = "<!-- fretlogic:changelog:end -->"

internal fun normalizeReleaseNotesLocale(localeTag: String?): String {
    val normalized = localeTag?.trim()?.replace('_', '-')?.lowercase(Locale.ROOT).orEmpty()
    return when {
        normalized.startsWith("zh-hant") ||
            normalized.startsWith("zh-tw") ||
            normalized.startsWith("zh-hk") ||
            normalized.startsWith("zh-mo") ||
            (normalized.startsWith("zh") && normalized.contains("hant")) -> "zh-Hant"
        normalized.startsWith("zh") -> "zh-Hans"
        normalized.startsWith("ja") -> "ja"
        normalized.startsWith("es") -> "es"
        normalized.startsWith("ko") -> "ko"
        else -> "en"
    }
}

private fun resolveManifestReleaseNotes(root: JsonObject, preferredLocaleTag: String): String? {
    val i18n = root["releaseNotesI18n"] as? JsonObject
    if (i18n != null) {
        val canonical = normalizeReleaseNotesLocale(preferredLocaleTag)
        i18n.stringOrNull(canonical)?.takeIf(String::isNotBlank)?.let { return it }
        if (canonical != "en") {
            i18n.stringOrNull("en")?.takeIf(String::isNotBlank)?.let { return it }
        }
        i18n.keys.firstNotNullOfOrNull { key ->
            i18n.stringOrNull(key)?.takeIf(String::isNotBlank)
        }?.let { return it }
    }
    return root.stringOrNull("releaseNotes")?.takeIf(String::isNotBlank)
}

private fun extractBetweenMarkers(raw: String, beginMarker: String, endMarker: String): String? {
    val beginIdx = raw.indexOf(beginMarker)
    if (beginIdx < 0) return null
    val contentStart = beginIdx + beginMarker.length
    val endIdx = raw.indexOf(endMarker, contentStart)
    if (endIdx < contentStart) return null
    return raw.substring(contentStart, endIdx).trim().takeIf(String::isNotEmpty)
}

internal fun extractChangelogSection(raw: String?, preferredLocaleTag: String = "en"): String? {
    if (raw.isNullOrBlank()) return null
    val canonical = normalizeReleaseNotesLocale(preferredLocaleTag)
    extractBetweenMarkers(
        raw = raw,
        beginMarker = "<!-- fretlogic:changelog:$canonical:begin -->",
        endMarker = "<!-- fretlogic:changelog:$canonical:end -->"
    )?.let { return it }
    if (canonical != "en") {
        extractBetweenMarkers(
            raw = raw,
            beginMarker = "<!-- fretlogic:changelog:en:begin -->",
            endMarker = "<!-- fretlogic:changelog:en:end -->"
        )?.let { return it }
    }
    extractBetweenMarkers(
        raw = raw,
        beginMarker = LEGACY_CHANGELOG_BEGIN_MARKER,
        endMarker = LEGACY_CHANGELOG_END_MARKER
    )?.let { return it }
    return raw.trim().takeIf(String::isNotEmpty)
}

internal data class ParsedReleaseTag(val versionCode: Int?, val versionName: String?)

internal fun parseReleaseTag(tag: String): ParsedReleaseTag {
    val trimmed = tag.trim()
    if (trimmed.isEmpty()) return ParsedReleaseTag(null, null)
    TAG_VERSION_PATTERN.matchEntire(trimmed)?.let { match ->
        val code = match.groupValues[1].toIntOrNull()
        val version = match.groupValues[2].ifEmpty { null }
        return ParsedReleaseTag(code, version)
    }
    val cleaned = trimmed.removePrefix("v").removePrefix("V")
    return ParsedReleaseTag(null, cleaned.ifEmpty { null })
}

internal fun isUpdateAvailable(
    currentVersionCode: Int,
    currentVersionName: String,
    remoteVersionCode: Int?,
    remoteVersionName: String
): Boolean {
    val semverCmp = compareVersions(remoteVersionName, currentVersionName)
    if (semverCmp != null) {
        if (semverCmp != 0) return semverCmp > 0
        return remoteVersionCode != null && remoteVersionCode > currentVersionCode
    }
    return remoteVersionCode != null && remoteVersionCode > currentVersionCode
}

internal fun compareVersions(candidate: String, baseline: String): Int? {
    val a = parseSemVer(candidate) ?: return null
    val b = parseSemVer(baseline) ?: return null
    val maxLen = maxOf(a.numbers.size, b.numbers.size)
    for (i in 0 until maxLen) {
        val av = a.numbers.getOrElse(i) { 0 }
        val bv = b.numbers.getOrElse(i) { 0 }
        if (av != bv) return av.compareTo(bv)
    }
    return when {
        a.preRelease == b.preRelease -> 0
        a.preRelease == null -> 1
        b.preRelease == null -> -1
        else -> comparePreRelease(a.preRelease, b.preRelease)
    }
}

private data class SemVerParts(val numbers: List<Int>, val preRelease: String?)

private fun parseSemVer(raw: String): SemVerParts? {
    val cleaned = raw.trim().removePrefix("v").removePrefix("V")
    if (cleaned.isEmpty()) return null
    val withoutMeta = cleaned.substringBefore('+')
    val dashIndex = withoutMeta.indexOf('-')
    val core = if (dashIndex >= 0) withoutMeta.substring(0, dashIndex) else withoutMeta
    val pre = if (dashIndex >= 0) withoutMeta.substring(dashIndex + 1).ifEmpty { null } else null
    val parts = core.split('.').map { it.toIntOrNull() ?: return null }
    if (parts.isEmpty()) return null
    return SemVerParts(parts, pre)
}

private fun comparePreRelease(a: String, b: String): Int {
    val ap = a.split('.')
    val bp = b.split('.')
    val len = maxOf(ap.size, bp.size)
    for (i in 0 until len) {
        val ai = ap.getOrNull(i) ?: return -1
        val bi = bp.getOrNull(i) ?: return 1
        val an = ai.toIntOrNull()
        val bn = bi.toIntOrNull()
        val cmp = when {
            an != null && bn != null -> an.compareTo(bn)
            an != null -> -1
            bn != null -> 1
            else -> ai.compareTo(bi)
        }
        if (cmp != 0) return cmp
    }
    return 0
}

internal fun selectBestAsset(files: List<UpdateAsset>, supportedAbis: List<String>): UpdateAsset? {
    if (files.isEmpty()) return null
    for (abi in supportedAbis) {
        files.firstOrNull { it.arch.equals(abi, ignoreCase = true) }?.let { return it }
    }
    files.firstOrNull { it.arch.equals("universal", ignoreCase = true) }?.let { return it }
    files.firstOrNull { it.recommended }?.let { return it }
    return files.first()
}

internal fun inferArchFromFileName(name: String): String {
    val lower = name.lowercase(Locale.ROOT)
    return when {
        "arm64-v8a" in lower -> "arm64-v8a"
        "armeabi-v7a" in lower -> "armeabi-v7a"
        "x86_64" in lower -> "x86_64"
        X86_FILE_PATTERN.containsMatchIn(lower) -> "x86"
        "universal" in lower -> "universal"
        else -> "apk"
    }
}

internal fun formatApkSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}

private val LOCAL_TIMESTAMP_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)

internal fun formatPublishedTimestamp(
    raw: String?,
    zoneId: ZoneId = ZoneId.systemDefault()
): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val instant = runCatching { OffsetDateTime.parse(trimmed).toInstant() }
        .recoverCatching { Instant.parse(trimmed) }
        .getOrNull()
    if (instant != null) {
        return LOCAL_TIMESTAMP_FORMATTER.format(instant.atZone(zoneId))
    }
    return if (trimmed.length >= 10) trimmed.substring(0, 10) else trimmed
}

private fun parseJsonObject(body: String): JsonObject = try {
    Json.parseToJsonElement(body).jsonObject
} catch (failure: SerializationException) {
    throw IOException("Invalid update JSON", failure)
} catch (failure: IllegalArgumentException) {
    throw IOException("Invalid update JSON object", failure)
}

private fun JsonObject.stringOrNull(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)

private fun sanitizeHttpsUrl(raw: String): String? {
    val trimmed = raw.trim()
    return if (trimmed.startsWith("https://", ignoreCase = true)) trimmed else null
}

private fun sanitizeHttpsBaseUrl(raw: String): String? {
    val clean = sanitizeHttpsUrl(raw) ?: return null
    return if (clean.endsWith("/")) clean else "$clean/"
}
