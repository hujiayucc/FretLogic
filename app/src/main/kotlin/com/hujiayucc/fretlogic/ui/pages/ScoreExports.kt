package com.hujiayucc.fretlogic.ui.pages

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.audio.playback.ScorePcmRenderer
import com.hujiayucc.fretlogic.core.audio.playback.WavExporter
import com.hujiayucc.fretlogic.core.theory.codec.TablatureDraftMetadata
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.transcribe.TranscribePipelineFactory
import com.hujiayucc.fretlogic.workbench.ScoreDocument
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class ScoreExports(
    val busy: Boolean,
    val wav: androidx.activity.result.ActivityResultLauncher<String>,
    val json: androidx.activity.result.ActivityResultLauncher<String>
)

@Composable
internal fun rememberScoreExports(
    container: AppContainer, document: ScoreDocument, tab: TablatureScore?, tuning: Tuning,
    scoreCapo: Int, bpm: Int, voicings: List<ChordVoicing>
): ScoreExports {
    val prefs = container.preferences
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        if (uri != null) {
            val tabToExport = tab?.takeIf { score -> score.events.any { event -> event.notes.isNotEmpty() } }
            val voicingsToExport = voicings
            val bpmToExport = bpm
            val sampleRate = prefs.audioQuality.config?.sampleRateHz ?: ScorePcmRenderer.SAMPLE_RATE
            val soundBank = prefs.soundBank
            val capo = scoreCapo
            val countIn = prefs.countIn
            val metronome = prefs.metronome
            val rhythm = PresetCatalog.getRhythmPattern(prefs.rhythm)
            exporting = true
            scope.launch {
                var renderedFile: File? = null
                try {
                    withContext(Dispatchers.IO) {
                        renderedFile = File.createTempFile("fretlogic-score-", ".wav", context.cacheDir)
                        val renderer = if (tabToExport != null) {
                            ScorePcmRenderer.tablature(
                                tabToExport,
                                tuning,
                                capo,
                                bpmToExport,
                                soundBank,
                                soundBank.brightness,
                                loop = false,
                                countIn = countIn,
                                metronome = metronome,
                                sampleRate = sampleRate
                            )
                        } else {
                            check(voicingsToExport.isNotEmpty())
                            ScorePcmRenderer.chords(
                                voicingsToExport,
                                rhythm,
                                bpmToExport,
                                soundBank,
                                soundBank.brightness,
                                loop = false,
                                countIn = countIn,
                                metronome = metronome,
                                sampleRate = sampleRate,
                                instruments = document.chords?.bars.orEmpty().map { it.instruments }
                            )
                        }
                        WavExporter.writeScoreStereo16BitWav(requireNotNull(renderedFile), renderer)
                        val destination = requireNotNull(context.contentResolver.openOutputStream(uri, "wt"))
                        destination.use { output -> requireNotNull(renderedFile).inputStream().use { it.copyTo(output) } }
                    }
                    Toast.makeText(context, R.string.score_exported, Toast.LENGTH_SHORT).show()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    Toast.makeText(context, R.string.score_export_failed, Toast.LENGTH_LONG).show()
                } finally {
                    renderedFile?.delete()
                    exporting = false
                }
            }
        }
    }
    val jsonExportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val draft = document.draft
            exporting = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val meta = draft?.let { source ->
                            val id = source.history?.let { history ->
                                val version = java.util.UUID.randomUUID().toString()
                                TranscribePipelineFactory.createEditHistoryStore(context)
                                    .save(source.raw.cacheId, version, history.copy(exportedScore = tab))
                                version
                            }
                            TablatureDraftMetadata(true, source.raw.sourceUri, source.raw.cacheId, id)
                        }
                        val content = exportScoreJson(tab, document.chords, tuning, scoreCapo, bpm, meta)
                        val destination = requireNotNull(context.contentResolver.openOutputStream(uri, "wt"))
                        destination.bufferedWriter(Charsets.UTF_8).use { it.write(content) }
                    }
                    Toast.makeText(context, R.string.score_exported, Toast.LENGTH_SHORT).show()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    Toast.makeText(context, R.string.score_export_failed, Toast.LENGTH_LONG).show()
                } finally {
                    exporting = false
                }
            }
        }
    }

    return ScoreExports(exporting, exportPicker, jsonExportPicker)
}
