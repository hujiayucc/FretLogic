package com.hujiayucc.fretlogic.ui.settings

import com.hujiayucc.fretlogic.workbench.scoreEditor
import com.hujiayucc.fretlogic.core.audio.engine.PlaybackSource
import com.hujiayucc.fretlogic.ui.components.WorkbenchIcon
import com.hujiayucc.fretlogic.ui.components.WorkbenchIconButton
import com.hujiayucc.fretlogic.ui.shared.Disclosure
import android.net.Uri
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.audio.engine.AndroidGuitarAudioEngine
import com.hujiayucc.fretlogic.core.audio.model.*
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.ui.pages.ExportInput
import kotlin.math.roundToLong

private val AudioProblem.message get() = when (this) {
    AudioProblem.NO_DEVICE -> R.string.hifi_none
    AudioProblem.USB_CONNECTION -> R.string.hifi_connection_failed
    AudioProblem.PERMISSION -> R.string.hifi_denied
    AudioProblem.DISCONNECTED -> R.string.hifi_lost
    AudioProblem.UNSUPPORTED -> R.string.hifi_unsupported
    AudioProblem.STREAM -> R.string.hifi_error
    AudioProblem.FILE -> R.string.hifi_file_error
    AudioProblem.DSD_PROFILE -> R.string.hifi_dsd_error
}

@Composable
internal fun AudioProblemNotice(audio: AndroidGuitarAudioEngine) {
    val output by audio.hiFi.status.collectAsState()
    val context = LocalContext.current
    var details by remember(output.problem, output.requested) { mutableStateOf(true) }
    val problem = output.problem ?: return
    if (output.options.isNotEmpty() && problem in listOf(AudioProblem.UNSUPPORTED, AudioProblem.DSD_PROFILE)) {
        if (details) AlertDialog(
            onDismissRequest = { details = false },
            title = { Text(stringResource(R.string.hifi_formats)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(problem.message))
                    output.requested?.let { Text(stringResource(R.string.hifi_request, it)) }
                    Text(output.options.joinToString(" · "))
                }
            }, confirmButton = { TextButton({ details = false }) { Text(stringResource(R.string.label_close)) } }
        )
    } else LaunchedEffect(problem) { Toast.makeText(context, problem.message, Toast.LENGTH_LONG).show() }
}

@Composable
private fun FormatSettings(
    rate: AudioQualityMode, depth: AudioBitDepth,
    onRate: (AudioQualityMode) -> Unit, onDepth: (AudioBitDepth) -> Unit
) {
    val auto = stringResource(R.string.label_auto)
    val choices = AudioQualityMode.entries.map { mode ->
        mode.config?.sampleRateHz?.let {
            val tier = when {
                it >= 352800 -> "Hi-Res Ultra"
                it >= 176400 -> "Hi-Res"
                it >= 88200 -> "HiFi"
                else -> ""
            }
            "${(it / 1000.0).toString().removeSuffix(".0")} kHz $tier".trim()
        } ?: auto
    }
    SettingMenu(R.string.hifi_rate, choices, rate.ordinal) { onRate(AudioQualityMode.entries[it]) }
    SettingMenu(R.string.hifi_depth, listOf(auto, "16 bit", "24 bit", "32 bit", "32 bit Float"), depth.ordinal) {
        onDepth(AudioBitDepth.entries[it])
    }
}

@Composable
internal fun AudioOutputSettings(container: AppContainer) {
    Disclosure(
        title = stringResource(R.string.ui_output),
        summary = stringResource(R.string.label_audio_quality) + " · HiFi · USB · Bluetooth"
    ) {
        HiFiControls(container)
    }
}

@Composable
internal fun HiFiPlayerDialog(container: AppContainer, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.label_audio_quality) + " · HiFi") },
        text = { HiFiControls(container, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(close) { Text(stringResource(R.string.label_done)) } }
    )
}

@Composable
private fun HiFiControls(container: AppContainer, modifier: Modifier = Modifier) {
    val audio = container.audio
    val hifi = audio.hiFi
    val status by hifi.status.collectAsState()
    val prefs = container.preferences
    var selectDevice by remember { mutableStateOf(false) }
    val editor = scoreEditor(container)
    val transport by audio.transport.collectAsState()
    val filePlayer = transport?.takeIf { it.source == PlaybackSource.FILE }
    var file by rememberSaveable { mutableStateOf<Uri?>(audio.currentFile) }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { if (it != null) file = it }
    if (selectDevice) {
        val devices = remember { hifi.devices() }
        AlertDialog(onDismissRequest = { selectDevice = false }, title = { Text(stringResource(R.string.hifi_usb)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(if (devices.isEmpty()) R.string.hifi_none else R.string.hifi_warning))
                    devices.forEach { device ->
                        Button({
                            selectDevice = false
                            container.updatePreferences { it.copy(audioOutput = AudioOutputMode.USB) }
                            hifi.connect(device)
                        }) { Text(device.productName ?: device.deviceName) }
                    }
                }
            }, confirmButton = { TextButton({ selectDevice = false }) { Text(stringResource(R.string.label_cancel)) } })
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FormatSettings(prefs.audioQuality, prefs.audioBitDepth,
            { rate -> container.updatePreferences { it.copy(audioQuality = rate) } },
            { depth -> container.updatePreferences { it.copy(audioBitDepth = depth) } })
        HorizontalDivider()
        val usb = status.mode == AudioOutputMode.USB
        Text(stringResource(if (usb) R.string.hifi_usb else R.string.hifi_system), style = MaterialTheme.typography.titleMedium)
        if (usb) {
            Text(status.device ?: "—")
            status.volumeDb?.let { value ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WorkbenchIconButton(WorkbenchIcon.Minus, stringResource(R.string.ui_lower_volume)) { hifi.volume(false) }
                    Text("${value / 256.0} dB")
                    WorkbenchIconButton(WorkbenchIcon.Plus, stringResource(R.string.ui_raise_volume)) { hifi.volume(true) }
                }
            } ?: Text(stringResource(R.string.hifi_fixed))
        } else {
            Text(stringResource(R.string.hifi_mixer))
            SettingSwitch(R.string.music_background, prefs.backgroundMusic) { enabled ->
                container.updatePreferences { it.copy(backgroundMusic = enabled) }
            }
            Text(stringResource(R.string.music_background_hint), style = MaterialTheme.typography.bodySmall)
        }
        status.requested?.let { Text(stringResource(R.string.hifi_request, it)) }
        status.negotiated?.let {
            Text(stringResource(R.string.hifi_active, it, status.channels))
        }
        status.problem?.let { Text(stringResource(it.message), color = MaterialTheme.colorScheme.error) }
        if (status.negotiated != null) {
            Text(stringResource(R.string.hifi_buffer, status.bufferFrames, status.underruns))
        }
        if (status.options.isNotEmpty()) {
            Disclosure(stringResource(R.string.hifi_formats)) {
                Text(status.options.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (status.device == null) OutlinedButton({ selectDevice = true }) { Text(stringResource(R.string.hifi_connect)) }
        if (!usb) {
            val connected by hifi.wirelessDevices.collectAsState(initial = emptyList())
            WirelessAudioSettings(connected, status.systemRoutes, prefs.audioQuality, prefs.audioBitDepth) { preset ->
                container.updatePreferences { it.copy(audioQuality = preset.rate, audioBitDepth = preset.depth) }
            }
        }
        if (usb) TextButton({
            container.updatePreferences { it.copy(audioOutput = AudioOutputMode.SYSTEM) }
            hifi.disconnect()
        }) { Text(stringResource(R.string.hifi_system)) }
        HorizontalDivider()
        Text(stringResource(R.string.hifi_local), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.hifi_files))
        SettingMenu(R.string.hifi_dsd, listOf("DSD Native", "DoP"), prefs.dsdMode.ordinal) { index ->
            container.updatePreferences { it.copy(dsdMode = DsdMode.entries[index]) }
        }
        OutlinedButton({ picker.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.hifi_pick)) }
        file?.let { Text(it.lastPathSegment?.substringAfterLast('/') ?: "—", maxLines = 2) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (filePlayer?.canPause == true && file == audio.currentFile) {
                Button({ audio.setPaused(filePlayer.id, !filePlayer.paused) }) {
                    Text(stringResource(if (filePlayer.paused) R.string.ui_resume else R.string.transcribe_sync_pause))
                }
            } else Button({
                file?.let { uri ->
                    editor.stopPractice?.invoke()
                    editor.onStopSync?.invoke()
                    container.session.playbackPage = null
                    audio.playFile(uri, prefs.dsdMode)
                }
            }, enabled = file != null && (!usb || status.device != null)) {
                Text(stringResource(R.string.label_play))
            }
            TextButton({ audio.stop() }, enabled = filePlayer != null) { Text(stringResource(R.string.label_stop)) }
        }
    }
}

@Composable
internal fun WavOptions(input: ExportInput, confirm: (AudioQualityMode, AudioBitDepth) -> Unit, cancel: () -> Unit) {
    val prefs = input.preferences
    var rate by rememberSaveable { mutableStateOf(prefs.audioQuality) }
    var depth by rememberSaveable { mutableStateOf(prefs.audioBitDepth) }
    val tab = input.doc.tab
    val bars = (tab?.measureCount ?: input.shapes.size) + if (prefs.countIn) 1 else 0
    val beats = if (tab != null) tab.measureTicks.toDouble() / tab.ticksPerBeat
        else PresetCatalog.getRhythmPattern(prefs.rhythm).beatsPerBar.toDouble()
    val hz = rate.config?.sampleRateHz ?: 48000
    val frames = (bars * beats * 60 / input.bpm.coerceIn(40, if (tab == null) 200 else 240) * hz).roundToLong() + hz
    val bytes = frames * 2 * depth.wav.bytes
    val size = Formatter.formatFileSize(LocalContext.current, bytes)
    AlertDialog(onDismissRequest = cancel, title = { Text(stringResource(R.string.score_export_wav)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FormatSettings(rate, depth, { rate = it }, { depth = it })
                Text(stringResource(R.string.hifi_estimate, hz, depth.wav.name, size))
                if (bytes > 0xffffffffL - 48) Text("RF64")
            }
        }, confirmButton = { TextButton({ confirm(rate, depth) }) { Text(stringResource(R.string.label_save)) } },
        dismissButton = { TextButton(cancel) { Text(stringResource(R.string.label_cancel)) } })
}
