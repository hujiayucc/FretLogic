package com.hujiayucc.fretlogic.ui.components

import kotlin.math.abs

internal fun PrintedMeasure.hitTick(
    stringIndex: Int, fit: Float, localX: Float, timelineX: Float, noteHitHalfWidth: Float, measureTicks: Int
): Pair<Int, Boolean> {
    val bar = this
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
    val mappedTick = mapContentXToTick(timelineX, bar.width, bar.displayTicks, measureTicks)
    val tickIndex = visibleNote?.startTick ?: nearbyColumnTick ?: mappedTick
    return tickIndex to (nearbyColumnTick != null)
}

internal fun validInlineFret(value: String, maximumFret: Int): Boolean =
    value == "X" || value == "×" || (value.length in 1..2 && value.all { it in '0'..'9' } &&
        value.toInt() in 0..maximumFret)
