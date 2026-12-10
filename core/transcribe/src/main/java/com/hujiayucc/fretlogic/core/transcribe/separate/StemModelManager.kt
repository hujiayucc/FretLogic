package com.hujiayucc.fretlogic.core.transcribe.separate

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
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
    val installedAtMs: Long,
    val sourceKey: String? = null
)

class StemModelManager(
    private val modelsDir: File
) {
    private companion object {
        val modelWrites = Mutex()
        val contentRange = Regex("""bytes (\d+)-(\d+)/(\d+)""")
    }

    @Serializable
    private data class PartialDownload(val sourceKey: String, val etag: String? = null)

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

    suspend fun clearModel(desc: StemModelDescriptor): Boolean = withContext(Dispatchers.IO) {
        modelWrites.withLock { clear(modelFile(desc)) }
    }

    suspend fun clearDefaultModel(): Boolean = withContext(Dispatchers.IO) {
        modelWrites.withLock { clear(defaultModelFile()) }
    }

    private fun clear(file: File): Boolean {
        discardPartial(file)
        if (installedMetadata()?.fileName == file.name) metadataFile().delete()
        return file.delete()
    }

    suspend fun importLocalModel(
        input: InputStream,
        fileName: String = StemModelDescriptor.DEFAULT_MODEL_FILE_NAME,
        id: String = "htdemucs_6s_local",
        version: String = "local"
    ): File = input.use { source ->
        withContext(Dispatchers.IO) {
            modelWrites.withLock {
                modelsDir.mkdirs()
                val finalFile = File(modelsDir, fileName)
                val temporary = File.createTempFile("import-", ".onnx", modelsDir)
                try {
                    temporary.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = source.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                    check(temporary.length() > 0L) { "Imported model file is empty" }
                    val hash = computeSha256(temporary)
                    currentCoroutineContext().ensureActive()
                    replace(temporary, finalFile)
                    discardPartial(finalFile)
                    writeMetadata(InstalledStemModelInfo(id, version, fileName, hash, finalFile.length(), System.currentTimeMillis()))
                    finalFile
                } finally {
                    temporary.delete()
                }
            }
        }
    }

    suspend fun downloadAndVerify(
        desc: StemModelDescriptor,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        modelWrites.withLock { download(desc, onProgress) }
    }

    private suspend fun download(desc: StemModelDescriptor, onProgress: (Long, Long) -> Unit): File {
        modelsDir.mkdirs()
        val finalFile = modelFile(desc)
        val expectedHash = desc.expectedSha256.trim().lowercase()
        require(expectedHash.isEmpty() || Regex("^[0-9a-f]{64}$").matches(expectedHash)) {
            "Expected SHA-256 must contain 64 hexadecimal characters"
        }
        require(URL(desc.downloadUrl).protocol in setOf("http", "https")) {
            "Model download URL must use HTTP or HTTPS"
        }
        val sourceKey = sha256(listOf(desc.downloadUrl, desc.id, desc.version, expectedHash, desc.expectedBytes).joinToString("\n").toByteArray())
        val meta = installedMetadata()
        val knownHash = expectedHash.ifEmpty { meta?.takeIf { it.fileName == desc.fileName && it.sourceKey == sourceKey }?.sha256.orEmpty() }
        if (knownHash.isNotEmpty() && finalFile.isFile && validLength(finalFile, desc.expectedBytes) &&
            computeSha256(finalFile) == knownHash
        ) {
            onProgress(finalFile.length(), finalFile.length())
            writeMetadata(InstalledStemModelInfo(desc.id, desc.version, desc.fileName, knownHash, finalFile.length(),
                meta?.installedAtMs ?: System.currentTimeMillis(), sourceKey))
            return finalFile
        }

        val part = partialFile(finalFile)
        val info = partialInfo(finalFile)
        val partial = runCatching { metaJson.decodeFromString<PartialDownload>(info.readText()) }.getOrNull()
        val resume = partial?.sourceKey == sourceKey && (expectedHash.isNotEmpty() || partial.etag != null)
        if (!resume) discardPartial(finalFile)

        var offset = part.length()
        val connection = openDownload(desc.downloadUrl, offset, partial?.etag)
        try {
            if (connection.responseCode == 416 && offset > 0) {
                if (knownHash.isNotEmpty() && validLength(part, desc.expectedBytes) && computeSha256(part) == knownHash) {
                    onProgress(offset, offset)
                    return installDownload(desc, part, finalFile, sourceKey, knownHash)
                }
                discardPartial(finalFile)
                offset = 0
            } else {
                readDownload(connection, part, info, sourceKey, offset, desc.expectedBytes, partial?.etag, onProgress)
                return installDownload(desc, part, finalFile, sourceKey, knownHash)
            }
        } finally {
            connection.disconnect()
        }

        val full = openDownload(desc.downloadUrl, offset, null)
        try {
            readDownload(full, part, info, sourceKey, offset, desc.expectedBytes, null, onProgress)
        } finally {
            full.disconnect()
        }
        return installDownload(desc, part, finalFile, sourceKey, knownHash)
    }

    private suspend fun openDownload(url: String, offset: Long, etag: String?): HttpURLConnection {
        var currentUrl = URL(url)
        repeat(6) {
            currentCoroutineContext().ensureActive()
            val connection = (currentUrl.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0) {
                    setRequestProperty("Range", "bytes=$offset-")
                    if (etag != null) setRequestProperty("If-Range", etag)
                }
            }
            try {
                if (connection.responseCode !in setOf(301, 302, 303, 307, 308)) return connection
                val location = connection.getHeaderField("Location")
                check(!location.isNullOrBlank()) { "Model redirect has no destination" }
                val next = URL(currentUrl, location)
                check(next.protocol in setOf("http", "https") && (currentUrl.protocol != "https" || next.protocol == "https")) {
                    "Unsupported model download redirect"
                }
                currentUrl = next
            } catch (failure: Exception) {
                connection.disconnect()
                throw failure
            }
            connection.disconnect()
        }
        error("Too many model download redirects")
    }

    private suspend fun readDownload(
        connection: HttpURLConnection,
        part: File,
        info: File,
        sourceKey: String,
        offset: Long,
        expectedBytes: Long,
        previousEtag: String?,
        onProgress: (Long, Long) -> Unit
    ) {
        val code = connection.responseCode
        val headerLength = connection.contentLengthLong
        val etag = connection.getHeaderField("ETag")?.takeIf { it.startsWith('"') && it.endsWith('"') }
        val start: Long
        val total: Long
        when (code) {
            HttpURLConnection.HTTP_OK -> {
                start = 0
                total = if (headerLength >= 0) headerLength else expectedBytes
            }
            HttpURLConnection.HTTP_PARTIAL -> {
                val range = contentRange.matchEntire(connection.getHeaderField("Content-Range").orEmpty())
                check(offset > 0 && range != null) { "Invalid model download Content-Range" }
                val (first, last, size) = range.destructured
                start = first.toLong()
                val end = last.toLong()
                total = size.toLong()
                check(start == offset && end >= start && end == total - 1 &&
                    (headerLength < 0 || headerLength == total - start) &&
                    (previousEtag == null || previousEtag == etag)
                ) { "Invalid model download byte range" }
            }
            else -> error("Model download failed with HTTP $code")
        }
        check(expectedBytes <= 0 || total == expectedBytes) { "Model download length mismatch" }

        RandomAccessFile(part, "rw").use { file ->
            if (start == 0L) file.setLength(0L)
            info.writeText(metaJson.encodeToString(PartialDownload(sourceKey, etag ?: previousEtag.takeIf { start > 0 })))
            file.seek(start)
            connection.inputStream.use { input ->
                val buffer = ByteArray(64 * 1024)
                var downloaded = start
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    check(total <= 0 || count <= total - downloaded) { "Model download exceeds expected length" }
                    file.write(buffer, 0, count)
                    downloaded += count
                    onProgress(downloaded, total.takeIf { it > 0 } ?: -1)
                }
                check(total <= 0 || downloaded == total) { "Incomplete model download" }
            }
        }
    }

    private suspend fun installDownload(
        desc: StemModelDescriptor, part: File, finalFile: File, sourceKey: String, expectedHash: String
    ): File {
        check(validLength(part, desc.expectedBytes)) { "Downloaded model length mismatch" }
        val hash = computeSha256(part)
        if (expectedHash.isNotEmpty() && hash != expectedHash) {
            discardPartial(finalFile)
            error("SHA-256 mismatch for ${desc.fileName}")
        }
        currentCoroutineContext().ensureActive()
        replace(part, finalFile)
        partialInfo(finalFile).delete()
        writeMetadata(InstalledStemModelInfo(desc.id, desc.version, desc.fileName, hash,
            finalFile.length(), System.currentTimeMillis(), sourceKey))
        return finalFile
    }

    private fun validLength(file: File, expected: Long): Boolean =
        file.length() > 0 && (expected <= 0 || expected == file.length())

    private fun partialFile(file: File) = File(modelsDir, "${file.name}.part")

    private fun partialInfo(file: File) = File(modelsDir, "${file.name}.part.json")

    private fun discardPartial(file: File) {
        partialInfo(file).delete()
        partialFile(file).delete()
    }

    private fun replace(source: File, destination: File) {
        Files.move(source.toPath(), destination.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    private fun writeMetadata(info: InstalledStemModelInfo) {
        val temporary = File.createTempFile("metadata-", ".json", modelsDir)
        try {
            temporary.writeText(metaJson.encodeToString(info))
            replace(temporary, metadataFile())
        } finally {
            temporary.delete()
        }
    }

    private suspend fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHex()
    }

    private fun sha256(data: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(data).toHex()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
