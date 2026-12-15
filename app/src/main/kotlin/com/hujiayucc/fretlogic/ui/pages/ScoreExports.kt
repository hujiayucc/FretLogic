package com.hujiayucc.fretlogic.ui.pages

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.audio.model.AudioBitDepth
import com.hujiayucc.fretlogic.core.audio.model.AudioQualityMode
import com.hujiayucc.fretlogic.core.audio.playback.Mp3Exporter
import com.hujiayucc.fretlogic.core.audio.playback.ScorePcmRenderer
import com.hujiayucc.fretlogic.core.audio.playback.WavExporter
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.data.WorkbenchPreferences
import com.hujiayucc.fretlogic.workbench.*
import java.io.File
import kotlinx.coroutines.*

internal enum class ExportKind(val mime: String, val filename: String, val format: ScoreFormat? = null) {
    JSON("application/json", "FretLogic-score.json"),
    WAV("audio/wav", "FretLogic-score.wav"),
    MP3("audio/mpeg", "FretLogic-score.mp3"),
    PROJECT("application/zip", "FretLogic.fretlogic"),
    MIDI("audio/midi", "FretLogic.mid", ScoreFormat.MIDI),
    XML("application/vnd.recordare.musicxml+xml", "FretLogic.musicxml", ScoreFormat.MUSIC_XML)
}

internal data class ExportInput(
    val doc: ScoreDocument, val tuning: Tuning, val capo: Int, val bpm: Int,
    val preferences: WorkbenchPreferences, val shapes: List<ChordVoicing>,
    val library: List<ChordQualitySpec>, val revision: Long
) {
    suspend fun render(context: Context, file: File, kind: ExportKind, clip: Boolean, notation: ExportScore?) {
        fun json() = exportScoreJson(doc.tab, doc.chords, tuning, capo, bpm)
        when (kind) {
            ExportKind.JSON -> file.writeText(json())
            ExportKind.PROJECT -> file.outputStream().use {
                ScoreProject.write(context, doc, json(), clip, it, library)
            }
            ExportKind.MIDI -> file.outputStream().buffered().use { MidiExporter.write(requireNotNull(notation), it) }
            ExportKind.XML -> file.outputStream().buffered().use { MusicXmlExporter.write(requireNotNull(notation), it) }
            ExportKind.WAV, ExportKind.MP3 -> with(preferences) {
                // Render directly at the encoder rate, including for 96 kHz and low-power playback.
                val rate = if (kind == ExportKind.MP3) Mp3Exporter.SAMPLE_RATE
                    else audioQuality.config?.sampleRateHz ?: ScorePcmRenderer.SAMPLE_RATE
                val tab = doc.tab
                val renderer = if (tab != null) {
                    ScorePcmRenderer.tablature(doc.playable(tab, library), tuning, this@ExportInput.capo,
                        this@ExportInput.bpm, soundBank, soundBank.brightness, false, countIn, metronome, sampleRate = rate)
                } else {
                    check(shapes.isNotEmpty())
                    ScorePcmRenderer.chords(shapes, PresetCatalog.getRhythmPattern(rhythm), this@ExportInput.bpm,
                        soundBank, soundBank.brightness, false, countIn, metronome, sampleRate = rate,
                        instruments = doc.chords?.bars.orEmpty().map { it.instruments })
                }
                val coroutine = currentCoroutineContext()
                if (kind == ExportKind.MP3) {
                    file.outputStream().buffered().use { stream ->
                        Mp3Exporter.writeScore(stream, renderer) { coroutine.ensureActive() }
                    }
                } else {
                    WavExporter.writeScore(file, renderer, audioBitDepth) { coroutine.ensureActive() }
                }
            }
        }
    }
}

/** Data only. No callbacks capturing an old Activity or composition. */
internal data class Replacement(
    val document: ScoreDocument = ScoreDocument(), val imported: ImportedScoreDocument? = null,
    val metadata: TablatureDraftMetadata? = null, val config: TranscriptionConfig? = null,
    val stagedClip: File? = null, val transcriptionId: java.util.UUID? = null
)

internal enum class ExportPhase { IDLE, OPTIONS, WAV_OPTIONS, PREPARING, CONFIRM, PICK, WAITING, RENDERING, COPYING }

internal class ScoreExportViewModel(private val saved: SavedStateHandle) : ViewModel() {
    var phase by mutableStateOf(ExportPhase.IDLE)
        private set
    var request by mutableStateOf<ExportInput?>(null)
        private set
    var kind by mutableStateOf(ExportKind.JSON)
        private set
    var notation by mutableStateOf<ExportScore?>(null)
        private set
    var clip by mutableStateOf(false)
        private set
    var pending by mutableStateOf<Replacement?>(null)
        private set
    var savedForReplacement by mutableStateOf<ExportInput?>(null)
        private set
    var message by mutableIntStateOf(if (saved.get<Boolean>("exportActive") == true) R.string.export_interrupted else 0)
        private set
    private var job: Job? = null
    val busy get() = phase != ExportPhase.IDLE

    init { saved["exportActive"] = false }

    fun clearMessage() { message = 0 }

    fun stage(next: Replacement?) {
        pending?.stagedClip?.takeIf { it != next?.stagedClip }?.delete()
        pending = next
        savedForReplacement = null
    }

    fun takeReplacement(): Replacement? {
        val next = pending
        pending = null
        savedForReplacement = null
        return next
    }

    fun start(input: ExportInput, type: ExportKind, offerClip: Boolean = false) {
        if (busy) return
        if (input.doc.content == ScoreContent.Blank) return failed()
        saved["exportActive"] = true
        request = input
        kind = type
        clip = false
        val format = type.format
        if (format == null) {
            phase = when {
                type == ExportKind.WAV -> ExportPhase.WAV_OPTIONS
                type == ExportKind.PROJECT && offerClip -> ExportPhase.OPTIONS
                else -> ExportPhase.PICK
            }
        } else {
            phase = ExportPhase.PREPARING
            runTask {
                val result = withContext(Dispatchers.Default) { input.prepareNotation(format) }
                notation = result
                phase = if (result.report.exact) ExportPhase.PICK else ExportPhase.CONFIRM
            }
        }
    }

    fun confirmWav(rate: AudioQualityMode, depth: AudioBitDepth) {
        if (phase != ExportPhase.WAV_OPTIONS) return
        val input = requireNotNull(request)
        request = input.copy(preferences = input.preferences.copy(audioQuality = rate, audioBitDepth = depth))
        phase = ExportPhase.PICK
    }

    fun confirm(includeClip: Boolean = false) {
        if (phase == ExportPhase.OPTIONS) clip = includeClip
        else if (phase != ExportPhase.CONFIRM || notation?.report?.invalidBars?.isEmpty() != true) return
        phase = ExportPhase.PICK
    }

    fun beginPicker(): Intent? {
        if (phase != ExportPhase.PICK) return null
        phase = ExportPhase.WAITING
        return Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(kind.mime).putExtra(Intent.EXTRA_TITLE, kind.filename)
    }

    fun cancel() {
        if (phase == ExportPhase.COPYING) return
        job?.cancel()
        reset()
    }

    private fun reset() {
        request = null
        notation = null
        saved["exportActive"] = false
        phase = ExportPhase.IDLE
    }

    fun failed() {
        message = R.string.score_export_failed
        reset()
    }

    private fun runTask(block: suspend () -> Unit) {
        job = viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (isActive) failed() }
        }
    }

    fun destination(context: Context, uri: Uri?) {
        if (phase != ExportPhase.WAITING) return
        val input = request ?: return
        if (uri == null) return cancel()
        val type = kind
        val audio = clip
        val prepared = notation
        phase = ExportPhase.RENDERING
        runTask {
            val file = File.createTempFile("score-export-", ".tmp", context.cacheDir)
            try {
                withContext(Dispatchers.IO) { input.render(context, file, type, audio, prepared) }
                check(file.length() > 0)
                // Cancellation is safe up to this point. Once truncated, finish the destination copy.
                phase = ExportPhase.COPYING
                withContext(Dispatchers.IO + NonCancellable) {
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { out ->
                        file.inputStream().use { it.copyTo(out) }
                    }
                }
                if (type == ExportKind.PROJECT && pending != null) savedForReplacement = input
                message = R.string.score_exported
                reset()
            } finally { file.delete() }
        }
    }

    override fun onCleared() { stage(null) }
}

@Composable
internal fun scoreExports(): ScoreExportViewModel {
    val owner = LocalActivity.current as ViewModelStoreOwner
    return remember(owner) { ViewModelProvider(owner)[ScoreExportViewModel::class.java] }
}

/** Keep result registration stable even while the score page is off screen. */
@Composable
internal fun ScoreExportHost() {
    val model = scoreExports()
    val app = LocalContext.current.applicationContext
    val launcher = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        model.destination(app, result.data?.data?.takeIf { result.resultCode == Activity.RESULT_OK })
    }
    LaunchedEffect(model.phase) {
        model.beginPicker()?.let {
            try { launcher.launch(it) } catch (_: Exception) { model.failed() }
        }
    }
    LaunchedEffect(model.message) {
        if (model.message != 0) {
            Toast.makeText(app, model.message, Toast.LENGTH_LONG).show()
            model.clearMessage()
        }
    }
}
