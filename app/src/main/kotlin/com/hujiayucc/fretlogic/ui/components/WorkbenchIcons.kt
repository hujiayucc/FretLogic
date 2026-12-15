package com.hujiayucc.fretlogic.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Original 24-unit paths. A filled detail distinguishes the active tool without relying on colour. */
internal enum class WorkbenchIcon(val outline: String, val detail: String = "") {
    Chords("M4 4H20V20H4ZM4 9H20M4 14H20M9 4V20M15 4V20", "M6 9a3 3 0 1 0 6 0a3 3 0 1 0 -6 0M12 14a3 3 0 1 0 6 0a3 3 0 1 0 -6 0"),
    Harmony("M12 2A10 10 0 1 0 12 22A10 10 0 1 0 12 2M12 7A5 5 0 1 0 12 17A5 5 0 1 0 12 7M12 2V7M12 17V22M3.34 7L7.67 9.5M16.33 14.5L20.66 17M3.34 17L7.67 14.5M16.33 9.5L20.66 7", "M12 2A10 10 0 0 1 20.66 7L16.33 9.5A5 5 0 0 0 12 7Z"),
    Swap("M3 7H21L16 2M21 17H3L8 22", "M21 7L16 2V7ZM3 17L8 22V17Z"),
    Progression("M2 5H22M2 12H22M2 19H22M3 5V19M9 5V19M15 5V19M21 5V19", "M9 5H15V19H9Z"),
    Score("M5 2H15L20 7V22H5ZM15 2V7H20M13 16V10L16 11", "M13 16a2.3 2 0 1 1 -4.6 0a2.3 2 0 1 1 4.6 0"),
    Perform("M4 3H20L22 14H2ZM8 7H16M7 10H17M12 14V21M7 22L12 19L17 22"),
    Edit("M4 16L16 4L20 8L8 20L3 21ZM13 7L17 11"),
    Play("M6 4L20 12L6 20Z"),
    Stop("M5 5H19V19H5Z"),
    Pause("M6 4H9V20H6ZM15 4H18V20H15Z"),
    Previous("M19 5L12 12L19 19M11 5L4 12L11 19"),
    Next("M5 5L12 12L5 19M13 5L20 12L13 19"),
    Settings("M9 2H15L15.5 5L18 6.5L21 6L23 10L20.5 12L21 15L22 17L18 20L15.5 18.5L14 22H10L8.5 18.5L6 20L2 17L3.5 14L3.5 12L1 10L3 6L6 6.5L8.5 5ZM12 8.5A3.5 3.5 0 1 0 12 15.5A3.5 3.5 0 1 0 12 8.5"),
    Heart("M12 21L3.8 12.8C-2 6.5 6 0 12 6C18 0 26 6.5 20.2 12.8Z"),
    Audio("M3 10V14M7.5 6V18M12 2V22M16.5 8V16M21 10V14"),
    Export("M4 14V20H20V14M12 15V3M7 8L12 3L17 8"),
    Undo("M9 5L3 11L9 17M3 11H13Q21 11 21 19"),
    Redo("M15 5L21 11L15 17M21 11H11Q3 11 3 19"),
    More("M5 12h.1M12 12h.1M19 12h.1"),
    Back("M15 5L8 12L15 19"),
    Forward("M9 5L16 12L9 19"),
    Up("M5 15L12 8L19 15"),
    Down("M5 9L12 16L19 9"),
    Close("M6 6L18 18M6 18L18 6"),
    Focus("M3 9V3H9M15 3H21V9M21 15V21H15M9 21H3V15"),
    Restore("M9 3V9H3M15 3V9H21M3 15H9V21M15 21V15H21"),
    Locate("M12 2V6M12 18V22M2 12H6M18 12H22M12 5A7 7 0 1 0 12 19A7 7 0 1 0 12 5M12 11V13"),
    Check("M4 12L10 18L20 6"),
    Minus("M5 12H19"),
    Plus("M5 12H19M12 5V19"),
    Info("M12 2A10 10 0 1 0 12 22A10 10 0 1 0 12 2ZM12 7V7.4M10.5 11H12V17M10.5 17H13.5"),
    ToneRoot("M12 2A10 10 0 1 0 12 22A10 10 0 1 0 12 2Z", "M12 6A6 6 0 1 0 12 18A6 6 0 1 0 12 6Z"),
    Tone("M12 5A7 7 0 1 0 12 19A7 7 0 1 0 12 5Z"),
    ToneTension("M12 2L22 12L12 22L2 12Z"),
    Copy("M8 8H20V21H8ZM4 16H3V3H15V4"),
}

@Composable
internal fun WorkbenchGlyph(icon: WorkbenchIcon, modifier: Modifier = Modifier, active: Boolean = false) {
    val path = remember(icon) { PathParser().parsePathString(icon.outline).toPath() }
    val detail = remember(icon) { icon.detail.takeIf { it.isNotEmpty() }?.let { PathParser().parsePathString(it).toPath() } }
    val color = LocalContentColor.current
    Canvas(modifier.size(24.dp)) {
        val width = when (icon) {
            WorkbenchIcon.More -> 3.5f
            else -> if (active) 2f else 1.7f
        }
        val line = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
        scale(size.minDimension / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(path, color, style = line)
            if (active && detail == null) drawPath(path, color)
            if (detail != null) {
                if (active) drawPath(detail, color)
                else drawPath(detail, color, style = line)
            }
        }
    }
}

@Composable
internal fun WorkbenchIconButton(
    icon: WorkbenchIcon, label: String, modifier: Modifier = Modifier, enabled: Boolean = true,
    filled: Boolean = false, onClick: () -> Unit
) {
    IconButton(onClick, modifier.semantics { contentDescription = label }, enabled = enabled) {
        WorkbenchGlyph(icon, active = filled)
    }
}
