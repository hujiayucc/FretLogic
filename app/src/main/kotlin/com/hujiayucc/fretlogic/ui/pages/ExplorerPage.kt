package com.hujiayucc.fretlogic.ui.pages

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.audio.model.StrumMode
import com.hujiayucc.fretlogic.core.theory.engine.*
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.theory.model.ChordToneRole
import com.hujiayucc.fretlogic.core.theory.registry.*
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling
import com.hujiayucc.fretlogic.ui.components.*
import com.hujiayucc.fretlogic.ui.navigation.*
import com.hujiayucc.fretlogic.ui.settings.IntervalBuilder
import com.hujiayucc.fretlogic.ui.shared.*
import com.hujiayucc.fretlogic.ui.theme.GlassSurface
import com.hujiayucc.fretlogic.ui.theme.LocalReducedGraphicsEffects
import com.hujiayucc.fretlogic.workbench.WorkbenchPage
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun ExplorerPage(
    container: AppContainer,
    tuning: Tuning,
    debugLabel: String?,
    contentBottomPadding: Dp,
    navigationScroll: FloatingNavigationScroll?,
    soundingChord: ChordSpec,
    capoShape: ChordSpec,
    voicings: List<ChordVoicing>?,
    selected: ChordVoicing?,
    contentTopPadding: Dp,
    onReady: () -> Unit = {}
) {
    val session = container.session
    val prefs = container.preferences
    val chord = session.chord
    val audio = container.audio
    val library = container.library
    val scope = rememberCoroutineScope()
    var label by rememberSaveable { mutableStateOf(FretLabel.entries.firstOrNull { it.name.equals(debugLabel, true) } ?: FretLabel.FINGER) }
    var edit by rememberSaveable { mutableStateOf(false) }
    var customChord by rememberSaveable { mutableStateOf(false) }
    var customScale by rememberSaveable { mutableStateOf(false) }
    var overlay by rememberSaveable { mutableStateOf(OverlayScale.NONE) }
    var scaleId by rememberSaveable { mutableStateOf<String?>(null) }
    var reverse by rememberSaveable { mutableStateOf(false) }
    var selection by remember(tuning, prefs.capo) { mutableStateOf(emptyMap<Int, Int>()) }
    var active by remember { mutableIntStateOf(-1) }
    var tap by remember { mutableIntStateOf(0) }
    LaunchedEffect(tap) { delay(160); active = -1 }
    fun pluck(string: Int, midi: Int) {
        active = string
        tap++
        audio.playWrittenNote(midi, tuning)
    }
    val found = voicings.orEmpty()
    LaunchedEffect(voicings != null) {
        if (voicings != null) onReady()
    }
    val position = found.indexOf(selected)
    val scale = remember(session.keyRoot, session.mode, overlay, scaleId, library) {
        ScaleModeRegistry.scalePitchClasses(session.keyRoot, session.mode, overlay, library.customScales.find { it.id == scaleId })
    }
    val pattern = remember(prefs.rhythm) { PresetCatalog.getRhythmPattern(prefs.rhythm) }
    val playing by audio.isPlaying.collectAsState()
    val explorerPlaying = playing && session.playbackPage == WorkbenchPage.EXPLORER
    val reduced = LocalReducedGraphicsEffects.current
    val activeStrings = if (active >= 0) setOf(active) else emptySet()
    val boardLabel = stringResource(R.string.view_fretboard) + " " + soundingChord.displayName()
    val board: @Composable (androidx.compose.ui.unit.Dp?) -> Unit = { height ->
        if (selected != null) GlassSurface(Modifier.fillMaxWidth(), canvas = true) {
            FullFretboardCanvas(selected, prefs.leftHanded, label, scale, selection.takeIf { reverse }, activeStrings,
                boardLabel, { string, fret ->
                    pluck(string, tuning.openMidiNotes[string] + fret)
                    if (reverse) selection = if (selection[string] == fret) selection - string else selection + (string to fret)
                }, Modifier.fillMaxWidth(), heightLimit = height)
        }
    }

    val content: @Composable (Boolean) -> Unit = { wide ->
    if (container.storageError) Text(stringResource(R.string.label_storage_failed), color = MaterialTheme.colorScheme.error)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton({ edit = true }, contentPadding = PaddingValues(horizontal = 5.dp)) {
            Text(chord.displayName(), style = MaterialTheme.typography.titleLarge)
        }
        listOf("diagram", "fretboard", "tab").zip(listOf(R.string.view_diagram, R.string.view_fretboard, R.string.view_tab))
            .forEach { (id, title) ->
                FilterChip(session.explorerView == id, { session.explorerView = id },
                    label = { Text(stringResource(title), style = MaterialTheme.typography.labelMedium) })
            }
        if (library.favoriteChords.isNotEmpty()) {
            OptionMenu(stringResource(R.string.label_favorites), library.favoriteChords) { index ->
                ChordParser.parse(library.favoriteChords[index])?.let { session.showSoundingChord(it, prefs.capo) }
            }
        }
        }
        val favoriteName = soundingChord.displayName()
        val favorite = favoriteName in library.favoriteChords
        val favoriteDescription = stringResource(if (favorite) R.string.label_unfavorite else R.string.label_favorite)
        IconButton(onClick = {
            scope.launch {
                try {
                    container.updateLibrary { data ->
                        data.copy(favoriteChords = if (favoriteName in data.favoriteChords)
                            data.favoriteChords - favoriteName else data.favoriteChords + favoriteName)
                    }
                } catch (_: IOException) {
                    container.storageError = true
                } catch (_: IllegalArgumentException) {
                    container.storageError = true
                }
            }
        }, enabled = container.canWriteLibrary, modifier = Modifier.semantics { contentDescription = favoriteDescription }) {
            Text(if (favorite) "♥" else "♡", style = MaterialTheme.typography.titleLarge)
        }
    }
    val tones = soundingChord.quality.allIntervals().joinToString("  ") {
        "${PitchSpelling.transposeByInterval(soundingChord.root, it).displayName()}(${it.label})"
    }
    if (prefs.capo > 0) {
        Text(
            stringResource(R.string.capo_chord_summary, capoShape.displayName(), prefs.capo, soundingChord.displayName()),
            style = MaterialTheme.typography.bodySmall
        )
    }
    if (session.explorerView != "tab") {
        ChipRow {
            val labels = listOf(R.string.label_fingers, R.string.label_notes, R.string.label_intervals)
            FretLabel.entries.forEach { option ->
                FilterChip(label == option, { label = option }, label = { Text(stringResource(labels[option.ordinal])) })
            }
            GlossaryPopover(R.string.label_barre, R.string.gloss_barre) {
                val sample = selected?.takeIf { it.barres.isNotEmpty() }
                    ?: VoicingGenerator.generate(ChordParser.parse("F")!!, tuning, prefs.capo)
                        .firstOrNull { it.barres.isNotEmpty() }
                    ?: VoicingGenerator.generate(ChordParser.parse("F")!!, tuning, prefs.capo).firstOrNull()
                sample?.let { audio.playVoicing(it, StrumMode.DOWN) }
            }
            Text(tones, style = MaterialTheme.typography.bodySmall)
        }
    } else Text(tones, style = MaterialTheme.typography.bodySmall)
    if (selected != null) {
        val diagramLabel = stringResource(R.string.view_diagram) + " " + soundingChord.displayName()
        val diagram: @Composable (Modifier) -> Unit = { modifier ->
            GlassSurface(modifier, canvas = true) {
                val drag = Modifier.pointerInput(position, found) {
                    var delta = 0f
                    detectHorizontalDragGestures(onDragStart = { delta = 0f }, onDragEnd = {
                        if (kotlin.math.abs(delta) > 36.dp.toPx()) {
                            val next = (position + if (delta < 0) 1 else -1).coerceIn(found.indices)
                            session.selectVoicing(found[next])
                        }
                    }) { event, amount -> event.consume(); delta += amount }
                }
                val draw: @Composable (ChordVoicing) -> Unit = { voicing ->
                    ChordDiagramCanvas(voicing, prefs.leftHanded, label, diagramLabel, activeStrings,
                        { s -> s.midiNote?.let { pluck(s.stringIndex, it) } }, Modifier.fillMaxWidth().height(300.dp))
                }
                Box(drag) { if (reduced) draw(selected) else Crossfade(selected, label = "voicing", content = draw) }
            }
        }
            when {
                session.explorerView == "tab" -> GlassSurface(Modifier.fillMaxWidth(), canvas = true) {
                    val tick = audio.playbackPosition.collectAsState().value.takeIf {
                        playing && session.playbackPage == WorkbenchPage.EXPLORER && session.playingVoicings == listOf(selected)
                    }
                    TabStaffCanvas(listOf(selected), pattern, tick, stringResource(R.string.view_tab), Modifier.fillMaxWidth())
                }
                session.explorerView == "fretboard" && !wide -> board(null)
                else -> diagram(Modifier.fillMaxWidth())
            }
        if (selected.degradationReasons.isNotEmpty()) {
            val reasons = selected.degradationReasons.map { reason ->
                stringResource(when (reason) {
                    DegradationReason.OMITTED_FIFTH -> R.string.label_omitted_fifth
                    DegradationReason.EXTENDED_FRET_SPAN -> R.string.label_extended_span
                })
            }
            Text(reasons.joinToString(" · "), color = MaterialTheme.colorScheme.tertiary,
                style = MaterialTheme.typography.bodySmall)
        }
        ChipRow {
            found.forEachIndexed { index, voicing ->
                val tag = if (VoicingTag.OPEN in voicing.tags) stringResource(R.string.label_open) else "${voicing.baseDisplayFret}fr"
                FilterChip(index == position, { session.selectVoicing(voicing) },
                    label = { Text(stringResource(R.string.label_position, index + 1) + " · " + tag) })
            }
        }
    } else Text(stringResource(if (voicings == null) R.string.label_loading else R.string.label_no_voicing))
    if (session.explorerView == "fretboard" || wide) {
        ChipRow {
            val overlays = listOf(R.string.label_none, R.string.label_scale, R.string.scale_major_pentatonic,
                R.string.scale_minor_pentatonic, R.string.scale_blues).map { stringResource(it) }
            val options = overlays + library.customScales.map { it.name } + stringResource(R.string.label_custom_scale)
            val current = if (overlay == OverlayScale.CUSTOM) library.customScales.find { it.id == scaleId }?.name else overlays[overlay.ordinal]
            OptionMenu(current ?: stringResource(R.string.label_scale), options) {
                when {
                    it < overlays.size -> overlay = OverlayScale.entries[it]
                    it < options.lastIndex -> { overlay = OverlayScale.CUSTOM; scaleId = library.customScales[it - overlays.size].id }
                    else -> customScale = true
                }
            }
            FilterChip(reverse, { reverse = !reverse; selection = emptyMap() }, label = { Text(stringResource(R.string.label_reverse)) })
            if (reverse && selection.isNotEmpty()) TextButton({ selection = emptyMap() }) { Text(stringResource(R.string.label_clear)) }
        }
        if (reverse) {
            val matches = remember(selection, tuning, library) { ReverseChordFinder.identify(selection, tuning) }
            when {
                selection.size < 2 -> Text(stringResource(R.string.label_reverse_hint))
                matches.matches.isEmpty() -> Text(stringResource(R.string.label_reverse_unknown) + " · " +
                    matches.soundingSpellings.joinToString(" – ") { it.displayName() } + " · " + matches.intervalsFromBass.joinToString(", "))
                else -> ChipRow {
                    matches.matches.forEach {
                        TextButton({ session.showSoundingChord(it.chord, prefs.capo); reverse = false }) {
                            Text(it.chord.displayName())
                        }
                    }
                }
            }
        }
    }
    ChipRow {
        keyRoots.sortedBy { it.pitchClass.value }.forEach { root ->
            FilterChip(
                selected = chord.root.pitchClass == root.pitchClass,
                onClick = { session.selectChordRoot(root) },
                label = { Text(root.displayName()) }
            )
        }
    }
    val qualities = ChordQualityRegistry.builtInQualities + library.customChordQualities
    val quickQualities = remember {
        listOf(BuiltInChordQuality.MAJOR, BuiltInChordQuality.MINOR, BuiltInChordQuality.DOM7,
            BuiltInChordQuality.MAJ7, BuiltInChordQuality.MIN7, BuiltInChordQuality.SUS4)
            .map(ChordQualityRegistry::get)
    }
    val quickQualityIds = remember(quickQualities) { quickQualities.mapTo(hashSetOf()) { it.id } }
    val extendedMenuLabel = if (chord.quality.id in quickQualityIds) {
        "…"
    } else {
        "${chord.quality.suffix.ifEmpty { "Maj" }} ▾"
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            quickQualities.forEach { quality ->
                FilterChip(chord.quality.id == quality.id, { session.showChord(chord.copy(quality = quality)) },
                    label = { Text(quality.suffix.ifEmpty { "Maj" }) })
            }
        }
        OptionMenu(extendedMenuLabel, listOf(stringResource(R.string.label_custom_chord)) + qualities.map { it.suffix.ifEmpty { "Maj" } }) {
            val quality = qualities.getOrNull(it - 1)
            if (quality == null) customChord = true else session.showChord(chord.copy(quality = quality))
        }
    }
    if (selected != null) ChipRow {
        Button({
            if (session.explorerView == "tab") {
                if (explorerPlaying) audio.stop() else {
                    session.playingVoicings = listOf(selected)
                    session.playbackPage = WorkbenchPage.EXPLORER
                    audio.startProgression(listOf(selected), pattern, prefs.bpm, false)
                }
            } else audio.playVoicing(selected, StrumMode.DOWN)
        }, colors = themeActionButtonColors(ChordToneRole.ROOT)) { Text(stringResource(if (session.explorerView == "tab") {
            if (explorerPlaying) R.string.label_stop else R.string.label_play
        } else R.string.label_strum)) }
        OutlinedButton(
            { audio.playVoicing(selected, StrumMode.ARPEGGIO, bpm = prefs.bpm) },
            colors = themeOutlinedActionButtonColors(ChordToneRole.THIRD),
            border = themeActionButtonPalette(ChordToneRole.THIRD)?.let {
                BorderStroke(1.dp, it.fill.copy(alpha = 0.78f))
            } ?: ButtonDefaults.outlinedButtonBorder(enabled = true)
        ) {
            Text(stringResource(R.string.label_arpeggio))
        }
    }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp && session.explorerView != "tab"
        val height = maxHeight - 12.dp
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(if (wide) 0.44f else 1f).fillMaxHeight()
                .workbenchVerticalScroll(rememberScrollState(), navigationScroll)
                .padding(top = contentTopPadding)
                .padding(bottom = contentBottomPadding),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                content(wide)
            }
            if (wide) {
                Box(Modifier.weight(0.56f)) {
                    if (contentBottomPadding > 0.dp || contentTopPadding > 0.dp) {
                        Column(Modifier.workbenchVerticalScroll(rememberScrollState(), navigationScroll)
                            .padding(top = contentTopPadding, bottom = contentBottomPadding)) {
                            board(height)
                        }
                    } else {
                        board(height)
                    }
                }
            }
        }
    }
    if (edit) InputDialog(stringResource(R.string.label_type_chord), chord.displayName(), stringResource(R.string.label_type_chord),
        stringResource(R.string.label_invalid_chord), { ChordParser.parse(it) != null },
        { ChordParser.parse(it)?.let(session::showChord) }, { edit = false })
    if (customChord) IntervalBuilder(container, true, {}, { customChord = false })
    if (customScale) IntervalBuilder(container, false, { scaleId = it; overlay = OverlayScale.CUSTOM }, { customScale = false })
}
