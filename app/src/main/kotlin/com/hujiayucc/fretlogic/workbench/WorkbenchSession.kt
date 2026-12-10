package com.hujiayucc.fretlogic.workbench

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.theory.codec.TablatureMeasureClipboard
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.transcribe.api.RawTranscription
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig

internal enum class WorkbenchPage { EXPLORER, HARMONY, TRANSPOSE, LAB, SCORES }

internal data class TablatureEditSnapshot(val score: TablatureScore?, val selectedMeasure: Int)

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
    var playingVoicings by mutableStateOf<List<ChordVoicing>>(emptyList())
    var playbackPage by mutableStateOf<WorkbenchPage?>(null)
    var harmonyFocusedChord by mutableStateOf<ChordSpec?>(null)
    var transposeAuditionChord by mutableStateOf<ChordSpec?>(null)
    var labAvailableVoicings by mutableStateOf<List<ChordVoicing>>(emptyList())
    var tablatureScore by mutableStateOf<TablatureScore?>(null)
    var scoreProgression by mutableStateOf<Progression?>(null)
    var scoreTuning by mutableStateOf<Tuning?>(null)
    var scoreCapo by mutableStateOf<Int?>(null)
    var scoreStartBar by mutableStateOf<Int?>(null)
    var scoreBpm by mutableIntStateOf(96)
    var scoreMultiSelectMode by mutableStateOf(false)
    var scoreMultiSelectedMeasures by mutableStateOf<Set<Int>>(emptySet())
    var scoreMeasureClipboard by mutableStateOf<TablatureMeasureClipboard?>(null)
    var scoreTabUndoStack by mutableStateOf<List<TablatureEditSnapshot>>(emptyList())
    var scoreChordUndoStack by mutableStateOf<List<Progression>>(emptyList())
    var transcribeCacheId by mutableStateOf<String?>(null)
    var transcribeRaw by mutableStateOf<RawTranscription?>(null)
    var transcribeConfig by mutableStateOf<TranscriptionConfig?>(null)
    var isAiAudioDraft by mutableStateOf(false)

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
