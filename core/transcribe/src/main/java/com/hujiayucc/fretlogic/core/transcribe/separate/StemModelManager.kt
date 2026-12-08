package com.hujiayucc.fretlogic.core.transcribe.separate

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class StemModelDescriptor(
    val id: String = "htdemucs_6s_int8_v1",
    val version: String = "1.0.0",
    val fileName: String = DEFAULT_MODEL_FILE_NAME,
    val downloadUrl: String,
    val expectedSha256: String = "",
    val expectedBytes: Long = 0L
) {
    companion object {
        const val DEFAULT_MODEL_FILE_NAME = "htdemucs_6s_qint8.onnx"
        const val OFFICIAL_MODEL_TAG = "models-htdemucs-v1"
        const val OFFICIAL_GITHUB_URL =
            "https://github.com/hujiayucc/FretLogic/releases/download/$OFFICIAL_MODEL_TAG/$DEFAULT_MODEL_FILE_NAME"
        const val OFFICIAL_OSS_URL =
            "https://hujiayucc1.oss-cn-shenzhen.aliyuncs.com/fretlogic/models/$DEFAULT_MODEL_FILE_NAME"
        const val OFFICIAL_MODEL_SHA256 =
            "7d91cb73ef96674758f53001068ff40cdd2eba2e748c39cecd6973b3c611642c"
        const val OFFICIAL_MODEL_BYTES = 200_054_434L
    }
}

@Serializable
data class InstalledStemModelInfo(
    val id: String,
    val version: String,
    val fileName: String,
    val sha256: String,
    val sizeBytes: Long,
    val installedAtMs: Long
)

class StemModelManager(
    private val modelsDir: File
) {
    private val metaJson = Json { ignoreUnknownKeys = true }
    private fun metadataFile(): File = File(modelsDir, "installed_model_meta.json")

    fun installedMetadata(): InstalledStemModelInfo? {
        val f = metadataFile()
        if (!f.isFile) return null
        return runCatching { metaJson.decodeFromString<InstalledStemModelInfo>(f.readText()) }.getOrNull()
    }

    fun needsUpgrade(desc: StemModelDescriptor): Boolean {
        if (!isInstalled(desc)) return true
        val meta = installedMetadata() ?: return true
        if (meta.id != desc.id || meta.version != desc.version) return true
        if (desc.expectedSha256.isNotBlank() && !meta.sha256.equals(desc.expectedSha256.trim(), ignoreCase = true)) {
            return true
        }
        return false
    }
    fun defaultModelFile(): File = File(modelsDir, StemModelDescriptor.DEFAULT_MODEL_FILE_NAME)

    fun modelFile(desc: StemModelDescriptor): File = File(modelsDir, desc.fileName)

    fun isDefaultModelInstalled(): Boolean {
        val f = defaultModelFile()
        return f.isFile && f.length() > 0L
    }

    fun isInstalled(desc: StemModelDescriptor): Boolean {
        val f = modelFile(desc)
        return f.isFile && f.length() > 0L
    }

    fun installedSizeBytes(desc: StemModelDescriptor): Long =
        modelFile(desc).takeIf(File::isFile)?.length() ?: 0L

    fun installedDefaultSizeBytes(): Long =
        defaultModelFile().takeIf(File::isFile)?.length() ?: 0L

    fun clearModel(desc: StemModelDescriptor): Boolean {
        val part = File(modelsDir, "${desc.fileName}.part")
        part.delete()
        metadataFile().delete()
        return modelFile(desc).delete()
    }

    fun clearDefaultModel(): Boolean {
        val part = File(modelsDir, "${StemModelDescriptor.DEFAULT_MODEL_FILE_NAME}.part")
        part.delete()
        metadataFile().delete()
        return defaultModelFile().delete()
    }

    suspend fun importLocalModel(
        input: InputStream,
        fileName: String = StemModelDescriptor.DEFAULT_MODEL_FILE_NAME,
        id: String = "htdemucs_6s_local",
        version: String = "local"
    ): File = withContext(Dispatchers.IO) {
        modelsDir.mkdirs()
        val finalFile = File(modelsDir, fileName)
        val partFile = File(modelsDir, "$fileName.part")
        try {
            input.use { src ->
                partFile.outputStream().use { dst ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = src.read(buf)
                        if (n < 0) break
                        dst.write(buf, 0, n)
                    }
                }
            }
            check(partFile.length() > 0L) { "Imported model file is empty" }
            if (finalFile.exists()) finalFile.delete()
            check(partFile.renameTo(finalFile)) { "Failed to store imported model file" }
            writeMetadata(
                InstalledStemModelInfo(
                    id = id,
                    version = version,
                    fileName = fileName,
                    sha256 = computeSha256(finalFile),
                    sizeBytes = finalFile.length(),
                    installedAtMs = System.currentTimeMillis()
                )
            )
            finalFile
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        }
    }

    suspend fun downloadAndVerify(
        desc: StemModelDescriptor,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        modelsDir.mkdirs()
        val finalFile = modelFile(desc)
        val hasExpectedHash = desc.expectedSha256.isNotBlank()
        if (finalFile.isFile && finalFile.length() > 0L && (!hasExpectedHash || verifySha256(finalFile, desc.expectedSha256))) {
            onProgress(finalFile.length(), finalFile.length())
            return@withContext finalFile
        }

        val partFile = File(modelsDir, "${desc.fileName}.part")
        var existingBytes = if (partFile.isFile) partFile.length() else 0L

        var currentUrl = URL(desc.downloadUrl)
        var conn: HttpURLConnection? = null
        var code = -1
        var redirects = 0
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                val attempt = (currentUrl.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = false
                    if (existingBytes > 0L) {
                        setRequestProperty("Range", "bytes=$existingBytes-")
                    }
                }
                val responseCode = attempt.responseCode
                if (responseCode in setOf(301, 302, 303, 307, 308)) {
                    val location = attempt.getHeaderField("Location")
                    attempt.disconnect()
                    check(!location.isNullOrBlank()) { "Redirect response $responseCode missing Location header" }
                    check(redirects < 5) { "Too many redirects while downloading ${desc.fileName}" }
                    val nextUrl = URL(currentUrl, location)
                    if (currentUrl.protocol.equals("https", ignoreCase = true) &&
                        !nextUrl.protocol.equals("https", ignoreCase = true)
                    ) {
                        error("Refusing insecure redirect from HTTPS to ${nextUrl.protocol}")
                    }
                    currentUrl = nextUrl
                    redirects++
                    continue
                }
                conn = attempt
                code = responseCode
                break
            }

            val activeConn = checkNotNull(conn)
            val resumeSupported = code == HttpURLConnection.HTTP_PARTIAL
            if (!resumeSupported) {
                existingBytes = 0L
                if (code !in 200..299) {
                    error("Model download failed with HTTP $code")
                }
            }

            val contentLen = activeConn.contentLengthLong
            val totalBytes = when {
                contentLen > 0L -> existingBytes + contentLen
                desc.expectedBytes > 0L -> desc.expectedBytes
                else -> -1L
            }

            RandomAccessFile(partFile, "rw").use { raf ->
                raf.seek(existingBytes)
                activeConn.inputStream.use { input ->
                    val buf = ByteArray(64 * 1024)
                    var downloaded = existingBytes
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buf)
                        if (read < 0) break
                        raf.write(buf, 0, read)
                        downloaded += read
                        onProgress(downloaded, totalBytes)
                    }
                }
            }
        } finally {
            conn?.disconnect()
        }

        check(partFile.length() > 0L) { "Downloaded model is empty" }
        if (hasExpectedHash && !verifySha256(partFile, desc.expectedSha256)) {
            partFile.delete()
            error("SHA-256 mismatch for ${desc.fileName}")
        }
        if (finalFile.exists()) finalFile.delete()
        check(partFile.renameTo(finalFile)) { "Failed to commit downloaded model file" }
        writeMetadata(
            InstalledStemModelInfo(
                id = desc.id,
                version = desc.version,
                fileName = desc.fileName,
                sha256 = computeSha256(finalFile),
                sizeBytes = finalFile.length(),
                installedAtMs = System.currentTimeMillis()
            )
        )
        finalFile
    }

    private fun writeMetadata(info: InstalledStemModelInfo) {
        try {
            metadataFile().writeText(metaJson.encodeToString(info))
        } catch (_: Exception) {}
    }

    private fun computeSha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun verifySha256(file: File, expectedHex: String): Boolean =
        computeSha256(file).equals(expectedHex.trim(), ignoreCase = true)
}
