package com.hujiayucc.fretlogic.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationMarkKind
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationScoreMark
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.ui.shared.LocalWorkbenchPageActive
import com.hujiayucc.fretlogic.ui.theme.GlassSurface
import com.hujiayucc.fretlogic.ui.theme.LocalFretLogicTheme
import com.hujiayucc.fretlogic.ui.theme.LocalReducedGraphicsEffects
import kotlin.math.abs
import kotlin.math.roundToInt

private data class InlineFretEntry(
    val id: Int,
    val measure: Int,
    val tick: Int,
    val stringNumber: Int,
    val x: Float,
    val y: Float,
    val value: String = ""
)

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
    onSelectBar: ((Int) -> Unit)? = null,
    onToggleMeasureSelection: ((measure: Int) -> Unit)? = null,
    onLongPressMeasure: ((measure: Int) -> Unit)? = null,
    onEditChord: ((measure: Int, tick: Int) -> Unit)? = null,
    onEditCell: ((measure: Int, tick: Int, stringNumber: Int) -> Unit)? = null,
    onAddCell: ((measure: Int, tick: Int, stringNumber: Int, value: String) -> Unit)? = null,
    onInvalidFretInput: ((maxFret: Int) -> Unit)? = null,
    maximumFret: Int = 24,
    notationMode: TablatureNotationMode = TablatureNotationMode.TAB,
    numberedNotationMidiNote: (measure: Int, tick: Int, note: TablatureNoteEvent) -> Int? = { _, _, _ -> null },
    numberedNotationTonicPitchClass: Int = 0,
    numberedNotationMode: ScaleMode = ScaleMode.MAJOR,
    numberedNotationPreferFlats: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(0.dp),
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
    val currentCellAdder = rememberUpdatedState(onAddCell)
    val currentInvalidFret = rememberUpdatedState(onInvalidFretInput)
    val currentPlaying = rememberUpdatedState(tick != null)
    val pageActive = LocalWorkbenchPageActive.current
    val theme = LocalFretLogicTheme.current
    val reduced = LocalReducedGraphicsEffects.current
    val text = rememberTextMeasurer()
    val showNumberedNotation = notationMode == TablatureNotationMode.NUMBERED_NOTATION
    val numberedNotationMarkLabels = remember(score.numberedNotationMarks, showNumberedNotation, text) {
        if (showNumberedNotation) score.numberedNotationMarks.map { it.displayLabel() }.distinct().associateWith {
            text.measure(it, TextStyle(fontSize = 10.sp))
        } else emptyMap()
    }
    val labels = remember(score, text) {
        val noteLabels = score.events.flatMap { event ->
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
    val barNumberWidths = remember(score.measureCount, text) {
        (1..score.measureCount).associateWith { number ->
            text.measure(number.toString(), TextStyle(fontSize = 10.sp)).size.width.toFloat()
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
        val gutter = 18.dp
        val endMargin = 6.dp
        val density = LocalDensity.current
        val stringGap = with(density) { maxOf(15.dp, 15.sp.toDp()) }
        val staffWidth = (maxWidth - gutter - endMargin).coerceAtLeast(0.dp)
        val availableWidth = with(density) { staffWidth.toPx().coerceAtLeast(1f) }
        val measures = remember(
            score, labels, rhythmLabels, numberedNotationMarkLabels, barNumberWidths, showNumberedNotation,
            numberedNotationMidiNote, numberedNotationTonicPitchClass, numberedNotationMode, numberedNotationPreferFlats, text, density
        ) {
            val byMeasure = score.events.groupBy { it.measure }
            val chordsByMeasure = score.chordMarks.groupBy { it.measure }
            val numberedNotationMarksByMeasure = if (showNumberedNotation) score.numberedNotationMarks.groupBy { it.measure } else emptyMap()
            with(density) {
                (1..score.measureCount).map { number ->
                    val events = byMeasure[number].orEmpty().filter { it.notes.isNotEmpty() }
                    val numberedNotationMarks = numberedNotationMarksByMeasure[number].orEmpty()
                    val numberedNotation = if (showNumberedNotation) {
                        measureNumberedNotation(events, score.ticksPerBeat, score.measureTicks, numberedNotationTonicPitchClass, numberedNotationMode,
                            numberedNotationPreferFlats, numberedNotationMidiNote, text,
                            numberedNotationMarks.filter { it.kind.isGraceNote }
                                .groupBy { it.startTick }.mapValues { (_, marks) -> marks.mapTo(hashSetOf()) { it.kind } },
                            ticksPerMeterBeatNumerator = score.ticksPerBeat * 4,
                            ticksPerMeterBeatDenominator = score.beatUnit)
                    } else NumberedNotationMeasure(emptyMap(), emptyList())
                    val chordMarks = chordsByMeasure[number].orEmpty()
                    val leftHalfs = FloatArray(score.measureTicks)
                    val rightHalfs = FloatArray(score.measureTicks)
                    val minimumColumnWidth = 22.dp.toPx()
                    val minimumHalf = minimumColumnWidth / 2f
                    for (event in events) {
                        val spans = connectedSweepSpans(event)
                        val connectedStrings = spans.flatMapTo(hashSetOf()) { it.stringNumbers }
                        val laneCount = assignSweepLanes(spans).maxOfOrNull { it.second + 1 } ?: 0
                        val ink = event.notes.maxOf { note ->
                            labels.getValue(
                                note.displayLabel(
                                    effectiveArt = effectiveSweepArt(event, note),
                                    suppressSweepSuffix = note.stringNumber in connectedStrings
                                )
                            ).size.width
                        }
                        val rhythmInk = if (rhythmLabels.isEmpty()) 0 else
                            rhythmLabels[eventRhythmLabel(event, score.ticksPerBeat)]?.size?.width ?: 0
                        val half = maxOf(minimumHalf, (maxOf(ink, rhythmInk) + 8.dp.toPx()) / 2f)
                        val sweepLeftHalf = if (laneCount > 0) {
                            ink / 2f + laneCount * 8.dp.toPx() + 5.dp.toPx()
                        } else {
                            half
                        }
                        leftHalfs[event.startTick] = maxOf(leftHalfs[event.startTick], half, sweepLeftHalf)
                        rightHalfs[event.startTick] = maxOf(rightHalfs[event.startTick], half)
                    }
                    for ((tick, glyphs) in numberedNotation.columns) {
                        val sweepLanes = events.firstOrNull { it.startTick == tick }?.let {
                            assignSweepLanes(connectedSweepSpans(it)).maxOfOrNull { (_, lane) -> lane + 1 }
                        } ?: 0
                        val left = glyphs.maxOf { it.left } + (4 + sweepLanes * 8).dp.toPx()
                        val right = glyphs.maxOf { it.right } + 4.dp.toPx()
                        leftHalfs[tick] = maxOf(leftHalfs[tick], minimumHalf, left)
                        rightHalfs[tick] = maxOf(rightHalfs[tick], minimumHalf, right)
                    }
                    val positionedMarks = numberedNotationMarks.filterNot {
                        it.kind.isBarline || it.kind == NumberedNotationMarkKind.CRESCENDO ||
                            it.kind == NumberedNotationMarkKind.DIMINUENDO
                    }
                    for (mark in positionedMarks.filter { it.hasVisibleLabelIn(events) }) {
                        val ink = numberedNotationMarkLabels.getValue(mark.displayLabel()).size.width.toFloat()
                        val half = maxOf(minimumHalf, (ink + 8.dp.toPx()) / 2f)
                        leftHalfs[mark.startTick] = maxOf(leftHalfs[mark.startTick], half)
                        rightHalfs[mark.startTick] = maxOf(rightHalfs[mark.startTick], half)
                    }
                    val activeOnsets = (events.map { it.startTick } + chordMarks.map { it.startTick } +
                        numberedNotation.columns.keys + positionedMarks.map { it.startTick }).distinct().sorted()
                    val firstOnset = activeOnsets.firstOrNull()
                    val numberWidth = barNumberWidths[number] ?: 12f
                    for (mark in chordMarks) {
                        val ink = labels.getValue(mark.displayLabel()).size.width.toFloat()
                        val rightHalf = maxOf(minimumHalf, ink / 2f + 4.dp.toPx())
                        val leftHalf = if (mark.startTick == firstOnset || mark.startTick == 0) {
                            maxOf(rightHalf, numberWidth + 6.dp.toPx() + ink / 2f)
                        } else {
                            rightHalf
                        }
                        leftHalfs[mark.startTick] = maxOf(leftHalfs[mark.startTick], leftHalf)
                        rightHalfs[mark.startTick] = maxOf(rightHalfs[mark.startTick], rightHalf)
                    }
                    val displayTicks = FloatArray(score.measureTicks) { Float.NaN }
                    var x = 4.dp.toPx()
                    for (onset in activeOnsets) {
                        displayTicks[onset] = x + leftHalfs[onset]
                        x += leftHalfs[onset] + rightHalfs[onset] + 8.dp.toPx()
                    }
                    val contentWidth = if (activeOnsets.isEmpty()) minimumColumnWidth + 8.dp.toPx() else x - 4.dp.toPx()
                    val ticks = buildInterpolatedTicks(score.measureTicks, contentWidth, displayTicks)
                    PrintedMeasure(
                        number = number,
                        events = events,
                        numberedNotationColumns = numberedNotation.columns,
                        numberedNotationTuplets = numberedNotation.tuplets,
                        numberedNotationMarks = numberedNotationMarks,
                        chordMarks = chordMarks,
                        ticks = ticks,
                        displayTicks = displayTicks,
                        width = contentWidth,
                        activeOnsets = activeOnsets,
                        leftHalfs = leftHalfs,
                        rightHalfs = rightHalfs
                    )
                }
            }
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
        fun finishInlineEntry() {
            val entry = inlineEntry ?: return
            val value = entry.value.uppercase()
            val fret = value.toIntOrNull()
            if (value == "X" || (fret != null && fret in 0..maximumFret)) {
                currentCellAdder.value?.invoke(entry.measure, entry.tick, entry.stringNumber, value)
            }
            inlineEntry = null
            keyboardController?.hide()
            focusManager.clearFocus()
        }
        BackHandler(enabled = pageActive && inlineEntry != null) { finishInlineEntry() }
        LaunchedEffect(multiSelectEnabled, pageActive, score, availableWidth, notationMode) {
            if (inlineEntry != null) {
                inlineEntry = null
                keyboardController?.hide()
                focusManager.clearFocus()
            }
        }
        val anchorMultiMeasure = remember(multiSelectEnabled, selectedMeasureNumbers, score.measureCount) {
            if (!multiSelectEnabled) null
            else selectedMeasureNumbers.maxOrNull()?.coerceIn(1, score.measureCount) ?: 1
        }
        val hasHeader = header != null
        LaunchedEffect(listState, activeRow, hasHeader, contentPadding, maxHeight) {
            if (activeRow == null) return@LaunchedEffect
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
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (header != null) item(key = "controls") { header() }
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
                val rowLabel = if (range.first == range.last) stringResource(R.string.score_import_tab_measure, range.first + 1)
                    else stringResource(R.string.score_measure_range, range.first + 1, range.last + 1)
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
                val rowHeight = 42.dp + stringGap * 5 + (numberedNotationGeometry?.let {
                    with(density) { it.height.toDp() }
                } ?: 44.dp)
                var inlineFieldHasFocus by remember(inlineEntry?.id) { mutableStateOf(false) }
                val focusRequester = remember(range.first) { FocusRequester() }
                val inputDescription = stringResource(R.string.score_cell_input_fret)
                val applyFretDescription = stringResource(R.string.score_apply_fret)
                val quickXDescription = stringResource(R.string.score_chord_quick_x)
                val rowHasInput = inlineEntry?.measure?.let { it in (range.first + 1)..(range.last + 1) } == true
                LaunchedEffect(inlineEntry?.id) {
                    if (rowHasInput) {
                        focusRequester.requestFocus()
                        keyboardController?.show()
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
                            onEditCell != null || onAddCell != null ||
                            onToggleMeasureSelection != null || onLongPressMeasure != null
                        val rowModifier = Modifier.fillMaxWidth().height(rowHeight)
                            .semantics {
                                contentDescription = rowLabel
                                if (onSelectBar != null) onClick(label = rowLabel) {
                                    onSelectBar(range.first)
                                    true
                                }
                            }
                            .then(if (interactive) Modifier.pointerInput(range, rowMeasures, score) {
                                fun handleRowTouch(point: Offset, longPress: Boolean) {
                                    val activeEntry = inlineEntry
                                    val inputHalfWidth = with(density) { 20.dp.toPx() }
                                    val inputHalfHeight = with(density) { 15.dp.toPx() }
                                    val inputBelongsToRow = activeEntry?.measure
                                        ?.let { it in (range.first + 1)..(range.last + 1) } == true
                                    if (inputBelongsToRow &&
                                        point.x in (activeEntry.x - inputHalfWidth)..(activeEntry.x + with(density) { 48.dp.toPx() }) &&
                                        point.y in (activeEntry.y - inputHalfHeight)..(activeEntry.y + inputHalfHeight)
                                    ) return

                                    val left = gutter.toPx()
                                    val right = size.width - endMargin.toPx()
                                    val fit = minOf(1f, ((right - left) / rowWidth).coerceAtLeast(0f))
                                    val top = 32.dp.toPx()
                                    val gap = stringGap.toPx()
                                    val chordHeaderBottom = top - gap / 2f
                                    val headerTap = point.y < chordHeaderBottom
                                    val stringIndex = ((point.y - top) / gap).roundToInt()
                                    val stringCenter = top + stringIndex * gap
                                    val tappedString = (currentCellEditor.value != null || currentCellAdder.value != null) &&
                                        stringIndex in 0..5 && abs(point.y - stringCenter) <= gap / 2f
                                    val noteHitHalfWidth = minOf(inputHalfWidth, 13.dp.toPx())
                                    var barLeft = left
                                    for ((offsetInRow, index) in range.withIndex()) {
                                        val bar = rowMeasures[offsetInRow]
                                        val contentWidth = bar.width * fit
                                        val hitWidth = if (index == range.last) right - barLeft else contentWidth
                                        if (point.x in barLeft..(barLeft + hitWidth)) {
                                            val measureNumber = index + 1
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
                                                if (localX <= numberHitRight && currentSelection.value != null) {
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
                                                val visibleNote = bar.events.asSequence()
                                                    .filter { event -> event.notes.any { it.stringNumber == stringIndex + 1 } }
                                                    .minByOrNull { event ->
                                                        abs(bar.displayTicks[event.startTick] * fit - localX)
                                                    }
                                                    ?.takeIf { event ->
                                                        abs(bar.displayTicks[event.startTick] * fit - localX) <= noteHitHalfWidth
                                                    }
                                                val nearbyColumnTick = bar.activeOnsets.asSequence()
                                                    .minByOrNull { onset ->
                                                        abs(bar.displayTicks[onset] * fit - localX)
                                                    }
                                                    ?.takeIf { onset ->
                                                        abs(bar.displayTicks[onset] * fit - localX) <= noteHitHalfWidth
                                                    }
                                                val mappedTick = mapContentXToTick(timelineX, bar.width, bar.displayTicks, score.measureTicks)
                                                val tickIndex = visibleNote?.startTick ?: nearbyColumnTick ?: mappedTick
                                                finishInlineEntry()
                                                val stringNumber = stringIndex + 1
                                                val existingNote = bar.events.asSequence()
                                                    .filter { it.startTick == tickIndex }
                                                    .flatMap { it.notes.asSequence() }
                                                    .firstOrNull { it.stringNumber == stringNumber }
                                                if (existingNote != null || (longPress && currentCellEditor.value != null)) {
                                                    currentCellEditor.value?.invoke(measureNumber, tickIndex, stringNumber)
                                                } else if (currentCellAdder.value != null) {
                                                    currentSelection.value?.invoke(index)
                                                    val anchorLocalX = if (nearbyColumnTick != null && !bar.displayTicks[tickIndex].isNaN()) {
                                                        bar.displayTicks[tickIndex] * fit
                                                    } else {
                                                        contentLocalX
                                                    }
                                                    val anchorX = (barLeft + anchorLocalX)
                                                        .coerceIn(inputHalfWidth, (size.width - with(density) { 48.dp.toPx() }).coerceAtLeast(inputHalfWidth))
                                                    val anchorY = top + stringIndex * gap
                                                    inlineEntry = InlineFretEntry(
                                                        id = ++nextEntryId,
                                                        measure = measureNumber,
                                                        tick = tickIndex,
                                                        stringNumber = stringNumber,
                                                        x = anchorX,
                                                        y = anchorY
                                                    )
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
                        Box(Modifier.fillMaxWidth().height(rowHeight)) {
                        Canvas(rowModifier) {
                            val left = gutter.toPx()
                            val right = size.width - endMargin.toPx()
                            val fit = minOf(1f, ((right - left) / rowWidth).coerceAtLeast(0f))
                            val top = 32.dp.toPx()
                            val gap = stringGap.toPx()
                            val bottom = top + 5 * gap
                            val rhythmStemEnd = bottom + 17.dp.toPx()
                            drawRect(theme.fretboardBg)
                            for (string in 1..6) {
                                val y = top + (string - 1) * gap
                                centerText(text, string.toString(), Offset(left / 2, y), theme.boardText, 10)
                                drawLine(theme.stringColor, Offset(left, y), Offset(right, y), 1.dp.toPx())
                            }
                            val accent = if (theme.isFretboardDark) Color(0xFF8DECDC) else Color(0xFF166A69)
                            var barLeft = left
                            for ((offsetInRow, index) in range.withIndex()) {
                                val bar = rowMeasures[offsetInRow]
                                val measureNumber = index + 1
                                val barHighlightWidth = if (index == range.last) right - barLeft else bar.width * fit
                                val isMultiSelected = multiSelectEnabled && measureNumber in selectedMeasureNumbers
                                val isSingleSelected = !multiSelectEnabled && index == selectedBarIndex
                                if (isMultiSelected) {
                                    drawRect(accent.copy(alpha = 0.22f), Offset(barLeft, 0f), Size(barHighlightWidth, size.height))
                                    drawLine(accent, Offset(barLeft, 1.dp.toPx()), Offset(barLeft + barHighlightWidth, 1.dp.toPx()), 2.dp.toPx())
                                    drawLine(accent, Offset(barLeft, size.height - 1.dp.toPx()), Offset(barLeft + barHighlightWidth, size.height - 1.dp.toPx()), 2.dp.toPx())
                                } else if (isSingleSelected) {
                                    drawRect(accent.copy(alpha = 0.13f), Offset(barLeft, 0f), Size(barHighlightWidth, size.height))
                                }
                                drawLine(theme.boardText, Offset(barLeft, top), Offset(barLeft, bottom), 1.dp.toPx())
                                val numberWidth = barNumberWidths[bar.number] ?: 12f
                                val numberScale = minOf(1f, fit)
                                val numberCenter = Offset(barLeft + (4.dp.toPx() + numberWidth / 2f) * numberScale, 8.dp.toPx())
                                val pillWidth = (numberWidth + 6.dp.toPx()) * numberScale
                                val pillHeight = 13.dp.toPx() * numberScale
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
                                if (multiSelectEnabled) {
                                    val badgeRadius = 6.dp.toPx()
                                    val badgeCenter = Offset(
                                        (barLeft + barHighlightWidth - badgeRadius - 4.dp.toPx()).coerceAtLeast(barLeft + badgeRadius + 2.dp.toPx()),
                                        9.dp.toPx()
                                    )
                                    if (isMultiSelected) {
                                        drawCircle(accent, badgeRadius, badgeCenter)
                                        drawLine(
                                            Color.White,
                                            badgeCenter + Offset(-2.6.dp.toPx(), 0.2.dp.toPx()),
                                            badgeCenter + Offset(-0.4.dp.toPx(), 2.4.dp.toPx()),
                                            1.6.dp.toPx()
                                        )
                                        drawLine(
                                            Color.White,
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
                                val cursor = active?.takeIf { it.barIndex == index }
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
                                    val center = Offset(x, 13.dp.toPx())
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
                                        val center = Offset(x, top + (note.stringNumber - 1) * gap)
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
                                            val topY = top + (span.topString - 1) * gap - gap * 0.34f
                                            val bottomY = top + (span.bottomString - 1) * gap + gap * 0.34f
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
                                    val rhythmEvents = bar.events.sortedBy { it.startTick }
                                    fun displayedDuration(event: TablatureScoreEvent) = event.notes.minOf { note ->
                                        note.durationTicks ?: event.durationTicks
                                    }
                                    val flagCounts = rhythmEvents.map { event ->
                                        durationFlagCount(displayedDuration(event), score.ticksPerBeat)
                                    }
                                    val beamedLevels = IntArray(rhythmEvents.size)
                                    for (eventIndex in 0 until rhythmEvents.lastIndex) {
                                        val currentEvent = rhythmEvents[eventIndex]
                                        val nextEvent = rhythmEvents[eventIndex + 1]
                                        val continuous = currentEvent.startTick + displayedDuration(currentEvent) == nextEvent.startTick
                                        val sharedLevels = if (continuous) {
                                            minOf(flagCounts[eventIndex], flagCounts[eventIndex + 1])
                                        } else 0
                                        if (sharedLevels == 0) continue

                                        val firstX = barLeft + bar.displayTicks[currentEvent.startTick] * fit
                                        val secondX = barLeft + bar.displayTicks[nextEvent.startTick] * fit
                                        for (level in 0 until sharedLevels) {
                                            val beamY = rhythmStemEnd + level * 3.dp.toPx()
                                            drawLine(
                                                color = theme.boardText,
                                                start = Offset(firstX, beamY),
                                                end = Offset(secondX, beamY),
                                                strokeWidth = 2.dp.toPx()
                                            )
                                        }
                                        beamedLevels[eventIndex] = sharedLevels
                                        beamedLevels[eventIndex + 1] = sharedLevels
                                    }
                                    rhythmEvents.forEachIndexed { eventIndex, event ->
                                        val x = barLeft + bar.displayTicks[event.startTick] * fit
                                        drawLine(
                                            color = theme.boardText,
                                            start = Offset(x, bottom),
                                            end = Offset(x, rhythmStemEnd),
                                            strokeWidth = 1.5.dp.toPx()
                                        )
                                        for (level in beamedLevels[eventIndex] until flagCounts[eventIndex]) {
                                            val flagY = rhythmStemEnd + level * 3.dp.toPx()
                                            drawLine(
                                                color = theme.boardText,
                                                start = Offset(x, flagY),
                                                end = Offset(x + 5.dp.toPx(), flagY - 5.dp.toPx()),
                                                strokeWidth = 1.5.dp.toPx()
                                            )
                                        }
                                        if (notationMode == TablatureNotationMode.RHYTHM) {
                                            val value = eventRhythmLabel(event, score.ticksPerBeat)
                                            centerText(text, value, Offset(x, bottom + 32.dp.toPx()), theme.boardText, 10)
                                        }
                                    }
                                }
                                barLeft += bar.width * fit
                            }
                            drawLine(theme.boardText, Offset(right, top), Offset(right, bottom), 1.dp.toPx())
                            numberedNotationGeometry?.let { geometry ->
                                drawNumberedNotationRow(rowMeasures, dynamicNotationSpans, notationConnections.incoming,
                                    notationConnections.outgoing,
                                    left, bottom + 10.dp.toPx(), fit, geometry,
                                    theme.boardText to accent, active, numberedNotationMarkLabels, text,
                                    score.measureCount, slurOpenAtStart)
                            }
                        }
                        inlineEntry?.takeIf { it.measure in (range.first + 1)..(range.last + 1) }?.let { entry ->
                            val cursorColor = if (theme.isFretboardDark) Color(0xFF8DECDC) else Color(0xFF166A69)
                            val normalized = entry.value.uppercase()
                            val parsedFret = normalized.toIntOrNull()
                            val canApplyEntry = normalized == "X" || (parsedFret != null && parsedFret in 0..maximumFret)
                            val entryFieldState = remember(entry.id) { TextFieldState(entry.value) }
                            val fretInputTransformation = remember(maximumFret) {
                                InputTransformation {
                                    val upper = asCharSequence().toString().uppercase()
                                    val fret = upper.toIntOrNull()
                                    if (upper.length <= 2 &&
                                        (upper.isEmpty() || upper == "X" || (fret != null && fret in 0..maximumFret))
                                    ) {
                                        if (asCharSequence().toString() != upper) {
                                            replace(0, length, upper)
                                        }
                                    } else {
                                        if (fret != null && fret > maximumFret) {
                                            currentInvalidFret.value?.invoke(maximumFret)
                                        }
                                        revertAllChanges()
                                    }
                                }
                            }
                            LaunchedEffect(entry.id, entryFieldState.text) {
                                val currentText = entryFieldState.text.toString()
                                if (inlineEntry?.id == entry.id && inlineEntry?.value != currentText) {
                                    inlineEntry = entry.copy(value = currentText)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            x = entry.x.roundToInt() - 20.dp.roundToPx(),
                                            y = entry.y.roundToInt() - 15.dp.roundToPx()
                                        )
                                    }
                                    .height(30.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(theme.fretboardBg.copy(alpha = 0.96f))
                                    .border(1.5.dp, cursorColor, RoundedCornerShape(6.dp)),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BasicTextField(
                                    state = entryFieldState,
                                    modifier = Modifier
                                        .width(40.dp)
                                        .height(30.dp)
                                        .focusRequester(focusRequester)
                                        .onFocusChanged { focusState ->
                                            if (focusState.isFocused) {
                                                inlineFieldHasFocus = true
                                            } else if (inlineFieldHasFocus && inlineEntry?.id == entry.id) {
                                                finishInlineEntry()
                                            }
                                        }
                                        .semantics { contentDescription = inputDescription },
                                    inputTransformation = fretInputTransformation,
                                    lineLimits = TextFieldLineLimits.SingleLine,
                                    textStyle = TextStyle(
                                        color = theme.boardText,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center
                                    ),
                                    cursorBrush = SolidColor(cursorColor),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Text,
                                        imeAction = ImeAction.Done
                                    ),
                                    onKeyboardAction = { finishInlineEntry() }
                                )
                                if (canApplyEntry) {
                                    Text(
                                        text = "✓",
                                        color = cursorColor,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clickable { finishInlineEntry() }
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                            .semantics { contentDescription = applyFretDescription }
                                    )
                                } else if (normalized.isEmpty()) {
                                    Text(
                                        text = "X",
                                        color = cursorColor,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clickable {
                                                currentCellAdder.value?.invoke(
                                                    entry.measure,
                                                    entry.tick,
                                                    entry.stringNumber,
                                                    "X"
                                                )
                                                inlineEntry = null
                                                keyboardController?.hide()
                                                focusManager.clearFocus()
                                            }
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                            .semantics { contentDescription = quickXDescription }
                                    )
                                }
                            }
                        }
                    }
                    if (selectedMeasureInRow != null && selectedRowFooter != null) {
                        selectedRowFooter(selectedMeasureInRow)
                    }
                }
                }
            }
            footer?.let { content -> item(key = "footer") { content() } }
        }
    }
}
