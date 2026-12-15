package com.hujiayucc.fretlogic.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.core.audio.playback.RhythmSequencer
import com.hujiayucc.fretlogic.core.theory.model.BeatActionType
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.NoteSpelling
import com.hujiayucc.fretlogic.core.theory.model.PitchClass
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick
import com.hujiayucc.fretlogic.core.theory.model.RhythmPattern
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.registry.ScaleModeRegistry
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling
import com.hujiayucc.fretlogic.ui.theme.LocalFretLogicTheme
import com.hujiayucc.fretlogic.ui.theme.LocalReducedGraphicsEffects
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun CircleOfFifthsCanvas(
    key: NoteSpelling,
    mode: ScaleMode,
    target: NoteSpelling?,
    targetMode: ScaleMode,
    preferFlats: Boolean,
    description: String,
    onSelect: (NoteSpelling, ScaleMode) -> Unit,
    onToggleEnharmonic: () -> Unit,
    modifier: Modifier = Modifier,
    modeLabel: String = "",
    pickingTarget: Boolean = false
) {
    val tokens = LocalFretLogicTheme.current
    val text = rememberTextMeasurer()
    val entries = PitchSpelling.CIRCLE_OF_FIFTHS
    val index = PitchSpelling.circleIndexForKey(key, mode)
    val highlighted = setOf((index - 1).mod(12), index, (index + 1).mod(12))
    val targetIndex = target?.let { PitchSpelling.circleIndexForKey(it, targetMode) }
    val leading = ScaleModeRegistry.buildDiatonicChords(key, mode).last().triad.root.pitchClass
    val select = rememberUpdatedState(onSelect)
    val toggle = rememberUpdatedState(onToggleEnharmonic)
    fun ringHit(point: Offset, center: Offset, radius: Float): Pair<Int, Boolean>? {
        val direction = point - center
        val distance = direction.getDistance()
        if (distance < radius * 0.36f || distance > radius * 1.07f) return null
        val degrees = atan2(direction.y, direction.x) * 180 / PI
        return ((degrees + 90) / 30).roundToInt().mod(12) to (distance < radius * 0.69f)
    }
    fun note(index: Int, minor: Boolean): NoteSpelling {
        val entry = entries[index]
        return if (minor) {
            if (preferFlats) entry.minorEnharmonic ?: entry.minorPrimary else entry.minorPrimary
        } else if (preferFlats) entry.majorEnharmonic ?: entry.majorPrimary else entry.majorPrimary
    }
    Canvas(
        modifier.semantics { contentDescription = description }
            .pointerInput(preferFlats) {
                detectTapGestures(
                    onTap = { point ->
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val radius = minOf(size.width, size.height) * 0.455f
                        ringHit(point, center, radius)?.let { (i, minor) ->
                            select.value(note(i, minor), if (minor) ScaleMode.NATURAL_MINOR else ScaleMode.MAJOR)
                        }
                    },
                    onLongPress = { point ->
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val radius = minOf(size.width, size.height) * 0.455f
                        val hit = ringHit(point, center, radius)
                        if (hit?.first == 6) toggle.value()
                    }
                )
            }
            .pointerInput(preferFlats) {
                var previous: Pair<Int, Boolean>? = null
                detectDragGestures(onDragStart = { previous = null }) { change, _ ->
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = minOf(size.width, size.height) * 0.455f
                    val hit = ringHit(change.position, center, radius)
                    if (hit != null && hit != previous) {
                        val (i, minor) = hit
                        select.value(note(i, minor), if (minor) ScaleMode.NATURAL_MINOR else ScaleMode.MAJOR)
                        previous = hit
                    }
                }
            }
    ) {
        val radius = size.minDimension * 0.455f
        val outer = radius * 0.84f
        val inner = radius * 0.55f
        fun pos(i: Int, r: Float): Offset {
            val angle = (i * 30 - 90) * PI / 180
            return center + Offset(cos(angle).toFloat() * r, sin(angle).toFloat() * r)
        }
        val leadIndex = entries.firstOrNull { it.majorPrimary.pitchClass == leading }?.index
        if (leadIndex != null) drawLine(tokens.accentColor.copy(alpha = 0.62f), pos(leadIndex, radius * 0.36f),
            pos(leadIndex, radius * 0.25f), 2.dp.toPx())
        val minorKey = mode == ScaleMode.NATURAL_MINOR || mode == ScaleMode.HARMONIC_MINOR
        for (i in entries.indices) {
            for (minor in listOf(false, true)) {
                val r = if (minor) inner else outer
                val n = note(i, minor)
                val selected = i == index && minor == minorKey
                val comparison = targetIndex == i &&
                    minor == (targetMode == ScaleMode.NATURAL_MINOR || targetMode == ScaleMode.HARMONIC_MINOR)
                val fill = when {
                    selected -> tokens.accentColor
                    comparison -> tokens.tone(com.hujiayucc.fretlogic.core.theory.model.ChordToneRole.SEVENTH)
                    i in highlighted -> androidx.compose.ui.graphics.lerp(tokens.fretboardBg, tokens.accentColor, 0.22f)
                    else -> tokens.fretboardBg
                }
                drawArc(fill, i * 30f - 104f, 28f, false, center - Offset(r, r), Size(r * 2, r * 2),
                    style = Stroke(radius * if (minor) 0.24f else 0.26f))
                if (selected || comparison) {
                    val edge = r + radius * if (comparison) 0.15f else -0.15f
                    drawArc(if (comparison) tokens.textPrimary else tokens.accentColor, i * 30f - 102f, 24f, false,
                        center - Offset(edge, edge), Size(edge * 2, edge * 2), style = Stroke(2.dp.toPx()))
                }
                centerText(text, n.displayName() + if (minor) "m" else "", pos(i, r), inkOn(fill), 13,
                    maxWidthPx = r * 0.42f, maxHeightPx = radius * 0.20f)
            }
        }
        val centerLabel = if (pickingTarget) key.displayName() + " → " + (target?.displayName() ?: "?") else key.displayName()
        centerText(text, centerLabel, center - Offset(0f, radius * 0.08f), tokens.textPrimary, 22,
            maxWidthPx = radius * 0.53f, maxHeightPx = radius * 0.23f)
        val entry = entries[index]
        val signature = when {
            index == 6 && preferFlats -> "6b"
            entry.sharpFlatCount > 0 -> "${entry.sharpFlatCount}#"
            entry.sharpFlatCount < 0 -> "${-entry.sharpFlatCount}b"
            else -> "0"
        }
        centerText(text, listOf(modeLabel, signature).filter { it.isNotEmpty() }.joinToString(" · "),
            center + Offset(0f, radius * 0.10f), tokens.textSecondary, 12,
            maxWidthPx = radius * 0.54f, maxHeightPx = radius * 0.15f)
    }
}

@Composable
fun TabStaffCanvas(
    voicings: List<ChordVoicing>,
    pattern: RhythmPattern,
    tick: PlaybackTick?,
    description: String,
    modifier: Modifier = Modifier
) {
    if (voicings.isEmpty()) return
    val tokens = LocalFretLogicTheme.current
    val reduced = LocalReducedGraphicsEffects.current
    val text = rememberTextMeasurer()
    val scroll = rememberScrollState()
    val start = 45.dp
    val step = 28.dp
    val bar = step * pattern.stepsPerBar
    val count = voicings.first().tuning.stringCount
    val plans = remember(voicings, pattern) {
        voicings.map { voicing ->
            pattern.steps.associate { definition ->
                definition.stepIndex to RhythmSequencer.planRhythmStep(definition, voicing)
            }
        }
    }
    val density = LocalDensity.current
    LaunchedEffect(tick?.barIndex, tick?.stepIndex) {
        if (tick != null && !tick.isCountIn && scroll.maxValue != Int.MAX_VALUE) {
            val at = with(density) { (start + bar * tick.barIndex + step * (tick.stepIndex + 0.5f)).roundToPx() }
            val target = (at - scroll.viewportSize / 2).coerceIn(0, scroll.maxValue)
            if (reduced) scroll.scrollTo(target) else scroll.animateScrollTo(target)
        }
    }
    Canvas(
        modifier.semantics { contentDescription = description }.horizontalScroll(scroll)
            .width(start + bar * voicings.size + 24.dp).height((count * 25 + 91).dp)
    ) {
        val gutter = start.toPx()
        val stepWidth = step.toPx()
        val barWidth = bar.toPx()
        val top = 75.dp.toPx()
        val bottom = top + (count - 1) * 25.dp.toPx()
        fun y(s: Int) = top + (count - 1 - s) * 25.dp.toPx()
        drawRect(tokens.fretboardBg)
        for (s in 0 until count) {
            val name = PitchSpelling.canonicalMajorKeySpelling(PitchClass.of(voicings.first().tuning.openMidiNotes[s]))
            centerText(text, name.displayName(), Offset(gutter / 2, y(s)), tokens.boardText)
            drawLine(tokens.stringColor, Offset(gutter, y(s)), Offset(size.width - 24.dp.toPx(), y(s)), 1.dp.toPx())
        }
        val active = tick?.takeUnless { it.isCountIn }
        if (active != null) {
            val x = gutter + active.barIndex * barWidth + (active.stepIndex + 0.5f) * stepWidth
            val laser = if (tokens.isFretboardDark) Color(0xFF8DECDC) else Color(0xFF166A69)
            if (!reduced) drawLine(laser.copy(alpha = 0.25f), Offset(x, 53.dp.toPx()), Offset(x, bottom + 16.dp.toPx()), 9.dp.toPx())
            drawLine(laser, Offset(x, 53.dp.toPx()), Offset(x, bottom + 16.dp.toPx()), 2.dp.toPx())
        }
        voicings.forEachIndexed { barIndex, voicing ->
            val x0 = gutter + barIndex * barWidth
            drawLine(tokens.boardText, Offset(x0, top), Offset(x0, bottom), 1.5.dp.toPx())
            centerText(text, voicing.chord.displayName(), Offset(x0 + barWidth / 2, 23.dp.toPx()), tokens.boardText, 15)
            for (definition in pattern.steps) {
                val stepIndex = definition.stepIndex
                val x = x0 + (stepIndex + 0.5f) * stepWidth
                val symbol = when (definition.action) {
                    BeatActionType.STRUM_DOWN -> "\u2191"
                    BeatActionType.STRUM_UP -> "\u2193"
                    BeatActionType.CHUCK_MUTE -> "X"
                    BeatActionType.PINCH_BASS_TREBLE -> "+"
                    else -> ""
                }
                centerText(text, symbol, Offset(x, 48.dp.toPx()), tokens.boardText)
                for (plan in plans[barIndex][stepIndex].orEmpty()) {
                    val string = plan.stringIndex
                    val value = if (plan.midiNote == null) "X" else voicing.strings[string].displayFret(voicing.capo).toString()
                    val playing = active?.barIndex == barIndex && active.stepIndex == stepIndex && string in active.activeStrings
                    val at = Offset(x, y(string))
                    drawRect(tokens.fretboardBg, at - Offset(10.dp.toPx(), 9.dp.toPx()), Size(20.dp.toPx(), 18.dp.toPx()))
                    centerText(text, value, at, if (playing) {
                        if (tokens.isFretboardDark) Color(0xFF8DECDC) else Color(0xFF166A69)
                    } else tokens.boardText, if (playing) 15 else 12)
                }
            }
        }
        val end = gutter + voicings.size * barWidth
        drawLine(tokens.boardText, Offset(end, top), Offset(end, bottom), 1.5.dp.toPx())
    }
}
