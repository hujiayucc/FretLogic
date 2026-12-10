package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.transcribe.RecomputeRequestGeneration
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecomputeRequestGenerationTest {
    @Test
    fun onlyLatestOutOfOrderRequestCanCommit() {
        val generation = RecomputeRequestGeneration()
        val slowerRequest = generation.begin()
        val fasterRequest = generation.begin()

        assertTrue(generation.isCurrent(fasterRequest))
        assertFalse(generation.isCurrent(slowerRequest))
    }

    @Test
    fun invalidationRejectsResultAfterDraftReplacementOrEditing() {
        val generation = RecomputeRequestGeneration()
        val request = generation.begin()

        generation.invalidate()

        assertFalse(generation.isCurrent(request))
    }
}
