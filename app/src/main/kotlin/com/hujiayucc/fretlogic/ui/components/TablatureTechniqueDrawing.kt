package com.hujiayucc.fretlogic.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique.*
import kotlin.math.PI
import kotlin.math.sin

internal fun tabContrast(foreground: Color, background: Color): Float {
    val a = foreground.luminance()
    val b = background.luminance()
    return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
}

internal fun tabAccent(primary: Color, ink: Color, board: Color): Color {
    for (step in 0..10) {
        val candidate = lerp(primary, ink, step / 10f)
        if (tabContrast(candidate, board) >= 4.5f) return candidate
    }
    return ink
}

/** Keep a constant wavelength. A short last cycle is clipped, never stretched. */
internal fun waveOffset(distance: Float, wavelength: Float, amplitude: Float): Float =
    (sin(distance * (2.0 * PI / wavelength)) * amplitude).toFloat()

internal fun DrawScope.drawTabTechniques(
    geometry: TabRowGeometry, gutter: Float, labels: Map<String, TextLayoutResult>, color: Color, board: Color
) = translate(left = gutter) {
    val dp = 1.dp.toPx()
    val stroke = Stroke(1.35f * dp, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val dash = Stroke(stroke.width, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f * dp, 3.2f * dp)))
    val path = Path()
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, dotted: Boolean = false) {
        drawLine(color, Offset(x1, y1), Offset(x2, y2), stroke.width, StrokeCap.Round,
            pathEffect = if (dotted) dash.pathEffect else null)
    }
    fun label(value: String, cx: Float, cy: Float) {
        if (value.isEmpty()) return
        val text = labels.getValue(value)
        val left = cx - text.size.width / 2f
        val top = cy - text.size.height / 2f
        drawRect(board, Offset(left - dp, top), Size(text.size.width + 2f * dp, text.size.height.toFloat()))
        drawText(text, color, Offset(left, top))
    }
    fun arrow(x: Float, y: Float, up: Boolean) {
        val base = y + (if (up) 4.3f else -4.3f) * dp
        path.reset()
        path.moveTo(x - 2.6f * dp, base)
        path.lineTo(x, y)
        path.lineTo(x + 2.6f * dp, base)
        drawPath(path, color, style = stroke)
    }
    for ((segment, y) in geometry.symbols) {
        val mark = segment.mark
        val art = mark.technique
        val left = segment.left
        val right = segment.right
        val mid = (left + right) / 2f
        val stringY = geometry.strings.getOrNull(mark.string - 1) ?: y
        when (mark.symbol) {
            TabSymbol.POINT -> label(mark.label, mid, y)
            TabSymbol.IN, TabSymbol.OUT, TabSymbol.LEGATO, TabSymbol.SLIDE, TabSymbol.ARC -> {
                if (mark.symbol != TabSymbol.ARC) {
                    val dy = (if (mark.rising) 3.8f else -3.8f) * dp
                    line(left, stringY + dy, right, stringY - dy)
                }
                if (mark.symbol == TabSymbol.ARC || mark.symbol == TabSymbol.LEGATO) {
                    val foot = stringY - (if (mark.symbol == TabSymbol.LEGATO) 6f else 2f) * dp
                    val start = if (segment.incoming) y else foot
                    val end = if (segment.outgoing) y else foot
                    val height = (start + end) / 2f - y
                    val control = y - height / 3f
                    path.reset()
                    path.moveTo(left, start)
                    path.cubicTo(left + (right - left) * 0.22f, control, right - (right - left) * 0.22f, control, right, end)
                    drawPath(path, color, style = stroke)
                    if (!segment.outgoing) label(mark.label, mid, y)
                }
            }
            TabSymbol.RANGE -> {
                val start = if (segment.incoming) left else {
                    val width = labels.getValue(mark.label).size.width
                    label(mark.label, left + width / 2f, y)
                    left + width + 3f * dp
                }
                if (right > start) line(start, y, right, y, dotted = true)
                if (!segment.outgoing) line(right, y - 3.4f * dp, right, y + 3.4f * dp)
            }
            TabSymbol.WAVE -> {
                val amplitude = (if (art == VIBRATO_WIDE) 3.2f else 1.8f) * dp
                val wavelength = 7f * dp
                path.reset()
                path.moveTo(left, y)
                var x = left
                while (x < right) {
                    x = minOf(right, x + wavelength / 12f)
                    path.lineTo(x, y + waveOffset(x - left, wavelength, amplitude))
                }
                drawPath(path, color, style = stroke)
            }
            TabSymbol.BEND -> {
                val pre = art == PREBEND || art == PREBEND_REL
                val release = art == BEND_UP_REL || art == PREBEND_REL
                val tip = if (release || art == BEND_HOLD_UP) right - 14f * dp else right - 4f * dp
                val apex = y + labels.getValue(mark.label).size.height / 2f
                val base = stringY - 2f * dp
                val root = left + dp
                val peakX = if (pre) root + 3f * dp else tip
                path.reset()
                path.moveTo(root, base)
                if (pre) path.lineTo(peakX, apex)
                else path.cubicTo(tip, base, tip, base - (base - apex) * 0.35f, tip, apex)
                drawPath(path, color, style = stroke)
                arrow(peakX, apex, true)
                label(mark.label, if (pre) left + (tip - left) / 2f else (left + tip) / 2f, y - 3f * dp)
                if (release) {
                    path.reset()
                    path.moveTo(peakX + 2f * dp, apex + 3f * dp)
                    path.cubicTo(right, apex + 6f * dp, right, base - 10f * dp, right, base)
                    drawPath(path, color, style = stroke)
                    arrow(right, base, false)
                } else if (art == BEND_HOLD_UP) {
                    line(peakX + 2f * dp, apex, right, apex, dotted = true)
                }
            }
        }
    }
}
