package com.hujiayucc.fretlogic.ui.transcribe

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.ImportedScoreDocument
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.transcribe.api.GridSubdivision
import com.hujiayucc.fretlogic.core.transcribe.api.PlayingStyle
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.decode.MicAudioRecorder
import com.hujiayucc.fretlogic.core.transcribe.rhythm.TapTempoTracker
import com.hujiayucc.fretlogic.core.transcribe.separate.SeparationMemoryRisk
import com.hujiayucc.fretlogic.core.transcribe.separate.StemModelDescriptor
import com.hujiayucc.fretlogic.transcribe.AudioTranscribeWorker
import com.hujiayucc.fretlogic.transcribe.TranscribePipelineFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import java.util.UUID

private enum class TranscribeInputSource { FILE, MIC }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioTranscribeDialog(
    tuningId: String,
    tuningMidi: List<Int>,
    capoFret: Int,
    maxPlayableFret: Int = 22,
    onDismiss: () -> Unit,
    onDraftReady: (score: TablatureScore, cacheId: String, config: TranscriptionConfig) -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val workManager = remember(context) { WorkManager.getInstance(context) }
    val stemModelManager = remember(context) { TranscribePipelineFactory.createStemModelManager(context) }
    val memoryRisk = remember(context) {
        TranscribePipelineFactory.createSeparator(context).use { it.checkMemoryRisk() }
    }
    val json = remember { Json { ignoreUnknownKeys = true } }
    val tapTempoTracker = remember { TapTempoTracker() }

    var inputSource by remember { mutableStateOf(TranscribeInputSource.FILE) }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var bpmText by remember { mutableStateOf("") }
    var clipStartText by remember { mutableStateOf("") }
    var clipEndText by remember { mutableStateOf("") }
    var timeSignature by remember { mutableStateOf(4 to 4) }
    var subdivision by remember { mutableStateOf(GridSubdivision.SIXTEENTH) }
    var playingStyle by remember { mutableStateOf(PlayingStyle.AUTO) }
    var detectChords by remember { mutableStateOf(true) }
    var enableStemSeparation by remember { mutableStateOf(false) }

    var observedActiveWorkId by remember { mutableStateOf<UUID?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Mic recording state
    var micJob by remember { mutableStateOf<Job?>(null) }
    var micLevel by remember { mutableFloatStateOf(0f) }
    var micDurationSec by remember { mutableFloatStateOf(0f) }
    var recordedFile by remember { mutableStateOf<File?>(null) }

    // Stem model management state
    var stemModelRefreshKey by remember { mutableIntStateOf(0) }
    val stemInstalled = remember(stemModelRefreshKey) { stemModelManager.isDefaultModelInstalled() }
    val stemSizeBytes = remember(stemModelRefreshKey) { stemModelManager.installedDefaultSizeBytes() }
    var showStemDownloadForm by remember { mutableStateOf(false) }
    var stemUrlText by remember { mutableStateOf("") }
    var stemShaText by remember { mutableStateOf("") }
    var stemTransferJob by remember { mutableStateOf<Job?>(null) }
    var stemTransferProgress by remember { mutableFloatStateOf(0f) }

    DisposableEffect(Unit) {
        onDispose {
            micJob?.cancel()
            stemTransferJob?.cancel()
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
            selectedUri = uri
            errorMessage = null
        }
    }

    val modelFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && stemTransferJob == null) {
            errorMessage = null
            stemTransferJob = scope.launch {
                try {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: error("Cannot read selected model file")
                    stemModelManager.importLocalModel(stream)
                    stemModelRefreshKey++
                    enableStemSeparation = true
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    errorMessage = t.message ?: resources.getString(R.string.transcribe_error_generic)
                } finally {
                    stemTransferJob = null
                }
            }
        }
    }

    fun startMicRecording() {
        if (micJob != null) return
        errorMessage = null
        val outDir = TranscribePipelineFactory.recordingsDir(context).apply { mkdirs() }
        val targetFile = File(outDir, "mic_${System.currentTimeMillis()}.wav")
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
            } catch (ce: CancellationException) {
                if (targetFile.isFile && targetFile.length() > 44L) {
                    selectedUri = Uri.fromFile(targetFile)
                }
                throw ce
            } catch (t: Throwable) {
                errorMessage = t.message ?: resources.getString(R.string.transcribe_error_generic)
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
            errorMessage = resources.getString(R.string.transcribe_mic_permission_denied)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Non-blocking: transcription still runs locally even if notification permission is declined
    }

    val uniqueWorkInfos by remember(workManager) {
        workManager.getWorkInfosForUniqueWorkFlow(AudioTranscribeWorker.UNIQUE_WORK_NAME)
    }.collectAsState(initial = emptyList())
    val workInfo = remember(uniqueWorkInfos, observedActiveWorkId) {
        uniqueWorkInfos.firstOrNull { it.id == observedActiveWorkId }
            ?: uniqueWorkInfos.firstOrNull {
                it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED
            }
    }

    LaunchedEffect(workInfo?.id, workInfo?.state) {
        val info = workInfo ?: return@LaunchedEffect
        if (info.state == WorkInfo.State.RUNNING || info.state == WorkInfo.State.ENQUEUED) {
            observedActiveWorkId = info.id
            return@LaunchedEffect
        }
        if (info.id != observedActiveWorkId) return@LaunchedEffect
        when (info.state) {
            WorkInfo.State.SUCCEEDED -> {
                val path = info.outputData.getString(AudioTranscribeWorker.KEY_DRAFT_FILE_PATH)
                val cacheId = info.outputData.getString(AudioTranscribeWorker.KEY_CACHE_ID).orEmpty()
                val returnedConfigJson = info.outputData.getString(AudioTranscribeWorker.KEY_CONFIG_JSON)
                val usedConfig = returnedConfigJson?.let {
                    runCatching { json.decodeFromString<TranscriptionConfig>(it) }.getOrNull()
                } ?: TranscriptionConfig(
                    tuningMidi = tuningMidi,
                    capoFret = capoFret,
                    maxFret = maxPlayableFret.coerceIn(12, 24),
                    enableStemSeparation = enableStemSeparation && stemInstalled,
                    manualBpm = bpmText.toFloatOrNull(),
                    timeSignatureNum = timeSignature.first,
                    timeSignatureDen = timeSignature.second,
                    subdivision = subdivision,
                    detectChords = detectChords,
                    playingStyle = playingStyle
                )
                val decoded = path?.let { File(it) }
                    ?.takeIf(File::isFile)
                    ?.let { ScoreDocumentCodec.decode(it.readText()).getOrNull() }
                if (decoded is ImportedScoreDocument.Tablature) {
                    observedActiveWorkId = null
                    onDraftReady(decoded.score, cacheId, usedConfig)
                } else {
                    errorMessage = resources.getString(R.string.transcribe_error_generic)
                    observedActiveWorkId = null
                }
            }
            WorkInfo.State.FAILED -> {
                val errCode = info.outputData.getString(AudioTranscribeWorker.KEY_ERROR_CODE)
                errorMessage = if (errCode == AudioTranscribeWorker.ERROR_CODE_AUDIO_TOO_LONG) {
                    val maxMin = (info.outputData.getDouble(AudioTranscribeWorker.KEY_MAX_DURATION_SEC, 600.0) / 60.0)
                        .toInt()
                        .coerceAtLeast(1)
                    resources.getString(R.string.transcribe_error_audio_too_long, maxMin)
                } else {
                    info.outputData.getString(AudioTranscribeWorker.KEY_ERROR_MESSAGE)
                        ?: resources.getString(R.string.transcribe_error_generic)
                }
                observedActiveWorkId = null
            }
            WorkInfo.State.CANCELLED -> observedActiveWorkId = null
            else -> Unit
        }
    }

    val isRecording = micJob != null
    val isDownloadingStem = stemTransferJob != null
    val isRunning = workInfo?.state == WorkInfo.State.RUNNING || workInfo?.state == WorkInfo.State.ENQUEUED
    val busy = isRunning || isRecording || isDownloadingStem
    val progress = (workInfo?.progress?.getInt(AudioTranscribeWorker.KEY_PROGRESS, 0) ?: 0) / 100f

    val parsedClipStart = clipStartText.trim().toDoubleOrNull()?.takeIf { it >= 0.0 }
    val parsedClipEnd = clipEndText.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
    val clipValid = (clipStartText.isBlank() || parsedClipStart != null) &&
        (clipEndText.isBlank() || (parsedClipEnd != null && parsedClipEnd > (parsedClipStart ?: 0.0)))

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
                        enabled = !isRunning && !isDownloadingStem,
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = bpmText,
                        onValueChange = { bpmText = it.filter(Char::isDigit).take(3) },
                        enabled = !busy,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text(stringResource(R.string.transcribe_bpm_hint)) },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            tapTempoTracker.tap(SystemClock.elapsedRealtime())?.let { tapped ->
                                bpmText = tapped.toString()
                            }
                        },
                        enabled = !busy
                    ) {
                        Text(stringResource(R.string.transcribe_tap_tempo), maxLines = 1)
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        GridSubdivision.SIXTEENTH to "1/16",
                        GridSubdivision.EIGHTH to "1/8",
                        GridSubdivision.TRIPLET_EIGHTH to "1/8T"
                    ).forEach { (sub, label) ->
                        FilterChip(
                            selected = subdivision == sub,
                            onClick = { subdivision = sub },
                            enabled = !busy,
                            label = { Text(label) }
                        )
                    }
                    listOf(4 to 4, 3 to 4, 6 to 8).forEach { ts ->
                        FilterChip(
                            selected = timeSignature == ts,
                            onClick = { timeSignature = ts },
                            enabled = !busy,
                            label = { Text("${ts.first}/${ts.second}") }
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.transcribe_playing_style),
                    style = MaterialTheme.typography.labelMedium
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        PlayingStyle.AUTO to R.string.transcribe_style_auto,
                        PlayingStyle.FINGERSTYLE to R.string.transcribe_style_fingerstyle,
                        PlayingStyle.STRUMMING to R.string.transcribe_style_strumming
                    ).forEach { (style, labelRes) ->
                        FilterChip(
                            selected = playingStyle == style,
                            onClick = { playingStyle = style },
                            enabled = !busy,
                            label = { Text(stringResource(labelRes)) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.transcribe_detect_chords),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Switch(
                        checked = detectChords,
                        onCheckedChange = { detectChords = it },
                        enabled = !busy
                    )
                }

                Text(
                    text = stringResource(R.string.transcribe_clip_range),
                    style = MaterialTheme.typography.labelMedium
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = clipStartText,
                        onValueChange = { clipStartText = it.filter { ch -> ch.isDigit() || ch == '.' }.take(7) },
                        enabled = !busy,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        label = { Text(stringResource(R.string.transcribe_clip_start_hint)) },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = clipEndText,
                        onValueChange = { clipEndText = it.filter { ch -> ch.isDigit() || ch == '.' }.take(7) },
                        enabled = !busy,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        label = { Text(stringResource(R.string.transcribe_clip_end_hint)) },
                        modifier = Modifier.weight(1f)
                    )
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.transcribe_stem_separation),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Switch(
                        checked = enableStemSeparation,
                        onCheckedChange = { enableStemSeparation = it },
                        enabled = !busy && stemInstalled
                    )
                }
                if (enableStemSeparation && memoryRisk == SeparationMemoryRisk.LOW_MEMORY_WARN) {
                    Text(
                        text = stringResource(R.string.transcribe_stem_low_memory_warn),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Text(
                    text = if (stemInstalled) {
                        stringResource(R.string.transcribe_stem_installed, stemSizeBytes / (1024f * 1024f))
                    } else {
                        stringResource(R.string.transcribe_stem_missing)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(
                        enabled = !busy,
                        onClick = { modelFilePicker.launch(arrayOf("*/*")) }
                    ) {
                        Text(stringResource(R.string.transcribe_stem_import))
                    }
                    TextButton(
                        enabled = !busy,
                        onClick = { showStemDownloadForm = !showStemDownloadForm }
                    ) {
                        Text(stringResource(R.string.transcribe_stem_download))
                    }
                    if (stemInstalled) {
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                stemTransferJob = scope.launch {
                                    try {
                                        stemModelManager.clearDefaultModel()
                                        stemModelRefreshKey++
                                        enableStemSeparation = false
                                    } finally {
                                        stemTransferJob = null
                                    }
                                }
                            }
                        ) {
                            Text(
                                stringResource(R.string.transcribe_stem_clear),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                if (showStemDownloadForm) {
                    Text(
                        text = stringResource(R.string.transcribe_stem_presets),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = stemUrlText.trim() == StemModelDescriptor.OFFICIAL_GITHUB_URL,
                            onClick = {
                                stemUrlText = StemModelDescriptor.OFFICIAL_GITHUB_URL
                                stemShaText = StemModelDescriptor.OFFICIAL_MODEL_SHA256
                            },
                            enabled = !busy,
                            label = { Text(stringResource(R.string.transcribe_stem_preset_github)) }
                        )
                        FilterChip(
                            selected = stemUrlText.trim() == StemModelDescriptor.OFFICIAL_OSS_URL,
                            onClick = {
                                stemUrlText = StemModelDescriptor.OFFICIAL_OSS_URL
                                stemShaText = StemModelDescriptor.OFFICIAL_MODEL_SHA256
                            },
                            enabled = !busy,
                            label = { Text(stringResource(R.string.transcribe_stem_preset_oss)) }
                        )
                    }
                    OutlinedTextField(
                        value = stemUrlText,
                        onValueChange = { stemUrlText = it },
                        enabled = !busy,
                        singleLine = true,
                        label = { Text(stringResource(R.string.transcribe_stem_download_url_hint)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = stemShaText,
                        onValueChange = { stemShaText = it },
                        enabled = !busy,
                        singleLine = true,
                        label = { Text(stringResource(R.string.transcribe_stem_sha256_hint)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        enabled = !busy && stemUrlText.trim().startsWith("https://"),
                        onClick = {
                            errorMessage = null
                            stemTransferProgress = 0f
                            val trimmedSha = stemShaText.trim()
                            val desc = StemModelDescriptor(
                                downloadUrl = stemUrlText.trim(),
                                expectedSha256 = trimmedSha,
                                expectedBytes = if (trimmedSha.equals(StemModelDescriptor.OFFICIAL_MODEL_SHA256, ignoreCase = true)) {
                                    StemModelDescriptor.OFFICIAL_MODEL_BYTES
                                } else {
                                    0L
                                }
                            )
                            stemTransferJob = scope.launch {
                                try {
                                    stemModelManager.downloadAndVerify(desc) { downloaded, total ->
                                        stemTransferProgress = if (total > 0L) {
                                            (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                        } else 0f
                                    }
                                    stemModelRefreshKey++
                                    showStemDownloadForm = false
                                    enableStemSeparation = true
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (t: Throwable) {
                                    errorMessage = t.message ?: resources.getString(R.string.transcribe_error_generic)
                                } finally {
                                    stemTransferJob = null
                                }
                            }
                        }
                    ) {
                        Text(stringResource(R.string.transcribe_stem_download))
                    }
                }
                if (isDownloadingStem) {
                    LinearProgressIndicator(
                        progress = { stemTransferProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = stringResource(
                            R.string.transcribe_stem_downloading,
                            (stemTransferProgress * 100).toInt()
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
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
                enabled = !busy && selectedUri != null && clipValid,
                onClick = {
                    val uri = selectedUri ?: return@TextButton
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
                        enableStemSeparation = enableStemSeparation && stemInstalled,
                        manualBpm = bpmText.toFloatOrNull(),
                        timeSignatureNum = timeSignature.first,
                        timeSignatureDen = timeSignature.second,
                        subdivision = subdivision,
                        detectChords = detectChords,
                        clipStartSec = parsedClipStart,
                        clipEndSec = parsedClipEnd,
                        playingStyle = playingStyle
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
                    micJob?.cancel()
                    stemTransferJob?.cancel()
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
