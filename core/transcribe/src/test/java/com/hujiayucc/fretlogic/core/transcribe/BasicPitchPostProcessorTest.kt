package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.transcribe.inference.BasicPitchConstants
import com.hujiayucc.fretlogic.core.transcribe.inference.BasicPitchPostProcessor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BasicPitchPostProcessorTest {

    @Test
    fun unwrapOutputDiscardsHalfOverlapAtWindowBoundaries() {
        val w1 = Array(BasicPitchConstants.ANNOT_N_FRAMES) { f ->
            FloatArray(BasicPitchConstants.N_FREQ_BINS_NOTES) { if (f in 15..156) 0.8f else 0.1f }
        }
        val w2 = Array(BasicPitchConstants.ANNOT_N_FRAMES) { f ->
            FloatArray(BasicPitchConstants.N_FREQ_BINS_NOTES) { if (f in 15..156) 0.9f else 0.2f }
        }
        val stitched = BasicPitchPostProcessor.unwrapOutput(listOf(w1, w2), 284 * 256)
        assertEquals(284, stitched.size)
        assertEquals(0.8f, stitched[0][0])
        assertEquals(0.8f, stitched[141][0])
        assertEquals(0.9f, stitched[142][0])
        assertEquals(0.9f, stitched[283][0])
    }

    @Test
    fun decodeNotesCapturesOnsetNoteAndMelodiaSustainNote() {
        val nFrames = 80
        val frames = Array(nFrames) { FloatArray(BasicPitchConstants.N_FREQ_BINS_NOTES) }
        val onsets = Array(nFrames) { FloatArray(BasicPitchConstants.N_FREQ_BINS_NOTES) }

        onsets[10][19] = 0.85f
        for (t in 10 until 30) frames[t][19] = 0.75f
        for (t in 40 until 60) frames[t][43] = 0.65f

        val decoded = BasicPitchPostProcessor.decodeNotes(
            frames = frames,
            onsets = onsets,
            onsetThreshold = 0.50f,
            frameThreshold = 0.30f,
            minNoteDurationMs = 60,
            energyToleranceFrames = 2
        )

        assertEquals(listOf(40, 64), decoded.map { it.midiPitch })
        assertTrue(decoded[0].endTimeSec > decoded[0].startTimeSec + 0.20)
        assertTrue(decoded[1].endTimeSec > decoded[1].startTimeSec + 0.20)
    }
}
