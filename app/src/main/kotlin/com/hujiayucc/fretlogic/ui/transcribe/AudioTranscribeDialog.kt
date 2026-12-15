package com.hujiayucc.fretlogic.ui.transcribe

import androidx.compose.runtime.saveable.rememberSaveable
import com.hujiayucc.fretlogic.ui.shared.Disclosure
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.transcribe.AudioTranscribeWorker

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AudioTranscribeDialog(
    tuningId: String,
    tuningMidi: List<Int>,
    capoFret: Int,
    maxPlayableFret: Int,
    inbox: TranscriptionInbox,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val input = rememberSaveable(saver = TranscriptionInput.Saver) { TranscriptionInput() }
    val parameters = rememberSaveable(saver = TranscriptionParameters.Saver) { TranscriptionParameters() }
    val stem = remember { StemTransfer() }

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

    if (inbox.id != null) {
        val finished = inbox.info?.state?.isFinished == true
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.transcribe_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TranscriptionProgress(inbox.info)
                }
            },
            confirmButton = {
                TextButton(onDismiss) {
                    Text(stringResource(if (finished) R.string.label_close else R.string.ui_background))
                }
            },
            dismissButton = {
                if (!finished) TextButton({ inbox.cancel(); onDismiss() }) {
                    Text(stringResource(R.string.transcribe_cancel))
                }
            }
        )
        return
    }
    val isDownloadingStem = stem.job != null
    val busy = input.isRecording || isDownloadingStem
    val details = rememberAudioDetails(input.selectedUri)
    val clipValid = parameters.validClip(details?.durationSec)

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
                input.SourcePicker(isDownloadingStem, details) { inbox.error = it }
                parameters.Fields(busy)
                val meter = parameters.timeSignature
                Disclosure(
                    stringResource(R.string.ui_advanced),
                    summary = "${meter.first}/${meter.second} · ${parameters.subdivision.label}",
                    enabled = !isDownloadingStem
                ) {
                    parameters.Advanced(busy, clipValid)
                    stem.ModelControls(busy) { inbox.error = it }
                }
                if (!clipValid) Text(stringResource(R.string.ui_clip_error),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                inbox.error?.let { err ->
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
                enabled = !busy && input.selectedUri != null && clipValid && parameters.validBpm,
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
                        clipStartSec = parameters.start,
                        clipEndSec = parameters.end,
                        playingStyle = parameters.playingStyle
                    )
                    val request = OneTimeWorkRequestBuilder<AudioTranscribeWorker>()
                        .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                        .setInputData(AudioTranscribeWorker.buildInput(uri.toString(), tuningId, config))
                        .build()
                    inbox.start(request)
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
                    onDismiss()
                }
            ) {
                Text(stringResource(if (busy) R.string.transcribe_cancel else android.R.string.cancel))
            }
        }
    )
}
