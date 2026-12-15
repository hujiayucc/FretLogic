package com.hujiayucc.fretlogic.ui.pages
import com.hujiayucc.fretlogic.ui.shared.*
import com.hujiayucc.fretlogic.ui.navigation.*
import com.hujiayucc.fretlogic.ui.components.*

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.workbench.WorkbenchPage
import com.hujiayucc.fretlogic.core.theory.engine.*
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.theory.registry.ScaleModeRegistry
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling
import com.hujiayucc.fretlogic.ui.components.CircleOfFifthsCanvas
import com.hujiayucc.fretlogic.ui.theme.GlassSurface

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GlossaryPopover(title: Int, definition: Int, listen: (() -> Unit)? = null) {
    val pageActive = LocalWorkbenchPageActive.current
    var open by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(pageActive) {
        if (!pageActive) open = false
    }
    val topic = stringResource(title)
    val description = stringResource(R.string.label_information, topic)
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .combinedClickable(role = Role.Button, onClick = { open = true }, onLongClick = { open = true })
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) { WorkbenchGlyph(WorkbenchIcon.Info, Modifier.size(20.dp)) }
    if (open && pageActive) AlertDialog(onDismissRequest = { open = false }, title = { Text(topic) },
        text = { Text(stringResource(definition)) },
        confirmButton = { TextButton({ open = false }) { Text(stringResource(R.string.label_done)) } },
        dismissButton = listen?.let { play -> { TextButton(play) { Text(stringResource(R.string.label_listen)) } } })
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HarmonyPage(container: AppContainer, tuning: Tuning, onReady: () -> Unit = {}) {
    val session = container.session
    val prefs = container.preferences
    var degreeIndex by rememberSaveable { mutableIntStateOf(0) }
    var sevenths by rememberSaveable { mutableStateOf(false) }
    var chooseTarget by rememberSaveable { mutableStateOf(false) }
    var targetText by rememberSaveable { mutableStateOf<String?>(null) }
    var targetMode by rememberSaveable { mutableStateOf(ScaleMode.MAJOR) }
    var flats by rememberSaveable { mutableStateOf(false) }
    var focusedRelation by remember(session.keyRoot, session.mode, degreeIndex, sevenths) {
        mutableStateOf<HarmonicRelationItem?>(null)
    }
    val key = session.keyRoot
    val mode = session.mode
    val degrees = remember(key, mode) { ScaleModeRegistry.buildDiatonicChords(key, mode) }
    LaunchedEffect(degrees) { onReady() }
    val degree = degrees[degreeIndex]
    val selected = focusedRelation?.targetChord ?: if (sevenths) degree.seventh else degree.triad
    LaunchedEffect(selected) { session.harmonyFocusedChord = selected }
    val target = targetText?.let { ChordParser.parseNote(it)?.first }
    val analysis = remember(key, mode, target, targetMode) {
        target?.let { ModulationAnalyzer.analyze(key, mode, it, targetMode) }
    }
    val audition = rememberAudition(container, tuning)
    fun listen(vararg chords: ChordSpec) = audition(chords.toList())
    val modes = modeLabels.map { stringResource(it) }
    val tick = rememberTickFeedback()
    val lastTick = remember { longArrayOf(0L) }
    fun selectKey(note: NoteSpelling, nextMode: ScaleMode) {
        // A gesture can return to its starting key. Compare against the live selection.
        if (chooseTarget) {
            val name = note.displayName()
            if (targetText == name && nextMode == targetMode) return
            targetText = name
            targetMode = nextMode
        } else {
            if (session.keyRoot == note && session.mode == nextMode) return
            session.keyRoot = note
            session.mode = nextMode
        }
        val time = android.os.SystemClock.uptimeMillis()
        if (time - lastTick[0] > 70L) {
            tick()
            lastTick[0] = time
        }
    }
    val rootNames = keyRoots.map { it.displayName() }
    PageActions(WorkbenchPage.HARMONY) {
        val keyDescription = stringResource(R.string.label_key) + " " + key.displayName()
        OptionMenu(key.displayName(), rootNames, Modifier.semantics { contentDescription = keyDescription }) {
            session.keyRoot = keyRoots[it]
            tick()
        }
        OptionMenu(modes[mode.ordinal], modes) { session.mode = ScaleMode.entries[it]; tick() }
        if (chooseTarget) {
            Text(" → ")
            OptionMenu(target?.displayName() ?: stringResource(R.string.label_target_key), rootNames) {
                selectKey(keyRoots[it], targetMode)
            }
        }
    }
    AdaptivePanes(startWeight = 0.88f, first = {
        ChipRow {
            FilterChip(chooseTarget, { chooseTarget = !chooseTarget; if (!chooseTarget) targetText = null },
                label = { Text(stringResource(R.string.label_target)) })
            val spelling = stringResource(R.string.label_enharmonic)
            FilterChip(flats, { flats = !flats; tick() }, modifier = Modifier.semantics { contentDescription = spelling },
                label = { Text(if (flats) "G♭" else "F♯") })
        }
        if (chooseTarget) ChipRow {
            Text(stringResource(R.string.label_target_key))
            OptionMenu(target?.displayName() ?: "—", rootNames) { selectKey(keyRoots[it], targetMode) }
            OptionMenu(modes[targetMode.ordinal], modes) { targetMode = ScaleMode.entries[it] }
        }
        // Constrain the square itself so the canvas and its touch targets share the same bounds.
        val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
        val diameter = (height * 2f / 3f).coerceIn(256.dp, 520.dp)
        GlassSurface(Modifier.align(Alignment.CenterHorizontally).widthIn(max = diameter).fillMaxWidth(), canvas = true) {
            CircleOfFifthsCanvas(key, mode, target, targetMode, flats,
                stringResource(R.string.label_fifths) + " " + key.displayName(),
                ::selectKey, { flats = !flats; tick() }, Modifier.fillMaxWidth().aspectRatio(1f),
                modeLabel = modes[mode.ordinal], pickingTarget = chooseTarget)
        }
    }, second = {
        ChipRow {
            Text(stringResource(R.string.label_diatonic), style = MaterialTheme.typography.titleMedium)
            GlossaryPopover(R.string.label_degree, R.string.gloss_degree) { listen(degrees[0].triad, degrees[4].triad) }
            FilterChip(sevenths, { sevenths = !sevenths }, label = { Text(stringResource(R.string.label_seventh_chords)) })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            degrees.forEachIndexed { index, item ->
                val chord = if (sevenths) item.seventh else item.triad
                Surface(color = if (index == degreeIndex) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.small) {
                    Text("${item.romanNumeral}  ${chord.displayName()}", Modifier.combinedClickable(
                        onClick = { if (degreeIndex != index) tick(); degreeIndex = index; focusedRelation = null }, onLongClick = { listen(chord) }
                    ).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 12.dp))
                }
            }
        }
        val relationHeadings = listOf(R.string.relation_next, R.string.relation_secondary, R.string.relation_borrow, R.string.relation_tritone)
        val relationGlosses = listOf(null, R.string.gloss_secondary, R.string.gloss_borrow, R.string.gloss_tritone)
        val functionLabel = listOf(R.string.function_tonic, R.string.function_subdominant, R.string.function_dominant)[degree.function.ordinal]
        ChipRow {
            val activeRelation = focusedRelation
            if (activeRelation == null) {
                Text(degree.romanNumeral + " · " + selected.displayName() + " · " + stringResource(functionLabel) + " (" + degree.function.code + ")")
                GlossaryPopover(functionLabel, R.string.gloss_function) { listen(degrees[0].triad, degrees[3].triad, degrees[4].seventh, degrees[0].triad) }
            } else {
                val heading = relationHeadings[activeRelation.category.ordinal]
                Text(selected.displayName() + " · " + activeRelation.relationFormula + " (" + stringResource(heading) + ")")
                relationGlosses[activeRelation.category.ordinal]?.let { glossary ->
                    GlossaryPopover(heading, glossary) { listen(degree.triad, activeRelation.targetChord) }
                }
            }
            TextButton({ listen(selected) }) { Text(stringResource(R.string.label_listen)) }
        }
        ChipRow {
            TextButton({
                session.showSoundingChord(selected, container.preferences.capo)
                session.page = WorkbenchPage.EXPLORER
            }) { Text(stringResource(R.string.label_view_fingering)) }
            TextButton({
                container.audio.stop()
                val bar = ProgressionBar(java.util.UUID.randomUUID().toString(), selected)
                session.replaceProgression(session.progression.copy(bars = session.progression.bars + bar))
                session.selectedBar = session.progression.bars.lastIndex
                session.page = WorkbenchPage.LAB
            }) { Text(stringResource(R.string.label_add_to_lab)) }
        }
        if (analysis != null && target != null) {
            Text("${key.displayName()} → ${target.displayName()}", style = MaterialTheme.typography.titleMedium)
            val path = listOfNotNull(degrees.first().triad, analysis.pivotChords.firstOrNull()?.chord,
                analysis.dominantBridgeChord, ScaleModeRegistry.buildDiatonicChords(target, targetMode).first().triad)
            Text(path.joinToString(" → ") { it.displayName() }, style = MaterialTheme.typography.bodyMedium)
            FilledTonalButton({ audition(path) }) {
                WorkbenchGlyph(WorkbenchIcon.Play, active = true)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ui_listen_path))
            }
            ChipRow {
                Text(stringResource(R.string.label_pivots))
                GlossaryPopover(R.string.label_pivots, R.string.gloss_pivot) {
                    analysis.pivotChords.firstOrNull()?.let { listen(degrees[0].triad, it.chord, analysis.dominantBridgeChord) }
                }
            }
            if (analysis.pivotChords.isEmpty()) Text(stringResource(R.string.label_none))
            else ChipRow {
                analysis.pivotChords.forEach {
                    TextButton({ listen(it.chord) }) { Text("${it.chord.displayName()} · ${it.sourceRoman} = ${it.targetRoman}") }
                }
            }
            TextButton({ listen(analysis.dominantBridgeChord, ScaleModeRegistry.buildDiatonicChords(target, targetMode).first().triad) }) {
                Text(stringResource(R.string.label_bridge) + " · " + analysis.dominantBridgeChord.displayName())
            }
            if (analysis.enharmonicType != EnharmonicModulationType.NONE) ChipRow {
                Text(stringResource(listOf(R.string.label_none, R.string.label_enharmonic_key, R.string.label_dim7_bridge,
                    R.string.label_aug6_bridge)[analysis.enharmonicType.ordinal]))
                GlossaryPopover(R.string.label_enharmonic, R.string.gloss_enharmonic) { listen(analysis.dominantBridgeChord) }
            }
        } else {
            val relations = remember(degree, key, mode, sevenths) { HarmonicRelationEngine.analyze(degree, key, mode, sevenths) }
            for (category in HarmonicRelationCategory.entries) {
                val items = relations.filter { it.category == category }
                if (items.isEmpty()) continue
                key(category) {
                    Disclosure(stringResource(relationHeadings[category.ordinal]), initiallyOpen = category.ordinal == 0,
                        summary = items.joinToString(" · ") { it.targetChord.displayName() }) {
                        relationGlosses[category.ordinal]?.let { glossary ->
                            GlossaryPopover(relationHeadings[category.ordinal], glossary) { listen(selected, items.first().targetChord) }
                        }
                        ChipRow {
                            items.forEach { relation ->
                                val shared = relation.commonTonePitchClasses.joinToString(" ") { PitchSpelling.spellForChord(relation.targetChord, it).displayName() }
                                val label = "${relation.relationFormula}  ${relation.targetChord.displayName()}" + if (shared.isEmpty()) "" else " · $shared"
                                val degreeChord = if (sevenths) degree.seventh else degree.triad
                                FilterChip(
                                    selected = focusedRelation == relation,
                                    onClick = { focusedRelation = relation; listen(degreeChord, relation.targetChord) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
            }
            val common = remember(selected, key, mode) { HarmonicRelationEngine.commonTonesWithPillars(selected, key, mode) }
            Text(stringResource(R.string.label_common_tones), style = MaterialTheme.typography.titleSmall)
            Text(common.entries.joinToString("   ") { (item, notes) ->
                "${item.romanNumeral}  " + notes.joinToString(" ") { it.displayName() }
            }, style = MaterialTheme.typography.bodySmall)
        }
    })
}
