package com.hujiayucc.fretlogic.ui.pages

import com.hujiayucc.fretlogic.core.audio.engine.PlaybackSource
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.Crossfade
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
    val feedback = rememberTickFeedback()
    val visible = LocalWorkbenchPageActive.current
    LaunchedEffect(visible, soundingChord) {
        if (visible) {
            delay(350)
            session.rememberSoundingChord(soundingChord)
        }
    }
    var active by remember { mutableIntStateOf(-1) }
    var tap by remember { mutableIntStateOf(0) }
    LaunchedEffect(tap) { delay(160); active = -1 }
    fun pluck(string: Int, midi: Int) {
        feedback()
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
    val transport by audio.transport.collectAsState()
    val explorerPlaying = playing && transport?.source != PlaybackSource.FILE && session.playbackPage == WorkbenchPage.EXPLORER
    val reduced = LocalReducedGraphicsEffects.current
    val activeStrings = if (active >= 0) setOf(active) else emptySet()
    fun pickNote(string: Int, fret: Int) {
        pluck(string, tuning.openMidiNotes[string] + fret)
        if (reverse) selection = if (selection[string] == fret) selection - string else selection + (string to fret)
    }
    fun selectPosition(index: Int) {
        if (index !in found.indices || index == position) return
        if (explorerPlaying) audio.stop()
        session.selectVoicing(found[index])
        feedback()
    }
    val boardLabel = stringResource(R.string.view_fretboard) + " " + soundingChord.displayName()
    val board: @Composable (androidx.compose.ui.unit.Dp?) -> Unit = { height ->
        if (selected != null) GlassSurface(Modifier.fillMaxWidth(), canvas = true) {
            FullFretboardCanvas(selected, prefs.leftHanded, label, scale, selection.takeIf { reverse }, activeStrings,
                boardLabel, ::pickNote, Modifier.fillMaxWidth(), heightLimit = height)
        }
    }

    val content: @Composable (Boolean, Dp) -> Unit = { wide, diagramHeight ->
        if (container.storageError) Text(stringResource(R.string.label_storage_failed), color = MaterialTheme.colorScheme.error)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton({ edit = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text(chord.displayName(), style = MaterialTheme.typography.headlineMedium)
                }
                val recent = session.recentChords.filter { it != soundingChord }
                if (recent.isNotEmpty()) {
                    OptionMenu(stringResource(R.string.ui_recent), recent.map { it.displayName() }) { index ->
                        session.showSoundingChord(recent[index], prefs.capo)
                    }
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
            val pulse = remember { Animatable(1f) }
            IconButton(onClick = {
                scope.launch {
                    try {
                        container.updateLibrary { data ->
                            data.copy(favoriteChords = if (favoriteName in data.favoriteChords)
                                data.favoriteChords - favoriteName else data.favoriteChords + favoriteName)
                        }
                        feedback()
                        if (!reduced) {
                            pulse.animateTo(1.18f, tween(90))
                            pulse.animateTo(1f, tween(130))
                        }
                    } catch (_: IOException) {
                        container.storageError = true
                    } catch (_: IllegalArgumentException) {
                        container.storageError = true
                    }
                }
            }, enabled = container.canWriteLibrary, modifier = Modifier.semantics { contentDescription = favoriteDescription }) {
                WorkbenchGlyph(WorkbenchIcon.Heart, Modifier.graphicsLayer {
                    scaleX = pulse.value
                    scaleY = pulse.value
                }, active = favorite)
            }
        }
        val tones = soundingChord.quality.allIntervals().joinToString("  ") {
            "${PitchSpelling.transposeByInterval(soundingChord.root, it).displayName()}(${it.label})"
        }
        Text(tones, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val views = listOf("diagram", "fretboard", "tab")
        ToolSelector(listOf(R.string.view_diagram, R.string.view_fretboard, R.string.view_tab).map { stringResource(it) },
            views.indexOf(session.explorerView)) { session.explorerView = views[it] }
        if (prefs.capo > 0) {
            Text(
                stringResource(R.string.capo_chord_summary, capoShape.displayName(), prefs.capo, soundingChord.displayName()),
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (session.explorerView != "tab") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val labels = listOf(R.string.label_fingers, R.string.label_notes, R.string.label_intervals)
                ToolSelector(labels.map { stringResource(it) }, label.ordinal, Modifier.weight(1f, fill = false)) {
                    label = FretLabel.entries[it]
                }
                GlossaryPopover(R.string.label_barre, R.string.gloss_barre) {
                    scope.launch {
                        val sample = selected?.takeIf { it.barres.isNotEmpty() } ?: calculate {
                            val shapes = VoicingGenerator.generate(ChordParser.parse("F")!!, tuning, prefs.capo)
                            shapes.firstOrNull { it.barres.isNotEmpty() } ?: shapes.firstOrNull()
                        }
                        if (sample != null && session.page == WorkbenchPage.EXPLORER) {
                            audio.playVoicing(sample, StrumMode.DOWN)
                        }
                    }
                }
            }
        }
        if (selected != null) {
            val diagramLabel = stringResource(R.string.view_diagram) + " " + soundingChord.displayName()
            val diagram: @Composable (Modifier) -> Unit = { modifier ->
                GlassSurface(modifier, canvas = true) {
                    val drag = Modifier.pointerInput(position, found) {
                        var delta = 0f
                        detectHorizontalDragGestures(onDragStart = { delta = 0f }, onDragEnd = {
                            if (kotlin.math.abs(delta) > 36.dp.toPx()) {
                                val next = (position + if (delta < 0) 1 else -1).coerceIn(found.indices)
                                selectPosition(next)
                            }
                        }) { event, amount -> event.consume(); delta += amount }
                    }
                    val draw: @Composable (ChordVoicing) -> Unit = { voicing ->
                        ChordDiagramCanvas(voicing, prefs.leftHanded, label, diagramLabel, activeStrings,
                            { s -> s.midiNote?.let { pluck(s.stringIndex, it) } }, Modifier.fillMaxWidth().height(diagramHeight))
                    }
                    Box(drag) { if (reduced) draw(selected) else Crossfade(selected, animationSpec = tween(180), label = "voicing", content = draw) }
                }
            }
                when {
                    session.explorerView == "tab" -> GlassSurface(Modifier.fillMaxWidth(), canvas = true) {
                        val tick = audio.playbackPosition.collectAsState().value.takeIf {
                            explorerPlaying && session.playingVoicings == listOf(selected)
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
            // Reuse the position row for reverse results so tapping the board never moves it.
            if (!reverse || wide || session.explorerView != "fretboard") Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically
            ) {
                val positions = rememberLazyListState()
                LaunchedEffect(position, found, visible) {
                    if (visible && position >= 0) {
                        val item = positions.layoutInfo.visibleItemsInfo.firstOrNull { it.index == position }
                        if (item == null || item.offset < 0 || item.offset + item.size > positions.layoutInfo.viewportEndOffset) {
                            if (reduced) positions.scrollToItem(position) else positions.animateScrollToItem(position)
                        }
                    }
                }
                WorkbenchIconButton(WorkbenchIcon.Back, stringResource(R.string.ui_previous_position), enabled = position > 0) {
                    selectPosition(position - 1)
                }
                Text((position + 1).toString() + "/" + found.size, style = MaterialTheme.typography.labelLarge)
                WorkbenchIconButton(WorkbenchIcon.Forward, stringResource(R.string.ui_next_position), enabled = position < found.lastIndex) {
                    selectPosition(position + 1)
                }
                LazyRow(Modifier.weight(1f), state = positions, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(found) { index, voicing ->
                        val tag = if (VoicingTag.OPEN in voicing.tags) stringResource(R.string.label_open) else voicing.baseDisplayFret.toString() + "fr"
                        FilterChip(index == position, { selectPosition(index) }, leadingIcon = null,
                            label = { Text(stringResource(R.string.label_position, index + 1) + " · " + tag) })
                    }
                }
            }
        } else Text(stringResource(if (voicings == null) R.string.label_loading else R.string.label_no_voicing))
        if (session.explorerView == "fretboard" || wide) {
            if (reverse) Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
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
            Disclosure(stringResource(R.string.ui_string_fret)) {
                var string by rememberSaveable(tuning.id) { mutableIntStateOf(0) }
                var fret by rememberSaveable(tuning.id, prefs.capo) { mutableIntStateOf(prefs.capo) }
                val strings = (1..tuning.stringCount).map { stringResource(R.string.ui_string_no, it) }
                val frets = (prefs.capo..15).map { stringResource(R.string.ui_fret_no, it) }
                ChipRow {
                    OptionMenu(strings[string], strings) { string = it }
                    OptionMenu(frets[fret - prefs.capo], frets) { fret = it + prefs.capo }
                    val index = tuning.stringCount - string - 1
                    TextButton({ pickNote(index, fret) }) {
                        Text(stringResource(when {
                            !reverse -> R.string.label_listen
                            selection[index] == fret -> R.string.label_remove
                            else -> R.string.score_cell_add_note
                        }))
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
        val quickSelected = chord.quality.id in quickQualityIds
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                quickQualities.forEach { quality ->
                    FilterChip(chord.quality.id == quality.id, { session.showChord(chord.copy(quality = quality)) },
                        label = { Text(quality.suffix.ifEmpty { "Maj" }) })
                }
            }
            val additionalQualities = stringResource(R.string.ui_more) + " · " + stringResource(R.string.label_custom_chord)
            OptionMenu(
                title = if (quickSelected) additionalQualities else chord.quality.suffix.ifEmpty { "Maj" },
                options = listOf(stringResource(R.string.label_custom_chord)) + qualities.map { it.suffix.ifEmpty { "Maj" } },
                modifier = if (quickSelected) Modifier else Modifier.semantics { contentDescription = additionalQualities },
                icon = if (quickSelected) WorkbenchIcon.More else WorkbenchIcon.Down,
                iconOnly = quickSelected
            ) {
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
            }) {
                WorkbenchGlyph(if (explorerPlaying && session.explorerView == "tab") WorkbenchIcon.Stop else WorkbenchIcon.Play, active = true)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (session.explorerView == "tab") {
                if (explorerPlaying) R.string.label_stop else R.string.label_play
            } else R.string.label_strum)) }
            OutlinedButton(
                { audio.playVoicing(selected, StrumMode.ARPEGGIO, bpm = prefs.bpm) }
            ) {
                Text(stringResource(R.string.label_arpeggio))
            }
        }
        Disclosure(stringResource(R.string.label_legend)) { ChordToneLegend() }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 560.dp && session.explorerView != "tab"
        val height = (maxHeight - contentBottomPadding - contentTopPadding - 12.dp).coerceAtLeast(180.dp)
        val diagramHeight = (height * 0.41f).coerceIn(196.dp, if (wide) 320.dp else 300.dp)
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(if (wide) 0.44f else 1f).fillMaxHeight()
                .workbenchVerticalScroll(rememberScrollState(), navigationScroll)
                .padding(top = contentTopPadding)
                .padding(bottom = contentBottomPadding),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                content(wide, diagramHeight)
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
