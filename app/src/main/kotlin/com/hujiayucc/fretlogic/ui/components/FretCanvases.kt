package com.hujiayucc.fretlogic.ui.components

import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.res.stringResource
import com.hujiayucc.fretlogic.R
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hujiayucc.fretlogic.core.theory.model.ChordToneRole
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.PitchClass
import com.hujiayucc.fretlogic.core.theory.model.StringState
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.FretLogicThemeTokens
import com.hujiayucc.fretlogic.ui.theme.LocalFretLogicTheme
import com.hujiayucc.fretlogic.ui.theme.LocalReducedGraphicsEffects
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin

enum class FretLabel { FINGER, NOTE, INTERVAL }

internal fun DrawScope.centerText(
    measurer: TextMeasurer, text: String, point: Offset, color: Color, fontSize: Int = 12,
    maxWidthPx: Float = Float.POSITIVE_INFINITY, maxHeightPx: Float = Float.POSITIVE_INFINITY
) {
    if (text.isEmpty()) return
    val layout = measurer.measure(text, TextStyle(fontSize = fontSize.sp, fontWeight = FontWeight.SemiBold))
    val fit = minOf(1f, maxWidthPx / layout.size.width.coerceAtLeast(1), maxHeightPx / layout.size.height.coerceAtLeast(1))
    val origin = point - Offset(layout.size.width / 2f, layout.size.height / 2f)
    if (fit == 1f) drawText(layout, color, origin)
    else scale(fit, pivot = point) { drawText(layout, color, origin) }
}

internal fun inkOn(color: Color): Color =
    if (color.luminance() > 0.179f) Color.Black else Color.White

@Composable
private fun rememberStringVibration(activeStrings: Set<Int>): () -> Float {
    val reduced = LocalReducedGraphicsEffects.current
    val phase = remember { Animatable(1f) }
    LaunchedEffect(activeStrings, reduced) {
        if (activeStrings.isEmpty() || reduced) {
            phase.snapTo(1f)
        } else {
            phase.snapTo(0f)
            phase.animateTo(1f, tween(150, easing = LinearEasing))
        }
    }
    return remember(phase) { { (sin(phase.value * 6 * PI) * (1 - phase.value)).toFloat() } }
}

private fun DrawScope.drawVibratingString(
    color: Color,
    from: Offset,
    to: Offset,
    thickness: Float,
    bend: Offset,
    scratchPath: Path
) {
    if (bend == Offset.Zero) {
        drawLine(color, from, to, thickness)
    } else {
        scratchPath.reset()
        scratchPath.moveTo(from.x, from.y)
        val control = (from + to) / 2f + bend
        scratchPath.quadraticTo(control.x, control.y, to.x, to.y)
        drawPath(scratchPath, color, style = Stroke(thickness))
    }
}

private fun DrawScope.noteMarker(
    tokens: FretLogicThemeTokens,
    text: TextMeasurer,
    center: Offset,
    radius: Float,
    role: ChordToneRole?,
    label: String,
    scratchPath: Path,
    open: Boolean = false,
    fontSize: Int = 12
) {
    val color = tokens.tone(role)
    val outline = if (tokens.isFretboardDark) Color.White else Color(0xFF4B1720)
    when {
        open -> {
            drawCircle(tokens.fretboardBg, radius, center)
            drawCircle(color, radius, center, style = Stroke(2.dp.toPx()))
        }
        role == ChordToneRole.TENSION || role == ChordToneRole.BASS_OVERRIDE -> {
            scratchPath.reset()
            scratchPath.moveTo(center.x, center.y - radius * 1.26f)
            scratchPath.lineTo(center.x + radius * 1.26f, center.y)
            scratchPath.lineTo(center.x, center.y + radius * 1.26f)
            scratchPath.lineTo(center.x - radius * 1.26f, center.y)
            scratchPath.close()
            drawPath(scratchPath, color)
        }
        else -> {
            drawCircle(color, radius, center)
            if (role == ChordToneRole.FIFTH) drawCircle(Color.Black.copy(alpha = 0.16f), radius * 0.78f, center)
        }
    }
    if (role == ChordToneRole.ROOT) {
        drawCircle(outline, radius + 2.dp.toPx(), center, style = Stroke(1.dp.toPx()))
        drawCircle(outline, radius + 4.dp.toPx(), center, style = Stroke(1.dp.toPx()))
    }
    centerText(text, label, center, if (open) tokens.boardText else inkOn(
        if (role == ChordToneRole.FIFTH) androidx.compose.ui.graphics.lerp(color, Color.Black, 0.16f) else color
    ), fontSize, maxWidthPx = radius * 1.87f, maxHeightPx = radius * 1.85f)
}

private fun ChordVoicing.label(string: StringState, mode: FretLabel): String {
    val pitch = string.midiNote?.let { PitchClass.of(it) } ?: return ""
    return when (mode) {
        FretLabel.FINGER -> string.finger?.code ?: if (string.absoluteFret == capo) "O" else ""
        FretLabel.NOTE -> PitchSpelling.spellForChord(chord, pitch).displayName()
        FretLabel.INTERVAL -> chord.quality.allIntervals()
            .firstOrNull { chord.root.pitchClass + it.semitones == pitch }?.label
            ?: PitchSpelling.intervalLabelFromSemitones(pitch - chord.root.pitchClass)
    }
}

@Composable
fun ChordDiagramCanvas(
    voicing: ChordVoicing,
    leftHanded: Boolean,
    labelMode: FretLabel,
    description: String,
    activeStrings: Set<Int>,
    onNote: (StringState) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalFretLogicTheme.current
    val text = rememberTextMeasurer()
    val callback = rememberUpdatedState(onNote)
    val vibration = rememberStringVibration(activeStrings)
    val scratchPath = remember { Path() }
    val count = voicing.tuning.stringCount
    val density = androidx.compose.ui.platform.LocalDensity.current
    val inset = with(density) { (if (voicing.baseDisplayFret > 1) 55.dp else 46.dp).toPx() }
    fun x(string: Int, width: Float): Float {
        if (count == 1) return width / 2
        val col = if (leftHanded) count - 1 - string else string
        return inset + (width - inset * 2) * col / (count - 1)
    }
    val actions = voicing.strings.filter { it.midiNote != null }.map { state ->
        val stringLabel = stringResource(R.string.ui_string_no, count - state.stringIndex)
        val fretLabel = stringResource(R.string.ui_fret_no, state.displayFret(voicing.capo) ?: 0)
        CustomAccessibilityAction("$stringLabel · $fretLabel") { callback.value(state); true }
    }
    Canvas(
        modifier.semantics { contentDescription = description; customActions = actions }
            .pointerInput(voicing, leftHanded, inset) {
                detectTapGestures { touch ->
                    voicing.strings.minByOrNull { abs(x(it.stringIndex, size.width.toFloat()) - touch.x) }
                        ?.takeIf { it.midiNote != null }?.let { callback.value(it) }
                }
            }
    ) {
        val top = 47.dp.toPx()
        val bottom = size.height - 37.dp.toPx()
        val rowHeight = (bottom - top) / voicing.fretRowCount
        val radius = minOf(15.dp.toPx(), (size.width - 2 * inset) / maxOf(count - 1, 1) * 0.29f, rowHeight * 0.33f)
        fun fretY(relative: Int) = top + (relative - voicing.baseDisplayFret + 0.5f) * rowHeight
        drawRect(tokens.fretboardBg)
        for (row in 0..voicing.fretRowCount) {
            val y = top + row * rowHeight
            val nut = row == 0 && voicing.baseDisplayFret == 1
            drawLine(if (nut) tokens.boardText else tokens.fretWireColor, Offset(inset, y),
                Offset(size.width - inset, y), if (nut) 4.dp.toPx() else 1.dp.toPx())
        }
        if (voicing.baseDisplayFret > 1) centerText(text, "${voicing.baseDisplayFret}fr",
            Offset(20.dp.toPx(), fretY(voicing.baseDisplayFret)), tokens.boardText, 11)
        for (string in 0 until count) {
            val sx = x(string, size.width)
            val thickness = (3.2f - 2.1f * string / maxOf(count - 1, 1)).dp.toPx()
            val active = string in activeStrings
            drawVibratingString(if (active) tokens.tone(ChordToneRole.FIFTH) else tokens.stringColor,
                Offset(sx, top), Offset(sx, bottom), thickness,
                if (active) Offset(5.dp.toPx() * vibration(), 0f) else Offset.Zero, scratchPath)
            val state = voicing.strings[string]
            centerText(text, PitchSpelling.canonicalMajorKeySpelling(PitchClass.of(voicing.tuning.openMidiNotes[string]))
                .displayName(), Offset(sx, bottom + 19.dp.toPx()), tokens.boardText, 11)
            val relative = state.displayFret(voicing.capo)
            if (active && relative != null) {
                val marker = Offset(sx, if (relative == 0) top - 24.dp.toPx() else fretY(relative))
                drawCircle(tokens.accentColor.copy(alpha = 0.24f), radius * 1.65f, marker)
                drawCircle(tokens.boardText, radius * 1.45f, marker, style = Stroke(1.5.dp.toPx()))
            }
            if (relative == null) {
                centerText(text, "X", Offset(sx, top - 24.dp.toPx()), tokens.tone(ChordToneRole.ROOT), 14)
            } else if (relative == 0) {
                noteMarker(tokens, text, Offset(sx, top - 24.dp.toPx()), radius, state.role, voicing.label(state, labelMode), scratchPath, true)
            }
        }
        voicing.barres.forEach { barre ->
            val from = x(barre.fromString, size.width)
            val to = x(barre.toString, size.width)
            val y = fretY(barre.absoluteFret - voicing.capo)
            val color = tokens.tone(voicing.strings[barre.fromString].role)
            drawRoundRect(color, Offset(minOf(from, to) - radius, y - radius),
                Size(abs(from - to) + radius * 2, radius * 2), CornerRadius(radius))
            centerText(text, barre.finger.code, Offset((from + to) / 2f, y), inkOn(color))
        }
        voicing.strings.forEach { state ->
            val fret = state.absoluteFret ?: return@forEach
            if (fret <= voicing.capo || voicing.barres.any {
                    it.absoluteFret == fret && state.stringIndex in it.fromString..it.toString
                }) return@forEach
            noteMarker(tokens, text, Offset(x(state.stringIndex, size.width), fretY(fret - voicing.capo)),
                radius, state.role, voicing.label(state, labelMode), scratchPath)
        }
    }
}

private val fretWidths = List(16) { fret ->
    if (fret == 0) 48 else (79 - 15 * ln((fret + 1).toDouble())).roundToInt().coerceAtLeast(40)
}
private val fretEdges = (listOf(0) + fretWidths.runningReduce(Int::plus))

@Composable
fun FullFretboardCanvas(
    voicing: ChordVoicing,
    leftHanded: Boolean,
    labelMode: FretLabel,
    scale: Set<PitchClass>,
    reverseSelection: Map<Int, Int>?,
    activeStrings: Set<Int>,
    description: String,
    onNote: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    heightLimit: androidx.compose.ui.unit.Dp? = null
) {
    val tokens = LocalFretLogicTheme.current
    val text = rememberTextMeasurer()
    val tuning = voicing.tuning
    val count = tuning.stringCount
    val scroll = rememberScrollState()
    val callback = rememberUpdatedState(onNote)
    val vibration = rememberStringVibration(activeStrings)
    val scratchPath = remember { Path() }
    val fretScale = if (compact) 0.48f else 1f
    val boardWidth = fretEdges.last().dp * fretScale
    val density = androidx.compose.ui.platform.LocalDensity.current
    val edges = remember(density, fretScale) { with(density) { fretEdges.map { it.dp.toPx() * fretScale } } }
    val margin = with(density) { (if (compact) 15.dp else 29.dp).toPx() }
    fun physicalX(x: Float) = if (leftHanded) edges.last() - x else x
    fun center(fret: Int) = physicalX((edges[fret] + edges[fret + 1]) / 2)
    fun stringY(string: Int, height: Float) = margin + (height - margin * 2) * (count - 1 - string + 0.5f) / count
    val activeFret = voicing.strings.mapNotNull { it.absoluteFret }.average().takeUnless { it.isNaN() } ?: 0.0
    LaunchedEffect(compact, activeFret, scroll.viewportSize) {
        if (compact && scroll.viewportSize > 0 && scroll.maxValue < Int.MAX_VALUE) {
            val at = center(activeFret.roundToInt().coerceIn(0, 15))
            val x = if (leftHanded) edges.last() - at else at
            scroll.scrollTo((x - scroll.viewportSize / 2f).roundToInt().coerceIn(0, scroll.maxValue))
        }
    }
    val cachedBoard = remember(tokens, text, tuning, leftHanded, edges, margin) {
        Modifier.drawWithCache {
            val bitmap = ImageBitmap(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1))
            CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(bitmap), size) {
                drawRect(tokens.fretboardBg)
                if (tokens.style == AppThemeStyle.CLASSIC_STUDIO) {
                    drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.045f),
                        Color.Transparent, Color.Black.copy(alpha = 0.12f))))
                }
                for (fret in 0..15) {
                    val boundary = physicalX(edges[fret + 1])
                    drawLine(if (fret == 0) tokens.boardText else tokens.fretWireColor,
                        Offset(boundary, margin), Offset(boundary, size.height - margin),
                        if (fret == 0) 4.dp.toPx() else 1.dp.toPx())
                    centerText(text, fret.toString(), Offset(center(fret), margin / 2), tokens.boardText, if (compact) 9 else 11)
                    if (fret in setOf(3, 5, 7, 9, 12, 15)) {
                        val y = size.height / 2
                        drawCircle(tokens.inlayDotColor, 5.dp.toPx(), Offset(center(fret), y - if (fret == 12) 26.dp.toPx() else 0f))
                        if (fret == 12) drawCircle(tokens.inlayDotColor, 5.dp.toPx(), Offset(center(fret), y + 26.dp.toPx()))
                    }
                }
                for (string in 0 until count) {
                    val y = stringY(string, size.height)
                    drawLine(tokens.stringColor, Offset(0f, y), Offset(size.width, y),
                        (3.2f - 2.1f * string / maxOf(count - 1, 1)).dp.toPx())
                }
            }
            onDrawBehind { drawImage(bitmap) }
        }
    }
    val capoLabel = stringResource(R.string.label_capo)
    Box(modifier.semantics { contentDescription = description }.horizontalScroll(scroll, reverseScrolling = leftHanded)) {
        val height = if (compact) (count * 16 + 30).dp else maxOf(284.dp, (count * 40 + 58).dp)
        Box(Modifier.width(boardWidth).height(heightLimit?.let { minOf(height, it) } ?: height).then(cachedBoard)) {
            Canvas(Modifier.fillMaxSize().pointerInput(tuning, edges, leftHanded, margin, voicing.capo) {
                detectTapGestures { point ->
                    val fret = fretWidths.indices.firstOrNull { physicalX(point.x) < edges[it + 1] } ?: 15
                    val string = (0 until count).minBy { abs(stringY(it, size.height.toFloat()) - point.y) }
                    if (fret >= voicing.capo) callback.value(string, fret)
                }
            }) {
                val capo = voicing.capo
                if (capo > 0) {
                    val x = physicalX(edges[capo + 1])
                    drawLine(Color(0xFFE6AF49), Offset(x, margin), Offset(x, size.height - margin), 7.dp.toPx())
                    centerText(text, "$capoLabel $capo", Offset(center(capo), size.height - margin / 2), tokens.boardText, 11)
                }
                for (string in 0 until count) {
                    val y = stringY(string, size.height)
                    val state = voicing.strings[string]
                    val selectedFret = if (reverseSelection != null) reverseSelection[string] else state.absoluteFret
                    if (string in activeStrings && selectedFret != null && selectedFret in capo..15) {
                        drawCircle(tokens.accentColor.copy(alpha = 0.28f), (if (compact) 10.dp else 19.dp).toPx(),
                            Offset(center(selectedFret), y))
                    }
                    if (string in activeStrings) drawVibratingString(
                        tokens.tone(ChordToneRole.FIFTH), Offset(0f, y), Offset(size.width, y),
                        2.dp.toPx(), Offset(0f, 5.dp.toPx() * vibration()), scratchPath
                    )
                    for (fret in capo..15) {
                        val pitch = PitchClass.of(tuning.openMidiNotes[string] + fret)
                        val at = Offset(center(fret), y)
                        if (selectedFret == fret) {
                            noteMarker(tokens, text, at, (if (compact) 6.dp else 12.dp).toPx(), if (reverseSelection == null) state.role else null,
                                if (reverseSelection == null) voicing.label(state, labelMode)
                                else PitchSpelling.canonicalMajorKeySpelling(pitch).displayName(), scratchPath, fret == capo,
                                fontSize = if (compact) 8 else 12)
                        } else if (pitch in scale) {
                            drawCircle(tokens.boardText.copy(alpha = 0.50f), 4.dp.toPx(), at, style = Stroke(1.dp.toPx()))
                        }
                    }
                }
            }
        }
    }
}
