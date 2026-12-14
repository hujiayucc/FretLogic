package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.transcribe.MediaClock
import kotlin.test.*

class MediaClockTest {
    @Test fun fractionalSpeedsAccumulateAcrossUnevenPolls() {
        for (speed in listOf(.5f, .7f, .75f, .875f, 1f)) {
            val clock = MediaClock()
            clock.reset(500, 0, true)
            var elapsed = 0L
            repeat(30000) {
                elapsed += 17 + it % 7
                val ms = clock.read(500, elapsed, true, speed)
                assertTrue(kotlin.math.abs(500 + elapsed * speed.toDouble() - ms) <= 1.0)
            }
            assertEquals(98L, clock.read(98, elapsed, false, speed))
            assertEquals(105L, clock.read(105, elapsed + 1, true, speed))
            clock.reset(34, elapsed + 2, true)
            assertTrue(clock.read(0, elapsed + 102, true, .7f) in 103L..104L)
        }
    }
}
