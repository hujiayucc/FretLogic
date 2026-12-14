package com.hujiayucc.fretlogic.core.score

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** The user-visible task represented by a resumable AI checkpoint. */
@Serializable
enum class ScoreCheckpointOperation {
    TRANSCRIBE,
    REPAIR,
    CREATE
}

/**
 * Versioned, API-key-free state for an interrupted score task.
 *
 * `operationPayloadJson` stores task parameters and structured non-secret input. Prepared images are
 * stored separately with [ScoreCheckpointStore.saveImageAssets] so every streamed-token update
 * does not rewrite large image data.
 */
@Serializable
data class ScoreCheckpoint(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val id: String,
    val operation: ScoreCheckpointOperation,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long = createdAtEpochMs,
    /** SHA-256 of endpoint, model, protocol, reasoning effort and background-mode setting. */
    val configFingerprint: String,
    val operationPayloadJson: String = "{}",
    val inputText: String? = null,
    val imageAssetCount: Int = 0,
    val pageCount: Int = 1,
    val activePage: Int = 1,
    /** Identity of the currently active request, used to resume only that request. */
    val activeRequestKey: String = "",
    /** JSON page results committed in original input-page order. */
    val completedPageJson: List<String> = emptyList(),
    /** Complete multi-page batch response, retained until each page is committed. */
    val batchResponseJson: String? = null,
    /** The streamed score/content text received for the currently active request. */
    val partialResponse: String = "",
    val responseId: String? = null,
    /** Last Responses API sequence_number durably committed alongside [partialResponse]. */
    val lastSequenceNumber: Long? = null,
    /** Boundary before an unvalidated continuation. Older checkpoints have no boundary. */
    val continuationStart: Int = 0,
    /** Completed input pages and the current TAB prefix at an output-length boundary. */
    val segmentPages: List<JsonObject> = emptyList(),
    val segmentPage: JsonObject? = null
) {
    init {
        require(schemaVersion > 0)
        require(id.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        require(createdAtEpochMs >= 0L && updatedAtEpochMs >= createdAtEpochMs)
        require(configFingerprint.matches(Regex("[a-f0-9]{64}")))
        require(imageAssetCount >= 0)
        require(pageCount > 0 && activePage in 1..pageCount)
        require(completedPageJson.size <= pageCount && segmentPages.size <= pageCount)
        require(continuationStart in 0..partialResponse.length)
        require(lastSequenceNumber == null || lastSequenceNumber >= 0L)
    }

    val savedPageCount: Int get() = completedPageJson.count { it.isNotBlank() } + segmentPages.size
    val currentReplyLength: Int get() = partialResponse.length + (segmentPage?.toString()?.length ?: 0)

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val MAX_AGE_MILLIS = 24L * 60L * 60L * 1000L
    }
}

/** Encrypted, process-independent checkpoint persistence. All methods are synchronous. */
interface ScoreCheckpointStore {
    /** Returns unexpired checkpoints, newest first, deleting malformed and expired entries. */
    fun list(nowEpochMs: Long = System.currentTimeMillis()): List<ScoreCheckpoint>

    /** Reads one checkpoint, returning null and deleting it when malformed or expired. */
    fun load(id: String, nowEpochMs: Long = System.currentTimeMillis()): ScoreCheckpoint?

    /** Atomically stores the small task state. Save image assets first if the checkpoint references them. */
    fun save(checkpoint: ScoreCheckpoint)

    /** Stores the prepared JPEG snapshots independently of the frequently updated task state. */
    fun saveImageAssets(id: String, images: List<ByteArray>)

    /** Returns prepared JPEG snapshots, or null if the asset file is missing or damaged. */
    fun loadImageAssets(id: String, expectedCount: Int): List<ByteArray>?

    /** Explicitly abandons one checkpoint and all its encrypted image snapshots. */
    fun delete(id: String)

    /** Deletes all checkpoints and image snapshots. */
    fun clear()
}

/** Android Keystore + AES-GCM implementation stored only in the app's no-backup directory. */
class EncryptedScoreCheckpointStore(
    context: Context,
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
    private val clock: () -> Long = System::currentTimeMillis
) : ScoreCheckpointStore {
    private val directory = File(context.noBackupFilesDir, DIRECTORY_NAME)
    private val json = Json { ignoreUnknownKeys = false; explicitNulls = false }

    override fun list(nowEpochMs: Long): List<ScoreCheckpoint> = synchronized(this) {
        ensureDirectory()
        val files = directory.listFiles().orEmpty()
        val stateIds = files.mapNotNull { file ->
            if (!file.name.endsWith(STATE_SUFFIX)) return@mapNotNull null
            val id = file.name.removeSuffix(STATE_SUFFIX)
            if (!id.matches(Regex("[A-Za-z0-9_-]{1,80}"))) {
                AtomicFile(file).delete()
                null
            } else id
        }
        files.filter { it.name.endsWith(IMAGES_SUFFIX) }.forEach { file ->
            val id = file.name.removeSuffix(IMAGES_SUFFIX)
            if (!id.matches(Regex("[A-Za-z0-9_-]{1,80}")) || id !in stateIds) AtomicFile(file).delete()
        }
        stateIds.asSequence()
            .distinct()
            .mapNotNull { loadLocked(it, nowEpochMs) }
            .sortedByDescending(ScoreCheckpoint::updatedAtEpochMs)
            .toList()
    }

    override fun load(id: String, nowEpochMs: Long): ScoreCheckpoint? = synchronized(this) {
        requireValidId(id)
        loadLocked(id, nowEpochMs)
    }

    override fun save(checkpoint: ScoreCheckpoint) = synchronized(this) {
        require(checkpoint.schemaVersion == ScoreCheckpoint.CURRENT_SCHEMA_VERSION)
        require(checkpoint.updatedAtEpochMs <= clock() + FUTURE_CLOCK_SKEW_MILLIS)
        ensureDirectory()
        val bytes = json.encodeToString(ScoreCheckpoint.serializer(), checkpoint).encodeToByteArray()
        writeAtomically(stateFile(checkpoint.id), encrypt(bytes))
    }

    override fun saveImageAssets(id: String, images: List<ByteArray>) = synchronized(this) {
        requireValidId(id)
        require(images.size <= MAX_IMAGE_ASSETS)
        if (images.isEmpty()) {
            AtomicFile(imageFile(id)).delete()
            return@synchronized
        }
        ensureDirectory()
        val raw = ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { out ->
                out.writeInt(IMAGE_ASSET_MAGIC)
                out.writeInt(images.size)
                images.forEach { image ->
                    require(image.isNotEmpty())
                    out.writeInt(image.size)
                    out.write(image)
                }
            }
            bytes.toByteArray()
        }
        writeAtomically(imageFile(id), encrypt(raw))
    }

    override fun loadImageAssets(id: String, expectedCount: Int): List<ByteArray>? = synchronized(this) {
        requireValidId(id)
        require(expectedCount >= 0)
        if (expectedCount == 0) return@synchronized emptyList()
        val file = imageFile(id)
        val encrypted = try {
            AtomicFile(file).readFully()
        } catch (_: FileNotFoundException) {
            deleteLocked(id)
            return@synchronized null
        } catch (_: Exception) {
            deleteLocked(id)
            return@synchronized null
        }
        try {
            val input = DataInputStream(ByteArrayInputStream(decrypt(encrypted)))
            require(input.readInt() == IMAGE_ASSET_MAGIC)
            val count = input.readInt()
            require(count == expectedCount && count in 1..MAX_IMAGE_ASSETS)
            val images = List(count) {
                val size = input.readInt()
                require(size in 1..MAX_SINGLE_IMAGE_BYTES)
                ByteArray(size).also { input.readFully(it) }
            }
            require(input.available() == 0)
            images
        } catch (_: Exception) {
            deleteLocked(id)
            null
        }
    }

    override fun delete(id: String) = synchronized(this) {
        requireValidId(id)
        deleteLocked(id)
    }

    override fun clear() = synchronized(this) {
        ensureDirectory()
        directory.listFiles().orEmpty().forEach { file ->
            if (file.name.endsWith(STATE_SUFFIX) || file.name.endsWith(IMAGES_SUFFIX)) AtomicFile(file).delete()
        }
        keyStore().deleteEntry(keyAlias)
    }

    private fun loadLocked(id: String, nowEpochMs: Long): ScoreCheckpoint? {
        requireValidId(id)
        val bytes = try {
            AtomicFile(stateFile(id)).readFully()
        } catch (_: FileNotFoundException) {
            return null
        } catch (_: Exception) {
            deleteLocked(id)
            return null
        }
        val checkpoint = try {
            json.decodeFromString(ScoreCheckpoint.serializer(), decrypt(bytes).decodeToString())
                .takeIf { it.schemaVersion == ScoreCheckpoint.CURRENT_SCHEMA_VERSION && it.id == id }
        } catch (_: SerializationException) {
            null
        } catch (_: Exception) {
            null
        }
        if (checkpoint == null || isScoreCheckpointExpired(checkpoint, nowEpochMs)) {
            deleteLocked(id)
            return null
        }
        if (checkpoint.imageAssetCount > 0 && !imageFile(id).exists()) {
            deleteLocked(id)
            return null
        }
        return checkpoint
    }

    private fun deleteLocked(id: String) {
        AtomicFile(stateFile(id)).delete()
        AtomicFile(imageFile(id)).delete()
    }

    private fun ensureDirectory() {
        check(directory.isDirectory || directory.mkdirs()) { "Could not create score checkpoint directory" }
    }

    private fun stateFile(id: String) = File(directory, "$id$STATE_SUFFIX")
    private fun imageFile(id: String) = File(directory, "$id$IMAGES_SUFFIX")

    private fun writeAtomically(file: File, contents: ByteArray) {
        val atomic = AtomicFile(file)
        val output = atomic.startWrite()
        try {
            output.write(contents)
            atomic.finishWrite(output)
        } catch (failure: Exception) {
            atomic.failWrite(output)
            throw failure
        }
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        require(cipher.iv.size == GCM_IV_BYTES)
        return cipher.iv + cipher.doFinal(plain)
    }

    private fun decrypt(encrypted: ByteArray): ByteArray {
        require(encrypted.size >= GCM_IV_BYTES + GCM_TAG_BYTES)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(create = false),
            GCMParameterSpec(GCM_TAG_BITS, encrypted.copyOfRange(0, GCM_IV_BYTES))
        )
        return cipher.doFinal(encrypted, GCM_IV_BYTES, encrypted.size - GCM_IV_BYTES)
    }

    private fun keyStore() = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun key(create: Boolean): SecretKey {
        val store = keyStore()
        val existing = store.getKey(keyAlias, null)
        if (existing is SecretKey) return existing
        check(create) { "Score checkpoint key is unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(
                    keyAlias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    private fun requireValidId(id: String) {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,80}")))
    }

    companion object {
        const val DEFAULT_KEY_ALIAS = "score-ai-checkpoints-v1"
        private const val DIRECTORY_NAME = "score_ai_checkpoints"
        private const val STATE_SUFFIX = ".state"
        private const val IMAGES_SUFFIX = ".images"
        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
        private const val GCM_TAG_BYTES = GCM_TAG_BITS / 8
        private const val IMAGE_ASSET_MAGIC = 0x46534350 // FSCP
        private const val MAX_IMAGE_ASSETS = 256
        private const val MAX_SINGLE_IMAGE_BYTES = 80 * 1024 * 1024
        private const val FUTURE_CLOCK_SKEW_MILLIS = 5 * 60 * 1000L
    }
}

/** Stable SHA-256 fingerprint for resume configuration. API keys are intentionally excluded. */
fun scoreCheckpointConfigFingerprint(
    endpoint: String,
    model: String,
    protocol: ScoreApiProtocol,
    reasoningEffort: String,
    backgroundModeEnabled: Boolean
): String {
    val canonical = listOf(endpoint.trim(), model.trim(), protocol.name, reasoningEffort, backgroundModeEnabled.toString())
        .joinToString("\u0000")
    return MessageDigest.getInstance("SHA-256")
        .digest(canonical.encodeToByteArray())
        .joinToString("") { byte -> "%02x".format(byte) }
}

internal fun isScoreCheckpointExpired(checkpoint: ScoreCheckpoint, nowEpochMs: Long): Boolean {
    if (checkpoint.createdAtEpochMs > nowEpochMs + FUTURE_CLOCK_SKEW_MILLIS) return true
    return nowEpochMs >= checkpoint.createdAtEpochMs &&
        nowEpochMs - checkpoint.createdAtEpochMs >= ScoreCheckpoint.MAX_AGE_MILLIS
}

private const val FUTURE_CLOCK_SKEW_MILLIS = 5 * 60 * 1000L
