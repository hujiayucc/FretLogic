package com.hujiayucc.fretlogic.ui.transcribe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.ImportedScoreDocument
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.transcribe.AudioTranscribeWorker
import java.io.File
import java.util.UUID
import kotlinx.serialization.json.Json

@Composable
internal fun observeTranscription(
    workManager: WorkManager,
    observedActiveWorkId: UUID?,
    onObserve: (UUID?) -> Unit,
    fallback: () -> TranscriptionConfig,
    onError: (String) -> Unit,
    onDraftReady: (TablatureScore, String, String?, TranscriptionConfig) -> Unit
): WorkInfo? {
    val resources = LocalResources.current
    val json = remember { Json { ignoreUnknownKeys = true } }
    val uniqueWorkInfos by remember(workManager) {
        workManager.getWorkInfosForUniqueWorkFlow(AudioTranscribeWorker.UNIQUE_WORK_NAME)
    }.collectAsState(initial = emptyList())
    val workInfo = remember(uniqueWorkInfos, observedActiveWorkId) {
        if (observedActiveWorkId != null) uniqueWorkInfos.firstOrNull { it.id == observedActiveWorkId }
        else uniqueWorkInfos.firstOrNull {
            it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED
        }
    }

    LaunchedEffect(workInfo?.id, workInfo?.state, observedActiveWorkId) {
        val info = workInfo ?: return@LaunchedEffect
        if (info.state == WorkInfo.State.RUNNING || info.state == WorkInfo.State.ENQUEUED) {
            onObserve(info.id)
            return@LaunchedEffect
        }
        if (info.id != observedActiveWorkId) return@LaunchedEffect
        when (info.state) {
            WorkInfo.State.SUCCEEDED -> {
                val path = info.outputData.getString(AudioTranscribeWorker.KEY_DRAFT_FILE_PATH)
                val cacheId = info.outputData.getString(AudioTranscribeWorker.KEY_CACHE_ID).orEmpty()
                val historyId = info.outputData.getString(AudioTranscribeWorker.KEY_EDIT_HISTORY_ID)?.takeIf(String::isNotBlank)
                val returnedConfigJson = info.outputData.getString(AudioTranscribeWorker.KEY_CONFIG_JSON)
                val usedConfig = returnedConfigJson?.let {
                    runCatching { json.decodeFromString<TranscriptionConfig>(it) }.getOrNull()
                } ?: fallback()
                val decoded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    try {
                        path?.let { File(it) }?.takeIf(File::isFile)
                            ?.let { ScoreDocumentCodec.decode(it.readText()).getOrNull() }
                    } catch (_: java.io.IOException) { null }
                }
                if (decoded is ImportedScoreDocument.Tablature) {
                    onObserve(null)
                    onDraftReady(decoded.score, cacheId, historyId, usedConfig)
                } else {
                    onError(resources.getString(R.string.transcribe_error_generic))
                    onObserve(null)
                }
            }
            WorkInfo.State.FAILED -> {
                val errCode = info.outputData.getString(AudioTranscribeWorker.KEY_ERROR_CODE)
                val error = if (errCode == AudioTranscribeWorker.ERROR_CODE_AUDIO_TOO_LONG) {
                    val maxMin = (info.outputData.getDouble(AudioTranscribeWorker.KEY_MAX_DURATION_SEC, 600.0) / 60.0)
                        .toInt()
                        .coerceAtLeast(1)
                    resources.getString(R.string.transcribe_error_audio_too_long, maxMin)
                } else {
                    info.outputData.getString(AudioTranscribeWorker.KEY_ERROR_MESSAGE)
                        ?: resources.getString(R.string.transcribe_error_generic)
                }
                onError(error)
                onObserve(null)
            }
            WorkInfo.State.CANCELLED -> onObserve(null)
            else -> Unit
        }
    }

    return workInfo
}
