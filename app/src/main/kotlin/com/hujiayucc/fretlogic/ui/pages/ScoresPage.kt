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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.workbench.TablatureEditSnapshot
import com.hujiayucc.fretlogic.workbench.WorkbenchPage
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling
import com.hujiayucc.fretlogic.core.theory.codec.ImportedScoreDocument
import com.hujiayucc.fretlogic.core.theory.codec.TablatureDraftMetadata
import com.hujiayucc.fretlogic.core.theory.codec.TablatureMeasureClipboard
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationScoreMark
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.audio.model.StrumMode
import com.hujiayucc.fretlogic.core.audio.playback.ScorePcmRenderer
import com.hujiayucc.fretlogic.core.audio.playback.WavExporter
import com.hujiayucc.fretlogic.transcribe.DualTrackSyncController
import com.hujiayucc.fretlogic.transcribe.TranscribePipelineFactory
import com.hujiayucc.fretlogic.ui.components.TablatureScoreCanvas
import com.hujiayucc.fretlogic.ui.theme.GlassSurface
import com.hujiayucc.fretlogic.ui.transcribe.AudioTranscribeDialog
import com.hujiayucc.fretlogic.ui.transcribe.TranscribeSyncReviewPanel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScoresPage(
    container: AppContainer, workbenchTuning: Tuning, navigationScroll: FloatingNavigationScroll?,
    staffPadding: PaddingValues = PaddingValues(0.dp),
    onReady: () -> Unit = {}
) {
    val session = container.session
    val prefs = container.preferences
    val tuning = session.scoreTuning ?: workbenchTuning
    val scoreCapo = session.scoreCapo ?: prefs.capo
    val pageActive = LocalWorkbenchPageActive.current
    val maximumFret = (prefs.soundBank.maxPlayableFret - scoreCapo).coerceAtLeast(0)
    val audio = container.audio
    val context = LocalContext.current
    val resources = LocalResources.current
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
        stringResource(R.string.score_notation_numbered),
        stringResource(R.string.score_notation_rhythm)
    )
    var importing by rememberSaveable { mutableStateOf(false) }
    var creatingAi by rememberSaveable { mutableStateOf(false) }
    var transcribingAudio by rememberSaveable { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exportMenuOpen by remember { mutableStateOf(false) }
    var selectedMeasureForActions by rememberSaveable { mutableIntStateOf(0) }
    var pendingDeleteMeasure by rememberSaveable { mutableIntStateOf(0) }
    var pendingDeleteMultiMeasures by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var editingCell by remember { mutableStateOf<TablatureCellPosition?>(null) }
    var editingChordPosition by remember { mutableStateOf<TablatureChordPosition?>(null) }
    var editingNumberedNotationMarkMeasure by remember { mutableIntStateOf(0) }
    var editingNumberedNotationMark by remember { mutableStateOf<NumberedNotationScoreMark?>(null) }
    var editingProgressionBarIndex by rememberSaveable { mutableIntStateOf(-1) }
    var addingProgressionChord by rememberSaveable { mutableStateOf(false) }
    var notationModeIndex by rememberSaveable { mutableIntStateOf(0) }
    val notationMode = notationModes[notationModeIndex.coerceIn(notationModes.indices)]
    // session.keyRoot and the MIDI values rendered below both represent sounding pitch.
    val scoreKeyRoot = session.keyRoot
    val quickChords = remember(session.keyRoot, session.mode, scoreCapo) {
        val effectiveKey = if (scoreCapo > 0) {
            PitchSpelling.canonicalMajorKeySpelling(session.keyRoot.pitchClass + -scoreCapo)
        } else session.keyRoot
        (listOf("I", "ii", "iii", "IV", "V", "vi", "V7")
            .mapNotNull { ChordParser.parseRomanNumeral(it, effectiveKey, session.mode)?.displayName() } +
            listOf("C", "G", "Am", "Em", "F", "Dm", "D", "A", "E", "G7", "Cmaj7", "Fmaj7"))
            .distinct()
    }
    val referenceChordVoicings by produceState<Map<String, ChordVoicing>>(
        emptyMap(), tab?.chordMarks, tuning, scoreCapo, container.library.customChordQualities
    ) {
        value = calculate {
            tab?.chordMarks.orEmpty().map { it.chordSymbol }.distinct().mapNotNull { symbol ->
                val chord = ChordParser.parse(symbol, container.library.customChordQualities) ?: return@mapNotNull null
                VoicingGenerator.generateShapeOnCapo(chord, tuning, scoreCapo, limit = 1).firstOrNull()
                    ?.let { symbol to it }
            }.toMap()
        }
    }
    val numberedNotationMidiNote: (Int, Int, TablatureNoteEvent) -> Int? = remember(
        tab?.chordMarks, tuning, scoreCapo, referenceChordVoicings
    ) {
        { measure, tick, note ->
            val stringIndex = tuning.stringCount - note.stringNumber
            if (note.chordReference) {
                val mark = tab?.effectiveChordMarkFor(measure, tick)
                referenceChordVoicings[mark?.chordSymbol]?.strings?.getOrNull(stringIndex)?.midiNote
            } else {
                tuning.openMidiNotes.getOrNull(stringIndex)?.plus(scoreCapo + note.fret)
            }
        }
    }
    var bpm by rememberSaveable { mutableIntStateOf(session.tablatureScore?.bpm ?: if (chords != null) session.scoreBpm else prefs.bpm) }
    LaunchedEffect(bpm) { session.scoreBpm = bpm }
    LaunchedEffect(prefs.bpm, session.tablatureScore, chords) {
        if (session.tablatureScore == null && chords == null) bpm = prefs.bpm
    }
    val currentTuning by rememberUpdatedState(tuning)
    val currentCapo by rememberUpdatedState(scoreCapo)
    val currentResources by rememberUpdatedState(resources)
    val syncController = remember(context) {
        DualTrackSyncController(
            context = context,
            scope = scope,
            pipeline = TranscribePipelineFactory.createLightRecomputePipeline(context),
            onSynthVolumeChanged = { vol -> audio.setScoreVolume(vol) },
            onSynthSeekAndSync = { tabTimeSec, isPlaying, speed ->
                if (!isPlaying) {
                    if (audio.isPlaying.value && session.playbackPage == WorkbenchPage.SCORES) {
                        audio.stop()
                    }
                } else {
                    val activeScore = session.tablatureScore
                    val activeTuning = currentTuning
                    if (activeScore != null && activeTuning.stringCount == 6 && activeScore.events.any { it.notes.isNotEmpty() }) {
                        session.playbackPage = WorkbenchPage.SCORES
                        audio.startTablatureAtTime(
                            score = activeScore,
                            tuning = activeTuning,
                            capo = currentCapo,
                            startAtSec = tabTimeSec,
                            playbackSpeed = speed,
                            loop = false
                        )
                    }
                }
            },
            getSynthTimeSec = { audio.currentScoreTimeSec() },
            onScoreRecomputed = { updatedScore, updatedConfig ->
                session.tablatureScore = updatedScore
                session.transcribeConfig = updatedConfig
                bpm = updatedScore.bpm
            },
            onError = { Toast.makeText(context, currentResources.getString(R.string.transcribe_error_generic), Toast.LENGTH_LONG).show() }
        )
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, syncController) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) syncController.stopPlayback()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            syncController.release()
            audio.setScoreVolume(1f)
        }
    }
    LaunchedEffect(session.transcribeCacheId) {
        val cacheId = session.transcribeCacheId ?: return@LaunchedEffect
        val loaded = TranscribePipelineFactory.createRawCache(context).load(cacheId)
        if (session.transcribeCacheId != cacheId) return@LaunchedEffect
        session.transcribeRaw = loaded
        if (loaded == null) {
            session.transcribeCacheId = null
            session.transcribeConfig = null
            session.isAiAudioDraft = false
        } else if (session.transcribeConfig == null) {
            val score = session.tablatureScore ?: return@LaunchedEffect
            session.transcribeConfig = TranscriptionConfig(
                tuningMidi = currentTuning.openMidiNotes,
                capoFret = currentCapo,
                maxFret = prefs.soundBank.maxPlayableFret.coerceIn(12, 24),
                manualBpm = score.bpm.toFloat(),
                gridOffsetSec = loaded.suggestedOffsetSec,
                timeSignatureNum = score.timeSignatureNumerator,
                timeSignatureDen = score.beatUnit,
                detectChords = score.chordMarks.isNotEmpty()
            )
        }
    }
    val syncState by syncController.state.collectAsState()
    LaunchedEffect(session.transcribeRaw, session.transcribeConfig, session.tablatureScore, tuning, scoreCapo) {
        val raw = session.transcribeRaw
        val cfg = session.transcribeConfig
        val score = session.tablatureScore
        if (raw != null && cfg != null && score != null) {
            if (syncController.state.value.attachedCacheId != raw.cacheId) syncController.attachDraft(raw, cfg, score)
            syncController.recompute { it.copy(tuningMidi = tuning.openMidiNotes, capoFret = scoreCapo) }
        }
    }
    val playing by audio.isPlaying.collectAsState()
    val scorePlaying = playing && session.playbackPage == WorkbenchPage.SCORES
    val playbackPosition by audio.playbackPosition.collectAsState()
    val tick = playbackPosition.takeIf { scorePlaying }
    val selectedBar = tick?.takeUnless { it.isCountIn }?.barIndex ?: session.scoreStartBar
    val tabHasNotes = tab?.events?.any { it.notes.isNotEmpty() } == true
    val voicings by produceState(emptyList(), chords, tuning, scoreCapo) {
        value = emptyList()
        value = calculate {
            val shapes = chords?.bars.orEmpty().map { it.chord }.distinct().associateWith {
                VoicingGenerator.generateShapeOnCapo(it, tuning, scoreCapo, 1).firstOrNull()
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
            val draftMeta = if (session.isAiAudioDraft) {
                TablatureDraftMetadata(
                    isAiDraft = true,
                    sourceAudioUri = session.transcribeRaw?.sourceUri,
                    transcribeCacheId = session.transcribeCacheId
                )
            } else null
            val content = exportScoreJson(tab, chords, tuning, scoreCapo, bpm, draftMeta)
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
        if (tab != null) audio.startTablature(tab, tuning, scoreCapo, bpm, prefs.loop, index, countIn)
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
        syncController.updateEditedScore(updated)
        session.transcribeConfig = syncController.state.value.config.takeIf { session.transcribeRaw != null } ?: session.transcribeConfig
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
            snapshot.score?.let(syncController::updateEditedScore)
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
                val updated = current.copy(bpm = clamped)
                syncController.updateEditedScore(updated)
                if (session.transcribeRaw != null) session.transcribeConfig = syncController.state.value.config
                session.tablatureScore = updated
            }
        }
    }

    fun exitMultiSelect() {
        session.scoreMultiSelectMode = false
        session.scoreMultiSelectedMeasures = emptySet()
    }

    fun clearScore() {
        editingNumberedNotationMarkMeasure = 0
        editingNumberedNotationMark = null
        syncController.detachDraft()
        audio.setScoreVolume(1f)
        if (scorePlaying) audio.stop()
        session.scoreTuning = null
        session.scoreCapo = null
        session.scoreStartBar = null
        session.scoreProgression = null
        session.tablatureScore = null
        session.transcribeCacheId = null
        session.transcribeRaw = null
        session.transcribeConfig = null
        session.isAiAudioDraft = false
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
        editingNumberedNotationMarkMeasure = 0
        editingNumberedNotationMark = null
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
        Toast.makeText(context, resources.getQuantityString(R.plurals.score_copied_toast, copied.slices.size, copied.slices.size), Toast.LENGTH_SHORT).show()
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
        Toast.makeText(context, resources.getQuantityString(R.plurals.score_cut_toast, copied.slices.size, copied.slices.size), Toast.LENGTH_SHORT).show()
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
            syncController.stopPlayback()
            audio.setScoreVolume(1f)
            exitMultiSelect()
            editingCell = null
            editingChordPosition = null
            editingNumberedNotationMarkMeasure = 0
            editingNumberedNotationMark = null
            exportMenuOpen = false
            pendingDeleteMeasure = 0
            pendingDeleteMultiMeasures = emptySet()
            editingProgressionBarIndex = -1
            addingProgressionChord = false
        }
    }
    BackHandler(enabled = pageActive && session.scoreMultiSelectMode) { exitMultiSelect() }

    fun appendMeasure() {
        val score = session.tablatureScore
            ?: blankTab.takeIf { session.scoreProgression == null }
            ?: return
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
        val raw = session.transcribeRaw
        val cfg = session.transcribeConfig
        if (session.isAiAudioDraft && raw != null && cfg != null) {
            syncController.recompute { it.copy(timeSignatureNum = numerator, timeSignatureDen = beatUnit) }
            return
        }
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

    fun saveNumberedNotationMark(mark: NumberedNotationScoreMark) {
        var score = session.tablatureScore ?: tab ?: return
        editingNumberedNotationMark?.let { original ->
            if (original.measure != mark.measure || original.startTick != mark.startTick || original.kind != mark.kind) {
                score = score.withoutNumberedNotationMark(original.measure, original.startTick, original.kind)
            }
        }
        val updated = score.withNumberedNotationMark(mark).getOrElse {
            Toast.makeText(context, R.string.score_numbered_notation_mark_invalid, Toast.LENGTH_LONG).show()
            return
        }
        applyTablatureUpdate(updated, selectedMeasure = mark.measure)
        editingNumberedNotationMarkMeasure = 0
        editingNumberedNotationMark = null
    }

    fun deleteNumberedNotationMark(mark: NumberedNotationScoreMark) {
        val score = session.tablatureScore ?: tab ?: return
        applyTablatureUpdate(
            score.withoutNumberedNotationMark(mark.measure, mark.startTick, mark.kind),
            selectedMeasure = mark.measure
        )
        editingNumberedNotationMarkMeasure = 0
        editingNumberedNotationMark = null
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
            val capo = scoreCapo
            scope.launch {
                val voicing = calculate {
                    VoicingGenerator.generateShapeOnCapo(chord, tuning, capo, limit = 1).firstOrNull()
                } ?: return@launch
                voicing.strings.getOrNull(tuning.stringCount - stringNumber)?.midiNote?.let(audio::playNote)
            }
            return
        }
        val openMidi = tuning.openMidiNotes.getOrNull(tuning.stringCount - stringNumber) ?: return
        audio.playNote(openMidi + scoreCapo + fret)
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
                OutlinedButton({ transcribingAudio = true }) { Text(stringResource(R.string.transcribe_entry_button), maxLines = 1) }
                Button({
                    syncController.stopPlayback()
                    audio.setScoreVolume(1f)
                    if (scorePlaying) audio.stop() else playFrom(session.scoreStartBar ?: 0, prefs.countIn)
                }, enabled = scorePlaying || (tabHasNotes && tuning.stringCount == 6) || voicings.isNotEmpty()) {
                    Text(stringResource(if (scorePlaying) R.string.label_stop else R.string.label_play), maxLines = 1)
                }
                val availableTunings = TuningCatalog.builtInTunings + container.library.customTunings
                OptionMenu(tuningName(tuning), availableTunings.map { tuningName(it) }) { index ->
                    val selected = availableTunings[index]
                    if (selected != tuning) {
                        syncController.stopPlayback()
                        if (scorePlaying) audio.stop()
                        session.scoreTuning = selected
                    }
                }
                OptionMenu("${stringResource(R.string.label_capo)} $scoreCapo", capoOptions) { capo ->
                    if (capo != scoreCapo) {
                        syncController.stopPlayback()
                        if (scorePlaying) audio.stop()
                        session.scoreCapo = capo
                    }
                }
                val canUndo = if (tab != null) session.scoreTabUndoStack.isNotEmpty()
                    else session.scoreChordUndoStack.isNotEmpty()
                if (canUndo) {
                    OutlinedButton(::undoLastEdit) { Text(stringResource(R.string.score_undo), maxLines = 1) }
                }
                Box {
                    val exportMenuDescription = stringResource(R.string.score_export_menu)
                    IconButton(
                        onClick = { exportMenuOpen = true },
                        enabled = canExport,
                        modifier = Modifier.semantics {
                            contentDescription = exportMenuDescription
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
                FretSlider(
                    value = bpm.toFloat(),
                    onValueChange = { bpm = it.roundToInt() },
                    modifier = Modifier.weight(1f).widthIn(min = 48.dp),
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
        TablatureScoreCanvas(tab, tick, stringResource(
            if (notationMode == TablatureNotationMode.NUMBERED_NOTATION) R.string.score_notation_numbered else R.string.view_tab
        ),
            modifier = (if (connection != null) Modifier.nestedScroll(connection) else Modifier).fillMaxSize(),
            listState = list,
            contentPadding = effectiveStaffPadding,
            selectedBarIndex = selectedBar,
            multiSelectEnabled = session.scoreMultiSelectMode,
            selectedMeasureNumbers = session.scoreMultiSelectedMeasures,
            notationMode = notationMode,
            numberedNotationMidiNote = numberedNotationMidiNote,
            numberedNotationTonicPitchClass = scoreKeyRoot.pitchClass.value,
            numberedNotationMode = session.mode,
            numberedNotationPreferFlats = PitchSpelling.prefersFlats(scoreKeyRoot, session.mode),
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
                Toast.makeText(context, resources.getString(R.string.score_fret_limit_hint, maxFret), Toast.LENGTH_SHORT).show()
            },
            maximumFret = maximumFret,
            header = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    controls()
                    if (session.isAiAudioDraft && session.transcribeRaw != null) {
                        TranscribeSyncReviewPanel(
                            syncState = syncState,
                            onTogglePlayPause = {
                                if (!syncState.isPlaying && scorePlaying) audio.stop()
                                syncController.togglePlayPause()
                            },
                            onSeekAudioMs = { audioMs ->
                                syncController.seekToAudioMs(audioMs)
                                val activeTab = session.tablatureScore
                                val activeCfg = session.transcribeConfig
                                if (activeTab != null && activeCfg != null && activeTab.measureTicks > 0) {
                                    val tabSec = ((audioMs / 1000.0) - activeCfg.gridOffsetSec).coerceAtLeast(0.0)
                                    val secPerTick = 60.0 / (activeTab.bpm.coerceIn(40, 240) * activeTab.ticksPerBeat)
                                    val targetTick = (tabSec / secPerTick).toInt().coerceAtLeast(0)
                                    val barIdx = (targetTick / activeTab.measureTicks)
                                        .coerceIn(0, (activeTab.measureCount - 1).coerceAtLeast(0))
                                    session.scoreStartBar = barIdx
                                }
                            },
                            onSpeedChanged = syncController::setSpeed,
                            onMixBalanceChanged = syncController::setMixBalance,
                            onSetLoopA = {
                                val pos = syncController.currentAudioPositionMs()
                                syncController.setAbLoop(pos, syncState.loopEndMs ?: (pos + 4000L))
                            },
                            onSetLoopB = {
                                val pos = syncController.currentAudioPositionMs()
                                val start = syncState.loopStartMs ?: (pos - 4000L).coerceAtLeast(0L)
                                syncController.setAbLoop(start, pos)
                            },
                            onClearLoop = { syncController.setAbLoop(null, null) },
                            onConfigRecompute = syncController::recompute
                        )
                    }
                    if (notationMode == TablatureNotationMode.NUMBERED_NOTATION) {
                        Text(
                            stringResource(
                                R.string.score_numbered_notation_header,
                                scoreKeyRoot.displayName(),
                                when (session.mode) {
                                    ScaleMode.MAJOR -> stringResource(R.string.label_mode_major)
                                    ScaleMode.NATURAL_MINOR -> stringResource(R.string.label_mode_minor)
                                    ScaleMode.HARMONIC_MINOR -> stringResource(R.string.label_mode_harmonic)
                                    ScaleMode.DORIAN -> stringResource(R.string.label_mode_dorian)
                                    ScaleMode.MIXOLYDIAN -> stringResource(R.string.label_mode_mixolydian)
                                },
                                bpm,
                                tab.timeSignatureNumerator,
                                tab.beatUnit
                            ),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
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
                                        pluralStringResource(R.plurals.score_multi_selected_count, session.scoreMultiSelectedMeasures.size, session.scoreMultiSelectedMeasures.size)
                                    } else {
                                        stringResource(R.string.score_multi_select)
                                    },
                                    maxLines = 1
                                )
                            }
                        )
                        if (session.tablatureScore != null) {
                            Text(
                                pluralStringResource(R.plurals.score_import_tab_loaded, tab.measureCount, tab.measureCount, bpm),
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
                                pluralStringResource(R.plurals.score_clipboard_summary, activeClipboard.slices.size, activeClipboard.slices.size),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                            TextButton(onClick = { pasteMeasuresAfter(tab.measureCount) }) {
                                Text(pluralStringResource(R.plurals.score_paste_end, activeClipboard.slices.size, activeClipboard.slices.size), maxLines = 1)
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
                SelectedMeasureFooter(
                    tab = tab,
                    measure = measure,
                    capo = scoreCapo,
                    referenceChordVoicings = referenceChordVoicings,
                    hasClipboard = session.scoreMeasureClipboard != null,
                    canPlayFromMeasure = session.tablatureScore != null && tabHasNotes && tuning.stringCount == 6,
                    canDeleteMeasure = session.tablatureScore != null,
                    onEditChord = { editingChordPosition = it },
                    onEditNumberedNotationMark = if (notationMode == TablatureNotationMode.NUMBERED_NOTATION) {
                        { mark ->
                            editingNumberedNotationMark = mark
                            editingNumberedNotationMarkMeasure = measure
                        }
                    } else null,
                    onEnterMultiSelect = ::enterMultiSelect,
                    onPasteAfter = ::pasteMeasuresAfter,
                    onPasteReplace = ::pasteMeasuresReplace,
                    onPlayFromMeasure = { playFrom(it - 1, false) },
                    onRequestDeleteMeasure = { pendingDeleteMeasure = it }
                )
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
        syncController.detachDraft()
        audio.setScoreVolume(1f)
        audio.stop()
        session.scoreTuning = null
        session.scoreCapo = null
        session.scoreStartBar = null
        session.tablatureScore = null
        session.scoreProgression = progression
        session.transcribeCacheId = null
        session.transcribeRaw = null
        session.transcribeConfig = null
        session.isAiAudioDraft = false
        selectedMeasureForActions = 0
        exitMultiSelect()
        pendingDeleteMultiMeasures = emptySet()
        session.scoreTabUndoStack = emptyList()
        session.scoreChordUndoStack = emptyList()
        bpm = prefs.bpm
    }, { score ->
        syncController.detachDraft()
        audio.setScoreVolume(1f)
        audio.stop()
        session.scoreTuning = null
        session.scoreCapo = null
        session.scoreStartBar = null
        session.scoreProgression = null
        session.tablatureScore = score
        session.transcribeCacheId = null
        session.transcribeRaw = null
        session.transcribeConfig = null
        session.isAiAudioDraft = false
        selectedMeasureForActions = 0
        exitMultiSelect()
        pendingDeleteMultiMeasures = emptySet()
        session.scoreTabUndoStack = emptyList()
        session.scoreChordUndoStack = emptyList()
        bpm = score.bpm
    }, onImportDocument = { document ->
        val instrument = document.instrument
        val existing = instrument.tuningId?.let(TuningCatalog::findById)
        session.scoreTuning = instrument.openMidiNotes?.let { notes ->
            existing?.takeIf { it.openMidiNotes == notes }
                ?: TuningCatalog.all().firstOrNull { it.openMidiNotes == notes }
                ?: Tuning(instrument.tuningId ?: "imported", openMidiNotes = notes)
        } ?: existing
        session.scoreCapo = instrument.capo
        bpm = document.bpm
        if (document is ImportedScoreDocument.Tablature) {
            val meta = document.draftMetadata
            val cacheId = meta?.transcribeCacheId?.takeIf(String::isNotBlank)
            if (meta?.isAiDraft == true && cacheId != null) {
                session.transcribeCacheId = cacheId
                session.isAiAudioDraft = true
            }
        }
    })
    if (creatingAi) {
        ScoreCreationDialog(
            container = container,
            defaultBpm = prefs.bpm,
            key = "${session.keyRoot.displayName()} ${session.mode.name}",
            onCreated = { score ->
                syncController.detachDraft()
                audio.setScoreVolume(1f)
                audio.stop()
                session.scoreTuning = null
                session.scoreCapo = null
                session.scoreStartBar = null
                session.scoreProgression = null
                session.tablatureScore = score
                session.transcribeCacheId = null
                session.transcribeRaw = null
                session.transcribeConfig = null
                session.isAiAudioDraft = false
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
    if (transcribingAudio) {
        AudioTranscribeDialog(
            tuningId = tuning.id,
            tuningMidi = tuning.openMidiNotes,
            capoFret = scoreCapo,
            maxPlayableFret = prefs.soundBank.maxPlayableFret,
            onDismiss = { transcribingAudio = false },
            onDraftReady = { score, cacheId, usedConfig ->
                syncController.detachDraft()
                audio.setScoreVolume(1f)
                audio.stop()
                session.scoreStartBar = 0
                session.scoreProgression = null
                session.tablatureScore = score
                session.transcribeRaw = null
                session.transcribeCacheId = cacheId
                session.transcribeConfig = usedConfig
                session.isAiAudioDraft = true
                selectedMeasureForActions = 1
                exitMultiSelect()
                pendingDeleteMultiMeasures = emptySet()
                session.scoreTabUndoStack = emptyList()
                session.scoreChordUndoStack = emptyList()
                bpm = score.bpm
                transcribingAudio = false
            }
        )
    }
    if (pageActive && pendingDeleteMeasure in 1..(session.tablatureScore?.measureCount ?: 0)) {
        val measureToDelete = pendingDeleteMeasure
        DeleteMeasureDialog(
            measureToDelete = measureToDelete,
            onConfirm = {
                deleteMeasure(measureToDelete)
                pendingDeleteMeasure = 0
            },
            onDismiss = { pendingDeleteMeasure = 0 }
        )
    }
    if (pageActive && pendingDeleteMultiMeasures.isNotEmpty()) {
        val targets = pendingDeleteMultiMeasures
        DeleteMultiMeasuresDialog(
            count = targets.size,
            onConfirm = {
                deleteSelectedMeasures(targets)
                pendingDeleteMultiMeasures = emptySet()
            },
            onDismiss = { pendingDeleteMultiMeasures = emptySet() }
        )
    }
    if (pageActive && chords != null && (editingProgressionBarIndex in chords.bars.indices || addingProgressionChord)) {
        val editingIndex = editingProgressionBarIndex.takeIf { it in chords.bars.indices && !addingProgressionChord }
        ProgressionChordEditorDialog(
            chords = chords,
            editingIndex = editingIndex,
            adding = addingProgressionChord,
            quickChords = quickChords,
            customChordQualities = container.library.customChordQualities,
            tuning = tuning,
            capo = scoreCapo,
            leftHanded = prefs.leftHanded,
            currentStartBar = session.scoreStartBar,
            onAuditionVoicing = { audio.playVoicing(it, StrumMode.DOWN, bpm) },
            onAuditionNote = audio::playNote,
            onSave = ::applyChordSheetUpdate,
            onDismiss = {
                editingProgressionBarIndex = -1
                addingProgressionChord = false
            }
        )
    }
    val cellPosition = editingCell
    val cellScore = session.tablatureScore ?: tab
    if (pageActive && cellPosition != null && cellScore != null) {
        TablatureCellEditorDialog(
            cellPosition = cellPosition,
            cellScore = cellScore,
            maximumFret = maximumFret,
            tuning = tuning,
            capo = scoreCapo,
            referenceChordVoicings = referenceChordVoicings,
            onAudition = ::auditionNoteOrChord,
            onInsertBeat = ::insertBeat,
            onDeleteBeat = ::deleteBeat,
            onDeleteNote = ::deleteCellNote,
            onSave = ::saveCellNote,
            onDismiss = { editingCell = null }
        )
    }
    val chordPosition = editingChordPosition
    val chordScore = session.tablatureScore ?: tab
    if (pageActive && chordPosition != null && chordScore != null) {
        TablatureChordMarkEditorDialog(
            chordPosition = chordPosition,
            chordScore = chordScore,
            quickChords = quickChords,
            customChordQualities = container.library.customChordQualities,
            tuning = tuning,
            capo = scoreCapo,
            leftHanded = prefs.leftHanded,
            onAuditionVoicing = { audio.playVoicing(it, StrumMode.DOWN, bpm) },
            onAuditionNote = audio::playNote,
            onDelete = ::deleteChordMark,
            onSave = ::saveChordMark,
            onDismiss = { editingChordPosition = null }
        )
    }
    val numberedNotationScore = session.tablatureScore ?: tab
    if (pageActive && editingNumberedNotationMarkMeasure in 1..(numberedNotationScore?.measureCount ?: 0) && numberedNotationScore != null) {
        NumberedNotationMarkEditorDialog(
            score = numberedNotationScore,
            measure = editingNumberedNotationMarkMeasure,
            originalMark = editingNumberedNotationMark,
            onSave = ::saveNumberedNotationMark,
            onDelete = ::deleteNumberedNotationMark,
            onDismiss = {
                editingNumberedNotationMarkMeasure = 0
                editingNumberedNotationMark = null
            }
        )
    }
}
