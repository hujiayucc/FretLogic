package com.hujiayucc.fretlogic.core.transcribe.cache

import com.hujiayucc.fretlogic.core.transcribe.api.RawTranscription
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionEditHistory
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** A separate immutable version for every export. Only the opaque version ID goes into score JSON. */
class TranscriptionEditHistoryStore(private val directory: File) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun save(cacheId: String, historyId: String, history: TranscriptionEditHistory) = withContext(Dispatchers.IO) {
        val target = fileFor(cacheId, historyId)
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) throw IOException()
        val temp = File.createTempFile("draft-", ".tmp", directory)
        try {
            temp.writeText(json.encodeToString(history))
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            temp.delete()
        }
        Unit
    }

    suspend fun load(raw: RawTranscription, historyId: String): TranscriptionEditHistory? = withContext(Dispatchers.IO) {
        if (!isCacheId(raw.cacheId) || !isCacheId(historyId)) return@withContext null
        val file = fileFor(raw.cacheId, historyId)
        if (!file.isFile) return@withContext null
        try {
            json.decodeFromString<TranscriptionEditHistory>(file.readText()).takeIf { history ->
                history.schemaVersion == 1 && history.config.tuningMidi.size == 6 &&
                    history.score.bpm in 40..240 && history.score.ticksPerBeat in 1..16 &&
                    history.origins.all { origin -> origin.ids.all { it in raw.notes.indices } }
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun fileFor(cacheId: String, historyId: String): File {
        require(isCacheId(cacheId) && isCacheId(historyId))
        return File(directory, "$cacheId-$historyId.json")
    }

    companion object {
        fun isCacheId(value: String): Boolean = runCatching {
            UUID.fromString(value).toString() == value.lowercase()
        }.getOrDefault(false)
    }
}
