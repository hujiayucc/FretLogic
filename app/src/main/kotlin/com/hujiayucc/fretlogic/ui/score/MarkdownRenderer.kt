package com.hujiayucc.fretlogic.ui.score

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

internal fun materialOnSurfaceContrast(colorScheme: ColorScheme): Float {
    fun Color.luminance(): Double {
        fun channel(value: Float): Double {
            val normalized = value.toDouble()
            return if (normalized <= 0.04045) normalized / 12.92 else Math.pow((normalized + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(red) + 0.7152 * channel(green) + 0.0722 * channel(blue)
    }
    val foreground = colorScheme.onSurface.luminance()
    val background = colorScheme.surface.luminance()
    return ((maxOf(foreground, background) + 0.05) / (minOf(foreground, background) + 0.05)).toFloat()
}

@Composable
internal fun MarkdownDocument(blocks: List<MarkdownBlock>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEachIndexed { index, block ->
            key(index, block) { MarkdownBlockView(block) }
        }
    }
}

@Composable
internal fun MarkdownBlockView(block: MarkdownBlock) {
    val colors = MaterialTheme.colorScheme
    when (block) {
        is MarkdownBlock.Heading -> {
            val style = when (block.level) {
                1 -> MaterialTheme.typography.headlineSmall
                2 -> MaterialTheme.typography.titleLarge
                3 -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.titleSmall
            }
            Text(annotated(block.spans, colors.surfaceVariant), style = style, color = colors.onSurface)
        }
        is MarkdownBlock.Paragraph -> Text(
            annotated(block.spans, colors.surfaceVariant),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurface
        )
        is MarkdownBlock.Code -> {
            SelectionContainer {
                Text(
                    block.content.ifEmpty { " " },
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .background(colors.surfaceVariant, RoundedCornerShape(6.dp)).padding(8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
        is MarkdownBlock.ListBlock -> Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            block.items.forEachIndexed { itemIndex, item ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Text(
                        if (block.ordered) "${itemIndex + 1}." else "•",
                        modifier = Modifier.width(22.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        item.blocks.forEach { MarkdownBlockView(it) }
                    }
                }
            }
        }
        is MarkdownBlock.Quote -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.width(3.dp).heightIn(min = 18.dp).background(colors.outlineVariant, RoundedCornerShape(2.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                block.blocks.forEach { MarkdownBlockView(it) }
            }
        }
        MarkdownBlock.Rule -> Box(
            Modifier.fillMaxWidth().padding(vertical = 3.dp).height(1.dp).background(colors.outlineVariant)
        )
        is MarkdownBlock.Table -> {
            val rows = listOf(block.headings) + block.rows
            Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                rows.forEachIndexed { rowIndex, cells ->
                    Row(Modifier.fillMaxWidth().background(if (rowIndex == 0) colors.surfaceVariant else Color.Transparent)) {
                        cells.forEach { cell ->
                            Text(
                                annotated(cell, colors.surfaceVariant),
                                modifier = Modifier.width(120.dp).padding(horizontal = 6.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurface,
                                fontWeight = if (rowIndex == 0) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun annotated(spans: List<MarkdownSpan>, codeBackground: Color): AnnotatedString = AnnotatedString.Builder().apply {
    spans.forEach { span ->
        val style = SpanStyle(
            fontWeight = if (span.style.bold) FontWeight.Bold else FontWeight.Normal,
            fontStyle = if (span.style.italic) FontStyle.Italic else FontStyle.Normal,
            textDecoration = if (span.style.strike) TextDecoration.LineThrough else TextDecoration.None,
            fontFamily = if (span.style.code) FontFamily.Monospace else FontFamily.Default,
            background = if (span.style.code) codeBackground else Color.Transparent
        )
        pushStyle(style)
        append(span.text)
        pop()
    }
}.toAnnotatedString()
