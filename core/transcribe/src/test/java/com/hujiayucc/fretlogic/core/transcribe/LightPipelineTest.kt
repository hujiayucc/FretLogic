package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.transcribe.api.GridSubdivision
import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.mapping.ViterbiTabMapper
import com.hujiayucc.fretlogic.core.transcribe.postprocess.DefaultGuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.rhythm.DefaultRhythmQuantizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LightPipelineTest {

    private val cleaner = DefaultGuitarNoteCleaner()
    private val quantizer = DefaultRhythmQuantizer()
    private val mapper = ViterbiTabMapper()

    @Test
    fun cleanerSuppressesOctaveGhostAndEnforcesPolyphonyLimit() {
        val config = TranscriptionConfig()
        val raw = listOf(
            RawNoteEvent(midiPitch = 40, startTimeSec = 0.0, endTimeSec = 0.5, confidence = 0.90f),
            RawNoteEvent(midiPitch = 52, startTimeSec = 0.010, endTimeSec = 0.4, confidence = 0.40f),
            RawNoteEvent(midiPitch = 64, startTimeSec = 0.10, endTimeSec = 0.13, confidence = 0.80f),
            RawNoteEvent(midiPitch = 28, startTimeSec = 0.0, endTimeSec = 0.5, confidence = 0.95f)
        )

        val cleaned = cleaner.clean(raw, config)
        assertEquals(listOf(40), cleaned.map { it.midiPitch })
    }

    @Test
    fun harmonicWindowsPreserveBoundariesAndSkipSuppressedFundamentals() {
        val first = RawNoteEvent(41, 0.038, 0.50, 0.95f)
        val second = RawNoteEvent(41, 1.0, 1.32, 0.95f)
        val independent = RawNoteEvent(81, 0.01, 0.13, 0.50f)
        val afterSustain = RawNoteEvent(65, 0.51, 0.70, 0.32f)
        val beforeOnset = RawNoteEvent(53, 0.94, 1.12, 0.32f)
        val raw = listOf(
            second, first, independent, afterSustain, beforeOnset,
            RawNoteEvent(53, 0.0, 0.12, 0.38f), // Exactly 38 ms early. Must not suppress 81.
            RawNoteEvent(60, 0.50, 0.68, 0.32f), // Exactly at the end of the sustain.
            RawNoteEvent(77, 1.03, 1.20, 0.56f)
        )
        assertEquals(
            listOf(independent, first, afterSustain, beforeOnset, second),
            cleaner.clean(raw, TranscriptionConfig())
        )
    }

    @Test
    fun quantizerSplitsCrossBarSustainIntoTieAndMapsValidTablatureScore() {
        val config = TranscriptionConfig(
            tuningMidi = listOf(38, 45, 50, 55, 59, 64),
            capoFret = 2,
            manualBpm = 120f,
            subdivision = GridSubdivision.SIXTEENTH
        )
        val raw = listOf(
            RawNoteEvent(midiPitch = 40, startTimeSec = 1.5, endTimeSec = 2.5, confidence = 0.92f),
            RawNoteEvent(midiPitch = 66, startTimeSec = 1.75, endTimeSec = 2.0, confidence = 0.88f)
        )

        val cleaned = cleaner.clean(raw, config)
        val seq = quantizer.quantize(cleaned, 120f, config)
        val score = mapper.mapToTablatureScore(seq, config)

        assertEquals(2, score.measureCount)
        assertEquals(16, score.measureTicks)
        val measure2Notes = score.events.filter { it.measure == 2 }.flatMap { it.notes }
        assertTrue(measure2Notes.any { it.art == "TIE" })
        assertTrue(score.events.flatMap { it.notes }.all { it.stringNumber in 1..6 && it.fret in 0..20 })
    }
}
