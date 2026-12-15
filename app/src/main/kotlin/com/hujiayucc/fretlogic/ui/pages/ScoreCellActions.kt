package com.hujiayucc.fretlogic.ui.pages

import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.workbench.ScoreEditorViewModel

internal class ScoreCellActions(
    private val editor: ScoreEditorViewModel,
    private val tab: TablatureScore?,
    private val maximumFret: (Int) -> Int,
    private val qualities: List<ChordQualitySpec>,
    private val editingNumberedNotationMark: NumberedNotationScoreMark?,
    private val showCell: (TablatureCellPosition?) -> Unit,
    private val closeChord: () -> Unit,
    private val closeMark: () -> Unit,
    private val onError: (Int) -> Unit,
    private val commit: (TablatureScore, Int, Int?) -> Unit
) {
    private fun applyTablatureUpdate(updated: TablatureScore, selectedMeasure: Int, structure: Int? = null) =
        commit(updated, selectedMeasure, structure)

    fun saveCellNote(
        position: TablatureCellPosition,
        originalNote: TablatureNoteEvent?,
        tick: Int,
        stringNumber: Int,
        fret: Int,
        art: String,
        chordReference: Boolean,
        durationTicks: Int,
        applyArtToBeat: Boolean = false,
        edit: TabTechniqueEdit = TabTechniqueEdit()
    ) {
        val score = editor.doc.tab ?: tab ?: return
        if (chordReference && score.effectiveChordMarkFor(position.measure, tick) == null) {
            onError(R.string.score_chord_reference_missing)
            return
        }
        val note = TablatureNoteEvent(
            stringNumber = stringNumber,
            fret = fret,
            art = art,
            velocity = originalNote?.velocity ?: 0.85f,
            chordReference = chordReference,
            durationTicks = durationTicks,
            harmonicNodeFret = edit.node
        )
        val updated = score.editTabCell(position, originalNote, tick, note, applyArtToBeat, edit).getOrElse {
            onError(R.string.tab_invalid)
            return
        }
        applyTablatureUpdate(updated, selectedMeasure = position.measure)
        showCell(null)
    }

    fun addCellNote(measure: Int, tick: Int, stringNumber: Int, value: String, duration: Int): TablatureScore? {
        val score = editor.doc.tab ?: tab ?: return null
        // Inline input adds notes only. A stale cursor must never overwrite an existing onset.
        if (measure !in 1..score.measureCount || tick !in 0 until score.measureTicks ||
            stringNumber !in 1..6 || score.events.any { event ->
                event.measure == measure && event.startTick == tick && event.notes.any { it.stringNumber == stringNumber }
            }
        ) return null
        val chordReference = value.equals("X", ignoreCase = true)
        val fret = if (chordReference || value == "×") 0 else value.toIntOrNull()?.takeIf { it in 0..maximumFret(measure) } ?: return null
        if (chordReference && score.effectiveChordMarkFor(measure, tick) == null) {
            onError(R.string.score_chord_reference_missing)
            return null
        }
        val existingOnsetArts = score.events.asSequence()
            .filter { it.measure == measure && it.startTick == tick }
            .flatMap { it.notes.asSequence() }
            .map { it.art }
            .distinct()
            .toList()
        val inheritedSweepArt = existingOnsetArts.singleOrNull()?.takeIf { it in scoreSweepTechniques } ?: "PICK"
        val note = TablatureNoteEvent(
            stringNumber = stringNumber,
            fret = fret,
            art = if (value == "×") "DEAD_NOTE" else inheritedSweepArt,
            chordReference = chordReference,
            durationTicks = duration.coerceIn(1, score.measureTicks - tick)
        )
        val updated = score.withNoteAt(measure, tick, stringNumber, note).getOrNull() ?: return null
        applyTablatureUpdate(updated, selectedMeasure = measure)
        return updated
    }

    fun insertBeat(position: TablatureCellPosition, tick: Int) {
        val score = editor.doc.tab ?: tab ?: return
        val updated = score.withInsertedBeat(position.measure, tick).getOrNull() ?: return
        applyTablatureUpdate(updated, structure = position.measure, selectedMeasure = position.measure)
        showCell(TablatureCellPosition(position.measure, (tick + 1).coerceAtMost(updated.measureTicks - 1), position.stringNumber))
    }

    fun deleteBeat(position: TablatureCellPosition, tick: Int) {
        val score = editor.doc.tab ?: tab ?: return
        val updated = score.withoutBeat(position.measure, tick).getOrNull() ?: return
        applyTablatureUpdate(updated, structure = position.measure, selectedMeasure = position.measure)
        showCell(null)
    }

    fun deleteCellNote(position: TablatureCellPosition) {
        val score = editor.doc.tab ?: tab ?: return
        val updated = score.withNoteAt(position.measure, position.tick, position.stringNumber, null).getOrNull()
            ?: return
        applyTablatureUpdate(updated, selectedMeasure = position.measure)
        showCell(null)
    }

    fun saveChordMark(measure: Int, fromTick: Int?, toTick: Int, chordSymbol: String) {
        val score = editor.doc.tab ?: tab ?: return
        val updated = score.withMovedChordMark(
            measure = measure,
            fromTick = fromTick,
            toTick = toTick,
            chordSymbol = chordSymbol,
            customQualities = qualities
        ).getOrElse {
            onError(R.string.score_chord_invalid)
            return
        }
        applyTablatureUpdate(updated, selectedMeasure = measure)
        closeChord()
    }

    fun deleteChordMark(measure: Int, tick: Int) {
        val score = editor.doc.tab ?: tab ?: return
        applyTablatureUpdate(score.withoutChordMark(measure, tick), selectedMeasure = measure)
        closeChord()
    }

    fun saveNumberedNotationMark(mark: NumberedNotationScoreMark) {
        var score = editor.doc.tab ?: tab ?: return
        editingNumberedNotationMark?.let { original ->
            if (original.measure != mark.measure || original.startTick != mark.startTick || original.kind != mark.kind) {
                score = score.withoutNumberedNotationMark(original.measure, original.startTick, original.kind)
            }
        }
        val updated = score.withNumberedNotationMark(mark).getOrElse {
            onError(R.string.score_numbered_notation_mark_invalid)
            return
        }
        applyTablatureUpdate(updated, selectedMeasure = mark.measure)
        closeMark()
    }

    fun deleteNumberedNotationMark(mark: NumberedNotationScoreMark) {
        val score = editor.doc.tab ?: tab ?: return
        applyTablatureUpdate(
            score.withoutNumberedNotationMark(mark.measure, mark.startTick, mark.kind),
            selectedMeasure = mark.measure
        )
        closeMark()
    }
}
