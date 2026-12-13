package com.hujiayucc.fretlogic.ui.transcribe

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.transcribe.AudioTranscribeWorker
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioTranscribeDialog(
    tuningId: String,
    tuningMidi: List<Int>,
    capoFret: Int,
    maxPlayableFret: Int = 22,
    onDismiss: () -> Unit,
    onDraftReady: (score: TablatureScore, cacheId: String, historyId: String?, config: TranscriptionConfig) -> Unit
) {
    val context = LocalContext.current
    val workManager = remember(context) { WorkManager.getInstance(context) }
    val input = remember { TranscriptionInput() }
    val parameters = remember { TranscriptionParameters() }
    val stem = remember { StemTransfer() }

    var observedActiveWorkId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<UUID?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            input.micJob?.cancel()
            stem.job?.cancel()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Non-blocking: transcription still runs locally even if notification permission is declined
    }

    val workInfo = observeTranscription(workManager, observedActiveWorkId, { observedActiveWorkId = it },
        fallback = {
            TranscriptionConfig(
                tuningMidi = tuningMidi, capoFret = capoFret, maxFret = maxPlayableFret.coerceIn(12, 24),
                enableStemSeparation = stem.enabled && stem.installed, manualBpm = parameters.bpmText.toFloatOrNull(),
                timeSignatureNum = parameters.timeSignature.first, timeSignatureDen = parameters.timeSignature.second,
                subdivision = parameters.subdivision, detectChords = parameters.detectChords,
                playingStyle = parameters.playingStyle
            )
        },
        onError = { errorMessage = it }, onDraftReady = onDraftReady)
    val isDownloadingStem = stem.job != null
    val isRunning = observedActiveWorkId != null || workInfo?.state == WorkInfo.State.RUNNING ||
        workInfo?.state == WorkInfo.State.ENQUEUED
    val busy = isRunning || input.isRecording || isDownloadingStem
    val progress = (workInfo?.progress?.getInt(AudioTranscribeWorker.KEY_PROGRESS, 0) ?: 0) / 100f

    val parsedClipStart = parameters.clipStartText.trim().toDoubleOrNull()?.takeIf { it >= 0.0 }
    val parsedClipEnd = parameters.clipEndText.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
    val clipValid = (parameters.clipStartText.isBlank() || parsedClipStart != null) &&
        (parameters.clipEndText.isBlank() || (parsedClipEnd != null && parsedClipEnd > (parsedClipStart ?: 0.0)))

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.transcribe_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                input.SourcePicker(isRunning || isDownloadingStem) { errorMessage = it }
                parameters.Fields(busy)
                stem.ModelControls(busy) { errorMessage = it }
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
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && input.selectedUri != null && clipValid,
                onClick = {
                    val uri = input.selectedUri ?: return@TextButton
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    val config = TranscriptionConfig(
                        tuningMidi = tuningMidi,
                        capoFret = capoFret,
                        maxFret = maxPlayableFret.coerceIn(12, 24),
                        enableStemSeparation = stem.enabled && stem.installed,
                        manualBpm = parameters.bpmText.toFloatOrNull(),
                        timeSignatureNum = parameters.timeSignature.first,
                        timeSignatureDen = parameters.timeSignature.second,
                        subdivision = parameters.subdivision,
                        detectChords = parameters.detectChords,
                        clipStartSec = parsedClipStart,
                        clipEndSec = parsedClipEnd,
                        playingStyle = parameters.playingStyle
                    )
                    val request = OneTimeWorkRequestBuilder<AudioTranscribeWorker>()
                        .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                        .setInputData(AudioTranscribeWorker.buildInput(uri.toString(), tuningId, config))
                        .build()
                    observedActiveWorkId = request.id
                    errorMessage = null
                    workManager.enqueueUniqueWork(
                        AudioTranscribeWorker.UNIQUE_WORK_NAME,
                        ExistingWorkPolicy.REPLACE,
                        request
                    )
                }
            ) {
                Text(stringResource(R.string.transcribe_start))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    input.micJob?.cancel()
                    stem.job?.cancel()
                    if (isRunning) {
                        workManager.cancelUniqueWork(AudioTranscribeWorker.UNIQUE_WORK_NAME)
                        observedActiveWorkId = null
                    }
                    onDismiss()
                }
            ) {
                Text(stringResource(if (busy) R.string.transcribe_cancel else android.R.string.cancel))
            }
        }
    )
}
