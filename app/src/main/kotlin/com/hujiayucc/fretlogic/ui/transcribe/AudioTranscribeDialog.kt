package com.hujiayucc.fretlogic.ui.transcribe

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.ImportedScoreDocument
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.transcribe.api.GridSubdivision
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.transcribe.AudioTranscribeWorker
import java.io.File
import java.util.UUID

@Composable
fun AudioTranscribeDialog(
    tuningId: String,
    tuningMidi: List<Int>,
    capoFret: Int,
    onDismiss: () -> Unit,
    onDraftReady: (score: TablatureScore, cacheId: String) -> Unit
) {
    val context = LocalContext.current
    val workManager = remember(context) { WorkManager.getInstance(context) }

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var bpmText by remember { mutableStateOf("") }
    var subdivision by remember { mutableStateOf(GridSubdivision.SIXTEENTH) }
    var activeWorkId by remember { mutableStateOf<UUID?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedUri = uri
            errorMessage = null
        }
    }

    val workInfo by remember(activeWorkId) {
        activeWorkId?.let { workManager.getWorkInfoByIdFlow(it) }
            ?: kotlinx.coroutines.flow.flowOf(null)
    }.collectAsState(initial = null)

    LaunchedEffect(workInfo?.state) {
        val info = workInfo ?: return@LaunchedEffect
        when (info.state) {
            WorkInfo.State.SUCCEEDED -> {
                val path = info.outputData.getString(AudioTranscribeWorker.KEY_DRAFT_FILE_PATH)
                val cacheId = info.outputData.getString(AudioTranscribeWorker.KEY_CACHE_ID).orEmpty()
                val decoded = path?.let { File(it) }
                    ?.takeIf(File::isFile)
                    ?.let { ScoreDocumentCodec.decode(it.readText()).getOrNull() }
                if (decoded is ImportedScoreDocument.Tablature) {
                    activeWorkId = null
                    onDraftReady(decoded.score, cacheId)
                } else {
                    errorMessage = context.getString(R.string.transcribe_error_generic)
                    activeWorkId = null
                }
            }
            WorkInfo.State.FAILED -> {
                errorMessage = info.outputData.getString(AudioTranscribeWorker.KEY_ERROR_MESSAGE)
                    ?: context.getString(R.string.transcribe_error_generic)
                activeWorkId = null
            }
            WorkInfo.State.CANCELLED -> activeWorkId = null
            else -> Unit
        }
    }

    val isRunning = workInfo?.state == WorkInfo.State.RUNNING || workInfo?.state == WorkInfo.State.ENQUEUED
    val progress = (workInfo?.progress?.getInt(AudioTranscribeWorker.KEY_PROGRESS, 0) ?: 0) / 100f

    AlertDialog(
        onDismissRequest = { if (!isRunning) onDismiss() },
        title = { Text(stringResource(R.string.transcribe_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = { picker.launch(arrayOf("audio/*")) },
                    enabled = !isRunning,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        selectedUri?.lastPathSegment
                            ?: stringResource(R.string.transcribe_pick_audio)
                    )
                }

                OutlinedTextField(
                    value = bpmText,
                    onValueChange = { bpmText = it.filter(Char::isDigit).take(3) },
                    enabled = !isRunning,
                    singleLine = true,
                    label = { Text(stringResource(R.string.transcribe_bpm_hint)) },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        GridSubdivision.SIXTEENTH to "1/16",
                        GridSubdivision.EIGHTH to "1/8",
                        GridSubdivision.TRIPLET_EIGHTH to "1/8T"
                    ).forEach { (sub, label) ->
                        FilterChip(
                            selected = subdivision == sub,
                            onClick = { subdivision = sub },
                            enabled = !isRunning,
                            label = { Text(label) }
                        )
                    }
                }

                if (isRunning) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = stringResource(R.string.transcribe_running_percent, (progress * 100).toInt()),
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                errorMessage?.let { err ->
                    Text(text = err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isRunning && selectedUri != null,
                onClick = {
                    val uri = selectedUri ?: return@TextButton
                    val config = TranscriptionConfig(
                        tuningMidi = tuningMidi,
                        capoFret = capoFret,
                        manualBpm = bpmText.toFloatOrNull(),
                        subdivision = subdivision
                    )
                    val request = OneTimeWorkRequestBuilder<AudioTranscribeWorker>()
                        .setInputData(AudioTranscribeWorker.buildInput(uri.toString(), tuningId, config))
                        .build()
                    activeWorkId = request.id
                    errorMessage = null
                    workManager.enqueue(request)
                }
            ) {
                Text(stringResource(R.string.transcribe_start))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    activeWorkId?.let { workManager.cancelWorkById(it) }
                    onDismiss()
                }
            ) {
                Text(stringResource(if (isRunning) R.string.transcribe_cancel else android.R.string.cancel))
            }
        }
    )
}
