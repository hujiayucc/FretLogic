package com.hujiayucc.fretlogic.core.transcribe.separate

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class StemModelDescriptor(
    val id: String = "htdemucs_6s_int8_v1",
    val fileName: String = "htdemucs_6s_qint8.onnx",
    val downloadUrl: String,
    val expectedSha256: String,
    val expectedBytes: Long
)

class StemModelManager(
    private val modelsDir: File
) {
    fun modelFile(desc: StemModelDescriptor): File = File(modelsDir, desc.fileName)

    fun isInstalled(desc: StemModelDescriptor): Boolean {
        val f = modelFile(desc)
        return f.isFile && f.length() > 0L
    }

    fun installedSizeBytes(desc: StemModelDescriptor): Long =
        modelFile(desc).takeIf(File::isFile)?.length() ?: 0L

    fun clearModel(desc: StemModelDescriptor): Boolean {
        val part = File(modelsDir, "${desc.fileName}.part")
        part.delete()
        return modelFile(desc).delete()
    }

    suspend fun downloadAndVerify(
        desc: StemModelDescriptor,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        modelsDir.mkdirs()
        val finalFile = modelFile(desc)
        if (finalFile.isFile && verifySha256(finalFile, desc.expectedSha256)) {
            onProgress(finalFile.length(), finalFile.length())
            return@withContext finalFile
        }

        val partFile = File(modelsDir, "${desc.fileName}.part")
        var existingBytes = if (partFile.isFile) partFile.length() else 0L

        val conn = (URL(desc.downloadUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            if (existingBytes > 0L) {
                setRequestProperty("Range", "bytes=$existingBytes-")
            }
        }

        try {
            val code = conn.responseCode
            val resumeSupported = code == HttpURLConnection.HTTP_PARTIAL
            if (!resumeSupported) {
                existingBytes = 0L
                if (code !in 200..299) {
                    error("Model download failed with HTTP $code")
                }
            }

            val contentLen = conn.contentLengthLong
            val totalBytes = when {
                contentLen > 0L -> existingBytes + contentLen
                desc.expectedBytes > 0L -> desc.expectedBytes
                else -> -1L
            }

            RandomAccessFile(partFile, "rw").use { raf ->
                raf.seek(existingBytes)
                conn.inputStream.use { input ->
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
            conn.disconnect()
        }

        if (!verifySha256(partFile, desc.expectedSha256)) {
            partFile.delete()
            error("SHA-256 mismatch for ${desc.fileName}")
        }
        if (finalFile.exists()) finalFile.delete()
        check(partFile.renameTo(finalFile)) { "Failed to commit downloaded model file" }
        finalFile
    }

    private fun verifySha256(file: File, expectedHex: String): Boolean {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                md.update(buf, 0, read)
            }
        }
        val actual = md.digest().joinToString("") { "%02x".format(it) }
        return actual.equals(expectedHex.trim(), ignoreCase = true)
    }
}
