package com.hujiayucc.fretlogic.ui.pages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.ui.settings.WavOptions
import com.hujiayucc.fretlogic.core.audio.model.writtenOffset
import com.hujiayucc.fretlogic.core.audio.playback.RhythmSequencer
import com.hujiayucc.fretlogic.core.audio.playback.soundBank
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.ui.score.label
import com.hujiayucc.fretlogic.ui.components.displayLabel

internal fun progressionGrid(progression: Progression, shapes: List<ChordVoicing>, pattern: RhythmPattern,
    bpm: Int, capo: Int): TablatureScore {
    require(shapes.size == progression.bars.size)
    val events = shapes.flatMapIndexed { bar, shape ->
        pattern.steps.mapNotNull { step ->
            val tick = bar * pattern.stepsPerBar + step.stepIndex
            val plucks = RhythmSequencer.planRhythmStep(step, shape, tick, bpm)
            val notes = plucks.map { pluck ->
                val fret = shape.strings[pluck.stringIndex].displayFret(capo)
                TablatureNoteEvent(shape.strings.size - pluck.stringIndex, fret ?: 0,
                    if (pluck.midiNote == null) "DEAD_NOTE" else "PICK", pluck.velocity)
            }
            val art = when (step.action) {
                BeatActionType.STRUM_DOWN, BeatActionType.STRUM_UP -> step.action.name
                else -> "PICK"
            }
            if (notes.isEmpty()) null else TablatureScoreEvent(bar + 1, step.stepIndex, 1, art, notes)
        }
    }
    return TablatureScore(bpm, pattern.beatsPerBar, pattern.beatUnit, pattern.beatsPerBar * 4f / pattern.beatUnit,
        pattern.stepsPerBar * pattern.beatUnit / (4 * pattern.beatsPerBar), pattern.stepsPerBar, shapes.size, events,
        chordMarks = progression.bars.mapIndexed { i, bar -> TablatureChordMark(i + 1, 0, bar.chord.displayName()) },
        measureInstruments = progression.bars.mapIndexed { i, bar -> MeasureInstruments(i + 1, bar.instruments) })
}

internal fun ExportInput.prepareNotation(format: ScoreFormat): ExportScore {
    val qualities = doc.qualities(library)
    val source = doc.tab ?: progressionGrid(requireNotNull(doc.chords), shapes,
        PresetCatalog.getRhythmPattern(preferences.rhythm), bpm, capo)
    val cache = mutableMapOf<String, ChordVoicing?>()
    return ExportScore.prepare(source, tuning, capo, format, InstrumentId.valueOf(preferences.soundBank.name),
        doc.tab != null, InstrumentId.entries.associateWith { it.soundBank.writtenOffset(tuning) }) { symbol, string ->
        cache.getOrPut(symbol) {
            ChordParser.parse(symbol, qualities)?.let {
                VoicingGenerator.generateShapeOnCapo(it, tuning, capo, 1).firstOrNull()
            }
        }?.strings?.getOrNull(tuning.stringCount - string)?.displayFret(capo)
    }
}

@Composable
internal fun ExportDialogs(model: ScoreExportViewModel) {
    if (model.phase == ExportPhase.WAV_OPTIONS) {
        WavOptions(requireNotNull(model.request), model::confirmWav, model::cancel)
    }
    ExportProgressDialog(model.phase, model.kind, model::cancel)
    val request = model.notation
    if (model.phase == ExportPhase.CONFIRM && request != null) {
        val bpm = request.source.bpm
        val report = request.report
        AlertDialog(onDismissRequest = model::cancel, title = { Text(stringResource(R.string.export_compatibility)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                if (report.invalidBars.isNotEmpty()) Text(stringResource(R.string.export_invalid, report.invalidBars.joinToString()))
                for ((heading, items) in listOf(R.string.export_simplified to report.simplified, R.string.export_omitted to report.omitted)) {
                    if (items.isNotEmpty()) Text(stringResource(heading), style = MaterialTheme.typography.titleSmall)
                    for ((name, count) in items) {
                        val technique = TablatureTechnique.fromWireId(name)
                        val title = when {
                            technique != null -> stringResource(technique.label)
                            name == "OVERLAP" -> stringResource(R.string.export_overlap)
                            name == "CHORD_SYMBOL" -> stringResource(R.string.export_chord_symbol)
                            else -> NumberedNotationMarkKind.entries.firstOrNull { it.name == name }?.let {
                                NumberedNotationScoreMark(1, 0, it, if (it == NumberedNotationMarkKind.TEMPO) bpm.toString() else "").displayLabel()
                            } ?: name
                        }
                        Text("$title × $count")
                    }
                }
            } }, confirmButton = {
                if (report.invalidBars.isEmpty()) TextButton({ model.confirm() }) { Text(stringResource(R.string.project_continue)) }
            }, dismissButton = { TextButton(model::cancel) { Text(stringResource(R.string.label_cancel)) } })
    }
}

@Composable
internal fun ExportProgressDialog(phase: ExportPhase, kind: ExportKind, cancel: () -> Unit) {
    val title = when (phase) {
        ExportPhase.PREPARING -> stringResource(R.string.export_preparing)
        ExportPhase.RENDERING -> when (kind) {
            ExportKind.PROJECT -> stringResource(R.string.export_packaging)
            ExportKind.XML -> stringResource(R.string.export_format_progress, "MusicXML")
            else -> stringResource(R.string.export_format_progress, kind.name)
        }
        ExportPhase.COPYING -> stringResource(R.string.export_saving)
        else -> return
    }
    val canCancel = phase != ExportPhase.COPYING
    AlertDialog(
        onDismissRequest = { if (canCancel) cancel() },
        title = { Text(title) },
        text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
        confirmButton = {
            if (canCancel) TextButton(cancel) { Text(stringResource(R.string.label_cancel)) }
        }
    )
}
