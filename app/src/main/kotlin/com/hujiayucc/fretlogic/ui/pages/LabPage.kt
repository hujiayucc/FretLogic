package com.hujiayucc.fretlogic.ui.pages

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.hujiayucc.fretlogic.core.theory.model.ChordToneRole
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

internal fun audition(container: AppContainer, tuning: Tuning, chords: List<ChordSpec>) {
    val audio = container.audio
    val voicings = chords.mapNotNull { VoicingGenerator.generate(it, tuning, container.preferences.capo, 1).firstOrNull() }
    if (voicings.size == 1) audio.playVoicing(voicings.first(), StrumMode.DOWN)
    if (voicings.size > 1) {
        container.session.playingVoicings = voicings
        container.session.playbackPage = null
        audio.startProgression(voicings, PresetCatalog.getRhythmPattern(RhythmPatternId.FOLK_STRUM), 160, false)
    }
}

@Composable
internal fun LabPage(container: AppContainer, tuning: Tuning, onReady: () -> Unit = {}, backup: () -> Unit) {
    val session = container.session
    val prefs = container.preferences
    val audio = container.audio
    val progression = session.progression
    val scope = rememberCoroutineScope()
    val playing by audio.isPlaying.collectAsState()
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var showTechniques by rememberSaveable { mutableStateOf(false) }
    var optimize by rememberSaveable { mutableStateOf(true) }
    var bpm by remember(prefs.bpm) { mutableIntStateOf(prefs.bpm) }
    val pattern = remember(prefs.rhythm) { PresetCatalog.getRhythmPattern(prefs.rhythm) }
    val initial by produceState<List<ChordVoicing?>?>(null, progression, tuning, prefs.capo) {
        value = null
        value = calculate { progression.bars.map { bar ->
            bar.customVoicing?.takeIf { it.tuning == tuning && it.capo == prefs.capo }
                ?: VoicingGenerator.generate(bar.chord, tuning, prefs.capo, 1).firstOrNull()
        } }
    }
    val optimized by produceState<VoiceLeadingResult?>(null, initial, optimize, prefs.voiceLeading, session.keyRoot) {
        value = null
        if (optimize && initial?.none { it == null } == true) {
            val normalized = progression.copy(bars = progression.bars.map { bar ->
                bar.copy(customVoicing = bar.customVoicing?.takeIf { it.tuning == tuning && it.capo == prefs.capo })
            })
            val key = session.keyRoot
            value = calculate { VoiceLeadingEngine.optimize(normalized, tuning, prefs.capo, prefs.voiceLeading, key) }
        }
    }
    val unavailable = initial?.indexOfFirst { it == null } ?: -1
    val available = optimized?.voicings?.takeIf { it.size == progression.bars.size }
        ?: initial.orEmpty().filterNotNull().takeIf { unavailable < 0 }.orEmpty()
    val labPlaying = playing && session.playbackPage == WorkbenchPage.LAB
    val voicings = if (labPlaying) session.playingVoicings else available
    val tick = audio.playbackPosition.collectAsState().value.takeIf { labPlaying }
    LaunchedEffect(available, optimize, optimized) {
        session.labAvailableVoicings = if (!optimize || optimized != null) available else emptyList()
    }
    LaunchedEffect(initial != null && (!optimize || optimized != null)) {
        if (initial != null && (!optimize || optimized != null)) onReady()
    }
    val presets = presetLabels.map { stringResource(it) }
    val rhythms = rhythmLabels.map { stringResource(it) }
    fun change(value: Progression) {
        audio.stop()
        session.replaceProgression(value)
    }
    fun parseBar(input: String): Pair<ChordSpec, String?>? {
        val degree = ChordParser.parseRomanNumeral(input, session.keyRoot, session.mode)
        return if (degree == null) ChordParser.parse(input)?.let { it to null } else degree to input
    }
    ChipRow {
        OutlinedButton({ showTechniques = true }, enabled = available.isNotEmpty()) {
            Text(stringResource(R.string.techniques_title))
        }
        Button({
            if (labPlaying) {
                audio.stop()
            } else {
                session.playingVoicings = voicings
                session.playbackPage = WorkbenchPage.LAB
                val parts = progression.bars.map { it.instruments }
                if (parts.any { it.isNotEmpty() }) {
                    audio.startScoreProgression(voicings, pattern, bpm, prefs.loop, instruments = parts)
                } else {
                    audio.startProgression(voicings, pattern, bpm, prefs.loop)
                }
            }
        }, enabled = labPlaying || (voicings.isNotEmpty() && (!optimize || optimized != null)),
            colors = themeActionButtonColors(ChordToneRole.ROOT)) {
            Text(stringResource(if (labPlaying) R.string.label_stop else R.string.label_play))
        }
        FilterChip(prefs.loop, { audio.stop(); container.updatePreferences { it.copy(loop = !it.loop) } },
            label = { Text(stringResource(R.string.label_loop)) })
        FilterChip(prefs.metronome, { audio.stop(); container.updatePreferences { it.copy(metronome = !it.metronome) } },
            label = { Text(stringResource(R.string.label_metronome)) })
        FilterChip(prefs.countIn, { audio.stop(); container.updatePreferences { it.copy(countIn = !it.countIn) } },
            label = { Text(stringResource(R.string.label_prebeat)) })
        OptionMenu(rhythms[prefs.rhythm.ordinal], rhythms) { index ->
            audio.stop(); container.updatePreferences { it.copy(rhythm = RhythmPatternId.entries[index]) }
        }
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.label_bpm, bpm))
        FretSlider(
            value = bpm.toFloat(),
            onValueChange = {
                bpm = it.roundToInt()
            },
            modifier = Modifier.weight(1f),
            valueRange = 40f..200f,
            onValueChangeFinished = {
                audio.stop()
                container.updatePreferences { it.copy(bpm = bpm) }
            }
        )
    }
    ChipRow {
        FilterChip(optimize, { audio.stop(); optimize = !optimize }, label = { Text(stringResource(R.string.label_voice_leading)) })
        val voices = voiceLabels.map { stringResource(it) }
        OptionMenu(voices[prefs.voiceLeading.ordinal], voices) { index ->
            audio.stop(); container.updatePreferences { it.copy(voiceLeading = VoiceLeadingProfile.entries[index]) }
        }
        GlossaryPopover(R.string.label_voice_leading, R.string.gloss_voice) {
            audition(container, tuning, progression.bars.take(2).map { it.chord })
        }
    }
    if (tick?.isCountIn == true) Text(stringResource(R.string.label_count_in, tick.stepIndex / 2 + 1))
    if (initial == null) Text(stringResource(R.string.label_loading))
    if (unavailable >= 0) Text(stringResource(R.string.label_unplayable_bar, unavailable + 1))
    if (voicings.isNotEmpty()) {
        GlassSurface(Modifier.fillMaxWidth(), canvas = true) {
            TabStaffCanvas(voicings, pattern, tick, stringResource(R.string.view_tab), Modifier.fillMaxWidth())
        }
    }
    val currentIndex = tick?.barIndex?.takeIf { it in voicings.indices } ?: session.selectedBar
    voicings.getOrNull(currentIndex)?.let { chord ->
        GlassSurface(Modifier.fillMaxWidth(), canvas = true) {
            FullFretboardCanvas(chord, prefs.leftHanded, FretLabel.NOTE, emptySet(), null, tick?.activeStrings.orEmpty(),
                stringResource(R.string.view_fretboard) + " " + chord.chord.displayName(),
                { string, fret -> audio.playWrittenNote(tuning.openMidiNotes[string] + fret, tuning) },
                Modifier.fillMaxWidth(), compact = true)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                progression.bars.forEachIndexed { index, bar ->
                    FilterChip(
                        selected = currentIndex == index,
                        onClick = {
                            if (!labPlaying && session.selectedBar == index) editing = index
                            else session.selectedBar = index
                        },
                        label = { Text("${index + 1} · ${bar.chord.displayName()}") }
                    )
                }
            }
            TextButton({ editing = progression.bars.size }) { Text(stringResource(R.string.label_add_bar)) }
        }
        ChipRow {
            TextButton({ editing = session.selectedBar }, enabled = session.selectedBar in progression.bars.indices) {
                Text(stringResource(R.string.label_edit_bar))
            }
            TextButton({
                val bars = progression.bars.filterIndexed { i, _ -> i != session.selectedBar }
                change(progression.copy(bars = bars))
            }, enabled = progression.bars.size > 1) { Text(stringResource(R.string.label_remove)) }
            OptionMenu(stringResource(R.string.label_template), presets) { index ->
                val id = ProgressionPresetId.entries[index]
                change(ChordParser.buildPresetProgression(id, session.keyRoot, ChordParser.defaultModeForPreset(id)))
            }
            TextButton({ naming = true }, enabled = container.canWriteLibrary) { Text(stringResource(R.string.label_save)) }
            TextButton(backup) { Text(stringResource(R.string.label_backup)) }
        }
        if (container.library.customProgressions.isNotEmpty()) {
            OptionMenu(stringResource(R.string.label_saved_progressions),
                container.library.customProgressions.map { it.customName ?: it.id }) {
                change(container.library.customProgressions[it])
            }
        }
    }
    val report = optimized?.stepReports?.firstOrNull { it.barIndex == currentIndex }
    if (report != null) {
        ChipRow {
            Text(stringResource(R.string.label_moves, report.fretDelta))
            Text(pluralStringResource(R.plurals.label_parallels, report.parallelFifthsOrOctaves, report.parallelFifthsOrOctaves))
            GlossaryPopover(R.string.label_parallel, R.string.gloss_parallel) { audition(container, tuning, progression.bars.take(2).map { it.chord }) }
        }
        if (report.leadingToneResolved) ChipRow {
            Text(stringResource(R.string.label_resolved))
            GlossaryPopover(R.string.label_leading_tone, R.string.gloss_leading) {
                audition(container, tuning, progression.bars.drop((currentIndex - 1).coerceAtLeast(0)).take(2).map { it.chord })
            }
        }
    }
    editing?.let { index ->
        val old = progression.bars.getOrNull(index)
        val title = stringResource(if (old != null) R.string.label_edit_bar else R.string.label_add_bar)
        InputDialog(title, old?.romanHint ?: old?.chord?.displayName().orEmpty(),
            stringResource(R.string.label_type_chord) + " / " + stringResource(R.string.label_degree),
            stringResource(R.string.label_invalid_chord), { parseBar(it) != null }, { input ->
                parseBar(input)?.let { (chord, roman) ->
                    val bar = old?.copy(chord = chord, romanHint = roman, customVoicing = null)
                        ?: ProgressionBar(UUID.randomUUID().toString(), chord, romanHint = roman)
                    val bars = progression.bars.toMutableList()
                    if (old == null) bars.add(bar) else bars[index] = bar
                    change(progression.copy(bars = bars))
                    session.selectedBar = index
                }
            }, { editing = null })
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
