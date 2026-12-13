package com.hujiayucc.fretlogic.ui.transcribe

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.transcribe.decode.MicAudioRecorder
import com.hujiayucc.fretlogic.transcribe.TranscribePipelineFactory
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal enum class TranscribeInputSource { FILE, MIC }

internal class TranscriptionInput {
    var inputSource by mutableStateOf(TranscribeInputSource.FILE)
    var fileUri by mutableStateOf<Uri?>(null)
    var recordingUri by mutableStateOf<Uri?>(null)
    val selectedUri get() = if (inputSource == TranscribeInputSource.FILE) fileUri else recordingUri
    var micJob by mutableStateOf<Job?>(null)
    var micLevel by mutableFloatStateOf(0f)
    var micDurationSec by mutableFloatStateOf(0f)
    var recordedFile by mutableStateOf<File?>(null)
    val isRecording get() = micJob != null
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun TranscriptionInput.SourcePicker(
    externalBusy: Boolean,
    onError: (String?) -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val busy = externalBusy || isRecording
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
            fileUri = uri
            onError(null)
        }
    }

    fun startMicRecording() {
        if (micJob != null) return
        onError(null)
        val outDir = TranscribePipelineFactory.recordingsDir(context).apply { mkdirs() }
        val targetFile = File(outDir, "mic_${System.currentTimeMillis()}.wav")
        recordingUri = null
        recordedFile = targetFile
        micDurationSec = 0f
        micLevel = 0f
        val timerJob = scope.launch {
            while (isActive) {
                delay(100L)
                micDurationSec += 0.1f
            }
        }
        micJob = scope.launch {
            try {
                MicAudioRecorder().recordToWav(targetFile) { level ->
                    micLevel = level
                }
                if (targetFile.isFile && targetFile.length() > 44L) recordingUri = Uri.fromFile(targetFile)
            } catch (ce: CancellationException) {
                if (targetFile.isFile && targetFile.length() > 44L) {
                    recordingUri = Uri.fromFile(targetFile)
                }
                throw ce
            } catch (t: Throwable) {
                onError(t.message ?: resources.getString(R.string.transcribe_error_generic))
            } finally {
                timerJob.cancel()
                micLevel = 0f
                micJob = null
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startMicRecording()
        } else {
            onError(resources.getString(R.string.transcribe_mic_permission_denied))
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = inputSource == TranscribeInputSource.FILE,
            onClick = { inputSource = TranscribeInputSource.FILE },
            enabled = !busy,
            label = { Text(stringResource(R.string.transcribe_source_file)) }
        )
        FilterChip(
            selected = inputSource == TranscribeInputSource.MIC,
            onClick = { inputSource = TranscribeInputSource.MIC },
            enabled = !busy,
            label = { Text(stringResource(R.string.transcribe_source_mic)) }
        )
    }

    if (inputSource == TranscribeInputSource.FILE) {
        OutlinedButton(
            onClick = { audioPicker.launch(arrayOf("audio/*")) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                selectedUri?.lastPathSegment
                    ?: stringResource(R.string.transcribe_pick_audio)
            )
        }
    } else {
        OutlinedButton(
            onClick = {
                if (isRecording) {
                    micJob?.cancel()
                } else {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) startMicRecording()
                    else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
            enabled = !externalBusy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                stringResource(
                    if (isRecording) R.string.transcribe_mic_stop else R.string.transcribe_mic_record
                )
            )
        }
        if (isRecording) {
            LinearProgressIndicator(
                progress = { micLevel.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = String.format(Locale.ROOT, "%.1fs", micDurationSec),
                style = MaterialTheme.typography.bodySmall
            )
        } else if (recordedFile != null && selectedUri?.scheme == "file") {
            Text(
                text = stringResource(
                    R.string.transcribe_mic_ready,
                    recordedFile!!.name,
                    micDurationSec
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
