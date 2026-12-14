package com.hujiayucc.fretlogic.transcribe

/** Keep sub-millisecond precision between polls. Player discontinuities explicitly re-anchor. */
internal class MediaClock {
    private var position = 0.0
    private var anchor = 0L
    private var running = false

    fun reset(ms: Long, now: Long, valid: Boolean = false) {
        position = ms.toDouble()
        anchor = now
        running = valid
    }

    fun read(playerMs: Long, now: Long, playing: Boolean, speed: Float): Long {
        if (!playing || !running) {
            reset(playerMs, now, playing)
        } else {
            position += (now - anchor).coerceAtLeast(0L) * speed.toDouble()
            anchor = now
        }
        return position.toLong()
    }
}
