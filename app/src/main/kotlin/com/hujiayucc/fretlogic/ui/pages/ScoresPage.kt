package com.hujiayucc.fretlogic.ui.pages
import com.hujiayucc.fretlogic.ui.shared.*
import com.hujiayucc.fretlogic.ui.navigation.*
import com.hujiayucc.fretlogic.ui.components.*
import com.hujiayucc.fretlogic.ui.score.*

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.workbench.TablatureEditSnapshot
import com.hujiayucc.fretlogic.workbench.WorkbenchPage
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.theory.codec.TablatureMeasureClipboard
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureChordMark
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ProgressionBar
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.core.audio.model.StrumMode
import com.hujiayucc.fretlogic.core.audio.playback.ScorePcmRenderer
import com.hujiayucc.fretlogic.core.audio.playback.WavExporter
import com.hujiayucc.fretlogic.ui.components.TablatureScoreCanvas
import com.hujiayucc.fretlogic.ui.theme.GlassSurface
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private data class TablatureCellPosition(val measure: Int, val tick: Int, val stringNumber: Int)
private data class TablatureChordPosition(val measure: Int, val tick: Int)
private val scoreSweepTechniques = setOf("STRUM_DOWN", "STRUM_UP", "ARP_ROLL", "ARP_DOWN")

private fun numberedSolfege(midiNote: Int, tonicPitchClass: Int, mode: ScaleMode): String {
    val scale = when (mode) {
        ScaleMode.MAJOR -> intArrayOf(0, 2, 4, 5, 7, 9, 11)
        ScaleMode.NATURAL_MINOR -> intArrayOf(0, 2, 3, 5, 7, 8, 10)
        ScaleMode.HARMONIC_MINOR -> intArrayOf(0, 2, 3, 5, 7, 8, 11)
        ScaleMode.DORIAN -> intArrayOf(0, 2, 3, 5, 7, 9, 10)
        ScaleMode.MIXOLYDIAN -> intArrayOf(0, 2, 4, 5, 7, 9, 10)
    }
    val referenceTonic = 48 + tonicPitchClass
    val rawOffset = midiNote - referenceTonic
    val octaveShift = rawOffset.floorDiv(12)
    val interval = rawOffset.mod(12)
    val exactDegree = scale.indexOf(interval)
    val degreeLabel = if (exactDegree >= 0) {
        (exactDegree + 1).toString()
    } else {
        val lowerDegree = scale.indices.lastOrNull { scale[it] < interval } ?: scale.lastIndex
        val upperDegree = scale.indices.firstOrNull { scale[it] > interval } ?: 0
        val lowerDistance = if (scale[lowerDegree] < interval) {
            interval - scale[lowerDegree]
        } else interval + 12 - scale[lowerDegree]
        val upperDistance = if (scale[upperDegree] > interval) {
            scale[upperDegree] - interval
        } else scale[upperDegree] + 12 - interval
        if (lowerDistance <= upperDistance) "#${lowerDegree + 1}" else "b${upperDegree + 1}"
    }
    return when {
        octaveShift > 0 -> degreeLabel + "'".repeat(octaveShift)
        octaveShift < 0 -> ",".repeat(-octaveShift) + degreeLabel
        else -> degreeLabel
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScoresPage(
    container: AppContainer, tuning: Tuning, navigationScroll: FloatingNavigationScroll?,
    staffPadding: PaddingValues = PaddingValues(0.dp),
    onReady: () -> Unit = {}
) {
    val session = container.session
    val prefs = container.preferences
    val pageActive = LocalWorkbenchPageActive.current
    val maximumFret = (prefs.soundBank.maxPlayableFret - prefs.capo).coerceAtLeast(0)
    val audio = container.audio
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chords = session.scoreProgression
    val blankTab = remember(prefs.bpm) {
        TablatureScore(
            bpm = prefs.bpm,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 1,
            events = emptyList(),
            systemEndMeasures = listOf(1)
        )
    }
    val tab = session.tablatureScore ?: blankTab.takeIf { chords == null }
    val timeSignatures = remember {
        listOf(2 to 4, 3 to 4, 4 to 4, 5 to 4, 6 to 4, 2 to 8, 3 to 8, 4 to 8, 5 to 8, 6 to 8, 7 to 8, 9 to 8, 12 to 8)
    }
    val timeSignatureOptions = timeSignatures.map { (numerator, beatUnit) -> "$numerator/$beatUnit" }
    val capoOptions = remember { (0..11).map(Int::toString) }
    val notationModes = TablatureNotationMode.entries
    val notationModeOptions = listOf(
        stringResource(R.string.score_notation_tab),
        stringResource(R.string.score_notation_solfege),
        stringResource(R.string.score_notation_rhythm)
    )
    var importing by rememberSaveable { mutableStateOf(false) }
    var creatingAi by rememberSaveable { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exportMenuOpen by remember { mutableStateOf(false) }
    var selectedMeasureForActions by rememberSaveable { mutableIntStateOf(0) }
    var pendingDeleteMeasure by rememberSaveable { mutableIntStateOf(0) }
    var pendingDeleteMultiMeasures by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var editingCell by remember { mutableStateOf<TablatureCellPosition?>(null) }
    var editingChordPosition by remember { mutableStateOf<TablatureChordPosition?>(null) }
    var editingProgressionBarIndex by rememberSaveable { mutableIntStateOf(-1) }
    var addingProgressionChord by rememberSaveable { mutableStateOf(false) }
    var notationModeIndex by rememberSaveable { mutableIntStateOf(0) }
    val notationMode = notationModes[notationModeIndex.coerceIn(notationModes.indices)]
    val quickChords = remember(session.keyRoot, session.mode, prefs.capo) {
        val effectiveKey = if (prefs.capo > 0) {
            PitchSpelling.canonicalMajorKeySpelling(session.keyRoot.pitchClass + -prefs.capo)
        } else session.keyRoot
        (listOf("I", "ii", "iii", "IV", "V", "vi", "V7")
            .mapNotNull { ChordParser.parseRomanNumeral(it, effectiveKey, session.mode)?.displayName() } +
            listOf("C", "G", "Am", "Em", "F", "Dm", "D", "A", "E", "G7", "Cmaj7", "Fmaj7"))
            .distinct()
    }
    val referenceChordVoicings by produceState<Map<String, ChordVoicing>>(
        emptyMap(), tab?.chordMarks, tuning, prefs.capo, container.library.customChordQualities
    ) {
        value = calculate {
            tab?.chordMarks.orEmpty().map { it.chordSymbol }.distinct().mapNotNull { symbol ->
                val chord = ChordParser.parse(symbol, container.library.customChordQualities) ?: return@mapNotNull null
                VoicingGenerator.generateShapeOnCapo(chord, tuning, prefs.capo, limit = 1).firstOrNull()
                    ?.let { symbol to it }
            }.toMap()
        }
    }
    val solfegeNoteLabel: (Int, Int, TablatureNoteEvent) -> String = { measure, tick, note ->
        val openMidi = tuning.openMidiNotes.getOrNull(tuning.stringCount - note.stringNumber)
        val midiNote = if (note.chordReference) {
            val mark = tab?.effectiveChordMarkFor(measure, tick)
            val string = mark?.let { referenceChordVoicings[it.chordSymbol] }
                ?.strings?.getOrNull(tuning.stringCount - note.stringNumber)
            string?.midiNote
        } else {
            openMidi?.plus(prefs.capo + note.fret)
        }
        when {
            midiNote != null -> numberedSolfege(midiNote, session.keyRoot.pitchClass.value, session.mode)
            note.chordReference -> "×"
            else -> note.fret.toString()
        }
    }
    var bpm by rememberSaveable { mutableIntStateOf(tab?.bpm ?: prefs.bpm) }
    LaunchedEffect(bpm) { session.scoreBpm = bpm }
    LaunchedEffect(prefs.bpm, session.tablatureScore, chords) {
        if (session.tablatureScore == null && chords == null) bpm = prefs.bpm
    }
    val playing by audio.isPlaying.collectAsState()
    val scorePlaying = playing && session.playbackPage == WorkbenchPage.SCORES
    val playbackPosition by audio.playbackPosition.collectAsState()
    val tick = playbackPosition.takeIf { scorePlaying }
    val selectedBar = tick?.takeUnless { it.isCountIn }?.barIndex ?: session.scoreStartBar
    val tabHasNotes = tab?.events?.any { it.notes.isNotEmpty() } == true
    val voicings by produceState(emptyList(), chords, tuning, prefs.capo) {
        value = emptyList()
        value = calculate {
            val shapes = chords?.bars.orEmpty().map { it.chord }.distinct().associateWith {
                VoicingGenerator.generateShapeOnCapo(it, tuning, prefs.capo, 1).firstOrNull()
            }
            chords?.bars.orEmpty().map { shapes[it.chord] ?: return@calculate emptyList() }
        }
    }
    LaunchedEffect(tab != null, chords, voicings.isNotEmpty()) {
        if (tab != null || chords == null || voicings.isNotEmpty()) onReady()
    }

    val canExport = !exporting && ((tabHasNotes && tuning.stringCount == 6) || voicings.isNotEmpty())
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        if (uri != null) {
            val tabToExport = tab?.takeIf { score -> score.events.any { event -> event.notes.isNotEmpty() } }
            val voicingsToExport = voicings
            val bpmToExport = bpm
            val sampleRate = prefs.audioQuality.config?.sampleRateHz ?: ScorePcmRenderer.SAMPLE_RATE
            val soundBank = prefs.soundBank
            val capo = prefs.capo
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
                                sampleRate = sampleRate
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
            val content = exportScoreJson(tab, chords, tuning, prefs.capo, bpm)
            exporting = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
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

    fun playFrom(index: Int, countIn: Boolean) {
        session.playbackPage = WorkbenchPage.SCORES
        if (tab != null) audio.startTablature(tab, tuning, prefs.capo, bpm, prefs.loop, index, countIn)
        else audio.startScoreProgression(voicings, PresetCatalog.getRhythmPattern(prefs.rhythm), bpm, prefs.loop, index, countIn)
    }

    fun selectBar(index: Int) {
        session.scoreStartBar = index
        if (audio.isPlaying.value && session.playbackPage == WorkbenchPage.SCORES && !audio.seekToScoreBar(index)) {
            playFrom(index, countIn = false)
        }
    }

    fun applyTablatureUpdate(
        updated: TablatureScore,
        selectedMeasure: Int = selectedMeasureForActions,
        recordUndo: Boolean = true
    ) {
        if (recordUndo) {
            session.scoreTabUndoStack = (session.scoreTabUndoStack + TablatureEditSnapshot(session.tablatureScore, selectedMeasureForActions)).takeLast(30)
        }
        if (audio.isPlaying.value && session.playbackPage == WorkbenchPage.SCORES) audio.stop()
        session.tablatureScore = updated
        val normalizedMeasure = selectedMeasure.takeIf { it in 1..updated.measureCount }
            ?: selectedMeasureForActions.takeIf { it in 1..updated.measureCount }
            ?: 1
        selectedMeasureForActions = normalizedMeasure
        session.scoreStartBar = normalizedMeasure - 1
        session.scoreMultiSelectedMeasures = session.scoreMultiSelectedMeasures.filter { it in 1..updated.measureCount }.toSet()
    }

    fun applyChordSheetUpdate(updated: Progression, startBar: Int?) {
        chords?.let { current ->
            session.scoreChordUndoStack = (session.scoreChordUndoStack + current).takeLast(30)
        }
        if (scorePlaying) audio.stop()
        session.scoreProgression = updated
        session.scoreStartBar = startBar?.coerceIn(updated.bars.indices)
    }

    fun undoLastEdit() {
        if (tab != null) {
            val snapshot = session.scoreTabUndoStack.lastOrNull() ?: return
            session.scoreTabUndoStack = session.scoreTabUndoStack.dropLast(1)
            if (audio.isPlaying.value && session.playbackPage == WorkbenchPage.SCORES) audio.stop()
            session.tablatureScore = snapshot.score
            val count = snapshot.score?.measureCount ?: blankTab.measureCount
            val restoredMeasure = snapshot.selectedMeasure.coerceIn(0, count)
            selectedMeasureForActions = restoredMeasure
            session.scoreStartBar = if (restoredMeasure in 1..count) restoredMeasure - 1 else null
            bpm = snapshot.score?.bpm ?: prefs.bpm
            session.scoreMultiSelectedMeasures = session.scoreMultiSelectedMeasures.filter { it in 1..count }.toSet()
        } else if (chords != null) {
            val previous = session.scoreChordUndoStack.lastOrNull() ?: return
            session.scoreChordUndoStack = session.scoreChordUndoStack.dropLast(1)
            if (scorePlaying) audio.stop()
            session.scoreProgression = previous
            session.scoreStartBar = session.scoreStartBar?.coerceIn(previous.bars.indices)
        }
    }

    fun commitTempo(targetBpm: Int) {
        val maxBpm = if (tab != null) 240 else 200
        val clamped = targetBpm.coerceIn(40, maxBpm)
        bpm = clamped
        if (scorePlaying) audio.stop()
        session.tablatureScore?.let { current ->
            if (current.bpm != clamped) {
                session.tablatureScore = current.copy(bpm = clamped)
            }
        }
    }

    fun exitMultiSelect() {
        session.scoreMultiSelectMode = false
        session.scoreMultiSelectedMeasures = emptySet()
    }

    fun clearScore() {
        if (scorePlaying) audio.stop()
        session.scoreStartBar = null
        session.scoreProgression = null
        session.tablatureScore = null
        selectedMeasureForActions = 0
        pendingDeleteMeasure = 0
        exitMultiSelect()
        pendingDeleteMultiMeasures = emptySet()
        session.scoreTabUndoStack = emptyList()
        session.scoreChordUndoStack = emptyList()
        bpm = prefs.bpm
    }

    fun enterMultiSelect(initialMeasure: Int? = null) {
        val score = session.tablatureScore ?: tab ?: return
        editingCell = null
        editingChordPosition = null
        val seed = (initialMeasure ?: selectedMeasureForActions.takeIf { it in 1..score.measureCount } ?: 1)
            .coerceIn(1, score.measureCount)
        session.scoreMultiSelectMode = true
        session.scoreMultiSelectedMeasures = setOf(seed)
    }

    fun toggleMeasureSelection(measure: Int) {
        val count = (session.tablatureScore ?: tab)?.measureCount ?: return
        if (measure !in 1..count) return
        session.scoreMultiSelectedMeasures = if (measure in session.scoreMultiSelectedMeasures) {
            session.scoreMultiSelectedMeasures - measure
        } else {
            session.scoreMultiSelectedMeasures + measure
        }
    }

    fun fillMeasureSelectionRange() {
        val min = session.scoreMultiSelectedMeasures.minOrNull() ?: return
        val max = session.scoreMultiSelectedMeasures.maxOrNull() ?: return
        session.scoreMultiSelectedMeasures = (min..max).toSet()
    }

    fun copySelectedMeasures() {
        val score = session.tablatureScore ?: tab ?: return
        val validSelection = session.scoreMultiSelectedMeasures.filter { it in 1..score.measureCount }.toSet()
        if (validSelection.isEmpty()) return
        val copied = score.copyMeasures(validSelection).getOrNull() ?: return
        session.scoreMeasureClipboard = copied
        Toast.makeText(context, context.getString(R.string.score_copied_toast, copied.slices.size), Toast.LENGTH_SHORT).show()
        exitMultiSelect()
    }

    fun cutSelectedMeasures() {
        val score = session.tablatureScore ?: tab ?: return
        val validSelection = session.scoreMultiSelectedMeasures.filter { it in 1..score.measureCount }.toSet()
        if (validSelection.isEmpty()) return
        val copied = score.copyMeasures(validSelection).getOrNull() ?: return
        val focusMeasure = validSelection.minOrNull() ?: 1
        val updated = score.withoutMeasures(validSelection).getOrNull() ?: return
        session.scoreMeasureClipboard = copied
        exitMultiSelect()
        applyTablatureUpdate(updated, selectedMeasure = focusMeasure.coerceAtMost(updated.measureCount))
        Toast.makeText(context, context.getString(R.string.score_cut_toast, copied.slices.size), Toast.LENGTH_SHORT).show()
    }

    fun clearSelectedMeasures() {
        val score = session.tablatureScore ?: tab ?: return
        val validSelection = session.scoreMultiSelectedMeasures.filter { it in 1..score.measureCount }.toSet()
        if (validSelection.isEmpty()) return
        val focusMeasure = validSelection.minOrNull() ?: 1
        val updated = score.withClearedMeasures(validSelection).getOrNull() ?: return
        exitMultiSelect()
        applyTablatureUpdate(updated, selectedMeasure = focusMeasure)
    }

    fun deleteSelectedMeasures(targets: Set<Int>) {
        val score = session.tablatureScore ?: tab ?: return
        val validTargets = targets.filter { it in 1..score.measureCount }.toSet()
        if (validTargets.isEmpty()) return
        val focusMeasure = validTargets.minOrNull() ?: 1
        val updated = score.withoutMeasures(validTargets).getOrNull() ?: return
        exitMultiSelect()
        applyTablatureUpdate(updated, selectedMeasure = focusMeasure.coerceAtMost(updated.measureCount))
    }

    fun pasteMeasuresAfter(afterMeasure: Int) {
        val score = session.tablatureScore ?: tab ?: return
        val clipboard = session.scoreMeasureClipboard ?: return
        val updated = score.withInsertedMeasuresAfter(afterMeasure.coerceIn(0, score.measureCount), clipboard).getOrElse {
            Toast.makeText(context, R.string.score_paste_failed, Toast.LENGTH_LONG).show()
            return
        }
        applyTablatureUpdate(updated, selectedMeasure = (afterMeasure + 1).coerceIn(1, updated.measureCount))
    }

    fun pasteMeasuresReplace(startMeasure: Int) {
        val score = session.tablatureScore ?: tab ?: return
        val clipboard = session.scoreMeasureClipboard ?: return
        val updated = score.withReplacedMeasuresFrom(startMeasure.coerceIn(1, score.measureCount), clipboard).getOrElse {
            Toast.makeText(context, R.string.score_paste_failed, Toast.LENGTH_LONG).show()
            return
        }
        applyTablatureUpdate(updated, selectedMeasure = startMeasure.coerceIn(1, updated.measureCount))
    }

    LaunchedEffect(pageActive) {
        if (!pageActive) {
            exitMultiSelect()
            editingCell = null
            editingChordPosition = null
            exportMenuOpen = false
            pendingDeleteMeasure = 0
            pendingDeleteMultiMeasures = emptySet()
            editingProgressionBarIndex = -1
            addingProgressionChord = false
        }
    }
    BackHandler(enabled = pageActive && session.scoreMultiSelectMode) { exitMultiSelect() }

    fun appendMeasure() {
        val score = tab ?: return
        val newCount = score.measureCount + 1
        val systemEnds = score.systemEndMeasures.filter { it < score.measureCount } + newCount
        val updated = score.copy(
            bpm = bpm,
            measureCount = newCount,
            systemEndMeasures = systemEnds
        ).withEditedEvents(score.events).getOrThrow()
        applyTablatureUpdate(updated, selectedMeasure = newCount)
    }

    fun deleteMeasure(measure: Int) {
        val score = session.tablatureScore ?: return
        val updated = score.withoutMeasure(measure).getOrNull() ?: return
        val selectedMeasure = measure.coerceAtMost(updated.measureCount)
        applyTablatureUpdate(updated, selectedMeasure = selectedMeasure)
    }

    fun changeTimeSignature(numerator: Int, beatUnit: Int) {
        val score = session.tablatureScore ?: tab ?: return
        val updated = score.withTimeSignature(numerator, beatUnit).getOrElse {
            Toast.makeText(context, R.string.score_time_signature_failed, Toast.LENGTH_LONG).show()
            return
        }
        applyTablatureUpdate(updated)
    }

    fun saveCellNote(
        position: TablatureCellPosition,
        originalNote: TablatureNoteEvent?,
        tick: Int,
        stringNumber: Int,
        fret: Int,
        art: String,
        chordReference: Boolean,
        durationTicks: Int,
        applyArtToBeat: Boolean = false
    ) {
        var score = session.tablatureScore ?: tab ?: return
        if (originalNote != null && (tick != position.tick || stringNumber != position.stringNumber)) {
            score = score.withNoteAt(position.measure, position.tick, position.stringNumber, null).getOrNull()
                ?: return
        }
        if (chordReference && score.effectiveChordMarkFor(position.measure, tick) == null) {
            Toast.makeText(context, R.string.score_chord_reference_missing, Toast.LENGTH_LONG).show()
            return
        }
        val note = TablatureNoteEvent(
            stringNumber = stringNumber,
            fret = fret,
            art = art,
            velocity = originalNote?.velocity ?: 0.85f,
            chordReference = chordReference
        )
        val noteWithDuration = note.copy(durationTicks = durationTicks)
        var updated = score.withNoteAt(position.measure, tick, stringNumber, noteWithDuration).getOrNull() ?: return
        if (applyArtToBeat) {
            val syncedEvents = updated.events.map { event ->
                if (event.measure == position.measure && event.startTick == tick && event.notes.isNotEmpty()) {
                    event.copy(notes = event.notes.map { existing -> existing.copy(art = art) })
                } else event
            }
            updated = updated.withEditedEvents(syncedEvents).getOrNull() ?: return
        }
        applyTablatureUpdate(updated, selectedMeasure = position.measure)
        editingCell = null
    }

    fun addCellNote(measure: Int, tick: Int, stringNumber: Int, value: String) {
        val score = session.tablatureScore ?: tab ?: return
        val chordReference = value.equals("X", ignoreCase = true)
        val fret = if (chordReference) 0 else value.toIntOrNull()?.takeIf { it in 0..maximumFret } ?: return
        if (chordReference && score.effectiveChordMarkFor(measure, tick) == null) {
            Toast.makeText(context, R.string.score_chord_reference_missing, Toast.LENGTH_LONG).show()
            return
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
            art = inheritedSweepArt,
            chordReference = chordReference,
            durationTicks = minOf(score.ticksPerBeat, score.measureTicks - tick).coerceAtLeast(1)
        )
        val updated = score.withNoteAt(measure, tick, stringNumber, note).getOrNull() ?: return
        applyTablatureUpdate(updated, selectedMeasure = measure)
    }

    fun insertBeat(position: TablatureCellPosition, tick: Int) {
        val score = session.tablatureScore ?: tab ?: return
        val updated = score.withInsertedBeat(position.measure, tick).getOrNull() ?: return
        applyTablatureUpdate(updated, selectedMeasure = position.measure)
        editingCell = TablatureCellPosition(position.measure, (tick + 1).coerceAtMost(updated.measureTicks - 1), position.stringNumber)
    }

    fun deleteBeat(position: TablatureCellPosition, tick: Int) {
        val score = session.tablatureScore ?: tab ?: return
        val updated = score.withoutBeat(position.measure, tick).getOrNull() ?: return
        applyTablatureUpdate(updated, selectedMeasure = position.measure)
        editingCell = null
    }

    fun deleteCellNote(position: TablatureCellPosition) {
        val score = session.tablatureScore ?: tab ?: return
        val updated = score.withNoteAt(position.measure, position.tick, position.stringNumber, null).getOrNull()
            ?: return
        applyTablatureUpdate(updated, selectedMeasure = position.measure)
        editingCell = null
    }

    fun saveChordMark(measure: Int, fromTick: Int?, toTick: Int, chordSymbol: String) {
        val score = session.tablatureScore ?: tab ?: return
        val updated = score.withMovedChordMark(
            measure = measure,
            fromTick = fromTick,
            toTick = toTick,
            chordSymbol = chordSymbol,
            customQualities = container.library.customChordQualities
        ).getOrElse {
            Toast.makeText(context, R.string.score_chord_invalid, Toast.LENGTH_LONG).show()
            return
        }
        applyTablatureUpdate(updated, selectedMeasure = measure)
        editingChordPosition = null
    }

    fun deleteChordMark(measure: Int, tick: Int) {
        val score = session.tablatureScore ?: tab ?: return
        applyTablatureUpdate(score.withoutChordMark(measure, tick), selectedMeasure = measure)
        editingChordPosition = null
    }

    fun auditionNoteOrChord(measure: Int, tick: Int, stringNumber: Int, fret: Int, chordReference: Boolean) {
        if (scorePlaying) audio.stop()
        if (chordReference) {
            val mark = (session.tablatureScore ?: tab)?.effectiveChordMarkFor(measure, tick) ?: return
            val cached = referenceChordVoicings[mark.chordSymbol]
            if (cached != null) {
                cached.strings.getOrNull(tuning.stringCount - stringNumber)?.midiNote?.let(audio::playNote)
                return
            }
            val chord = ChordParser.parse(mark.chordSymbol, container.library.customChordQualities) ?: return
            val capo = prefs.capo
            scope.launch {
                val voicing = calculate {
                    VoicingGenerator.generateShapeOnCapo(chord, tuning, capo, limit = 1).firstOrNull()
                } ?: return@launch
                voicing.strings.getOrNull(tuning.stringCount - stringNumber)?.midiNote?.let(audio::playNote)
            }
            return
        }
        val openMidi = tuning.openMidiNotes.getOrNull(tuning.stringCount - stringNumber) ?: return
        audio.playNote(openMidi + prefs.capo + fret)
    }

    val controls: @Composable () -> Unit = {
        if (container.storageError) Text(stringResource(R.string.label_storage_failed), color = MaterialTheme.colorScheme.error)
        val hasLoadedContent = session.tablatureScore != null || chords != null
        if (tab != null || chords != null) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedButton({ importing = true }) { Text(stringResource(R.string.score_import_title), maxLines = 1) }
                OutlinedButton({ creatingAi = true }) { Text(stringResource(R.string.ai_create_title), maxLines = 1) }
                Button({
                    if (scorePlaying) audio.stop() else playFrom(session.scoreStartBar ?: 0, prefs.countIn)
                }, enabled = scorePlaying || (tabHasNotes && tuning.stringCount == 6) || voicings.isNotEmpty()) {
                    Text(stringResource(if (scorePlaying) R.string.label_stop else R.string.label_play), maxLines = 1)
                }
                val canUndo = if (tab != null) session.scoreTabUndoStack.isNotEmpty()
                    else session.scoreChordUndoStack.isNotEmpty()
                if (canUndo) {
                    OutlinedButton(::undoLastEdit) { Text(stringResource(R.string.score_undo), maxLines = 1) }
                }
                Box {
                    IconButton(
                        onClick = { exportMenuOpen = true },
                        enabled = canExport,
                        modifier = Modifier.semantics {
                            contentDescription = context.getString(R.string.score_export_menu)
                        }
                    ) {
                        val dotColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                            alpha = if (canExport) 1f else 0.38f
                        )
                        Canvas(Modifier.size(24.dp)) {
                            val dotRadius = 2.dp.toPx()
                            val centerX = size.width / 2f
                            for (position in 1..3) {
                                drawCircle(
                                    color = dotColor,
                                    radius = dotRadius,
                                    center = androidx.compose.ui.geometry.Offset(
                                        centerX,
                                        size.height * position / 4f
                                    )
                                )
                            }
                        }
                    }
                    DropdownMenu(
                        expanded = exportMenuOpen && canExport,
                        onDismissRequest = { exportMenuOpen = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.score_export_wav)) },
                            onClick = {
                                exportMenuOpen = false
                                exportPicker.launch("FretLogic-score.wav")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.score_export_json)) },
                            onClick = {
                                exportMenuOpen = false
                                jsonExportPicker.launch("FretLogic-score.json")
                            }
                        )
                    }
                }
                if (hasLoadedContent) {
                    TextButton(::clearScore) { Text(stringResource(R.string.score_import_clear_tab), maxLines = 1) }
                }
            }
            if (exporting) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.score_exporting), style = MaterialTheme.typography.bodySmall)
                }
            }
            val maxTempo = if (tab != null) 240 else 200
            val decreaseBpmDesc = stringResource(R.string.score_bpm_decrease)
            val increaseBpmDesc = stringResource(R.string.score_bpm_increase)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.label_bpm, bpm), maxLines = 1)
                TextButton(
                    onClick = { commitTempo(bpm - 1) },
                    enabled = bpm > 40,
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.semantics { contentDescription = decreaseBpmDesc }
                ) { Text("−") }
                Slider(
                    bpm.toFloat(),
                    { bpm = it.roundToInt() },
                    Modifier.weight(1f).widthIn(min = 48.dp),
                    valueRange = 40f..maxTempo.toFloat(),
                    onValueChangeFinished = { commitTempo(bpm) }
                )
                TextButton(
                    onClick = { commitTempo(bpm + 1) },
                    enabled = bpm < maxTempo,
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.semantics { contentDescription = increaseBpmDesc }
                ) { Text("+") }
                FilterChip(prefs.loop, {
                    if (scorePlaying) audio.stop()
                    container.updatePreferences { it.copy(loop = !it.loop) }
                }, label = { Text(stringResource(R.string.label_loop), maxLines = 1) })
            }
            if (!hasLoadedContent) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.scores_help), style = MaterialTheme.typography.bodySmall)
                    Text(
                        stringResource(R.string.score_help_gestures),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else OutlinedButton({ importing = true }) { Text(stringResource(R.string.score_import_title)) }
    }
    if (tab != null) {
        val list = rememberLazyListState()
        val connection = remember(navigationScroll, list) {
            navigationScroll?.connection { travel ->
                val layout = list.layoutInfo
                val visible = layout.visibleItemsInfo
                when {
                    visible.isEmpty() -> false
                    visible.size < layout.totalItemsCount -> true
                    else -> visible.last().offset + visible.last().size - visible.first().offset +
                        layout.beforeContentPadding + layout.afterContentPadding > layout.viewportSize.height + travel
                }
            }
        }
        val imeBottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
        val extraMultiSelectBottom = if (session.scoreMultiSelectMode) 128.dp else 0.dp
        val effectiveStaffPadding = PaddingValues(
            top = staffPadding.calculateTopPadding(),
            bottom = staffPadding.calculateBottomPadding() +
                extraMultiSelectBottom +
                (imeBottom - staffPadding.calculateBottomPadding()).coerceAtLeast(0.dp)
        )
        Box(Modifier.fillMaxSize()) {
        TablatureScoreCanvas(tab, tick, stringResource(R.string.view_tab),
            modifier = (if (connection != null) Modifier.nestedScroll(connection) else Modifier).fillMaxSize(),
            listState = list,
            contentPadding = effectiveStaffPadding,
            selectedBarIndex = selectedBar,
            multiSelectEnabled = session.scoreMultiSelectMode,
            selectedMeasureNumbers = session.scoreMultiSelectedMeasures,
            notationMode = notationMode,
            bottomNoteLabel = solfegeNoteLabel.takeIf { notationMode == TablatureNotationMode.SOLFEGE },
            onSelectBar = { index ->
                selectedMeasureForActions = index + 1
                selectBar(index)
            },
            onToggleMeasureSelection = ::toggleMeasureSelection,
            onLongPressMeasure = { measure -> enterMultiSelect(measure) },
            onEditChord = { measure, tick ->
                selectedMeasureForActions = measure
                session.scoreStartBar = measure - 1
                editingChordPosition = TablatureChordPosition(measure, tick)
            },
            onEditCell = { measure, tick, stringNumber ->
                selectedMeasureForActions = measure
                session.scoreStartBar = measure - 1
                editingCell = TablatureCellPosition(measure, tick, stringNumber)
            },
            onAddCell = ::addCellNote,
            onInvalidFretInput = { maxFret ->
                Toast.makeText(context, context.getString(R.string.score_fret_limit_hint, maxFret), Toast.LENGTH_SHORT).show()
            },
            maximumFret = maximumFret,
            header = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    controls()
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val timeSignatureLabel = stringResource(R.string.score_time_signature)
                        OptionMenu(
                            "$timeSignatureLabel ${tab.timeSignatureNumerator}/${tab.beatUnit}",
                            timeSignatureOptions
                        ) { index ->
                            timeSignatures.getOrNull(index)?.let { (numerator, beatUnit) ->
                                changeTimeSignature(numerator, beatUnit)
                            }
                        }
                        val capoLabel = stringResource(R.string.label_capo)
                        OptionMenu("$capoLabel ${prefs.capo}", capoOptions) { capo ->
                            if (capo != prefs.capo) {
                                if (scorePlaying) audio.stop()
                                container.updatePreferences { it.copy(capo = capo) }
                            }
                        }
                        OptionMenu(
                            "${stringResource(R.string.score_notation_style)} · ${notationModeOptions[notationModeIndex.coerceIn(notationModeOptions.indices)]}",
                            notationModeOptions
                        ) { notationModeIndex = it }
                        FilterChip(
                            selected = session.scoreMultiSelectMode,
                            onClick = { if (session.scoreMultiSelectMode) exitMultiSelect() else enterMultiSelect() },
                            label = {
                                Text(
                                    if (session.scoreMultiSelectMode) {
                                        stringResource(R.string.score_multi_selected_count, session.scoreMultiSelectedMeasures.size)
                                    } else {
                                        stringResource(R.string.score_multi_select)
                                    },
                                    maxLines = 1
                                )
                            }
                        )
                        if (session.tablatureScore != null) {
                            Text(
                                stringResource(R.string.score_import_tab_loaded, tab.measureCount, bpm),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                        }
                    }
                    val activeClipboard = session.scoreMeasureClipboard
                    if (!session.scoreMultiSelectMode && activeClipboard != null) {
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                stringResource(R.string.score_clipboard_summary, activeClipboard.slices.size),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                            TextButton(onClick = { pasteMeasuresAfter(tab.measureCount) }) {
                                Text(stringResource(R.string.score_paste_end, activeClipboard.slices.size), maxLines = 1)
                            }
                            TextButton(onClick = { session.scoreMeasureClipboard = null }) {
                                Text(stringResource(R.string.score_clipboard_clear), maxLines = 1)
                            }
                        }
                    }
                    if (tuning.stringCount != 6) Text(stringResource(R.string.score_import_tab_requires_six_strings))
                }
            },
            selectedRowFooter = if (session.scoreMultiSelectMode) null else { measure ->
                val measureMarks = tab.chordMarksInMeasure(measure)
                val openingMark = tab.effectiveChordMarkFor(measure, 0)
                val openingVoicing = openingMark?.let { referenceChordVoicings[it.chordSymbol] }
                val fingeringCompact = openingVoicing?.strings?.joinToString(" ") {
                    it.displayFret(prefs.capo)?.toString() ?: "×"
                }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val headerText = when {
                        measureMarks.size > 1 -> "${stringResource(R.string.score_import_tab_measure, measure)} · ${
                            stringResource(R.string.score_chord_measure_count, measureMarks.size)
                        }"
                        measureMarks.size == 1 -> {
                            val soleMark = measureMarks.single()
                            val soleVoicing = referenceChordVoicings[soleMark.chordSymbol]
                            val soleFingering = soleVoicing?.strings?.joinToString(" ") {
                                it.displayFret(prefs.capo)?.toString() ?: "×"
                            }
                            if (soleFingering != null) {
                                "${stringResource(R.string.score_import_tab_measure, measure)} · ${
                                    stringResource(R.string.score_chord_active_summary, soleMark.chordSymbol, soleFingering)
                                }"
                            } else {
                                "${stringResource(R.string.score_import_tab_measure, measure)} · ${soleMark.chordSymbol}"
                            }
                        }
                        openingMark != null && fingeringCompact != null ->
                            "${stringResource(R.string.score_import_tab_measure, measure)} · ${
                                stringResource(R.string.score_chord_inherited_summary, openingMark.chordSymbol, fingeringCompact)
                            }"
                        openingMark != null ->
                            "${stringResource(R.string.score_import_tab_measure, measure)} · ${openingMark.chordSymbol}"
                        else -> stringResource(R.string.score_import_tab_measure, measure)
                    }
                    Text(headerText, style = MaterialTheme.typography.labelMedium)
                    if (measureMarks.isNotEmpty()) {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            itemsIndexed(measureMarks) { _, mark ->
                                val beatLabel = tab.beatPositionLabel(mark.startTick)
                                FilterChip(
                                    selected = false,
                                    onClick = { editingChordPosition = TablatureChordPosition(measure, mark.startTick) },
                                    label = {
                                        Text(stringResource(R.string.score_chord_beat_chip, beatLabel, mark.chordSymbol))
                                    }
                                )
                            }
                            if (measureMarks.size < tab.measureTicks) {
                                item(key = "add_chord_$measure") {
                                    AssistChip(
                                        onClick = {
                                            editingChordPosition = TablatureChordPosition(
                                                measure,
                                                tab.nextAvailableChordTick(measure)
                                            )
                                        },
                                        label = { Text("+ ${stringResource(R.string.score_chord_add)}") }
                                    )
                                }
                            }
                        }
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (measureMarks.isEmpty()) {
                            TextButton(onClick = { editingChordPosition = TablatureChordPosition(measure, 0) }) {
                                Text(stringResource(R.string.score_chord_add), maxLines = 1)
                            }
                        }
                        TextButton(onClick = { enterMultiSelect(measure) }) {
                            Text(stringResource(R.string.score_multi_select), maxLines = 1)
                        }
                        if (session.scoreMeasureClipboard != null) {
                            TextButton(onClick = { pasteMeasuresAfter(measure) }) {
                                Text(stringResource(R.string.score_paste_after, measure), maxLines = 1)
                            }
                            TextButton(onClick = { pasteMeasuresReplace(measure) }) {
                                Text(stringResource(R.string.score_paste_replace_from, measure), maxLines = 1)
                            }
                        }
                        if (session.tablatureScore != null && tabHasNotes && tuning.stringCount == 6) {
                            TextButton(onClick = { playFrom(measure - 1, false) }) {
                                Text(stringResource(R.string.score_play_from_measure, measure), maxLines = 1)
                            }
                        }
                        if (session.tablatureScore != null) {
                            TextButton(onClick = { pendingDeleteMeasure = measure }) {
                                Text(
                                    stringResource(R.string.score_delete_measure, measure),
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            },
            footer = {
                val addMeasureDescription = stringResource(R.string.score_add_measure)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(
                        onClick = ::appendMeasure,
                        modifier = Modifier.semantics { contentDescription = addMeasureDescription }
                    ) { Text("+ ${stringResource(R.string.score_add_measure)}") }
                }
            })
            if (session.scoreMultiSelectMode) {
                GlassSurface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(bottom = maxOf(staffPadding.calculateBottomPadding(), imeBottom))
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent(PointerEventPass.Final).changes.forEach { it.consume() }
                                }
                            }
                        }
                ) {
                    MultiMeasureSelectionBar(
                        measureCount = tab.measureCount,
                        selectedMeasures = session.scoreMultiSelectedMeasures.filter { it in 1..tab.measureCount }.toSet(),
                        onSelectAll = {
                            session.scoreMultiSelectedMeasures = if (session.scoreMultiSelectedMeasures.size == tab.measureCount) {
                                emptySet()
                            } else {
                                (1..tab.measureCount).toSet()
                            }
                        },
                        onFillRange = ::fillMeasureSelectionRange,
                        onCopy = ::copySelectedMeasures,
                        onCut = ::cutSelectedMeasures,
                        onClear = ::clearSelectedMeasures,
                        onDelete = {
                            val targets = session.scoreMultiSelectedMeasures.filter { it in 1..tab.measureCount }.toSet()
                            if (targets.isNotEmpty()) pendingDeleteMultiMeasures = targets
                        },
                        onDone = ::exitMultiSelect
                    )
                }
            }
        }
    } else if (chords != null) {
        controls()
        val list = rememberLazyListState()
        val currentBar = tick?.barIndex?.takeIf { it in chords.bars.indices }
        val activeBarIndex = (selectedBar ?: 0).coerceIn(chords.bars.indices)
        LaunchedEffect(currentBar) {
            if (currentBar != null && list.layoutInfo.visibleItemsInfo.none { it.index == currentBar }) {
                list.scrollToItem(currentBar)
            }
        }
        LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(chords.bars) { index, bar ->
                FilterChip(selected = activeBarIndex == index, onClick = { selectBar(index) },
                    label = { Text("${index + 1} · ${bar.chord.displayName()}") })
            }
        }
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            OutlinedButton({ editingProgressionBarIndex = activeBarIndex }) {
                Text(stringResource(R.string.score_chord_edit_bar, activeBarIndex + 1), maxLines = 1)
            }
            OutlinedButton({ addingProgressionChord = true }) {
                Text(stringResource(R.string.score_chord_add), maxLines = 1)
            }
            if (chords.bars.size > 1) {
                TextButton({
                    val remaining = chords.bars.filterIndexed { i, _ -> i != activeBarIndex }
                    applyChordSheetUpdate(
                        chords.copy(bars = remaining),
                        activeBarIndex.coerceAtMost(remaining.lastIndex)
                    )
                }) {
                    Text(
                        stringResource(R.string.score_delete_measure, activeBarIndex + 1),
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1
                    )
                }
            }
            TextButton({
                audio.stop()
                session.replaceProgression(chords)
                session.selectedBar = 0
                session.page = WorkbenchPage.LAB
            }) { Text(stringResource(R.string.scores_edit_in_lab), maxLines = 1) }
        }
    }
    if (importing) ScoreImportDialog(container, { importing = false }, { progression ->
        audio.stop()
        session.scoreStartBar = null
        session.tablatureScore = null
        session.scoreProgression = progression
        selectedMeasureForActions = 0
        exitMultiSelect()
        pendingDeleteMultiMeasures = emptySet()
        session.scoreTabUndoStack = emptyList()
        session.scoreChordUndoStack = emptyList()
        bpm = prefs.bpm
    }, { score ->
        audio.stop()
        session.scoreStartBar = null
        session.scoreProgression = null
        session.tablatureScore = score
        selectedMeasureForActions = 0
        exitMultiSelect()
        pendingDeleteMultiMeasures = emptySet()
        session.scoreTabUndoStack = emptyList()
        session.scoreChordUndoStack = emptyList()
        bpm = score.bpm
    })
    if (creatingAi) {
        ScoreCreationDialog(
            container = container,
            defaultBpm = prefs.bpm,
            key = "${session.keyRoot.displayName()} ${session.mode.name}",
            onCreated = { score ->
                audio.stop()
                session.scoreStartBar = null
                session.scoreProgression = null
                session.tablatureScore = score
                selectedMeasureForActions = 0
                exitMultiSelect()
                pendingDeleteMultiMeasures = emptySet()
                session.scoreTabUndoStack = emptyList()
                session.scoreChordUndoStack = emptyList()
                bpm = score.bpm
                creatingAi = false
            },
            dismiss = { creatingAi = false }
        )
    }
    if (pageActive && pendingDeleteMeasure in 1..(session.tablatureScore?.measureCount ?: 0)) {
        val measureToDelete = pendingDeleteMeasure
        AlertDialog(
            onDismissRequest = { pendingDeleteMeasure = 0 },
            title = { Text(stringResource(R.string.score_delete_measure, measureToDelete)) },
            text = { Text(stringResource(R.string.score_delete_measure_confirm, measureToDelete)) },
            confirmButton = {
                TextButton({
                    deleteMeasure(measureToDelete)
                    pendingDeleteMeasure = 0
                }) {
                    Text(stringResource(R.string.score_delete_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton({ pendingDeleteMeasure = 0 }) { Text(stringResource(R.string.label_cancel)) }
            }
        )
    }
    if (pageActive && pendingDeleteMultiMeasures.isNotEmpty()) {
        val targets = pendingDeleteMultiMeasures
        AlertDialog(
            onDismissRequest = { pendingDeleteMultiMeasures = emptySet() },
            title = { Text(stringResource(R.string.score_multi_delete_title, targets.size)) },
            text = { Text(stringResource(R.string.score_multi_delete_confirm, targets.size)) },
            confirmButton = {
                TextButton({
                    deleteSelectedMeasures(targets)
                    pendingDeleteMultiMeasures = emptySet()
                }) {
                    Text(stringResource(R.string.score_delete_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton({ pendingDeleteMultiMeasures = emptySet() }) { Text(stringResource(R.string.label_cancel)) }
            }
        )
    }
    if (pageActive && chords != null && (editingProgressionBarIndex in chords.bars.indices || addingProgressionChord)) {
        val editingIndex = editingProgressionBarIndex.takeIf { it in chords.bars.indices && !addingProgressionChord }
        val initialSymbol = editingIndex?.let { chords.bars[it].chord.displayName() }.orEmpty()
        var chordText by remember(editingIndex, addingProgressionChord, initialSymbol) { mutableStateOf(initialSymbol) }
        val parsedChord = remember(chordText, container.library.customChordQualities) {
            ChordParser.parse(chordText.trim(), container.library.customChordQualities)
        }
        val parsedVoicing by produceState<ChordVoicing?>(null, parsedChord, tuning, prefs.capo) {
            value = parsedChord?.let { chord ->
                calculate { VoicingGenerator.generateShapeOnCapo(chord, tuning, prefs.capo, limit = 1).firstOrNull() }
            }
        }
        AlertDialog(
            onDismissRequest = {
                editingProgressionBarIndex = -1
                addingProgressionChord = false
            },
            title = {
                Text(
                    if (editingIndex != null) stringResource(R.string.score_chord_edit_bar, editingIndex + 1)
                    else stringResource(R.string.score_chord_add)
                )
            },
            text = {
                Column(
                    Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = chordText,
                        onValueChange = { chordText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.score_chord_name)) },
                        singleLine = true,
                        isError = chordText.isNotBlank() && parsedChord == null
                    )
                    if (chordText.isNotBlank() && parsedChord == null) {
                        Text(
                            stringResource(R.string.score_chord_invalid),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(stringResource(R.string.score_chord_quick_picks), style = MaterialTheme.typography.labelMedium)
                    LazyRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(quickChords) { _, quickSymbol ->
                            FilterChip(
                                selected = chordText.trim().equals(quickSymbol, ignoreCase = true),
                                onClick = { chordText = quickSymbol },
                                label = { Text(quickSymbol) }
                            )
                        }
                    }
                    parsedVoicing?.let { voicing ->
                        val fingeringSummary = voicing.strings.joinToString(" ") {
                            it.displayFret(prefs.capo)?.toString() ?: "×"
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.score_chord_voicing_preview, fingeringSummary),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (prefs.capo > 0 && parsedChord != null) {
                                    Text(
                                        stringResource(
                                            R.string.score_chord_capo_shape_sounding,
                                            prefs.capo,
                                            parsedChord.displayName(),
                                            voicing.chord.displayName()
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            TextButton({ audio.playVoicing(voicing, StrumMode.DOWN, bpm) }) {
                                Text(stringResource(R.string.score_chord_audition))
                            }
                        }
                        ChordDiagramCanvas(
                            voicing = voicing,
                            leftHanded = prefs.leftHanded,
                            labelMode = FretLabel.FINGER,
                            description = stringResource(R.string.score_chord_voicing_preview, fingeringSummary),
                            activeStrings = emptySet(),
                            onNote = { stringState -> stringState.midiNote?.let(audio::playNote) },
                            modifier = Modifier.fillMaxWidth().height(140.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = parsedChord != null,
                    onClick = {
                        val chord = parsedChord ?: return@TextButton
                        val updatedBars = if (editingIndex != null) {
                            chords.bars.mapIndexed { index, bar ->
                                if (index == editingIndex) bar.copy(chord = chord, romanHint = null, customVoicing = null) else bar
                            }
                        } else {
                            chords.bars + ProgressionBar(id = "score_bar_${UUID.randomUUID()}", chord = chord)
                        }
                        applyChordSheetUpdate(
                            chords.copy(bars = updatedBars),
                            if (editingIndex == null) updatedBars.lastIndex else session.scoreStartBar
                        )
                        editingProgressionBarIndex = -1
                        addingProgressionChord = false
                    }
                ) { Text(stringResource(R.string.label_save)) }
            },
            dismissButton = {
                TextButton({
                    editingProgressionBarIndex = -1
                    addingProgressionChord = false
                }) { Text(stringResource(R.string.label_cancel)) }
            }
        )
    }
    val cellPosition = editingCell
    val cellScore = session.tablatureScore ?: tab
    if (pageActive && cellPosition != null && cellScore != null) {
        val originalNote = cellScore.events.asSequence()
            .filter { it.measure == cellPosition.measure && it.startTick == cellPosition.tick }
            .flatMap { it.notes.asSequence() }
            .firstOrNull { it.stringNumber == cellPosition.stringNumber }
        val originalEvent = cellScore.events.firstOrNull {
            it.measure == cellPosition.measure && it.startTick == cellPosition.tick && it.notes.isNotEmpty()
        }
        val originalEventDuration = originalNote?.durationTicks ?: originalEvent?.durationTicks ?: 1
        var selectedTick by remember(cellPosition) {
            mutableIntStateOf(cellPosition.tick.coerceIn(0, cellScore.measureTicks - 1))
        }
        val beatTickOptions = remember(cellScore) {
            (0 until cellScore.measureTicks).map { cellScore.beatPositionLabel(it) }
        }
        val durationOptions = tablatureDurationOptions(cellScore, selectedTick)
        val durationLabels = durationOptions.map { it.second }
        val stringOptions = remember { (1..6).map(Int::toString) }
        val chordReferenceOption = stringResource(R.string.score_chord_reference_x)
        val fretOptions = remember(maximumFret, chordReferenceOption) {
            (0..maximumFret).map(Int::toString) + chordReferenceOption
        }
        val techniques = tablatureTechniqueOptions()
        val techniqueLabels = techniques.map { it.second }
        var selectedDuration by remember(cellPosition, originalNote, originalEventDuration) {
            mutableIntStateOf(originalEventDuration.coerceAtMost(cellScore.measureTicks - selectedTick).coerceAtLeast(1))
        }
        var selectedString by remember(cellPosition, originalNote) {
            mutableIntStateOf(originalNote?.stringNumber ?: cellPosition.stringNumber)
        }
        var selectedFret by remember(cellPosition, originalNote) {
            mutableIntStateOf(originalNote?.fret ?: 0)
        }
        var selectedChordReference by remember(cellPosition, originalNote) {
            mutableStateOf(originalNote?.chordReference == true)
        }
        var selectedArt by remember(cellPosition, originalNote) {
            mutableStateOf(originalNote?.art ?: "PICK")
        }
        var applyArtToBeat by remember(cellPosition, originalNote) {
            mutableStateOf(false)
        }
        val siblingNotesAtSelectedTick = cellScore.events.asSequence()
            .filter { it.measure == cellPosition.measure && it.startTick == selectedTick }
            .flatMap { it.notes.asSequence() }
            .filterNot { it.stringNumber == selectedString }
            .toList()
        val totalStringsOnSelectedBeat = siblingNotesAtSelectedTick.size + 1
        val showSyncBeatTechnique = siblingNotesAtSelectedTick.isNotEmpty() && (
            selectedArt in scoreSweepTechniques || siblingNotesAtSelectedTick.any { it.art in scoreSweepTechniques }
        )
        val selectedTechnique = techniques.firstOrNull { it.first == selectedArt }?.second ?: selectedArt
        val selectedFretLabel = if (selectedChordReference) chordReferenceOption else selectedFret.toString()
        val selectedDurationLabel = durationOptions.firstOrNull { it.first == selectedDuration }?.second
            ?: stringResource(R.string.score_note_duration_ticks, selectedDuration)
        val activeChordForCell = cellScore.effectiveChordMarkFor(cellPosition.measure, selectedTick)
        val chordFretOnSelectedString = activeChordForCell?.let { mark ->
            referenceChordVoicings[mark.chordSymbol]
                ?.strings?.getOrNull(tuning.stringCount - selectedString)
                ?.let { state -> state.displayFret(prefs.capo)?.toString() ?: "×" }
        }
        val canInsertBeat = selectedTick < cellScore.measureTicks - 1 && cellScore.events.none {
            it.measure == cellPosition.measure && it.startTick == cellScore.measureTicks - 1 && it.notes.isNotEmpty()
        }
        val canDeleteBeat = selectedTick < cellScore.measureTicks - 1 || cellScore.events.any {
            it.measure == cellPosition.measure && it.startTick == selectedTick && it.notes.isNotEmpty()
        }
        AlertDialog(
            onDismissRequest = { editingCell = null },
            title = { Text(stringResource(R.string.score_cell_editor_title)) },
            text = {
                Column(
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        stringResource(
                            R.string.score_cell_location,
                            cellPosition.measure,
                            cellScore.beatPositionLabel(selectedTick),
                            selectedString
                        )
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OptionMenu(
                            "${stringResource(R.string.score_import_tab_beat)} ${cellScore.beatPositionLabel(selectedTick)}",
                            beatTickOptions,
                            Modifier.weight(1f)
                        ) { newTick ->
                            selectedTick = newTick
                            selectedDuration = selectedDuration.coerceAtMost(cellScore.measureTicks - newTick).coerceAtLeast(1)
                        }
                        OptionMenu(
                            "${stringResource(R.string.score_import_tab_duration)} · $selectedDurationLabel",
                            durationLabels,
                            Modifier.weight(1.5f)
                        ) { selectedDuration = durationOptions[it].first }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OptionMenu(
                            "${stringResource(R.string.score_import_tab_string)} $selectedString",
                            stringOptions,
                            Modifier.weight(0.9f)
                        ) { selectedString = it + 1 }
                        OptionMenu(
                            "${stringResource(R.string.score_import_tab_fret)} $selectedFretLabel",
                            fretOptions,
                            Modifier.weight(1.1f)
                        ) {
                            if (it > maximumFret) {
                                selectedChordReference = true
                                selectedFret = 0
                            } else {
                                selectedChordReference = false
                                selectedFret = it
                            }
                        }
                        OptionMenu(selectedTechnique, techniqueLabels, Modifier.weight(1.4f)) {
                            val chosenArt = techniques[it].first
                            if (chosenArt != selectedArt && chosenArt in scoreSweepTechniques && siblingNotesAtSelectedTick.isNotEmpty()) {
                                applyArtToBeat = true
                            } else if (chosenArt !in scoreSweepTechniques && siblingNotesAtSelectedTick.none { n -> n.art in scoreSweepTechniques }) {
                                applyArtToBeat = false
                            }
                            selectedArt = chosenArt
                        }
                    }
                    if (showSyncBeatTechnique) {
                        FilterChip(
                            selected = applyArtToBeat,
                            onClick = { applyArtToBeat = !applyArtToBeat },
                            label = {
                                Text(stringResource(R.string.score_cell_apply_art_to_beat, totalStringsOnSelectedBeat))
                            }
                        )
                    }
                    if (selectedChordReference && activeChordForCell != null && chordFretOnSelectedString != null) {
                        Text(
                            stringResource(
                                R.string.score_chord_reference_fret_hint,
                                activeChordForCell.chordSymbol,
                                chordFretOnSelectedString,
                                selectedString
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedButton(
                            onClick = {
                                auditionNoteOrChord(
                                    cellPosition.measure,
                                    selectedTick,
                                    selectedString,
                                    selectedFret,
                                    selectedChordReference
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(stringResource(R.string.score_audition_note)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { insertBeat(cellPosition, selectedTick) },
                            enabled = canInsertBeat,
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.score_cell_insert_beat)) }
                        TextButton(
                            onClick = { deleteBeat(cellPosition, selectedTick) },
                            enabled = canDeleteBeat,
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.score_cell_delete_beat), color = MaterialTheme.colorScheme.error) }
                    }
                    Text(
                        stringResource(R.string.score_cell_delete_beat_hint),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (!canInsertBeat) {
                        Text(
                            stringResource(R.string.score_cell_insert_blocked),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (originalNote != null) {
                        TextButton(
                            onClick = { deleteCellNote(cellPosition) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.score_cell_delete_note), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        saveCellNote(
                            cellPosition,
                            originalNote,
                            selectedTick,
                            selectedString,
                            selectedFret,
                            selectedArt,
                            selectedChordReference,
                            selectedDuration,
                            applyArtToBeat = showSyncBeatTechnique && applyArtToBeat
                        )
                    }
                ) {
                    Text(stringResource(if (originalNote == null) R.string.score_cell_add_note else R.string.score_cell_save_note))
                }
            },
            dismissButton = {
                TextButton({ editingCell = null }) { Text(stringResource(R.string.label_cancel)) }
            }
        )
    }
    val chordPosition = editingChordPosition
    val chordScore = session.tablatureScore ?: tab
    if (pageActive && chordPosition != null && chordScore != null) {
        val measureMarks = chordScore.chordMarksInMeasure(chordPosition.measure)
        val marksByTick = measureMarks.associateBy { it.startTick }
        val initialTick = chordPosition.tick.coerceIn(0, chordScore.measureTicks - 1)
        var editingSourceTick by remember(chordPosition) {
            mutableStateOf(initialTick.takeIf { it in marksByTick })
        }
        var selectedTick by remember(chordPosition) {
            mutableIntStateOf(initialTick)
        }
        val inheritedMark = chordScore.effectiveChordMarkFor(chordPosition.measure, initialTick)
        var chordSymbol by remember(chordPosition) {
            mutableStateOf((marksByTick[initialTick] ?: inheritedMark)?.chordSymbol.orEmpty())
        }
        val candidateChord = remember(chordSymbol, container.library.customChordQualities) {
            ChordParser.parse(chordSymbol.trim(), container.library.customChordQualities)
        }
        val candidateVoicing by produceState<ChordVoicing?>(null, candidateChord, tuning, prefs.capo) {
            value = candidateChord?.let { chord ->
                calculate { VoicingGenerator.generateShapeOnCapo(chord, tuning, prefs.capo, limit = 1).firstOrNull() }
            }
        }
        val canSaveChord = chordScore.withMovedChordMark(
            measure = chordPosition.measure,
            fromTick = editingSourceTick,
            toTick = selectedTick,
            chordSymbol = chordSymbol,
            customQualities = container.library.customChordQualities
        ).isSuccess
        val conflictingMark = marksByTick[selectedTick]?.takeIf { it.startTick != editingSourceTick }
        val tickIndices = remember(chordScore.measureTicks) { (0 until chordScore.measureTicks).toList() }
        val tickOptionLabels = tickIndices.map { t ->
            val beatText = chordScore.beatPositionLabel(t)
            val existing = marksByTick[t]
            if (existing != null && existing.startTick != editingSourceTick) {
                stringResource(R.string.score_chord_beat_occupied, beatText, existing.chordSymbol)
            } else {
                stringResource(R.string.score_chord_beat_label, beatText)
            }
        }
        val selectedBeatLabel = stringResource(R.string.score_chord_beat_label, chordScore.beatPositionLabel(selectedTick))

        AlertDialog(
            onDismissRequest = { editingChordPosition = null },
            title = { Text(stringResource(R.string.score_chord_editor_measure_title, chordPosition.measure)) },
            text = {
                Column(
                    Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (measureMarks.isNotEmpty()) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            measureMarks.forEach { mark ->
                                val beatLabel = chordScore.beatPositionLabel(mark.startTick)
                                FilterChip(
                                    selected = editingSourceTick == mark.startTick,
                                    onClick = {
                                        editingSourceTick = mark.startTick
                                        selectedTick = mark.startTick
                                        chordSymbol = mark.chordSymbol
                                    },
                                    label = {
                                        Text(stringResource(R.string.score_chord_beat_chip, beatLabel, mark.chordSymbol))
                                    }
                                )
                            }
                            if (measureMarks.size < chordScore.measureTicks) {
                                FilterChip(
                                    selected = editingSourceTick == null,
                                    onClick = {
                                        val nextTick = chordScore.nextAvailableChordTick(chordPosition.measure)
                                        editingSourceTick = null
                                        selectedTick = nextTick
                                        if (chordSymbol.isBlank()) {
                                            chordSymbol = chordScore.effectiveChordMarkFor(chordPosition.measure, nextTick)
                                                ?.chordSymbol.orEmpty()
                                        }
                                    },
                                    label = { Text(stringResource(R.string.score_chord_new_beat)) }
                                )
                            }
                        }
                    }
                    OptionMenu(
                        title = "${stringResource(R.string.score_import_tab_beat)} · $selectedBeatLabel ▾",
                        options = tickOptionLabels,
                        modifier = Modifier.fillMaxWidth()
                    ) { index ->
                        val nextTick = tickIndices.getOrNull(index) ?: return@OptionMenu
                        selectedTick = nextTick
                    }
                    if (conflictingMark != null) {
                        Text(
                            stringResource(
                                R.string.score_chord_replace_warning,
                                chordScore.beatPositionLabel(selectedTick),
                                conflictingMark.chordSymbol
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    OutlinedTextField(
                        value = chordSymbol,
                        onValueChange = { chordSymbol = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.score_chord_name)) },
                        singleLine = true,
                        isError = chordSymbol.isNotBlank() && candidateChord == null
                    )
                    if (chordSymbol.isNotBlank() && candidateChord == null) {
                        Text(
                            stringResource(R.string.score_chord_invalid),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(stringResource(R.string.score_chord_quick_picks), style = MaterialTheme.typography.labelMedium)
                    LazyRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(quickChords) { _, quickSymbol ->
                            FilterChip(
                                selected = chordSymbol.trim().equals(quickSymbol, ignoreCase = true),
                                onClick = { chordSymbol = quickSymbol },
                                label = { Text(quickSymbol) }
                            )
                        }
                    }
                    candidateVoicing?.let { voicing ->
                        val fingeringSummary = voicing.strings.joinToString(" ") {
                            it.displayFret(prefs.capo)?.toString() ?: "×"
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.score_chord_voicing_preview, fingeringSummary),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (prefs.capo > 0 && candidateChord != null) {
                                    Text(
                                        stringResource(
                                            R.string.score_chord_capo_shape_sounding,
                                            prefs.capo,
                                            candidateChord.displayName(),
                                            voicing.chord.displayName()
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            TextButton({ audio.playVoicing(voicing, StrumMode.DOWN, bpm) }) {
                                Text(stringResource(R.string.score_chord_audition))
                            }
                        }
                        ChordDiagramCanvas(
                            voicing = voicing,
                            leftHanded = prefs.leftHanded,
                            labelMode = FretLabel.FINGER,
                            description = stringResource(R.string.score_chord_voicing_preview, fingeringSummary),
                            activeStrings = emptySet(),
                            onNote = { stringState -> stringState.midiNote?.let(audio::playNote) },
                            modifier = Modifier.fillMaxWidth().height(140.dp)
                        )
                    }
                    Text(
                        stringResource(R.string.score_chord_reference_hint),
                        style = MaterialTheme.typography.bodySmall
                    )
                    val deletableTick = editingSourceTick
                    if (deletableTick != null && deletableTick in marksByTick) {
                        TextButton(
                            onClick = { deleteChordMark(chordPosition.measure, deletableTick) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.score_chord_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        saveChordMark(
                            measure = chordPosition.measure,
                            fromTick = editingSourceTick,
                            toTick = selectedTick,
                            chordSymbol = chordSymbol
                        )
                    },
                    enabled = canSaveChord
                ) { Text(stringResource(R.string.label_save)) }
            },
            dismissButton = {
                TextButton({ editingChordPosition = null }) { Text(stringResource(R.string.label_cancel)) }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MultiMeasureSelectionBar(
    measureCount: Int,
    selectedMeasures: Set<Int>,
    onSelectAll: () -> Unit,
    onFillRange: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onClear: () -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit
) {
    val hasSelection = selectedMeasures.isNotEmpty()
    val minSelected = selectedMeasures.minOrNull()
    val maxSelected = selectedMeasures.maxOrNull()

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                stringResource(R.string.score_multi_selected_count, selectedMeasures.size),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.align(androidx.compose.ui.Alignment.CenterVertically)
            )
            FilterChip(
                selected = selectedMeasures.size == measureCount && measureCount > 0,
                onClick = onSelectAll,
                label = { Text(stringResource(R.string.score_multi_select_all), maxLines = 1) }
            )
            if (minSelected != null && maxSelected != null && (maxSelected - minSelected + 1) > selectedMeasures.size) {
                AssistChip(
                    onClick = onFillRange,
                    label = { Text(stringResource(R.string.score_multi_select_range, minSelected, maxSelected), maxLines = 1) }
                )
            }
            TextButton(onClick = onDone) {
                Text(stringResource(R.string.score_multi_done), maxLines = 1)
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            OutlinedButton(onClick = onCopy, enabled = hasSelection) {
                Text(stringResource(R.string.score_multi_copy), maxLines = 1)
            }
            OutlinedButton(onClick = onCut, enabled = hasSelection) {
                Text(stringResource(R.string.score_multi_cut), maxLines = 1)
            }
            TextButton(onClick = onClear, enabled = hasSelection) {
                Text(stringResource(R.string.score_multi_clear), maxLines = 1)
            }
            TextButton(onClick = onDelete, enabled = hasSelection) {
                Text(
                    stringResource(R.string.score_multi_delete),
                    color = if (hasSelection) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                    maxLines = 1
                )
            }
        }
    }
}

private fun exportScoreJson(
    tab: TablatureScore?,
    progression: Progression?,
    tuning: Tuning,
    capo: Int,
    bpm: Int
): String = when {
    tab != null -> ScoreDocumentCodec.encodeTablature(tab, tuning.id, tuning.openMidiNotes, capo, bpm)
    progression != null -> ScoreDocumentCodec.encodeProgression(progression, tuning.id, tuning.openMidiNotes, capo, bpm)
    else -> error("There is no score to export")
}
