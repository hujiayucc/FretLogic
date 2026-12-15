package com.hujiayucc.fretlogic.ui.pages

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.Job
import com.hujiayucc.fretlogic.core.audio.engine.PlaybackSource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.audio.model.StrumMode
import com.hujiayucc.fretlogic.core.theory.engine.*
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique
import com.hujiayucc.fretlogic.ui.score.TablatureTechniquePicker
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.ui.components.*
import com.hujiayucc.fretlogic.ui.navigation.*
import com.hujiayucc.fretlogic.ui.shared.*
import com.hujiayucc.fretlogic.ui.theme.GlassSurface
import com.hujiayucc.fretlogic.workbench.WorkbenchPage
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
internal fun rememberAudition(container: AppContainer, tuning: Tuning): (List<ChordSpec>) -> Unit {
    val scope = rememberCoroutineScope()
    val audio = container.audio
    val session = container.session
    val capo = container.preferences.capo
    val active = LocalWorkbenchPageActive.current
    var job by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(tuning, capo, active) { onDispose { job?.cancel() } }
    return { chords ->
        job?.cancel()
        val page = session.page
        val playing = audio.transport.value?.id
        job = scope.launch {
            val voicings = calculate {
                chords.mapNotNull { VoicingGenerator.generate(it, tuning, capo, 1).firstOrNull() }
            }
            if (session.page != page || !active || voicings.isEmpty() ||
                audio.transport.value?.id?.let { it != playing } == true) return@launch
            if (voicings.size == 1) {
                if (audio.isPlaying.value) audio.stop()
                audio.playVoicing(voicings.first(), StrumMode.DOWN)
            } else {
                session.playingVoicings = voicings
                session.playbackPage = page
                audio.startProgression(voicings, PresetCatalog.getRhythmPattern(RhythmPatternId.FOLK_STRUM), 160, false)
            }
        }
    }
}

// Keep the edit controls stationary while a new set of voicings and its report are computed.
@Composable
private fun LabResultGroup(loading: Boolean, content: @Composable ColumnScope.() -> Unit) {
    var lastHeight by remember { mutableIntStateOf(0) }
    val minimum = if (loading) with(LocalDensity.current) { lastHeight.toDp() } else 0.dp
    Column(
        Modifier.fillMaxWidth().heightIn(min = minimum).onSizeChanged { if (!loading) lastHeight = it.height },
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content
    )
}

@Composable
internal fun LabPage(container: AppContainer, tuning: Tuning, onReady: () -> Unit = {}, backup: () -> Unit) {
    val session = container.session
    val prefs = container.preferences
    val audio = container.audio
    val audition = rememberAudition(container, tuning)
    val progression = session.progression
    val scope = rememberCoroutineScope()
    val playing by audio.isPlaying.collectAsState()
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var insertAfter by rememberSaveable { mutableStateOf(false) }
    var removed by remember { mutableStateOf<Triple<Progression, Progression, Int>?>(null) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var showTechniques by rememberSaveable { mutableStateOf(false) }
    var optimize by rememberSaveable { mutableStateOf(true) }
    var bpm by remember(prefs.bpm) { mutableIntStateOf(prefs.bpm) }
    val feedback = rememberTickFeedback()
    val pattern = remember(prefs.rhythm) { PresetCatalog.getRhythmPattern(prefs.rhythm) }
    val initial by key(progression, tuning, prefs.capo) {
        produceState<List<ChordVoicing?>?>(null) {
            value = calculate {
                progression.bars.map { bar ->
                    bar.customVoicing?.takeIf { it.tuning == tuning && it.capo == prefs.capo }
                        ?: VoicingGenerator.generate(bar.chord, tuning, prefs.capo, 1).firstOrNull()
                }
            }
        }
    }
    val optimized by key(initial, progression, optimize, prefs.voiceLeading, session.keyRoot, tuning, prefs.capo) {
        produceState<VoiceLeadingResult?>(null) {
            if (optimize && initial?.none { it == null } == true) {
                val normalized = progression.copy(bars = progression.bars.map { bar ->
                    bar.copy(customVoicing = bar.customVoicing?.takeIf { it.tuning == tuning && it.capo == prefs.capo })
                })
                val key = session.keyRoot
                value = calculate { VoiceLeadingEngine.optimize(normalized, tuning, prefs.capo, prefs.voiceLeading, key) }
            }
        }
    }
    val unavailable = initial?.indexOfFirst { it == null } ?: -1
    val available = optimized?.voicings?.takeIf { it.size == progression.bars.size }
        ?: initial.orEmpty().filterNotNull().takeIf { unavailable < 0 }.orEmpty()
    val transport by audio.transport.collectAsState()
    val labPlaying = playing && transport?.source != PlaybackSource.FILE && session.playbackPage == WorkbenchPage.LAB
    val voicings = if (labPlaying) session.playingVoicings else available
    val tick = audio.playbackPosition.collectAsState().value.takeIf { labPlaying }
    LaunchedEffect(available, optimize, optimized) {
        session.labAvailableVoicings = if (!optimize || optimized != null) available else emptyList()
    }
    val ready = initial != null && (!optimize || optimized != null || unavailable >= 0)
    LaunchedEffect(ready) { if (ready) onReady() }
    val presets = presetLabels.map { stringResource(it) }
    val rhythms = rhythmLabels.map { stringResource(it) }
    fun change(value: Progression) {
        if (labPlaying) audio.stop()
        removed = null
        session.labAvailableVoicings = emptyList()
        session.replaceProgression(value)
    }
    fun parseBar(input: String): Pair<ChordSpec, String?>? {
        val degree = ChordParser.parseRomanNumeral(input, session.keyRoot, session.mode)
        return if (degree == null) ChordParser.parse(input)?.let { it to null } else degree to input
    }
    fun play(items: List<ChordVoicing>, loop: Boolean) {
        if (items.isEmpty() || items.size != progression.bars.size) return
        session.playingVoicings = items
        session.playbackPage = WorkbenchPage.LAB
        val parts = progression.bars.map { it.instruments }
        if (parts.any { it.isNotEmpty() }) {
            audio.startScoreProgression(items, pattern, bpm, loop, instruments = parts)
        } else {
            audio.startProgression(items, pattern, bpm, loop)
        }
    }
    val title = progression.customName ?: progression.presetId?.let { presets[it.ordinal] } ?: stringResource(R.string.tab_lab)
    PageActions(WorkbenchPage.LAB) {
        Box {
            var menu by remember { mutableStateOf(false) }
            TextButton({ menu = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(title, Modifier.widthIn(max = 136.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                WorkbenchGlyph(WorkbenchIcon.Down)
            }
            DropdownMenu(menu, { menu = false }) {
                if (container.library.customProgressions.isNotEmpty()) {
                    Text(stringResource(R.string.label_saved_progressions), Modifier.padding(12.dp),
                        style = MaterialTheme.typography.labelMedium)
                    container.library.customProgressions.forEach { item ->
                        DropdownMenuItem({ Text(item.customName ?: item.id) }, { menu = false; change(item) })
                    }
                    HorizontalDivider()
                }
                DropdownMenuItem({ Text(stringResource(R.string.label_backup)) }, { menu = false; backup() })
            }
        }
        TextButton({ naming = true }, enabled = container.canWriteLibrary) { Text(stringResource(R.string.label_save)) }
    }
    ChipRow {
        PlaybackButton(labPlaying, enabled = labPlaying || (available.isNotEmpty() && ready)) {
            if (labPlaying) audio.stop() else play(available, prefs.loop)
        }
        OutlinedButton({ showTechniques = true }, enabled = available.isNotEmpty()) {
            Text(stringResource(R.string.techniques_title))
        }
        OptionMenu(rhythms[prefs.rhythm.ordinal], rhythms) { index ->
            if (labPlaying) audio.stop(); container.updatePreferences { it.copy(rhythm = RhythmPatternId.entries[index]) }
        }
    }
    ChipRow {
        FilterChip(prefs.loop, { if (labPlaying) audio.stop(); container.updatePreferences { it.copy(loop = !it.loop) } },
            label = { Text(stringResource(R.string.label_loop)) })
        FilterChip(prefs.metronome, { if (labPlaying) audio.stop(); container.updatePreferences { it.copy(metronome = !it.metronome) } },
            label = { Text(stringResource(R.string.label_metronome)) })
        FilterChip(prefs.countIn, { if (labPlaying) audio.stop(); container.updatePreferences { it.copy(countIn = !it.countIn) } },
            label = { Text(stringResource(R.string.label_prebeat)) })
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        val tempoLabel = stringResource(R.string.ui_tempo)
        NumberButton(tempoLabel, bpm, 40..200, display = stringResource(R.string.label_bpm, bpm)) { next ->
            if (labPlaying) audio.stop()
            bpm = next
            container.updatePreferences { it.copy(bpm = next) }
        }
        FretSlider(
            value = bpm.toFloat(),
            onValueChange = {
                bpm = it.roundToInt()
            },
            modifier = Modifier.weight(1f).semantics { contentDescription = tempoLabel },
            valueRange = 40f..200f,
            onValueChangeFinished = {
                if (labPlaying) audio.stop()
                val next = bpm
                container.updatePreferences { it.copy(bpm = next) }
            }
        )
    }
    ChipRow {
        FilterChip(optimize, { if (labPlaying) audio.stop(); optimize = !optimize }, label = { Text(stringResource(R.string.label_voice_leading)) })
        val voices = voiceLabels.map { stringResource(it) }
        OptionMenu(voices[prefs.voiceLeading.ordinal], voices) { index ->
            if (labPlaying) audio.stop(); container.updatePreferences { it.copy(voiceLeading = VoiceLeadingProfile.entries[index]) }
        }
        GlossaryPopover(R.string.label_voice_leading, R.string.gloss_voice) {
            audition(progression.bars.take(2).map { it.chord })
        }
    }
    val currentIndex = tick?.barIndex?.takeIf { it in voicings.indices } ?: session.selectedBar
    AdaptivePanes(startWeight = 1.12f, first = {
        if (tick?.isCountIn == true) Text(stringResource(R.string.label_count_in, tick.stepIndex / 2 + 1))
        LabResultGroup(loading = initial == null) {
            if (initial == null) Text(stringResource(R.string.label_loading))
            if (unavailable >= 0) Text(stringResource(R.string.label_unplayable_bar, unavailable + 1))
            if (voicings.isNotEmpty()) {
                GlassSurface(Modifier.fillMaxWidth(), canvas = true) {
                    TabStaffCanvas(voicings, pattern, tick, stringResource(R.string.view_tab), Modifier.fillMaxWidth())
                }
            }
            voicings.getOrNull(currentIndex)?.let { chord ->
                GlassSurface(Modifier.fillMaxWidth(), canvas = true) {
                    FullFretboardCanvas(chord, prefs.leftHanded, FretLabel.NOTE, emptySet(), null, tick?.activeStrings.orEmpty(),
                        stringResource(R.string.view_fretboard) + " " + chord.chord.displayName(),
                        { string, fret -> audio.playWrittenNote(tuning.openMidiNotes[string] + fret, tuning) },
                        Modifier.fillMaxWidth(), compact = true)
                }
            }
        }
    }, second = {
        val selected = session.selectedBar
        fun move(from: Int, to: Int) {
            if (to !in progression.bars.indices || from !in progression.bars.indices || from == to) return
            change(progression.moveBar(from, to))
            session.selectedBar = to
            feedback()
        }
        LabBars(progression, selected, tick?.barIndex?.takeUnless { tick.isCountIn }, select = { index ->
            if (!labPlaying && selected == index) {
                insertAfter = false
                editing = index
            } else {
                session.selectedBar = index
                feedback()
            }
        }, move = ::move)
        ChipRow {
            TextButton({ insertAfter = false; editing = progression.bars.size }) { Text(stringResource(R.string.label_add_bar)) }
            TextButton({ insertAfter = false; editing = selected }, enabled = selected in progression.bars.indices) {
                Text(stringResource(R.string.label_edit_bar))
            }
            TextButton({
                val next = progression.copy(bars = progression.bars.filterIndexed { i, _ -> i != selected })
                change(next)
                session.selectedBar = selected.coerceAtMost(next.bars.lastIndex)
                removed = Triple(progression, next, selected)
                feedback()
            }, enabled = progression.bars.size > 1) { Text(stringResource(R.string.label_remove)) }
            OptionMenu(stringResource(R.string.label_template), presets) { index ->
                val id = ProgressionPresetId.entries[index]
                change(ChordParser.buildPresetProgression(id, session.keyRoot, ChordParser.defaultModeForPreset(id)))
            }
        }
        removed?.let { (before, after, index) ->
            if (progression == after) Snackbar(
                action = {
                    TextButton({
                        if (session.progression == after) {
                            change(before)
                            session.selectedBar = index
                            feedback()
                        }
                    }) { Text(stringResource(R.string.score_undo), color = MaterialTheme.colorScheme.inversePrimary) }
                },
                dismissAction = {
                    WorkbenchIconButton(WorkbenchIcon.Close, stringResource(R.string.label_close)) { removed = null }
                }
            ) { Text(stringResource(R.string.ui_bar_removed, index + 1)) }
        }
        ChipRow {
            WorkbenchIconButton(WorkbenchIcon.Back, stringResource(R.string.ui_move_left), enabled = selected > 0) {
                move(selected, selected - 1)
            }
            WorkbenchIconButton(WorkbenchIcon.Forward, stringResource(R.string.ui_move_right),
                enabled = selected < progression.bars.lastIndex) { move(selected, selected + 1) }
            TextButton({
                change(progression.duplicateBar(selected))
                session.selectedBar = selected + 1
                feedback()
            }) {
                WorkbenchGlyph(WorkbenchIcon.Copy)
                Text(stringResource(R.string.ui_duplicate_bar))
            }
            TextButton({ insertAfter = true; editing = selected + 1 }) {
                Text(stringResource(R.string.score_paste_after, selected + 1))
            }
        }
        Text(stringResource(R.string.ui_reorder_hint), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (optimize && unavailable < 0) LabResultGroup(loading = !ready) {
            val original = initial?.filterNotNull().orEmpty()
            val improved = optimized
            if (improved != null && original.size == progression.bars.size) {
                ChipRow {
                    OutlinedButton({ play(original, false) }) { Text(stringResource(R.string.ui_original)) }
                    OutlinedButton({ play(improved.voicings, false) }) { Text(stringResource(R.string.ui_optimized)) }
                }
            }
            val report = optimized?.stepReports?.firstOrNull { it.barIndex == currentIndex }
            if (report != null) {
                ChipRow {
                    Text(stringResource(R.string.label_moves, report.fretDelta))
                    Text(pluralStringResource(R.plurals.label_parallels, report.parallelFifthsOrOctaves, report.parallelFifthsOrOctaves))
                    GlossaryPopover(R.string.label_parallel, R.string.gloss_parallel) { audition(progression.bars.take(2).map { it.chord }) }
                }
                if (report.leadingToneResolved) ChipRow {
                    Text(stringResource(R.string.label_resolved))
                    GlossaryPopover(R.string.label_leading_tone, R.string.gloss_leading) {
                        audition(progression.bars.drop((currentIndex - 1).coerceAtLeast(0)).take(2).map { it.chord })
                    }
                }
            }
        }
    })
    editing?.let { index ->
        val old = progression.bars.getOrNull(index).takeUnless { insertAfter }
        val title = stringResource(if (old != null) R.string.label_edit_bar else R.string.label_add_bar)
        InputDialog(title, old?.romanHint ?: old?.chord?.displayName().orEmpty(),
            stringResource(R.string.label_type_chord) + " / " + stringResource(R.string.label_degree),
            stringResource(R.string.label_invalid_chord), { parseBar(it) != null }, { input ->
                parseBar(input)?.let { (chord, roman) ->
                    val bar = old?.copy(chord = chord, romanHint = roman, customVoicing = null)
                        ?: ProgressionBar(UUID.randomUUID().toString(), chord, romanHint = roman)
                    val bars = progression.bars.toMutableList()
                    if (old == null) bars.add(index, bar) else bars[index] = bar
                    change(progression.copy(bars = bars))
                    session.selectedBar = index
                }
            }, { editing = null; insertAfter = false })
    }
    if (naming) {
        val save = stringResource(R.string.label_save)
        val name = stringResource(R.string.label_name)
        InputDialog(save, progression.customName.orEmpty(), name, name, { it.isNotBlank() }, { title ->
            val id = progression.id.takeIf { current -> container.library.customProgressions.any { it.id == current } }
                ?: UUID.randomUUID().toString()
            val saved = progression.copy(id = id, customName = title, presetId = null)
            scope.launch {
                try {
                    container.updateLibrary { it.copy(customProgressions = it.customProgressions.filterNot { p -> p.id == id } + saved) }
                    if (session.progression == progression) session.replaceProgression(saved)
                } catch (_: IOException) {
                    container.storageError = true
                } catch (_: IllegalArgumentException) {
                    container.storageError = true
                }
            }
        }, { naming = false })
    }
    if (showTechniques) {
        (available.getOrNull(session.selectedBar) ?: available.firstOrNull())?.let { voicing ->
            TechniqueLibraryDialog(container, tuning, voicing) { showTechniques = false }
        } ?: run { showTechniques = false }
    }
}

@Composable
private fun TechniqueLibraryDialog(
    container: AppContainer,
    tuning: Tuning,
    voicing: ChordVoicing,
    dismiss: () -> Unit
) {
    val pageActive = LocalWorkbenchPageActive.current
    val audio = container.audio
    val bpm = container.preferences.bpm
    LaunchedEffect(pageActive) {
        if (!pageActive) {
            audio.stop()
            dismiss()
        }
    }
    fun playPattern(actions: List<BeatActionType>) {
        val stepsPerBar = actions.size.coerceAtLeast(1)
        val pattern = RhythmPattern(
            id = "technique-demo",
            beatsPerBar = 4,
            beatUnit = 4,
            stepsPerBar = stepsPerBar,
            steps = actions.mapIndexed { index, action ->
                RhythmStep(
                    stepIndex = index,
                    action = action,
                    arpeggioTarget = if (action == BeatActionType.ARPEGGIO_SINGLE) ArpeggioTarget.BASS else null
                )
            }
        )
        container.session.playbackPage = null
        audio.startProgression(listOf(voicing), pattern, bpm, loop = false)
    }
    val soundingStrings = voicing.strings.filter { it.midiNote != null }
    if (pageActive) androidx.compose.ui.window.Dialog(
        onDismissRequest = { audio.stop(); dismiss() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 680.dp).verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(stringResource(R.string.techniques_title), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.techniques_intro))
                Text(
                    stringResource(R.string.techniques_current_chord, voicing.chord.displayName()),
                    style = MaterialTheme.typography.titleSmall
                )
                TechniqueDemo(R.string.technique_strum_down) {
                    audio.playVoicing(voicing, StrumMode.DOWN, bpm)
                }
                TechniqueDemo(R.string.technique_strum_up) {
                    audio.playVoicing(voicing, StrumMode.UP, bpm)
                }
                TechniqueDemo(R.string.technique_arpeggio) {
                    audio.playVoicing(voicing, StrumMode.ARPEGGIO, bpm)
                }
                TechniqueDemo(R.string.technique_single_note) {
                    soundingStrings.minByOrNull { it.midiNote!! }?.midiNote?.let { audio.playWrittenNote(it, tuning) }
                }
                TechniqueDemo(R.string.technique_pinch) {
                    playPattern(listOf(BeatActionType.PINCH_BASS_TREBLE) + List(7) { BeatActionType.REST })
                }
                TechniqueDemo(R.string.technique_chuck) {
                    playPattern(listOf(BeatActionType.CHUCK_MUTE, BeatActionType.REST) +
                        List(6) { BeatActionType.REST })
                }
                TechniqueDemo(R.string.technique_let_ring) {
                    soundingStrings.maxByOrNull { it.midiNote!! }?.midiNote?.let { audio.playWrittenNote(it, tuning) }
                }
                val lead = soundingStrings.maxByOrNull { it.midiNote!! }
                if (tuning.stringCount == 6 && lead != null) {
                    var choice by remember { mutableStateOf(TablatureTechnique.HAMMER) }
                    Text(stringResource(R.string.techniques_future_note), style = MaterialTheme.typography.bodySmall)
                    TablatureTechniquePicker(choice) { choice = it }
                    TechniqueDemo(R.string.score_audition_note) {
                        val capo = voicing.capo
                        val fret = lead.displayFret(capo) ?: 0
                        val demoFret = when (choice) {
                            TablatureTechnique.HARMONIC -> 12
                            TablatureTechnique.PULL, TablatureTechnique.SLIDE_DOWN -> fret.coerceAtMost(22)
                            TablatureTechnique.HAMMER, TablatureTechnique.SLIDE_UP, TablatureTechnique.SLIDE,
                            TablatureTechnique.LEGATO_SLIDE, TablatureTechnique.SLIDE_IN, TablatureTechnique.SLIDE_OUT,
                            TablatureTechnique.GRACE_NOTE -> fret.coerceAtLeast(4)
                            else -> fret
                        }
                        val note = TablatureNoteEvent(6 - lead.stringIndex, demoFret, choice.wireId)
                        val phrase = techniquePhrase(note, bpm)
                        val demo = if (!choice.isSweep) phrase else {
                            val chord = soundingStrings.map { string ->
                                note.copy(stringNumber = 6 - string.stringIndex, fret = string.displayFret(capo) ?: 0)
                            }
                            phrase.copy(events = listOf(phrase.events.single().copy(notes = chord)))
                        }
                        container.session.playbackPage = null
                        audio.startTablature(demo, tuning, capo, countIn = false)
                    }
                }
                TextButton(
                    onClick = { audio.stop(); dismiss() },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(stringResource(R.string.label_done))
                }
            }
        }
    }
}

@Composable
private fun TechniqueDemo(label: Int, play: () -> Unit) {
    OutlinedButton(onClick = play, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(label))
    }
}
