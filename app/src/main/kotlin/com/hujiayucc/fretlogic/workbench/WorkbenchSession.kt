package com.hujiayucc.fretlogic.workbench

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.*

internal enum class WorkbenchPage { EXPLORER, HARMONY, TRANSPOSE, LAB, SCORES }

internal fun ChordVoicing.relativeFrets(): List<Int?> = strings.map { it.displayFret(capo) }

internal class WorkbenchSession {
    var page by mutableStateOf(WorkbenchPage.EXPLORER)
    var chord by mutableStateOf(ChordParser.parse("C")!!)
        private set
    var keepCapoShape by mutableStateOf(true)
        private set
    var keyRoot by mutableStateOf(NoteSpelling(NoteLetter.C))
    var mode by mutableStateOf(ScaleMode.MAJOR)
    var progression by mutableStateOf(ChordParser.buildPresetProgression(ProgressionPresetId.POP_AXIS, keyRoot))
    var selectedVoicingFrets by mutableStateOf<List<Int?>?>(null)
    var explorerView by mutableStateOf("diagram")
    var selectedBar by mutableIntStateOf(0)
    var debugFret by mutableStateOf<Int?>(null)
    var debugGeneration by mutableIntStateOf(0)
    var launchPreloadDone by mutableStateOf(false)
    var dualTrackPlaying by mutableStateOf(false)
    var playingVoicings by mutableStateOf<List<ChordVoicing>>(emptyList())
    var playbackPage by mutableStateOf<WorkbenchPage?>(null)
    var harmonyFocusedChord by mutableStateOf<ChordSpec?>(null)
    var transposeAuditionChord by mutableStateOf<ChordSpec?>(null)
    var labAvailableVoicings by mutableStateOf<List<ChordVoicing>>(emptyList())
    val scores = ScoreEditorStore()

    var recentChords by mutableStateOf<List<ChordSpec>>(emptyList())
        private set

    fun rememberSoundingChord(value: ChordSpec) {
        if (recentChords.firstOrNull() != value) recentChords = (listOf(value) + recentChords.filter { it != value }).take(9)
    }

    fun showChord(selected: ChordSpec) {
        chord = selected
        selectedVoicingFrets = null
        debugFret = null
    }

    fun soundingChord(capo: Int): ChordSpec =
        if (keepCapoShape) chord.transposedBySemitones(capo) else chord

    fun capoShape(capo: Int): ChordSpec =
        if (keepCapoShape) chord else chord.transposedBySemitones(-capo)

    fun showSoundingChord(selected: ChordSpec, capo: Int) {
        showChord(if (keepCapoShape) selected.transposedBySemitones(-capo) else selected)
    }

    fun changeCapoMode(keepShape: Boolean, capo: Int) {
        if (keepShape == keepCapoShape) return
        chord = if (keepShape) capoShape(capo) else soundingChord(capo)
        keepCapoShape = keepShape
    }

    fun selectVoicing(voicing: ChordVoicing) {
        selectedVoicingFrets = voicing.relativeFrets()
    }

    fun selectedVoicing(voicings: List<ChordVoicing>): ChordVoicing? {
        val selected = selectedVoicingFrets?.let { frets -> voicings.firstOrNull { it.relativeFrets() == frets } }
        return selected ?: voicings.firstOrNull()
    }

    fun selectChordRoot(root: NoteSpelling) {
        showChord(chord.copy(root = root, bass = null))
    }

    fun replaceProgression(value: Progression) {
        progression = value
        selectedBar = selectedBar.coerceIn(value.bars.indices)
    }
}

/** Only state that applying a capo suggestion can change. Never roll back unrelated preferences. */
internal data class TransposeSnapshot(
    val key: NoteSpelling,
    val mode: ScaleMode,
    val progression: Progression,
    val selectedBar: Int,
    val chord: ChordSpec,
    val frets: List<Int?>?,
    val debugFret: Int?,
    val keepShape: Boolean,
    val capo: Int
)

internal fun WorkbenchSession.transposeSnapshot(capo: Int) = TransposeSnapshot(
    keyRoot, mode, progression, selectedBar, chord, selectedVoicingFrets, debugFret, keepCapoShape, capo
)

internal fun WorkbenchSession.restoreTransposition(before: TransposeSnapshot, applied: TransposeSnapshot, capo: Int): Boolean {
    if (transposeSnapshot(capo) != applied) return false
    keyRoot = before.key
    mode = before.mode
    replaceProgression(before.progression)
    selectedBar = before.selectedBar
    showChord(before.chord)
    selectedVoicingFrets = before.frets
    debugFret = before.debugFret
    return true
}
