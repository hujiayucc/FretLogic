package com.hujiayucc.fretlogic.core.transcribe.rhythm

import kotlin.math.roundToInt

class TapTempoTracker(
    private val resetGapMs: Long = 2_500L,
    private val minIntervalMs: Long = 150L,
    private val maxSamples: Int = 8
) {
    private val timestamps = ArrayDeque<Long>()

    fun tap(nowMs: Long): Int? {
        val last = timestamps.lastOrNull()
        if (last != null) {
            val delta = nowMs - last
            if (delta < minIntervalMs) {
                return currentBpm()
            }
            if (delta > resetGapMs) {
                timestamps.clear()
            }
        }
        timestamps.addLast(nowMs)
        while (timestamps.size > maxSamples) {
            timestamps.removeFirst()
        }
        return currentBpm()
    }

    fun reset() {
        timestamps.clear()
    }

    private fun currentBpm(): Int? {
        if (timestamps.size < 2) return null
        val intervals = LongArray(timestamps.size - 1) { i ->
            timestamps[i + 1] - timestamps[i]
        }
        intervals.sort()
        val medianMs = if (intervals.size % 2 == 1) {
            intervals[intervals.size / 2].toDouble()
        } else {
            (intervals[intervals.size / 2 - 1] + intervals[intervals.size / 2]) / 2.0
        }
        if (medianMs <= 0.0) return null
        return (60_000.0 / medianMs).roundToInt().coerceIn(40, 240)
    }
}
