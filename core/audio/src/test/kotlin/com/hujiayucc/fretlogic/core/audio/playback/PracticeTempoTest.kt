package com.hujiayucc.fretlogic.core.audio.playback

import kotlin.test.*

class PracticeTempoTest {
    @Test fun requestIsAppliedAtWrapThenFollowsRepeatSchedule() {
        val session = PracticeSession(PracticeConfig(1, 2, 80, 100, repeats = 2, step = 5))
        session.wrap()
        assertTrue(session.nextTempo(85))
        assertTrue(session.nextTempo(90))
        assertEquals(80, session.bpm)
        assertFalse(session.nextTempo(101))
        session.wrap()
        assertEquals(90, session.bpm)
        session.interrupted()
        session.wrap()
        assertEquals(2, session.completed)
        session.wrap()
        assertEquals(90, session.bpm)
        session.wrap()
        assertEquals(95, session.bpm)
        repeat(10) { session.wrap() }
        assertEquals(100, session.bpm)
    }
}
