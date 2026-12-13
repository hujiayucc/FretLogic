package com.hujiayucc.fretlogic.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTabRhythm(
    bar: PrintedMeasure, barLeft: Float, fit: Float, bottom: Float, rhythmStemEnd: Float, noteHeight: Float,
    score: TablatureScore, notationMode: TablatureNotationMode, ink: Color, text: androidx.compose.ui.text.TextMeasurer
) {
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
                color = ink,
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
            color = ink,
            start = Offset(x, if (event.notes.any { it.stringNumber == 6 }) bottom + noteHeight / 2f + 1.dp.toPx() else bottom),
            end = Offset(x, rhythmStemEnd),
            strokeWidth = 1.5.dp.toPx()
        )
        for (level in beamedLevels[eventIndex] until flagCounts[eventIndex]) {
            val flagY = rhythmStemEnd + level * 3.dp.toPx()
            drawLine(
                color = ink,
                start = Offset(x, flagY),
                end = Offset(x + 5.dp.toPx(), flagY - 5.dp.toPx()),
                strokeWidth = 1.5.dp.toPx()
            )
        }
        if (notationMode == TablatureNotationMode.RHYTHM) {
            val value = eventRhythmLabel(event, score.ticksPerBeat)
            centerText(text, value, Offset(x, rhythmStemEnd + 10.dp.toPx() + noteHeight / 2f), ink, 10)
        }
    }
}
