package com.hujiayucc.fretlogic.ui.pages

import android.widget.Toast
import com.hujiayucc.fretlogic.core.audio.model.AudioOutputMode
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.audio.playback.PracticeConfig
import com.hujiayucc.fretlogic.core.theory.codec.ScoreFormat
import com.hujiayucc.fretlogic.core.transcribe.mapping.TranscriptionReviewAnalyzer
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationScoreMark
import com.hujiayucc.fretlogic.core.theory.codec.TablatureDraftMetadata
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablaturePosition
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.instrumentsAt
import com.hujiayucc.fretlogic.core.theory.codec.withMeasureInstruments
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling
import com.hujiayucc.fretlogic.ui.components.*
import com.hujiayucc.fretlogic.ui.components.TablatureScoreCanvas
import com.hujiayucc.fretlogic.ui.navigation.*
import com.hujiayucc.fretlogic.ui.score.*
import com.hujiayucc.fretlogic.ui.shared.*
import com.hujiayucc.fretlogic.ui.theme.GlassSurface
import com.hujiayucc.fretlogic.ui.transcribe.AudioTranscribeDialog
import com.hujiayucc.fretlogic.ui.transcribe.RecomputeProposalCard
import com.hujiayucc.fretlogic.ui.transcribe.TranscribeSyncReviewPanel
import com.hujiayucc.fretlogic.workbench.*
import com.hujiayucc.fretlogic.workbench.WorkbenchPage
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScoresPage(
    container: AppContainer, workbenchTuning: Tuning, navigationScroll: FloatingNavigationScroll?,
    staffPadding: PaddingValues = PaddingValues(0.dp),
    onReady: () -> Unit = {},
    expandReviews: Boolean = false,
    onSyncFrame: ((com.hujiayucc.fretlogic.transcribe.DualTrackSyncController) -> Unit)? = null,
    editor: ScoreEditorViewModel = scoreEditor(container)
) {
    val session = container.session
    val prefs = container.preferences
    val state by editor.state.collectAsState()
    val doc = state.document
    val selectedMeasureForActions = doc.selectedMeasure
    val selectedMeasures = doc.selection.orEmpty()
    val multiSelect = doc.selection != null
    val bpm = doc.bpm(prefs.bpm)
    var previewBpm by remember(bpm) { mutableStateOf<Int?>(null) }
    val tuning = doc.tuning ?: workbenchTuning
    val scoreCapo = doc.capo ?: prefs.capo
    val pageActive = LocalWorkbenchPageActive.current
    val maximumFret = (prefs.soundBank.maxPlayableFret - scoreCapo).coerceAtLeast(0)
    val audio = container.audio
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val chords = doc.chords
    val blankTab = remember(bpm) {
        TablatureScore(
            bpm = bpm,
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
    val tab = doc.tab ?: blankTab.takeIf { chords == null }
    val fretLimits = remember(tab?.measureInstruments, scoreCapo) { tab?.instrumentFretLimits(scoreCapo).orEmpty() }
    var instrumentTargets by remember(state.revision) { mutableStateOf<Set<Int>>(emptySet()) }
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
    var exportMenuOpen by remember { mutableStateOf(false) }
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
    val libraryQualities = container.library.customChordQualities
    val qualities = remember(doc.customChordQualities, libraryQualities) { doc.qualities(libraryQualities) }
    val referenceChordVoicings by key(tab?.chordMarks, tuning, scoreCapo, qualities) {
        produceState<Map<String, ChordVoicing>>(emptyMap()) {
            value = calculate {
                tab?.chordMarks.orEmpty().map { it.chordSymbol }.distinct().mapNotNull { symbol ->
                    val chord = ChordParser.parse(symbol, qualities) ?: return@mapNotNull null
                    VoicingGenerator.generateShapeOnCapo(chord, tuning, scoreCapo, limit = 1).firstOrNull()
                        ?.let { symbol to it }
                }.toMap()
            }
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
    val syncController = rememberScorePlayback(container, editor, doc, tuning, scoreCapo, state.audioAvailability)
    val audioAvailable = state.audioAvailability == AudioAvailability.AVAILABLE
    if (onSyncFrame != null) SideEffect { onSyncFrame(syncController) }
    val playback = syncController.state.collectAsState()
    val syncState by remember(playback, state.requested, doc.draft?.config, doc.draft?.raw) {
        derivedStateOf {
            playback.value.reviewState(doc.draft, state.requested)
        }
    }
    // The original recording can play with no active synth during a lead-in.
    if (syncState.isPlaying) DisposableEffect(session) {
        session.dualTrackPlaying = true
        onDispose { session.dualTrackPlaying = false }
    }
    val draftHistory = doc.draft?.history
    val reviewBars = remember(doc.draft?.raw, draftHistory, tab) {
        if (doc.draft == null || draftHistory == null || tab == null) emptyList()
        else TranscriptionReviewAnalyzer.analyze(
            doc.draft.raw, draftHistory, tab)
    }
    val pendingBars = remember(reviewBars, doc.draft?.reviewed) {
        reviewBars.filterNot { doc.draft?.reviewed?.containsAll(it.sources) == true }.mapTo(mutableSetOf()) { it.measure }
    }
    var reviewOpen by remember(doc.draft?.raw?.cacheId, expandReviews) { mutableStateOf(expandReviews) }
    var reviewing by remember { mutableStateOf(false) }
    LaunchedEffect(state.error) {
        if (state.error) {
            Toast.makeText(context, R.string.transcribe_error_generic, Toast.LENGTH_LONG).show()
            editor.clearError()
        }
    }
    if (pageActive) state.pending?.let { proposal ->
        RecomputeProposalCard(proposal, doc.tab) { accept ->
            if (accept) {
                syncController.stopPlayback()
                if (session.playbackPage == WorkbenchPage.SCORES) audio.stop()
            }
            editor.resolve(accept)
        }
    }
    val playing by audio.isPlaying.collectAsState()
    val scorePlaying = playing && session.playbackPage == WorkbenchPage.SCORES
    val playbackPosition = audio.playbackPosition.collectAsState()
    // Only bar, count-in and practice changes affect page layout. Draw individual steps in the active row.
    val pageTick by remember(playbackPosition) {
        derivedStateOf { playbackPosition.value?.copy(stepIndex = 0, activeStrings = emptySet()) }
    }
    val tick = pageTick.takeIf { scorePlaying }
    val selectedBar = tick?.takeUnless { it.isCountIn }?.barIndex ?: doc.startBar
    val tabHasNotes = remember(tab) { tab?.events?.any { it.notes.isNotEmpty() } == true }
    val voicings by key(chords, tuning, scoreCapo) {
        produceState<List<ChordVoicing>>(emptyList()) {
            value = calculate { doc.voicings(tuning, scoreCapo) }
        }
    }
    LaunchedEffect(tab != null, chords, voicings.isNotEmpty()) {
        if (tab != null || chords == null || voicings.isNotEmpty()) onReady()
    }

    val exports = scoreExports()
    // A remembered menu action can outlive the document it was composed with.
    // Read document and revision together on click, then freeze them through the picker.
    val currentTuning by rememberUpdatedState(workbenchTuning)
    val currentVoicings by rememberUpdatedState(voicings)
    fun exportInput(): ExportInput {
        val snapshot = editor.state.value
        val score = snapshot.document
        val preferences = container.preferences
        return ExportInput(score, score.tuning ?: currentTuning, score.capo ?: preferences.capo,
            score.bpm(preferences.bpm), preferences, currentVoicings,
            container.library.customChordQualities, snapshot.revision)
    }
    if (pageActive) ExportDialogs(exports)
    val exporting = exports.busy
    val canExport = !exporting && (doc.tab != null || chords != null)
    var practice by remember { mutableStateOf<PracticeConfig?>(null) }
    var practiceDialog by remember(state.revision) { mutableStateOf(false) }
    fun endPractice() {
        if (reviewing) {
            syncController.stopPlayback()
            syncController.setAbLoop(null, null)
            reviewing = false
            editor.stopPractice = null
        }
        if (practice == null) return
        syncController.stopPlayback()
        syncController.endPractice()
        if (session.playbackPage == WorkbenchPage.SCORES) audio.stop()
        audio.setScoreVolume(1f)
        practice = null
        editor.stopPractice = null
    }
    DisposableEffect(state.revision, pageActive) {
        onDispose { endPractice() }
    }
    var exitExclusive by remember { mutableStateOf(false) }
    val outputStatus by audio.hiFi.status.collectAsState()
    LaunchedEffect(outputStatus.mode) {
        if (audio.hiFi.exclusive) {
            syncController.stopPlayback()
            if (syncController.state.value.practiceRound > 0) endPractice()
        }
    }
    fun dualAllowed(): Boolean {
        if (!audio.hiFi.exclusive) return true
        exitExclusive = true
        return false
    }
    if (exitExclusive) AlertDialog(
        onDismissRequest = { exitExclusive = false },
        text = { Text(stringResource(R.string.hifi_dual)) },
        confirmButton = { TextButton({
            container.updatePreferences { it.copy(audioOutput = AudioOutputMode.SYSTEM) }
            audio.hiFi.disconnect()
            exitExclusive = false
        }) { Text(stringResource(R.string.hifi_system)) } },
        dismissButton = { TextButton({ exitExclusive = false }) { Text(stringResource(R.string.label_cancel)) } }
    )
    if (practiceDialog) PracticeDialog(tab?.measureCount ?: chords?.bars?.size ?: 1, selectedMeasures, bpm,
        tab, doc.draft?.takeIf { audioAvailable }, prefs.countIn, { practiceDialog = false }) { plan, dual ->
        if (dual && !dualAllowed()) return@PracticeDialog
        practiceDialog = false
        reviewOpen = false
        endPractice()
        syncController.stopPlayback()
        audio.stop()
        practice = plan
        editor.stopPractice = ::endPractice
        editor.select(null)
        session.playbackPage = WorkbenchPage.SCORES
        if (dual) {
            val range = requireNotNull(tab).audioRange(requireNotNull(doc.draft), plan.first, plan.last)
            syncController.beginPractice(plan, range.first, range.last, bpm)
        } else {
            audio.setScoreVolume(1f)
            audio.startPractice(plan, tab?.let { doc.playable(it, libraryQualities) }, tuning, scoreCapo, voicings, PresetCatalog.getRhythmPattern(prefs.rhythm),
                chords?.bars.orEmpty().map { it.instruments })
        }
    }
    fun playFrom(index: Int, countIn: Boolean) {
        endPractice()
        syncController.stopPlayback()
        audio.setScoreVolume(1f)
        session.playbackPage = WorkbenchPage.SCORES
        if (tab != null) audio.startTablature(doc.playable(tab, libraryQualities), tuning, scoreCapo, bpm, prefs.loop, index, countIn)
        else audio.startScoreProgression(voicings, PresetCatalog.getRhythmPattern(prefs.rhythm), bpm, prefs.loop, index, countIn,
            instruments = chords?.bars.orEmpty().map { it.instruments })
    }

    fun selectBar(index: Int) {
        endPractice()
        editor.selectBar(index)
        if (audio.isPlaying.value && session.playbackPage == WorkbenchPage.SCORES && !audio.seekToScoreBar(index)) {
            playFrom(index, countIn = false)
        }
    }

    fun stopScore() {
        endPractice()
        syncController.stopPlayback()
        if (audio.isPlaying.value && session.playbackPage == WorkbenchPage.SCORES) audio.stop()
    }

    fun openInstruments(targets: Set<Int>) {
        if (targets.isEmpty()) return
        stopScore()
        instrumentTargets = targets
    }

    fun startAudition() {
        stopScore()
        session.playbackPage = null
        audio.setScoreVolume(1f)
    }

    fun auditionVoicing(voicing: ChordVoicing, instruments: List<InstrumentId>) {
        startAudition()
        audio.auditionVoicing(voicing, bpm, instruments)
    }

    fun applyTablatureUpdate(updated: TablatureScore, selectedMeasure: Int = selectedMeasureForActions,
                            structure: Int? = null) {
        stopScore()
        editor.edit(updated, selectedMeasure, structure)
    }

    fun applyChordSheetUpdate(updated: Progression, startBar: Int?) {
        stopScore()
        editor.editChords(updated, startBar)
    }

    fun undoLastEdit() {
        stopScore()
        editor.undo()
    }

    fun commitTempo(targetBpm: Int) {
        previewBpm = null
        val clamped = targetBpm.coerceIn(40, if (tab != null) 240 else 200)
        if (bpm != clamped || state.requested != null) {
            stopScore()
            editor.setTempo(clamped)
        }
    }

    fun exitMultiSelect() = editor.select(null)

    fun resetDocumentUi() {
        instrumentTargets = emptySet()
        stopScore()
        syncController.detachDraft()
        audio.setScoreVolume(1f)
        editingNumberedNotationMarkMeasure = 0
        editingNumberedNotationMark = null
        pendingDeleteMeasure = 0
        pendingDeleteMultiMeasures = emptySet()
    }

    fun enterMultiSelect(initialMeasure: Int? = null) {
        val score = doc.tab ?: tab ?: return
        editingCell = null
        editingChordPosition = null
        editingNumberedNotationMarkMeasure = 0
        editingNumberedNotationMark = null
        val seed = (initialMeasure ?: selectedMeasureForActions.takeIf { it in 1..score.measureCount } ?: 1)
            .coerceIn(1, score.measureCount)
        editor.select(setOf(seed))
    }

    val measures = ScoreMeasureActions(editor, tab,
        notify = { id, count ->
            Toast.makeText(context, resources.getQuantityString(id, count, count), Toast.LENGTH_SHORT).show()
        },
        onPasteFailure = { Toast.makeText(context, R.string.score_paste_failed, Toast.LENGTH_LONG).show() },
        commit = ::applyTablatureUpdate
    )

    LaunchedEffect(pageActive) {
        if (!pageActive) {
            syncController.stopPlayback()
            audio.setScoreVolume(1f)
            exitMultiSelect()
            instrumentTargets = emptySet()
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
    BackHandler(enabled = pageActive && multiSelect) { exitMultiSelect() }

    fun appendMeasure() {
        val score = doc.tab
            ?: blankTab.takeIf { doc.chords == null }
            ?: return
        val newCount = score.measureCount + 1
        val systemEnds = score.systemEndMeasures.filter { it < score.measureCount } + newCount
        val updated = score.copy(
            bpm = bpm,
            measureCount = newCount,
            systemEndMeasures = systemEnds
        ).withEditedEvents(score.events).getOrThrow()
        applyTablatureUpdate(updated, structure = newCount, selectedMeasure = newCount)
    }

    fun deleteMeasure(measure: Int) {
        val score = doc.tab ?: return
        val updated = score.withoutMeasure(measure).getOrNull() ?: return
        val selectedMeasure = measure.coerceAtMost(updated.measureCount)
        applyTablatureUpdate(updated, structure = measure, selectedMeasure = selectedMeasure)
    }

    fun changeTimeSignature(numerator: Int, beatUnit: Int) {
        if (doc.draft != null) {
            stopScore()
            editor.recompute { it.copy(timeSignatureNum = numerator, timeSignatureDen = beatUnit) }
            return
        }
        val score = doc.tab ?: tab ?: return
        val updated = score.withTimeSignature(numerator, beatUnit).getOrElse {
            Toast.makeText(context, R.string.score_time_signature_failed, Toast.LENGTH_LONG).show()
            return
        }
        applyTablatureUpdate(updated)
    }

    val cells = ScoreCellActions(
        editor, tab, { fretLimits[it] ?: maximumFret }, qualities, editingNumberedNotationMark,
        showCell = { editingCell = it },
        closeChord = { editingChordPosition = null },
        closeMark = {
            editingNumberedNotationMarkMeasure = 0
            editingNumberedNotationMark = null
        },
        onError = { Toast.makeText(context, it, Toast.LENGTH_LONG).show() },
        commit = ::applyTablatureUpdate
    )

    fun auditionNoteOrChord(measure: Int, tick: Int, note: TablatureNoteEvent, source: TablaturePosition?) {
        stopScore()
        val score = doc.tab ?: tab ?: return
        val stringIndex = tuning.stringCount - note.stringNumber
        if (stringIndex !in tuning.openMidiNotes.indices) return
        fun play(fret: Int) {
            val instruments = score.instrumentsAt(measure)
            if (tuning.stringCount != 6) {
                audio.playWrittenNote(tuning.openMidiNotes[stringIndex] + scoreCapo + fret, tuning)
                return
            }
            val previous = source?.let { at ->
                score.events.firstOrNull { it.measure == at.measure && it.startTick == at.tick }
                    ?.notes?.firstOrNull { it.stringNumber == at.stringNumber }?.fret
            }
            startAudition()
            val phrase = techniquePhrase(note.copy(fret = fret), bpm, previous)
                .withMeasureInstruments(setOf(1), if (note.art == "TIE" && source != null) {
                    score.instrumentsAt(source.measure)
                } else instruments)
            audio.auditionTablature(doc.playable(phrase, libraryQualities), tuning, scoreCapo)
        }
        if (!note.chordReference) return play(note.fret)
        val mark = score.effectiveChordMarkFor(measure, tick) ?: return
        val cached = referenceChordVoicings[mark.chordSymbol]
        if (cached != null) {
            cached.strings.getOrNull(stringIndex)?.displayFret(scoreCapo)?.let(::play)
            return
        }
        val chord = ChordParser.parse(mark.chordSymbol, qualities) ?: return
        scope.launch {
            val voicing = calculate {
                VoicingGenerator.generateShapeOnCapo(chord, tuning, scoreCapo, limit = 1).firstOrNull()
            } ?: return@launch
            voicing.strings.getOrNull(stringIndex)?.displayFret(scoreCapo)?.let(::play)
        }
    }

    val project = rememberProjectControls(container, editor, exports, ::exportInput, pageActive, ::resetDocumentUi)
    fun configurePractice() {
        if (practice != null) endPractice()
        else if (selectedMeasures.isNotEmpty() && selectedMeasures.max() - selectedMeasures.min() + 1 != selectedMeasures.size)
            Toast.makeText(context, R.string.practice_contiguous, Toast.LENGTH_SHORT).show()
        else if ((tabHasNotes && tuning.stringCount == 6) || voicings.isNotEmpty()) practiceDialog = true
        else Toast.makeText(context, R.string.practice_unavailable, Toast.LENGTH_SHORT).show()
    }
    val controls: @Composable () -> Unit = {
        project.status()
        if (chords != null) practice?.let { plan ->
            val round = maxOf(1, syncState.practiceRound, tick?.practiceRound ?: 0)
            Text(stringResource(R.string.practice_status, plan.first + 1, plan.last + 1, round, plan.tempo(round - 1)))
        }
        if (container.storageError) Text(stringResource(R.string.label_storage_failed), color = MaterialTheme.colorScheme.error)
        val hasLoadedContent = doc.tab != null || chords != null
        if (tab != null || chords != null) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedButton(project.open) { Text(stringResource(R.string.project_open)) }
                OutlinedButton({ importing = true }) { Text(stringResource(R.string.score_import_title), maxLines = 1) }
                OutlinedButton({ creatingAi = true }) { Text(stringResource(R.string.ai_create_title), maxLines = 1) }
                OutlinedButton({ transcribingAudio = true }) { Text(stringResource(R.string.transcribe_entry_button), maxLines = 1) }
                if (practice == null) OutlinedButton(::configurePractice,
                    enabled = (tabHasNotes && tuning.stringCount == 6) || voicings.isNotEmpty()) {
                    Text(stringResource(R.string.practice_title))
                }
                Button({
                    if (practice != null || reviewing) { endPractice(); return@Button }
                    syncController.stopPlayback()
                    audio.setScoreVolume(1f)
                    if (scorePlaying) audio.stop() else playFrom(doc.startBar ?: 0, prefs.countIn)
                }, enabled = scorePlaying || (tabHasNotes && tuning.stringCount == 6) || voicings.isNotEmpty()) {
                    Text(stringResource(if (scorePlaying || practice != null || reviewing) R.string.label_stop else R.string.label_play), maxLines = 1)
                }
                val availableTunings = TuningCatalog.builtInTunings + container.library.customTunings
                OptionMenu(tuningName(tuning), availableTunings.map { tuningName(it) }) { index ->
                    val selected = availableTunings[index]
                    if (selected != tuning) {
                        syncController.stopPlayback()
                        if (scorePlaying) audio.stop()
                        editor.instrument(tuning = selected)
                    }
                }
                OptionMenu("${stringResource(R.string.label_capo)} $scoreCapo", capoOptions) { capo ->
                    if (capo != scoreCapo) {
                        syncController.stopPlayback()
                        if (scorePlaying) audio.stop()
                        editor.instrument(capo = capo)
                    }
                }
                if (state.undo.isNotEmpty()) {
                    OutlinedButton(::undoLastEdit) { Text(stringResource(R.string.score_undo), maxLines = 1) }
                }
                if (state.redo.isNotEmpty()) {
                    OutlinedButton({
                        stopScore()
                        editor.redo()
                    }) { Text(stringResource(R.string.score_redo), maxLines = 1) }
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
                        for (format in ScoreFormat.entries) {
                            DropdownMenuItem(
                                text = { Text(if (format == ScoreFormat.MIDI)
                                    "MIDI" else "MusicXML") },
                                enabled = tabHasNotes || voicings.isNotEmpty(),
                                onClick = { exportMenuOpen = false; exports.start(exportInput(), if (format == ScoreFormat.MIDI) ExportKind.MIDI else ExportKind.XML) }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.project_save)) },
                            onClick = { exportMenuOpen = false; project.save() }
                        )
                        for ((kind, title) in listOf(
                            ExportKind.WAV to R.string.score_export_wav,
                            ExportKind.MP3 to R.string.score_export_mp3
                        )) {
                            DropdownMenuItem(
                                text = { Text(stringResource(title)) },
                                enabled = (tabHasNotes && tuning.stringCount == 6) || voicings.isNotEmpty(),
                                onClick = {
                                    exportMenuOpen = false
                                    exports.start(exportInput(), kind)
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.score_export_json)) },
                            onClick = {
                                exportMenuOpen = false
                                exports.start(exportInput(), ExportKind.JSON)
                            }
                        )
                    }
                }
                if (hasLoadedContent) {
                    TextButton({ project.replace(Replacement()) }) { Text(stringResource(R.string.score_import_clear_tab), maxLines = 1) }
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
                Text(stringResource(R.string.label_bpm, previewBpm ?: bpm), maxLines = 1)
                TextButton(
                    onClick = { commitTempo(bpm - 1) },
                    enabled = bpm > 40,
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.semantics { contentDescription = decreaseBpmDesc }
                ) { Text("−") }
                FretSlider(
                    value = (previewBpm ?: bpm).toFloat(),
                    onValueChange = { previewBpm = it.roundToInt() },
                    modifier = Modifier.weight(1f).widthIn(min = 48.dp),
                    valueRange = 40f..maxTempo.toFloat(),
                    onValueChangeFinished = { commitTempo(previewBpm ?: bpm) }
                )
                TextButton(
                    onClick = { commitTempo(bpm + 1) },
                    enabled = bpm < maxTempo,
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.semantics { contentDescription = increaseBpmDesc }
                ) { Text("+") }
                FilterChip(prefs.loop, {
                    endPractice()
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
        var selectionBarHeight by remember { mutableIntStateOf(0) }
        val showReview = reviewOpen && reviewBars.isNotEmpty() && !multiSelect
        val extraMultiSelectBottom = if (multiSelect || showReview) with(LocalDensity.current) { selectionBarHeight.toDp() } else 0.dp
        val effectiveStaffPadding = PaddingValues(
            top = staffPadding.calculateTopPadding(),
            bottom = staffPadding.calculateBottomPadding() +
                extraMultiSelectBottom + (if (practice != null && !showReview) 52.dp else 0.dp) +
                (imeBottom - staffPadding.calculateBottomPadding()).coerceAtLeast(0.dp)
        )
        Box(Modifier.fillMaxSize()) {
        TablatureScoreCanvas(tab, tick, stringResource(
            if (notationMode == TablatureNotationMode.NUMBERED_NOTATION) R.string.score_notation_numbered else R.string.view_tab
        ),
            modifier = (if (connection != null) Modifier.nestedScroll(connection) else Modifier).fillMaxSize(),
            listState = list,
            contentPadding = effectiveStaffPadding,
            liveTick = playbackPosition,
            selectedBarIndex = selectedBar,
            multiSelectEnabled = multiSelect,
            selectedMeasureNumbers = selectedMeasures,
            reviewMeasures = pendingBars,
            notationMode = notationMode,
            numberedNotationMidiNote = numberedNotationMidiNote,
            numberedNotationTonicPitchClass = scoreKeyRoot.pitchClass.value,
            numberedNotationMode = session.mode,
            numberedNotationPreferFlats = PitchSpelling.prefersFlats(scoreKeyRoot, session.mode),
            onSelectBar = { index ->
                editor.focus(index + 1)
                selectBar(index)
            },
            onToggleMeasureSelection = measures::toggleMeasureSelection,
            onLongPressMeasure = { measure -> enterMultiSelect(measure) },
            onEditChord = { measure, tick ->
                editor.focus(measure)
                editingChordPosition = TablatureChordPosition(measure, tick)
            },
            onEditCell = { measure, tick, stringNumber ->
                editor.focus(measure)
                editingCell = TablatureCellPosition(measure, tick, stringNumber)
            },
            onAddCell = cells::addCellNote,
            onExpandCell = { measure, tick, string, value ->
                editor.focus(measure)
                editingCell = TablatureCellPosition(measure, tick, string, value)
            },
            onInvalidFretInput = { maxFret ->
                Toast.makeText(context, resources.getString(R.string.score_fret_limit_hint, maxFret), Toast.LENGTH_SHORT).show()
            },
            maximumFret = maximumFret,
            measureFretLimits = fretLimits,
            header = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    controls()
                    if (doc.draft != null) {
                        if (reviewBars.isNotEmpty()) {
                            TextButton({ if (reviewOpen) endPractice(); reviewOpen = !reviewOpen }) {
                                Text(stringResource(R.string.review_bars, pendingBars.size))
                            }
                        }
                        TranscribeSyncReviewPanel(
                            position = { playback.value.currentAudioMs },
                            audioAvailable = audioAvailable,
                            syncState = syncState,
                            onTogglePlayPause = toggle@{
                                if (!dualAllowed()) return@toggle
                                if (syncState.practiceRound == 0 && !reviewing) endPractice()
                                if (!syncState.isPlaying && scorePlaying) audio.stop()
                                syncController.togglePlayPause()
                            },
                            onSeekAudioMs = { audioMs ->
                                syncController.seekToAudioMs(audioMs)
                                val activeTab = doc.tab
                                val activeCfg = doc.draft.config
                                if (activeTab != null && activeTab.measureTicks > 0) {
                                    val tabSec = ((audioMs / 1000.0) - activeCfg.gridOffsetSec).coerceAtLeast(0.0)
                                    val secPerTick = 60.0 / (activeTab.bpm.coerceIn(40, 240) * activeTab.ticksPerBeat)
                                    val targetTick = (tabSec / secPerTick).toInt().coerceAtLeast(0)
                                    val barIdx = (targetTick / activeTab.measureTicks)
                                        .coerceIn(0, (activeTab.measureCount - 1).coerceAtLeast(0))
                                    editor.selectBar(barIdx)
                                }
                            },
                            onSpeedChanged = { endPractice(); syncController.setSpeed(it) },
                            onMixBalanceChanged = syncController::setMixBalance,
                            onSetLoopA = {
                                endPractice()
                                val pos = syncController.currentAudioPositionMs()
                                syncController.setAbLoop(pos, syncState.loopEndMs ?: (pos + 4000L))
                            },
                            onSetLoopB = {
                                endPractice()
                                val pos = syncController.currentAudioPositionMs()
                                val start = syncState.loopStartMs ?: (pos - 4000L).coerceAtLeast(0L)
                                syncController.setAbLoop(start, pos)
                            },
                            onClearLoop = { endPractice(); syncController.setAbLoop(null, null) },
                            onConfigRecompute = { change ->
                                if (!syncState.isPlaying && scorePlaying) audio.stop()
                                editor.recompute(change)
                            },
                            historyAvailable = doc.draft.history != null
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
                            selected = multiSelect,
                            onClick = { if (multiSelect) exitMultiSelect() else enterMultiSelect() },
                            label = {
                                Text(
                                    if (multiSelect) {
                                        pluralStringResource(R.plurals.score_multi_selected_count, selectedMeasures.size, selectedMeasures.size)
                                    } else {
                                        stringResource(R.string.score_multi_select)
                                    },
                                    maxLines = 1
                                )
                            }
                        )
                        if (doc.tab != null) {
                            Text(
                                pluralStringResource(R.plurals.score_import_tab_loaded, tab.measureCount, tab.measureCount, bpm),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                        }
                    }
                    val activeClipboard = state.clipboard
                    if (!multiSelect && activeClipboard != null) {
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
                            TextButton(onClick = { measures.pasteMeasuresAfter(tab.measureCount) }) {
                                Text(pluralStringResource(R.plurals.score_paste_end, activeClipboard.slices.size, activeClipboard.slices.size), maxLines = 1)
                            }
                            TextButton(onClick = { editor.clipboard(null) }) {
                                Text(stringResource(R.string.score_clipboard_clear), maxLines = 1)
                            }
                        }
                    }
                    if (tuning.stringCount != 6) Text(stringResource(R.string.score_import_tab_requires_six_strings))
                }
            },
            selectedRowFooter = if (multiSelect) null else { measure ->
                SelectedMeasureFooter(
                    tab = tab,
                    measure = measure,
                    capo = scoreCapo,
                    referenceChordVoicings = referenceChordVoicings,
                    hasClipboard = state.clipboard != null,
                    canPlayFromMeasure = doc.tab != null && tabHasNotes && tuning.stringCount == 6,
                    canDeleteMeasure = doc.tab != null,
                    onEditChord = { editingChordPosition = it },
                    onEditNumberedNotationMark = if (notationMode == TablatureNotationMode.NUMBERED_NOTATION) {
                        { mark ->
                            editingNumberedNotationMark = mark
                            editingNumberedNotationMarkMeasure = measure
                        }
                    } else null,
                    onEditInstruments = { openInstruments(setOf(it)) },
                    onEnterMultiSelect = ::enterMultiSelect,
                    onPasteAfter = measures::pasteMeasuresAfter,
                    onPasteReplace = measures::pasteMeasuresReplace,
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
            if (!showReview && !multiSelect) practice?.let { plan ->
                val round = maxOf(1, syncState.practiceRound, tick?.practiceRound ?: 0)
                GlassSurface(Modifier.align(Alignment.BottomCenter).padding(bottom = staffPadding.calculateBottomPadding())) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(stringResource(R.string.practice_status, plan.first + 1, plan.last + 1, round,
                            plan.tempo(round - 1)), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                        TextButton(::endPractice) { Text(stringResource(R.string.label_stop)) }
                    }
                }
            }
            if (showReview && doc.draft != null) {
                GlassSurface(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(bottom = staffPadding.calculateBottomPadding())
                    .onSizeChanged { selectionBarHeight = it.height }) {
                    Column(Modifier.padding(horizontal = 8.dp)) {
                        ReviewControls(reviewBars, pendingBars, editor::reviewed) { measure ->
                            stopScore()
                            val index = measure - 1
                            editor.focus(measure)
                            val draft = doc.draft
                            val range = tab.audioRange(draft, index, index, lead = true)
                            if (audioAvailable && range.last > range.first) {
                                if (!dualAllowed()) return@ReviewControls
                                reviewing = true
                                editor.stopPractice = ::endPractice
                                syncController.setAbLoop(range.first, range.last)
                                syncController.seekToAudioMs(range.first)
                                syncController.togglePlayPause()
                            } else {
                                val plan = PracticeConfig(index, index, bpm, bpm)
                                practice = plan
                                editor.stopPractice = ::endPractice
                                session.playbackPage = WorkbenchPage.SCORES
                                audio.setScoreVolume(1f)
                                audio.startPractice(plan, doc.playable(tab, libraryQualities), tuning, scoreCapo, emptyList(),
                                    PresetCatalog.getRhythmPattern(prefs.rhythm), emptyList())
                            }
                        }
                        TextButton({ endPractice(); reviewOpen = false }) { Text(stringResource(R.string.label_close)) }
                    }
                }
            }
            if (multiSelect) {
                GlassSurface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(bottom = maxOf(staffPadding.calculateBottomPadding(), imeBottom))
                        .onSizeChanged { selectionBarHeight = it.height }
                        // Intercept taps on empty panel space only. Consuming the final pass cancels child clicks.
                        .pointerInput(Unit) { detectTapGestures(onTap = {}) }
                ) {
                    MultiMeasureSelectionBar(
                        measureCount = tab.measureCount,
                        selectedMeasures = selectedMeasures.filter { it in 1..tab.measureCount }.toSet(),
                        onPractice = ::configurePractice,
                        onSelectAll = {
                            editor.select(if (selectedMeasures.size == tab.measureCount) emptySet() else (1..tab.measureCount).toSet())
                        },
                        onFillRange = measures::fillMeasureSelectionRange,
                        onEditInstruments = { openInstruments(selectedMeasures) },
                        onCopy = measures::copySelectedMeasures,
                        onCut = measures::cutSelectedMeasures,
                        onClear = measures::clearSelectedMeasures,
                        onDelete = {
                            val targets = selectedMeasures.filter { it in 1..tab.measureCount }.toSet()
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
                val number = index + 1
                val badge = instrumentBadge(bar.instruments)
                FilterChip(selected = if (multiSelect) number in selectedMeasures else activeBarIndex == index,
                    onClick = {
                        if (!multiSelect) selectBar(index)
                        else editor.select(if (number in selectedMeasures) selectedMeasures - number else selectedMeasures + number)
                    },
                    label = {
                        Text(listOfNotNull("$number · ${bar.chord.displayName()}", badge).joinToString(" · "))
                    })
            }
        }
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            OutlinedButton({ openInstruments(if (multiSelect) selectedMeasures else setOf(activeBarIndex + 1)) },
                enabled = !multiSelect || selectedMeasures.isNotEmpty()) {
                Text(stringResource(R.string.score_instruments))
            }
            if (multiSelect) {
                val all = (1..chords.bars.size).toSet()
                FilterChip(selected = selectedMeasures == all,
                    onClick = { editor.select(if (selectedMeasures == all) emptySet() else all) },
                    label = { Text(stringResource(R.string.score_multi_select_all)) })
                TextButton(onClick = ::exitMultiSelect) { Text(stringResource(R.string.score_multi_done)) }
                return@FlowRow
            }
            TextButton({ editor.select(setOf(activeBarIndex + 1)) }) {
                Text(stringResource(R.string.score_multi_select))
            }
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

    if (pageActive && instrumentTargets.isNotEmpty()) {
        val targets = instrumentTargets
        val first = targets.min()
        val initial = remember(targets, tab?.measureInstruments, chords) {
            val assignments = tab?.measureInstruments.orEmpty().associate { it.measure to it.instruments }
            targets.map { chords?.bars?.getOrNull(it - 1)?.instruments ?: assignments[it].orEmpty() }
                .distinct().singleOrNull()
        }
        var previewing by remember(targets) { mutableStateOf(false) }
        fun closeInstruments() {
            if (previewing) audio.stop()
            instrumentTargets = emptySet()
        }
        ScoreInstrumentSheet(targets, initial, prefs.soundBank,
            canPreview = if (tab != null) tuning.stringCount == 6 else first - 1 in voicings.indices,
            onPreview = { instruments ->
                val voicing = voicings.getOrNull(first - 1)
                if (voicing != null) {
                    auditionVoicing(voicing, instruments)
                } else if (tab != null && tuning.stringCount == 6) {
                    startAudition()
                    audio.auditionTablature(doc.playable(tab.auditionMeasure(first, instruments), libraryQualities), tuning, scoreCapo)
                }
                previewing = true
            },
            onApply = { instruments ->
                closeInstruments()
                editor.setMeasureInstruments(targets, instruments, blankTab)
            },
            onDismiss = ::closeInstruments)
    }

    fun openDocument(next: ScoreDocument) {
        project.replace(Replacement(next))
    }
    if (importing) ScoreImportDialog(container, { importing = false }, { progression ->
        openDocument(ScoreDocument(ScoreContent.Chords(progression), tempo = prefs.bpm))
    }, { score ->
        openDocument(ScoreDocument(ScoreContent.Tab(score)))
    }, onImportDocument = { document ->
        project.replace(Replacement(imported = document))
    })
    if (creatingAi) {
        ScoreCreationDialog(container = container, defaultBpm = prefs.bpm,
            key = "${session.keyRoot.displayName()} ${session.mode.name}",
            onCreated = { score ->
                openDocument(ScoreDocument(ScoreContent.Tab(score)))
                creatingAi = false
            }, dismiss = { creatingAi = false })
    }
    if (transcribingAudio) {
        AudioTranscribeDialog(tuning.id, tuning.openMidiNotes, scoreCapo, prefs.soundBank.maxPlayableFret,
            onDismiss = { transcribingAudio = false },
            onDraftReady = { score, cacheId, historyId, usedConfig ->
                project.replace(Replacement(
                    ScoreDocument(ScoreContent.Tab(score), tuning, scoreCapo).select(1),
                    metadata = TablatureDraftMetadata(true, transcribeCacheId = cacheId,
                        transcribeEditHistoryId = historyId), config = usedConfig))
                transcribingAudio = false
            })
    }
    if (pageActive && pendingDeleteMeasure in 1..(doc.tab?.measureCount ?: 0)) {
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
                measures.deleteSelectedMeasures(targets)
                pendingDeleteMultiMeasures = emptySet()
            },
            onDismiss = { pendingDeleteMultiMeasures = emptySet() }
        )
    }
    if (pageActive && chords != null && (editingProgressionBarIndex in chords.bars.indices || addingProgressionChord)) {
        val editingIndex = editingProgressionBarIndex.takeIf { it in chords.bars.indices && !addingProgressionChord }
        val instruments = editingIndex?.let { chords.bars[it].instruments }.orEmpty()
        ProgressionChordEditorDialog(
            chords = chords,
            editingIndex = editingIndex,
            adding = addingProgressionChord,
            quickChords = quickChords,
            customChordQualities = qualities,
            tuning = tuning,
            capo = scoreCapo,
            leftHanded = prefs.leftHanded,
            currentStartBar = doc.startBar,
            onAuditionVoicing = { auditionVoicing(it, instruments) },
            onSave = ::applyChordSheetUpdate,
            onDismiss = {
                editingProgressionBarIndex = -1
                addingProgressionChord = false
            }
        )
    }
    val cellPosition = editingCell
    val cellScore = doc.tab ?: tab
    if (pageActive && cellPosition != null && cellScore != null) {
        TablatureCellEditorDialog(
            cellPosition = cellPosition,
            cellScore = cellScore,
            maximumFret = fretLimits[cellPosition.measure] ?: maximumFret,
            tuning = tuning,
            capo = scoreCapo,
            referenceChordVoicings = referenceChordVoicings,
            onAudition = ::auditionNoteOrChord,
            onInsertBeat = cells::insertBeat,
            onDeleteBeat = cells::deleteBeat,
            onDeleteNote = cells::deleteCellNote,
            onSave = cells::saveCellNote,
            onDismiss = { editingCell = null }
        )
    }
    val chordPosition = editingChordPosition
    val chordScore = doc.tab ?: tab
    if (pageActive && chordPosition != null && chordScore != null) {
        val instruments = chordScore.instrumentsAt(chordPosition.measure)
        TablatureChordMarkEditorDialog(
            chordPosition = chordPosition,
            chordScore = chordScore,
            quickChords = quickChords,
            customChordQualities = qualities,
            tuning = tuning,
            capo = scoreCapo,
            leftHanded = prefs.leftHanded,
            onAuditionVoicing = { auditionVoicing(it, instruments) },
            onDelete = cells::deleteChordMark,
            onSave = cells::saveChordMark,
            onDismiss = { editingChordPosition = null }
        )
    }
    val numberedNotationScore = doc.tab ?: tab
    if (pageActive && editingNumberedNotationMarkMeasure in 1..(numberedNotationScore?.measureCount ?: 0) && numberedNotationScore != null) {
        NumberedNotationMarkEditorDialog(
            score = numberedNotationScore,
            measure = editingNumberedNotationMarkMeasure,
            originalMark = editingNumberedNotationMark,
            onSave = cells::saveNumberedNotationMark,
            onDelete = cells::deleteNumberedNotationMark,
            onDismiss = {
                editingNumberedNotationMarkMeasure = 0
                editingNumberedNotationMark = null
            }
        )
    }
}
