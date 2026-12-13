package com.hujiayucc.fretlogic.core.transcribe.cache

import com.hujiayucc.fretlogic.core.transcribe.api.RawTranscription
import com.hujiayucc.fretlogic.core.transcribe.api.RawTranscriptionCache
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class FileRawTranscriptionCache(
    private val cacheDir: File,
    private val json: Json = Json { ignoreUnknownKeys = true }
) : RawTranscriptionCache {

    override suspend fun save(raw: RawTranscription) = withContext(Dispatchers.IO) {
        if (!cacheDir.exists()) cacheDir.mkdirs()
        fileFor(raw.cacheId).writeText(json.encodeToString(raw))
    }

    override suspend fun load(cacheId: String): RawTranscription? = withContext(Dispatchers.IO) {
        if (!TranscriptionEditHistoryStore.isCacheId(cacheId)) return@withContext null
        val f = fileFor(cacheId)
        if (!f.exists()) return@withContext null
        runCatching { json.decodeFromString<RawTranscription>(f.readText()).takeIf { it.cacheId == cacheId } }.getOrNull()
    }

    override suspend fun delete(cacheId: String) = withContext(Dispatchers.IO) {
        fileFor(cacheId).delete()
        Unit
    }

    private fun fileFor(cacheId: String): File {
        require(TranscriptionEditHistoryStore.isCacheId(cacheId))
        return File(cacheDir, "$cacheId.json")
    }
}
