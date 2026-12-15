package com.hujiayucc.fretlogic.ui.transcribe

import kotlinx.coroutines.flow.first
import androidx.compose.runtime.saveable.rememberSaveable
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.ImportedScoreDocument
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.transcribe.AudioTranscribeWorker
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import com.hujiayucc.fretlogic.ui.components.WorkbenchIconButton
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

private val draftJson = Json { ignoreUnknownKeys = true }

/** Keep only the current WorkManager UUID. A finished draft remains available until accepted or dismissed. */
internal class TranscriptionInbox(context: Context) {
    private val storage = context.getSharedPreferences("transcription_ui", Context.MODE_PRIVATE)
    val manager = WorkManager.getInstance(context)
    var id by mutableStateOf(storage.getString("pending", null)?.let { runCatching { UUID.fromString(it) }.getOrNull() })
        private set
    var info by mutableStateOf<WorkInfo?>(null)
    var error by mutableStateOf<String?>(null)

    fun start(request: OneTimeWorkRequest) {
        if (id != null) return
        info = null
        error = null
        id = request.id
        storage.edit { putString("pending", request.id.toString()) }
        manager.enqueueUniqueWork(AudioTranscribeWorker.UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    fun clear(expected: UUID) {
        if (id != expected) return
        if (storage.getString("pending", null) == expected.toString()) storage.edit { remove("pending") }
        id = null
        info = null
    }

    fun cancel() {
        val work = id ?: return
        manager.cancelWorkById(work)
        clear(work)
    }
}

@Composable
internal fun rememberTranscriptionInbox(): TranscriptionInbox {
    val context = LocalContext.current.applicationContext
    val inbox = remember(context) { TranscriptionInbox(context) }
    val id = inbox.id ?: return inbox
    val current by key(id) {
        remember(id) { inbox.manager.getWorkInfoByIdFlow(id) }.collectAsState(initial = null)
    }
    val failure = stringResource(R.string.transcribe_error_generic)
    LaunchedEffect(id, current) {
        if (id != inbox.id) return@LaunchedEffect
        inbox.info = current
        if (current == null) {
            // Enqueue and the first database emission may race. Only clear a genuinely missing job.
            delay(5000)
            val missing = inbox.manager.getWorkInfoByIdFlow(id).first() == null
            if (id == inbox.id && missing) {
                inbox.error = failure
                inbox.clear(id)
            }
        } else if (current?.state == WorkInfo.State.CANCELLED) inbox.clear(id)
    }
    return inbox
}

@Composable
internal fun ObserveTranscriptionResult(
    inbox: TranscriptionInbox, active: Boolean,
    deliver: (UUID, ImportedScoreDocument.Tablature, TranscriptionConfig?) -> Unit
) {
    val id = inbox.id
    val info = inbox.info
    val generic = stringResource(R.string.transcribe_error_generic)
    val resources = androidx.compose.ui.platform.LocalResources.current
    val onReady by rememberUpdatedState(deliver)
    LaunchedEffect(active, id, info?.state) {
        if (!active || info == null || info.id != id || !info.state.isFinished) return@LaunchedEffect
        val data = info.outputData
        if (info.state == WorkInfo.State.FAILED) {
            inbox.error = if (data.getString(AudioTranscribeWorker.KEY_ERROR_CODE) == AudioTranscribeWorker.ERROR_CODE_AUDIO_TOO_LONG) {
                val minutes = (data.getDouble(AudioTranscribeWorker.KEY_MAX_DURATION_SEC, 600.0) / 60.0).toInt().coerceAtLeast(1)
                resources.getString(R.string.transcribe_error_audio_too_long, minutes)
            } else data.getString(AudioTranscribeWorker.KEY_ERROR_MESSAGE) ?: generic
            inbox.clear(info.id)
        } else if (info.state == WorkInfo.State.SUCCEEDED) {
            val result = withContext(Dispatchers.IO) {
                val config = data.getString(AudioTranscribeWorker.KEY_CONFIG_JSON)?.let {
                    runCatching { draftJson.decodeFromString<TranscriptionConfig>(it) }.getOrNull()
                }
                val doc = try {
                    data.getString(AudioTranscribeWorker.KEY_DRAFT_FILE_PATH)?.let { File(it) }?.takeIf(File::isFile)
                        ?.let { ScoreDocumentCodec.decode(it.readText()).getOrNull() } as? ImportedScoreDocument.Tablature
                } catch (_: IOException) { null }
                doc?.let { it to config }
            }
            if (inbox.id != id) return@LaunchedEffect
            if (result != null) onReady(info.id, result.first, result.second)
            else {
                inbox.error = generic
                inbox.clear(info.id)
            }
        }
    }
}

internal fun transcriptionStage(stage: String?): Int = when (stage) {
    AudioTranscribeWorker.STAGE_DECODING -> R.string.ui_decoding
    AudioTranscribeWorker.STAGE_SEPARATING -> R.string.ui_separating
    AudioTranscribeWorker.STAGE_TRANSCRIBING -> R.string.ui_transcribing
    AudioTranscribeWorker.STAGE_MAPPING -> R.string.ui_mapping
    else -> R.string.ui_queued
}

@Composable
internal fun TranscriptionProgress(info: WorkInfo?) {
    val stage = transcriptionStage(info?.progress?.getString(AudioTranscribeWorker.KEY_STAGE))
    val percent = (info?.progress?.getInt(AudioTranscribeWorker.KEY_PROGRESS, 0) ?: 0).coerceIn(0, 100)
    Text(stringResource(when (info?.state) {
        WorkInfo.State.SUCCEEDED -> R.string.ui_draft_ready
        WorkInfo.State.FAILED -> R.string.transcribe_error_generic
        else -> stage
    }), style = MaterialTheme.typography.titleSmall)
    if (info?.state?.isFinished != true) {
        if (percent == 0) LinearProgressIndicator(Modifier.fillMaxWidth())
        else {
            LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.transcribe_running_percent, percent), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun TranscriptionStatus(inbox: TranscriptionInbox, show: () -> Unit) {
    val id = inbox.id
    val error = inbox.error
    if (id == null && error == null) return
    var discard by rememberSaveable(id) { mutableStateOf(false) }
    if (id != null && discard) AlertDialog(
        onDismissRequest = { discard = false },
        title = { Text(stringResource(R.string.ui_discard_draft)) },
        confirmButton = {
            TextButton({ inbox.clear(id) }) { Text(stringResource(R.string.project_discard)) }
        },
        dismissButton = {
            TextButton({ discard = false }) { Text(stringResource(android.R.string.cancel)) }
        }
    )
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (error != null) Text(error) else TranscriptionProgress(inbox.info)
            }
            TextButton(show) { Text(stringResource(if (inbox.info?.state == WorkInfo.State.SUCCEEDED)
                R.string.ui_open_draft else R.string.transcribe_entry_button)) }
            if (error != null || inbox.info?.state?.isFinished == true) {
                WorkbenchIconButton(WorkbenchIcon.Close, stringResource(R.string.label_close)) {
                    inbox.error = null
                    if (inbox.info?.state == WorkInfo.State.SUCCEEDED) discard = true
                    else if (id != null) inbox.clear(id)
                }
            }
        }
    }
}
