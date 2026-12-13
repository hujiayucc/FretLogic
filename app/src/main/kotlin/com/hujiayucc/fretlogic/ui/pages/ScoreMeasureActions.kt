package com.hujiayucc.fretlogic.ui.pages

import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.workbench.ScoreEditorViewModel

internal class ScoreMeasureActions(
    private val editor: ScoreEditorViewModel,
    private val tab: TablatureScore?,
    private val notify: (Int, Int) -> Unit,
    private val onPasteFailure: () -> Unit,
    private val commit: (TablatureScore, Int, Int?) -> Unit
) {
    private val selectedMeasures get() = editor.doc.selection.orEmpty()
    private fun exitMultiSelect() = editor.select(null)
    private fun applyTablatureUpdate(updated: TablatureScore, selectedMeasure: Int, structure: Int? = null) =
        commit(updated, selectedMeasure, structure)

    fun toggleMeasureSelection(measure: Int) {
        val count = (editor.doc.tab ?: tab)?.measureCount ?: return
        if (measure !in 1..count) return
        editor.select(if (measure in selectedMeasures) selectedMeasures - measure else selectedMeasures + measure)
    }

    fun fillMeasureSelectionRange() {
        val min = selectedMeasures.minOrNull() ?: return
        val max = selectedMeasures.maxOrNull() ?: return
        editor.select((min..max).toSet())
    }

    fun copySelectedMeasures() {
        val score = editor.doc.tab ?: tab ?: return
        val validSelection = selectedMeasures.filter { it in 1..score.measureCount }.toSet()
        if (validSelection.isEmpty()) return
        val copied = score.copyMeasures(validSelection).getOrNull() ?: return
        editor.clipboard(copied)
        notify(R.plurals.score_copied_toast, copied.slices.size)
        exitMultiSelect()
    }

    fun cutSelectedMeasures() {
        val score = editor.doc.tab ?: tab ?: return
        val validSelection = selectedMeasures.filter { it in 1..score.measureCount }.toSet()
        if (validSelection.isEmpty()) return
        val copied = score.copyMeasures(validSelection).getOrNull() ?: return
        val focusMeasure = validSelection.minOrNull() ?: 1
        val updated = score.withoutMeasures(validSelection).getOrNull() ?: return
        editor.clipboard(copied)
        applyTablatureUpdate(updated, structure = focusMeasure, selectedMeasure = focusMeasure.coerceAtMost(updated.measureCount))
        exitMultiSelect()
        notify(R.plurals.score_cut_toast, copied.slices.size)
    }

    fun clearSelectedMeasures() {
        val score = editor.doc.tab ?: tab ?: return
        val validSelection = selectedMeasures.filter { it in 1..score.measureCount }.toSet()
        if (validSelection.isEmpty()) return
        val focusMeasure = validSelection.minOrNull() ?: 1
        val updated = score.withClearedMeasures(validSelection).getOrNull() ?: return
        applyTablatureUpdate(updated, selectedMeasure = focusMeasure)
        exitMultiSelect()
    }

    fun deleteSelectedMeasures(targets: Set<Int>) {
        val score = editor.doc.tab ?: tab ?: return
        val validTargets = targets.filter { it in 1..score.measureCount }.toSet()
        if (validTargets.isEmpty()) return
        val focusMeasure = validTargets.minOrNull() ?: 1
        val updated = score.withoutMeasures(validTargets).getOrNull() ?: return
        applyTablatureUpdate(updated, structure = focusMeasure, selectedMeasure = focusMeasure.coerceAtMost(updated.measureCount))
        exitMultiSelect()
    }

    fun pasteMeasuresAfter(afterMeasure: Int) {
        val score = editor.doc.tab ?: tab ?: return
        val clipboard = editor.state.value.clipboard ?: return
        val updated = score.withInsertedMeasuresAfter(afterMeasure.coerceIn(0, score.measureCount), clipboard).getOrElse {
            onPasteFailure()
            return
        }
        applyTablatureUpdate(updated, structure = afterMeasure + 1, selectedMeasure = (afterMeasure + 1).coerceIn(1, updated.measureCount))
    }

    fun pasteMeasuresReplace(startMeasure: Int) {
        val score = editor.doc.tab ?: tab ?: return
        val clipboard = editor.state.value.clipboard ?: return
        val updated = score.withReplacedMeasuresFrom(startMeasure.coerceIn(1, score.measureCount), clipboard).getOrElse {
            onPasteFailure()
            return
        }
        applyTablatureUpdate(updated, selectedMeasure = startMeasure.coerceIn(1, updated.measureCount),
            structure = (score.measureCount + 1).takeIf { updated.measureCount != score.measureCount })
    }
}
