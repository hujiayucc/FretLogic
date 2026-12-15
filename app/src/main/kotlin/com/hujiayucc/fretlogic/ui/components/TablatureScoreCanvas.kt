package com.hujiayucc.fretlogic.ui.components

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import kotlinx.coroutines.delay
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationMarkKind
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationScoreMark
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.performanceEvents
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.audio.playback.soundBank
import com.hujiayucc.fretlogic.ui.shared.instrumentBadgeLabel
import com.hujiayucc.fretlogic.ui.shared.instrumentName
import com.hujiayucc.fretlogic.ui.shared.LocalWorkbenchPageActive
import com.hujiayucc.fretlogic.ui.theme.GlassSurface
import com.hujiayucc.fretlogic.ui.theme.LocalFretLogicTheme
import com.hujiayucc.fretlogic.ui.theme.LocalReducedGraphicsEffects
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun TablatureScoreCanvas(
    score: TablatureScore,
    tick: PlaybackTick?,
    description: String,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    selectedBarIndex: Int? = null,
    multiSelectEnabled: Boolean = false,
    selectedMeasureNumbers: Set<Int> = emptySet(),
    reviewMeasures: Set<Int> = emptySet(),
    onSelectBar: ((Int) -> Unit)? = null,
    onToggleMeasureSelection: ((measure: Int) -> Unit)? = null,
    onLongPressMeasure: ((measure: Int) -> Unit)? = null,
    onEditChord: ((measure: Int, tick: Int) -> Unit)? = null,
    onEditCell: ((measure: Int, tick: Int, stringNumber: Int) -> Unit)? = null,
    onAddCell: ((measure: Int, tick: Int, stringNumber: Int, value: String) -> Unit)? = null,
    onAddTimedCell: ((measure: Int, tick: Int, stringNumber: Int, value: String, duration: Int) -> TablatureScore?)? = null,
    onExpandCell: ((measure: Int, tick: Int, stringNumber: Int, draft: String) -> Unit)? = null,
    onInvalidFretInput: ((maxFret: Int) -> Unit)? = null,
    maximumFret: Int = 24,
    measureFretLimits: Map<Int, Int> = emptyMap(),
    notationMode: TablatureNotationMode = TablatureNotationMode.TAB,
    numberedNotationMidiNote: (measure: Int, tick: Int, note: TablatureNoteEvent) -> Int? = { _, _, _ -> null },
    numberedNotationTonicPitchClass: Int = 0,
    numberedNotationMode: ScaleMode = ScaleMode.MAJOR,
    numberedNotationPreferFlats: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    liveTick: State<PlaybackTick?>? = null,
    controlDensity: Density = LocalDensity.current,
    performanceMode: Boolean = false,
    header: (@Composable () -> Unit)? = null,
    selectedRowFooter: (@Composable (measure: Int) -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null
) {
    val currentSelection = rememberUpdatedState(onSelectBar)
    val currentMultiSelect = rememberUpdatedState(multiSelectEnabled)
    val currentMeasureToggle = rememberUpdatedState(onToggleMeasureSelection)
    val currentMeasureLongPress = rememberUpdatedState(onLongPressMeasure)
    val currentChordEditor = rememberUpdatedState(onEditChord)
    val currentCellEditor = rememberUpdatedState(onEditCell)
    val canAddCell = rememberUpdatedState(onAddCell != null || onAddTimedCell != null)
    val feedback = com.hujiayucc.fretlogic.ui.shared.rememberTickFeedback()
    val currentInvalidFret = rememberUpdatedState(onInvalidFretInput)
    val currentPlaying = rememberUpdatedState(tick != null)
    val readOnly = rememberUpdatedState(performanceMode)
    val pageActive = LocalWorkbenchPageActive.current
    val theme = LocalFretLogicTheme.current
    val reduced = LocalReducedGraphicsEffects.current
    val text = rememberTextMeasurer()
    val accent = remember(theme) { tabAccent(theme.accentColor, theme.boardText, theme.fretboardBg) }
    val annotations = remember(score) { tabAnnotations(score) }
    val printedScore = remember(score) { if (score.techniqueSpans.isEmpty()) score else score.copy(events = score.performanceEvents()) }
    val annotationLabels = remember(annotations, text) {
        // Keep the same font metrics when adding or deleting the first technique.
        (annotations.all.map { it.label } + "H").filter { it.isNotEmpty() }.distinct().associateWith {
            text.measure(it, TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold))
        }
    }
    val showNumberedNotation = notationMode == TablatureNotationMode.NUMBERED_NOTATION
    val numberedNotationMarkLabels = remember(score.numberedNotationMarks, showNumberedNotation, text) {
        if (showNumberedNotation) score.numberedNotationMarks.map { it.displayLabel() }.distinct().associateWith {
            text.measure(it, TextStyle(fontSize = 10.sp))
        } else emptyMap()
    }
    val labels = remember(printedScore, text) {
        val noteLabels = printedScore.events.flatMap { event ->
            val connectedStrings = connectedSweepSpans(event).flatMapTo(hashSetOf()) { it.stringNumbers }
            event.notes.map { note ->
                note.displayLabel(
                    effectiveArt = effectiveSweepArt(event, note),
                    suppressSweepSuffix = note.stringNumber in connectedStrings
                )
            }
        }
        val chordLabels = score.chordMarks.map { it.displayLabel() }
        (noteLabels + chordLabels).distinct().associateWith {
            text.measure(it, TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold))
        }
    }
    val resources = LocalResources.current
    val badgeLabels = remember(score.measureInstruments, text, LocalConfiguration.current) {
        score.measureInstruments.mapNotNull { entry ->
            val label = resources.instrumentBadgeLabel(entry.instruments) ?: return@mapNotNull null
            entry.measure to text.measure(label, TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold))
        }.toMap()
    }
    val instrumentDescriptions = remember(score.measureInstruments, LocalConfiguration.current) {
        score.measureInstruments.associate { entry ->
            val names = entry.instruments.joinToString(" + ") { resources.getString(it.soundBank.instrumentName) }
            entry.measure to (resources.getString(R.string.score_import_tab_measure, entry.measure) + " · " + names)
        }
    }
    val barNumberWidths = remember(score.measureCount, text) {
        (1..score.measureCount).associateWith { number ->
            text.measure(number.toString(), TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold)).size.width.toFloat()
        }
    }
    val rhythmLabels = remember(score, notationMode, text) {
        if (notationMode == TablatureNotationMode.RHYTHM) {
            score.events.filter { it.notes.isNotEmpty() }
                .map { eventRhythmLabel(it, score.ticksPerBeat) }
                .distinct().associateWith { text.measure(it, TextStyle(fontSize = 10.sp)) }
        } else emptyMap()
    }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val gutter = maxOf(18.dp, with(LocalDensity.current) { 14.sp.toDp() })
        val endMargin = 6.dp
        val density = LocalDensity.current
        val stringGap = with(density) { maxOf(15.dp, 15.sp.toDp()) }
        val noteWidths = remember(labels) { labels.mapValues { it.value.size.width.toFloat() } }
        val metrics = remember(density, annotationLabels, labels, text) {
            with(density) {
                val height = labels.values.maxOfOrNull { it.size.height.toFloat() } ?: 12.sp.toPx()
                TabMetrics(1.dp.toPx(), height, maxOf(20.dp.toPx(), height + 4.dp.toPx()),
                    annotationLabels.mapValues { (_, l) -> TabGlyphSize(l.size.width.toFloat(), l.size.height.toFloat()) },
                    stringGap.toPx())
            }
        }
        val staffWidth = (maxWidth - gutter - endMargin).coerceAtLeast(0.dp)
        val availableWidth = with(density) { staffWidth.toPx().coerceAtLeast(1f) }
        val measures = remember(
            printedScore, multiSelectEnabled, metrics, labels, badgeLabels, availableWidth, rhythmLabels, numberedNotationMarkLabels, barNumberWidths, showNumberedNotation,
            numberedNotationMidiNote, numberedNotationTonicPitchClass, numberedNotationMode, numberedNotationPreferFlats, text, density
        ) {
            layoutTabMeasures(printedScore, labels, rhythmLabels, numberedNotationMarkLabels, barNumberWidths,
                showNumberedNotation, numberedNotationMidiNote, numberedNotationTonicPitchClass,
                numberedNotationMode, numberedNotationPreferFlats, text, density, annotations, metrics, multiSelectEnabled, badgeLabels, availableWidth)
        }
        val dynamicNotationSpans = remember(measures, showNumberedNotation) {
            if (showNumberedNotation) numberedNotationDynamicSpans(measures) else emptyList()
        }
        val rows = remember(measures, availableWidth) {
            tablatureRows(measures.map { it.width }, score.systemEndMeasures, availableWidth)
        }
        val rowMeasureLists = remember(rows, measures, availableWidth, score.measureTicks, density) {
            with(density) {
                rows.map { range ->
                    justifyMeasureRow(
                        rowMeasures = range.map { measures[it] },
                        availableWidth = availableWidth,
                        measureTicks = score.measureTicks,
                        outerPadPx = 4.dp.toPx(),
                        columnGapPx = 8.dp.toPx()
                    )
                }
            }
        }
        val active = tick?.takeUnless { it.isCountIn }
        val activeRow = active?.let { position ->
            rows.binarySearch { range -> when {
                range.last < position.barIndex -> -1
                range.first > position.barIndex -> 1
                else -> 0
            } }.takeIf { it >= 0 }
        }
        var inlineEntry by remember { mutableStateOf<InlineFretEntry?>(null) }
        var nextEntryId by remember { mutableIntStateOf(0) }
        val focusManager = LocalFocusManager.current
        val keyboardController = LocalSoftwareKeyboardController.current
        var duration by remember(score.ticksPerBeat) { mutableIntStateOf(score.ticksPerBeat) }
        var inputHeight by remember { mutableIntStateOf(0) }
        fun finishInlineEntry() {
            if (inlineEntry == null) return
            inlineEntry = null
            keyboardController?.hide()
            focusManager.clearFocus()
        }
        BackHandler(enabled = pageActive && inlineEntry != null) { finishInlineEntry() }
        LaunchedEffect(multiSelectEnabled, pageActive, score, notationMode, performanceMode, tick != null) {
            val entry = inlineEntry ?: return@LaunchedEffect
            if (multiSelectEnabled || !pageActive || performanceMode || tick != null || entry.score != score) finishInlineEntry()
        }
        val inputInset = if (inlineEntry == null) 0.dp else with(density) { inputHeight.toDp() }
        val listInsets = PaddingValues(top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + inputInset)
        val anchorMultiMeasure = remember(multiSelectEnabled, selectedMeasureNumbers, score.measureCount) {
            if (!multiSelectEnabled) null
            else selectedMeasureNumbers.maxOrNull()?.coerceIn(1, score.measureCount) ?: 1
        }
        val hasHeader = header != null
        var detached by remember(pageActive, active != null) { mutableStateOf(false) }
        var lastBrowse by remember { mutableIntStateOf(0) }
        val browsing = rememberUpdatedState<() -> Unit> {
            if (active != null) { detached = true; lastBrowse++ }
        }
        LaunchedEffect(listState) {
            listState.interactionSource.interactions.collect {
                if (it is DragInteraction.Start || it is DragInteraction.Stop) browsing.value()
            }
        }
        LaunchedEffect(detached, lastBrowse, listState.isScrollInProgress) {
            if (detached && !listState.isScrollInProgress) {
                delay(8000)
                detached = false
            }
        }
        LaunchedEffect(inlineEntry?.id, listInsets, maxHeight) {
            val entry = inlineEntry ?: return@LaunchedEffect
            val rowIndex = rows.indexOfFirst { entry.measure - 1 in it }
            if (rowIndex < 0) return@LaunchedEffect
            val item = rowIndex + if (hasHeader) 1 else 0
            val layout = listState.layoutInfo
            val top = layout.viewportStartOffset + with(density) { listInsets.calculateTopPadding().roundToPx() }
            val bottom = layout.viewportEndOffset - with(density) { listInsets.calculateBottomPadding().roundToPx() }
            if (layout.visibleItemsInfo.none { it.index == item && it.offset >= top && it.offset + it.size <= bottom }) {
                listState.scrollToItem(item)
            }
        }
        LaunchedEffect(listState, activeRow, hasHeader, contentPadding, maxHeight, detached) {
            if (detached || activeRow == null) return@LaunchedEffect
            val target = activeRow + if (hasHeader) 1 else 0
            val layout = listState.layoutInfo
            val visible = layout.visibleItemsInfo.any {
                it.index == target && it.offset >= layout.viewportStartOffset + layout.beforeContentPadding &&
                    it.offset + it.size <= layout.viewportEndOffset - layout.afterContentPadding
            }
            if (!visible) {
                if (reduced) listState.scrollToItem(target) else listState.animateScrollToItem(target)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
            state = listState,
            contentPadding = listInsets,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (header != null) item(key = "controls") {
                CompositionLocalProvider(LocalDensity provides controlDensity) { header() }
            }
            items(rows.size, key = { rows[it].first }) { rowIndex ->
                val range = rows[rowIndex]
                val rowMeasures = rowMeasureLists[rowIndex]
                val notationConnections = remember(measures, range, showNumberedNotation) {
                    if (showNumberedNotation) {
                        numberedNotationConnections(
                            measures,
                            firstMeasureInRow = range.first + 1,
                            lastMeasureInRow = range.last + 1
                        )
                    } else NumberedNotationConnections(emptySet(), emptyMap())
                }
                val rowWidth = remember(rowMeasures) { rowMeasures.sumOf { it.width.toDouble() }.toFloat() }
                val rowRangeLabel = if (range.first == range.last) stringResource(R.string.score_import_tab_measure, range.first + 1)
                    else stringResource(R.string.score_measure_range, range.first + 1, range.last + 1)
                val rowLabel = remember(rowRangeLabel, rowMeasures, instrumentDescriptions) {
                    (listOf(rowRangeLabel) + rowMeasures.mapNotNull { instrumentDescriptions[it.number] }).joinToString(", ")
                }
                val numberedNotationGeometry = remember(
                    rowMeasures, density, numberedNotationMarkLabels, showNumberedNotation, dynamicNotationSpans
                ) {
                    if (showNumberedNotation) with(density) {
                        val dynamicLanes = dynamicSpanLaneCount(
                            dynamicNotationSpans,
                            range.first + 1,
                            range.last + 1,
                            score.measureTicks
                        )
                        numberedNotationRowGeometry(
                            rowMeasures,
                            (numberedNotationMarkLabels.values.maxOfOrNull { it.size.height } ?: 0).toFloat(),
                            dynamicLanes
                        )
                    } else null
                }
                val slurOpenAtStart = remember(score.numberedNotationMarks, range.first, showNumberedNotation) {
                    showNumberedNotation && score.numberedNotationMarks.asSequence().filter {
                        it.measure <= range.first &&
                            (it.kind == NumberedNotationMarkKind.SLUR_START || it.kind == NumberedNotationMarkKind.SLUR_END)
                    }.maxWithOrNull(
                        compareBy<NumberedNotationScoreMark> { it.measure }
                            .thenBy { it.startTick }
                            .thenBy {
                                if (it.kind == NumberedNotationMarkKind.SLUR_START) 1 else 0
                            }
                    )?.kind == NumberedNotationMarkKind.SLUR_START
                }
                val titleHeight = remember(rowMeasures, metrics, badgeLabels) {
                    val badgeHeight = rowMeasures.maxOfOrNull { badgeLabels[it.number]?.size?.height ?: 0 } ?: 0
                    maxOf(metrics.headerHeight, badgeHeight + 8f * metrics.dp)
                }
                val geometry = remember(rowMeasures, metrics, annotations, noteWidths, titleHeight) {
                    val extra = rowMeasures.maxOfOrNull { it.header.extraHeight } ?: 0f
                    layoutTabRow(rowMeasures, score.measureTicks, annotations,
                        metrics.copy(headerHeight = titleHeight + extra), noteWidths)
                }
                val scroll = rememberScrollState()
                val rowCanvasWidth = with(density) { rowWidth.toDp() + gutter + endMargin }
                fun rowTick(): PlaybackTick? {
                    if (active == null || active.barIndex !in range) return null
                    val current = if (liveTick != null) liveTick.value else active
                    return current?.takeIf { !it.isCountIn && it.barIndex in range }
                }
                LaunchedEffect(scroll) {
                    scroll.interactionSource.interactions.collect {
                        if (it is DragInteraction.Start || it is DragInteraction.Stop) browsing.value()
                    }
                }
                LaunchedEffect(active, liveTick, availableWidth, rowMeasures, detached) {
                    if (detached || active == null || active.barIndex !in range || rowWidth <= availableWidth + 1f) return@LaunchedEffect
                    snapshotFlow { rowTick() }.collect { cursorTick ->
                        if (cursorTick == null) return@collect
                        val i = cursorTick.barIndex - range.first
                        val x = rowMeasures.take(i).sumOf { it.width.toDouble() }.toFloat() +
                            (rowMeasures[i].ticks.getOrNull(cursorTick.stepIndex) ?: return@collect)
                        if (x !in scroll.value.toFloat()..(scroll.value + availableWidth - metrics.minGap)) {
                            scroll.scrollTo((x - availableWidth * 0.22f).roundToInt().coerceAtLeast(0))
                        }
                    }
                }
                val stemDepth = with(density) { maxOf(17.dp.toPx(), geometry.noteHeight / 2f + 10.dp.toPx()) }
                val rowHeight = with(density) {
                    val lower = if (numberedNotationGeometry != null) geometry.noteHeight / 2f + 4.dp.toPx() + numberedNotationGeometry.height
                        else if (notationMode == TablatureNotationMode.RHYTHM)
                            stemDepth + 14.dp.toPx() + geometry.noteHeight / 2f + (rhythmLabels.values.maxOfOrNull { it.size.height } ?: 0) / 2f
                        else stemDepth + 13.dp.toPx()
                    (geometry.bottom + lower).toDp()
                }
                LaunchedEffect(inlineEntry?.id, availableWidth, rowMeasures) {
                    val entry = inlineEntry ?: return@LaunchedEffect
                    if (entry.measure - 1 !in range || rowWidth <= availableWidth) return@LaunchedEffect
                    val i = entry.measure - 1 - range.first
                    val x = rowMeasures.take(i).sumOf { it.width.toDouble() }.toFloat() + rowMeasures[i].ticks[entry.tick]
                    if (x !in scroll.value.toFloat()..(scroll.value + availableWidth - metrics.minGap)) {
                        scroll.scrollTo((x - availableWidth / 2f).roundToInt().coerceAtLeast(0))
                    }
                }
                val sweepHeadPath = remember { Path() }
                val sweepWavePath = remember { Path() }
                val selectedMeasureInRow = if (multiSelectEnabled) {
                    anchorMultiMeasure?.takeIf { (it - 1) in range }
                } else {
                    selectedBarIndex?.takeIf { it in range }?.plus(1)
                }
                GlassSurface(Modifier.fillMaxWidth(), canvas = true) {
                    Column(Modifier.fillMaxWidth()) {
                        val interactive = onSelectBar != null || onEditChord != null ||
                            onEditCell != null || canAddCell.value ||
                            onToggleMeasureSelection != null || onLongPressMeasure != null
                        val actions = range.map { index ->
                            val label = stringResource(R.string.ui_select_bar, index + 1)
                            CustomAccessibilityAction(label) {
                                if (currentMultiSelect.value) currentMeasureToggle.value?.invoke(index + 1)
                                else currentSelection.value?.invoke(index)
                                true
                            }
                        }
                        val rowModifier = Modifier.fillMaxWidth().height(rowHeight)
                            .semantics {
                                contentDescription = rowLabel
                                if (onSelectBar != null) customActions = actions
                                if (onSelectBar != null) onClick(label = rowLabel) {
                                    if (currentMultiSelect.value) currentMeasureToggle.value?.invoke(range.first + 1)
                                    else onSelectBar(range.first)
                                    true
                                }
                            }
                            .then(if (interactive) Modifier.pointerInput(range, rowMeasures, score, geometry, maximumFret, measureFretLimits) {
                                fun handleRowTouch(point: Offset, longPress: Boolean) {
                                    val left = gutter.toPx()
                                    val right = left + rowWidth
                                    val fit = 1f
                                    val gap = geometry.stringGap
                                    val headerTap = point.y < geometry.headerHeight
                                    val stringIndex = geometry.stringIndex(point.y)
                                    val stringCenter = geometry.strings[stringIndex]
                                    val tappedString = (currentCellEditor.value != null || canAddCell.value) &&
                                        stringIndex in 0..5 && abs(point.y - stringCenter) <= gap / 2f
                                    val noteHitHalfWidth = 13.dp.toPx()
                                    var barLeft = left
                                    for ((offsetInRow, index) in range.withIndex()) {
                                        val bar = rowMeasures[offsetInRow]
                                        val contentWidth = bar.width * fit
                                        val hitWidth = if (index == range.last) right - barLeft else contentWidth
                                        if (point.x in barLeft..(barLeft + hitWidth)) {
                                            val measureNumber = index + 1
                                            if (readOnly.value) {
                                                currentSelection.value?.invoke(index)
                                                break
                                            }
                                            if (currentMultiSelect.value) {
                                                finishInlineEntry()
                                                currentMeasureToggle.value?.invoke(measureNumber)
                                                break
                                            }
                                            if (currentPlaying.value && !longPress && currentSelection.value != null) {
                                                finishInlineEntry()
                                                currentSelection.value?.invoke(index)
                                                break
                                            }
                                            if (longPress && !tappedString && currentMeasureLongPress.value != null) {
                                                finishInlineEntry()
                                                currentMeasureLongPress.value?.invoke(measureNumber)
                                                break
                                            }
                                            val localX = point.x - barLeft
                                            val contentLocalX = localX.coerceIn(0f, contentWidth)
                                            val timelineX = mapBarTapToTimelineX(localX, contentWidth, bar.width)
                                            if (headerTap) {
                                                finishInlineEntry()
                                                val numberWidth = barNumberWidths[bar.number] ?: 12f
                                                val numberHitRight = minOf(
                                                    contentWidth * 0.35f,
                                                    maxOf((4.dp.toPx() + numberWidth + 5.dp.toPx()) * fit, 15.dp.toPx())
                                                )
                                                val badge = badgeLabels[bar.number]
                                                val inBadge = badge != null &&
                                                    localX in bar.header.badgeLeft..(bar.header.badgeLeft + badge.size.width + 8.dp.toPx()) &&
                                                    (point.y >= titleHeight) == (bar.header.extraHeight > 0f)
                                                if (point.y >= titleHeight || inBadge ||
                                                    (localX <= numberHitRight && currentSelection.value != null)) {
                                                    currentSelection.value?.invoke(index)
                                                } else {
                                                    val hitMark = bar.chordMarks.minByOrNull { mark ->
                                                        abs(bar.displayTicks[mark.startTick] * fit - localX)
                                                    }?.takeIf { mark ->
                                                        val markWidth = labels.getValue(mark.displayLabel()).size.width * fit
                                                        abs(bar.displayTicks[mark.startTick] * fit - localX) <= maxOf(markWidth / 2f + 6.dp.toPx(), 16.dp.toPx())
                                                    }
                                                    if (hitMark != null && currentChordEditor.value != null) {
                                                        currentChordEditor.value?.invoke(index + 1, hitMark.startTick)
                                                    } else if (currentChordEditor.value == null) {
                                                        currentSelection.value?.invoke(index)
                                                    } else {
                                                        val usedTicks = bar.chordMarks.mapTo(hashSetOf()) { it.startTick }
                                                        val mappedTick = mapContentXToTick(timelineX, bar.width, bar.displayTicks, score.measureTicks)
                                                        val candidateTicks = (score.beatStartTicks() + bar.events.map { it.startTick })
                                                            .distinct()
                                                            .sorted()
                                                            .filter { it !in usedTicks }
                                                        val targetTick = when {
                                                            bar.chordMarks.isEmpty() && contentLocalX <= contentWidth * 0.25f -> 0
                                                            candidateTicks.isNotEmpty() -> candidateTicks.minByOrNull { abs(it - mappedTick) } ?: 0
                                                            else -> (0 until score.measureTicks)
                                                                .filter { it !in usedTicks }
                                                                .minByOrNull { abs(it - mappedTick) }
                                                                ?: score.beatStartTicks().minByOrNull { abs(it - mappedTick) }
                                                                ?: 0
                                                        }
                                                        currentChordEditor.value?.invoke(index + 1, targetTick)
                                                    }
                                                }
                                            } else if (tappedString) {
                                                val (tickIndex, _) = bar.hitTick(
                                                    stringIndex, fit, localX, timelineX, noteHitHalfWidth, score.measureTicks)
                                                finishInlineEntry()
                                                val stringNumber = stringIndex + 1
                                                val existingNote = bar.events.asSequence()
                                                    .filter { it.startTick == tickIndex }
                                                    .flatMap { it.notes.asSequence() }
                                                    .firstOrNull { it.stringNumber == stringNumber }
                                                if (existingNote != null || (longPress && currentCellEditor.value != null)) {
                                                    currentCellEditor.value?.invoke(measureNumber, tickIndex, stringNumber)
                                                } else if (canAddCell.value) {
                                                    currentSelection.value?.invoke(index)
                                                    inlineEntry = InlineFretEntry(++nextEntryId, score, measureNumber, tickIndex, stringNumber)
                                                }
                                            } else {
                                                finishInlineEntry()
                                                currentSelection.value?.invoke(index)
                                            }
                                            break
                                        }
                                        barLeft += contentWidth
                                    }
                                }
                                detectTapGestures(
                                    onLongPress = { point -> handleRowTouch(point, longPress = true) },
                                    onTap = { point -> handleRowTouch(point, longPress = false) }
                                )
                            } else Modifier)
                        Box(Modifier.horizontalScroll(scroll).width(rowCanvasWidth).height(rowHeight)) {
                        Canvas(rowModifier) {
                            val left = gutter.toPx()
                            val right = left + rowWidth
                            val fit = 1f
                            val top = geometry.top
                            val gap = geometry.stringGap
                            val bottom = geometry.bottom
                            val rhythmStemEnd = bottom + stemDepth
                            drawRect(theme.fretboardBg)
                            for (string in 1..6) {
                                val y = geometry.strings[string - 1]
                                centerText(text, string.toString(), Offset(left / 2, y), theme.boardText, 10)
                                drawLine(theme.stringColor, Offset(left, y), Offset(right, y), 1.dp.toPx())
                            }
                            drawTabTechniques(geometry, left, annotationLabels, theme.boardText, theme.fretboardBg)
                            var barLeft = left
                            for ((offsetInRow, index) in range.withIndex()) {
                                val bar = rowMeasures[offsetInRow]
                                val measureNumber = index + 1
                                val barHighlightWidth = if (index == range.last) right - barLeft else bar.width * fit
                                val isMultiSelected = multiSelectEnabled && measureNumber in selectedMeasureNumbers
                                val isSingleSelected = !multiSelectEnabled && index == selectedBarIndex
                                if (rowTick()?.barIndex == index) {
                                    drawRect(accent.copy(alpha = 0.09f), Offset(barLeft, 0f), Size(barHighlightWidth, size.height))
                                    drawLine(accent, Offset(barLeft, 1.dp.toPx()), Offset(barLeft + barHighlightWidth, 1.dp.toPx()), 2.dp.toPx())
                                }
                                if (isMultiSelected) {
                                    drawRect(accent.copy(alpha = 0.22f), Offset(barLeft, 0f), Size(barHighlightWidth, size.height))
                                    drawLine(accent, Offset(barLeft, 1.dp.toPx()), Offset(barLeft + barHighlightWidth, 1.dp.toPx()), 2.dp.toPx())
                                    drawLine(accent, Offset(barLeft, size.height - 1.dp.toPx()), Offset(barLeft + barHighlightWidth, size.height - 1.dp.toPx()), 2.dp.toPx())
                                } else if (isSingleSelected) {
                                    drawRect(accent.copy(alpha = 0.09f), Offset(barLeft, 0f), Size(barHighlightWidth, size.height))
                                    drawRect(accent, Offset(barLeft, 1.dp.toPx()), Size(barHighlightWidth, size.height - 2.dp.toPx()),
                                        style = Stroke(1.3.dp.toPx()))
                                }
                                drawLine(theme.boardText, Offset(barLeft, top), Offset(barLeft, bottom), 1.dp.toPx())
                                val numberWidth = barNumberWidths[bar.number] ?: 12f
                                val numberScale = minOf(1f, fit)
                                val numberCenter = Offset(barLeft + (4.dp.toPx() + numberWidth / 2f) * numberScale, titleHeight / 2f)
                                val pillWidth = (numberWidth + 6.dp.toPx()) * numberScale
                                if (measureNumber in reviewMeasures) {
                                    drawCircle(accent, 3.dp.toPx(), Offset(barLeft + pillWidth + 7.dp.toPx(), numberCenter.y))
                                }
                                val pillHeight = (titleHeight - 4.dp.toPx()) * numberScale
                                drawRoundRect(
                                    color = if (isMultiSelected || isSingleSelected) accent.copy(alpha = 0.22f)
                                        else theme.boardText.copy(alpha = 0.08f),
                                    topLeft = Offset(numberCenter.x - pillWidth / 2f, numberCenter.y - pillHeight / 2f),
                                    size = Size(pillWidth, pillHeight),
                                    cornerRadius = CornerRadius(3.dp.toPx() * numberScale)
                                )
                                scale(numberScale, pivot = numberCenter) {
                                    centerText(
                                        text,
                                        bar.number.toString(),
                                        numberCenter,
                                        if (isMultiSelected || isSingleSelected) accent else theme.boardText,
                                        10
                                    )
                                }
                                badgeLabels[bar.number]?.let { badge ->
                                    val x = barLeft + bar.header.badgeLeft
                                    val y = if (bar.header.extraHeight > 0f) titleHeight + bar.header.extraHeight / 2f
                                        else titleHeight / 2f
                                    val pad = 4.dp.toPx()
                                    val height = badge.size.height + pad
                                    drawRoundRect(accent.copy(alpha = 0.14f), Offset(x, y - height / 2f),
                                        Size(badge.size.width + 2 * pad, height), CornerRadius(pad))
                                    drawText(badge, theme.boardText, Offset(x + pad, y - badge.size.height / 2f))
                                }
                                if (multiSelectEnabled) {
                                    val badgeRadius = 6.dp.toPx()
                                    val badgeCenter = Offset(
                                        (barLeft + barHighlightWidth - badgeRadius - 4.dp.toPx()).coerceAtLeast(barLeft + badgeRadius + 2.dp.toPx()),
                                        titleHeight / 2f
                                    )
                                    if (isMultiSelected) {
                                        drawCircle(accent, badgeRadius, badgeCenter)
                                        drawLine(
                                            theme.fretboardBg,
                                            badgeCenter + Offset(-2.6.dp.toPx(), 0.2.dp.toPx()),
                                            badgeCenter + Offset(-0.4.dp.toPx(), 2.4.dp.toPx()),
                                            1.6.dp.toPx()
                                        )
                                        drawLine(
                                            theme.fretboardBg,
                                            badgeCenter + Offset(-0.4.dp.toPx(), 2.4.dp.toPx()),
                                            badgeCenter + Offset(2.8.dp.toPx(), -2.0.dp.toPx()),
                                            1.6.dp.toPx()
                                        )
                                    } else {
                                        drawCircle(
                                            theme.boardText.copy(alpha = 0.45f),
                                            badgeRadius,
                                            badgeCenter,
                                            style = Stroke(width = 1.2.dp.toPx())
                                        )
                                    }
                                }
                                inlineEntry?.takeIf { it.measure == measureNumber }?.let { input ->
                                    val x = barLeft + bar.ticks[input.tick] * fit
                                    val y = geometry.strings[input.stringNumber - 1]
                                    drawCircle(accent.copy(alpha = 0.22f), gap * 0.60f, Offset(x, y))
                                    drawCircle(accent, gap * 0.5f, Offset(x, y), style = Stroke(1.8.dp.toPx()))
                                }
                                val cursor = rowTick()?.takeIf { it.barIndex == index }
                                cursor?.let { position ->
                                    bar.ticks.getOrNull(position.stepIndex)?.let { at ->
                                        val x = barLeft + at * fit
                                        drawLine(accent, Offset(x, top - 5.dp.toPx()), Offset(x, bottom + 5.dp.toPx()), 2.dp.toPx())
                                    }
                                }
                                val activePlayingMark = cursor?.let { position ->
                                    bar.chordMarks.lastOrNull { it.startTick <= position.stepIndex }
                                }
                                for (mark in bar.chordMarks) {
                                    val label = labels.getValue(mark.displayLabel())
                                    val x = barLeft + bar.displayTicks[mark.startTick] * fit
                                    val inkSize = Size(label.size.width.toFloat(), label.size.height.toFloat())
                                    val center = Offset(x, titleHeight / 2f)
                                    val origin = center - Offset(inkSize.width / 2f, inkSize.height / 2f)
                                    val markColor = if (mark == activePlayingMark) accent else theme.boardText
                                    scale(minOf(1f, fit), pivot = center) {
                                        drawRect(theme.fretboardBg, origin, inkSize)
                                        drawText(label, markColor, origin)
                                    }
                                }
                                for (event in bar.events) {
                                    val x = barLeft + bar.displayTicks[event.startTick] * fit
                                    val spans = connectedSweepSpans(event)
                                    val connectedStrings = spans.flatMapTo(hashSetOf()) { it.stringNumbers }
                                    val noteScale = minOf(1f, fit)
                                    var maxNoteInkWidth = 0f
                                    for (note in event.notes) {
                                        val label = labels.getValue(
                                            note.displayLabel(
                                                effectiveArt = effectiveSweepArt(event, note),
                                                suppressSweepSuffix = note.stringNumber in connectedStrings
                                            )
                                        )
                                        maxNoteInkWidth = maxOf(maxNoteInkWidth, label.size.width.toFloat())
                                        val center = Offset(x, geometry.strings[note.stringNumber - 1])
                                        val playing = cursor?.stepIndex == event.startTick && 6 - note.stringNumber in cursor.activeStrings
                                        val inkSize = Size(label.size.width.toFloat(), label.size.height.toFloat())
                                        val origin = center - Offset(inkSize.width / 2, inkSize.height / 2)
                                        scale(noteScale, pivot = center) {
                                            drawRect(theme.fretboardBg, origin, inkSize)
                                            drawText(label, if (playing) accent else theme.boardText, origin)
                                        }
                                    }
                                    if (spans.isNotEmpty()) {
                                        val arrowGap = 4.5.dp.toPx()
                                        val laneSpacing = 8.dp.toPx()
                                        for ((span, lane) in assignSweepLanes(spans)) {
                                            val arrowX = x - (maxNoteInkWidth / 2f + arrowGap + lane * laneSpacing) * noteScale
                                            val topY = geometry.strings[span.topString - 1] - gap * 0.34f
                                            val bottomY = geometry.strings[span.bottomString - 1] + gap * 0.34f
                                            val sweepPlaying = cursor?.stepIndex == event.startTick &&
                                                span.stringNumbers.any { 6 - it in cursor.activeStrings }
                                            drawConnectedSweepArrow(
                                                arrowX = arrowX,
                                                topY = topY,
                                                bottomY = bottomY,
                                                direction = span.direction,
                                                wavy = span.wavy,
                                                color = if (sweepPlaying) accent else theme.boardText,
                                                scaleFactor = noteScale,
                                                headPath = sweepHeadPath,
                                                wavePath = sweepWavePath
                                            )
                                        }
                                    }
                                }
                                if (!showNumberedNotation) {
                                    drawTabRhythm(bar, barLeft, fit, bottom, rhythmStemEnd, geometry.noteHeight,
                                        score, notationMode, theme.boardText, text)
                                }
                                barLeft += bar.width * fit
                            }
                            drawLine(theme.boardText, Offset(right, top), Offset(right, bottom), 1.dp.toPx())
                            numberedNotationGeometry?.let { numbered ->
                                drawNumberedNotationRow(rowMeasures, dynamicNotationSpans, notationConnections.incoming,
                                    notationConnections.outgoing,
                                    left, bottom + geometry.noteHeight / 2f + 4.dp.toPx(), fit, numbered,
                                    theme.boardText to accent, rowTick(), numberedNotationMarkLabels, text,
                                    score.measureCount, slurOpenAtStart)
                            }
                        }
                        }
                    if (selectedMeasureInRow != null && selectedRowFooter != null) {
                        CompositionLocalProvider(LocalDensity provides controlDensity) { selectedRowFooter(selectedMeasureInRow) }
                    }
                }
                }
            }
            footer?.let { content -> item(key = "footer") {
                CompositionLocalProvider(LocalDensity provides controlDensity) { content() }
            } }
        }
        inlineEntry?.let { entry ->
            val effective = duration.coerceIn(1, (entry.score.measureTicks - entry.tick).coerceAtLeast(1))
            val margin = with(controlDensity) { with(density) { contentPadding.calculateBottomPadding().toPx() }.toDp() }
            CompositionLocalProvider(LocalDensity provides controlDensity) {
                QuickFretInput(entry, measureFretLimits[entry.measure] ?: maximumFret, onAddTimedCell != null, effective,
                    onDuration = { duration = it }, onInvalid = { currentInvalidFret.value?.invoke(it) },
                    commit = commit@{ value, next ->
                        if (entry.score != score || entry.id != inlineEntry?.id) return@commit
                        val updated = when {
                            value.isEmpty() && next != null -> score
                            onAddTimedCell != null -> onAddTimedCell(entry.measure, entry.tick, entry.stringNumber, value, effective)
                                ?: return@commit
                            else -> {
                                onAddCell?.invoke(entry.measure, entry.tick, entry.stringNumber, value)
                                score
                            }
                        }
                        feedback()
                        if (next == null) finishInlineEntry() else {
                            currentSelection.value?.invoke(next.first - 1)
                            inlineEntry = InlineFretEntry(++nextEntryId, updated, next.first, next.second, entry.stringNumber)
                        }
                    },
                    expand = onExpandCell?.let { expand ->
                        { draft -> finishInlineEntry(); expand(entry.measure, entry.tick, entry.stringNumber, draft) }
                    },
                    cancel = ::finishInlineEntry,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = margin).fillMaxWidth(),
                    height = { inputHeight = it })
            }
        }
        if (detached && active != null) {
            val margin = with(controlDensity) { with(density) { contentPadding.calculateBottomPadding().toPx() }.toDp() }
            CompositionLocalProvider(LocalDensity provides controlDensity) {
                FilledTonalButton({ detached = false }, Modifier.align(Alignment.BottomEnd).padding(bottom = margin)) {
                    WorkbenchGlyph(WorkbenchIcon.Locate)
                    Text(stringResource(R.string.ui_follow))
                }
            }
        }
    }
}
