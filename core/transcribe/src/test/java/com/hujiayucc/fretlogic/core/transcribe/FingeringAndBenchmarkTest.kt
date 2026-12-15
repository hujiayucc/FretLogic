package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.theory.codec.ImportedScoreDocument
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.transcribe.api.AudioDecoder
import com.hujiayucc.fretlogic.core.transcribe.api.GridSubdivision
import com.hujiayucc.fretlogic.core.transcribe.api.NoteTranscriber
import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import com.hujiayucc.fretlogic.core.transcribe.api.RawTranscription
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionPipeline
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionEditHistory
import com.hujiayucc.fretlogic.core.transcribe.mapping.TranscriptionScoreRebaser
import com.hujiayucc.fretlogic.core.transcribe.inference.BasicPitchConstants
import com.hujiayucc.fretlogic.core.transcribe.inference.BasicPitchPostProcessor
import com.hujiayucc.fretlogic.core.transcribe.mapping.ViterbiTabMapper
import com.hujiayucc.fretlogic.core.transcribe.postprocess.DefaultGuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.rhythm.DefaultRhythmQuantizer
import com.hujiayucc.fretlogic.core.transcribe.rhythm.TapTempoTracker
import com.hujiayucc.fretlogic.core.transcribe.rhythm.WaveformEnvelopeExtractor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FingeringAndBenchmarkTest {

    private val cleaner = DefaultGuitarNoteCleaner()
    private val quantizer = DefaultRhythmQuantizer()
    private val mapper = ViterbiTabMapper()

    @Test
    fun recomputeLatencyUnder100MsOnThreeMinuteDraft() {
        val dummyDecoder = object : AudioDecoder {
            override suspend fun decodeToMono22050(
                uri: String,
                maxDurationSec: Double,
                clipStartSec: Double?,
                clipEndSec: Double?,
                onProgress: (Float) -> Unit
            ): FloatArray = FloatArray(0)
        }
        val dummyTranscriber = object : NoteTranscriber {
            override suspend fun transcribe(
                pcm22050: FloatArray,
                onsetThreshold: Float,
                frameThreshold: Float,
                minNoteDurationMs: Int,
                onProgress: (Float) -> Unit
            ): List<RawNoteEvent> = emptyList()
        }
        val pipeline = TranscriptionPipeline(
            decoder = dummyDecoder,
            transcriber = dummyTranscriber,
            cleaner = cleaner,
            quantizer = quantizer,
            tabMapper = mapper
        )

        // 180 seconds, 720 guitar notes (4 notes/sec arpeggio + bass)
        val pattern = intArrayOf(45, 52, 57, 60, 64, 60, 57, 52)
        val notes = List(720) { i ->
            val start = i * 0.25
            RawNoteEvent(
                midiPitch = pattern[i % pattern.size],
                startTimeSec = start,
                endTimeSec = start + 0.35,
                confidence = 0.85f
            )
        }
        val raw = RawTranscription(
            cacheId = "bench-180s",
            sourceUri = "file:///bench.wav",
            durationSec = 180.0,
            estimatedBpm = 120f,
            suggestedOffsetSec = 0.0,
            notes = notes
        )

        val baseConfig = TranscriptionConfig(
            tuningMidi = listOf(40, 45, 50, 55, 59, 64),
            capoFret = 0,
            manualBpm = 120f,
            subdivision = GridSubdivision.SIXTEENTH,
            detectChords = true
        )

        // Warm up JIT once
        val warm = pipeline.recomputeFromRaw(raw, baseConfig)
        assertTrue(warm.score.events.isNotEmpty())

        val history = TranscriptionEditHistory(config = baseConfig, score = warm.score, origins = warm.origins)
        val first = warm.origins.first()
        val edited = warm.score.withNoteAt(first.measure, first.tick, first.stringNumber, null).getOrThrow()
        TranscriptionScoreRebaser.merge(history, edited, history)
        val scenarios = listOf(
            "change_bpm" to baseConfig.copy(manualBpm = 132f),
            "change_offset" to baseConfig.copy(gridOffsetSec = 0.125),
            "change_dadgad_capo4" to baseConfig.copy(
                tuningMidi = listOf(38, 45, 50, 55, 57, 62),
                capoFret = 4
            )
        )

        for ((label, cfg) in scenarios) {
            val t0 = System.nanoTime()
            val result = pipeline.recomputeFromRaw(raw, cfg)
            val fresh = TranscriptionEditHistory(config = cfg, score = result.score, origins = result.origins)
            val merged = TranscriptionScoreRebaser.merge(history, edited, fresh)
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
            assertTrue(merged.history.removedSources.containsAll(first.ids))
            println("Recompute [$label] (180s/720 notes): ${"%.2f".format(elapsedMs)} ms, events=${result.score.events.size}")
            assertTrue(result.score.events.isNotEmpty(), "Expected non-empty score for $label")
            assertTrue(
                elapsedMs < 100.0,
                "Recompute [$label] exceeded 100ms budget: ${"%.2f".format(elapsedMs)}ms"
            )
        }
    }

    @Test
    fun fingeringRegressionDropDDadgadCapo2Capo4WithCrossBeatSustain() {
        data class Case(
            val name: String,
            val tuningMidi: List<Int>,
            val capo: Int,
            val rawNotes: List<RawNoteEvent>
        )

        val cases = listOf(
            Case(
                name = "DropD_Capo2",
                tuningMidi = listOf(38, 45, 50, 55, 59, 64),
                capo = 2,
                rawNotes = listOf(
                    // Cross-beat low bass sustain (MIDI 40 = D2 + capo 2 open) while upper voices move
                    RawNoteEvent(midiPitch = 40, startTimeSec = 0.0, endTimeSec = 1.75, confidence = 0.95f),
                    RawNoteEvent(midiPitch = 52, startTimeSec = 0.25, endTimeSec = 0.65, confidence = 0.90f),
                    RawNoteEvent(midiPitch = 57, startTimeSec = 0.50, endTimeSec = 0.95, confidence = 0.88f),
                    RawNoteEvent(midiPitch = 66, startTimeSec = 0.75, endTimeSec = 1.25, confidence = 0.91f),
                    RawNoteEvent(midiPitch = 61, startTimeSec = 1.00, endTimeSec = 1.50, confidence = 0.89f)
                )
            ),
            Case(
                name = "DADGAD_Capo0",
                tuningMidi = listOf(38, 45, 50, 55, 57, 62),
                capo = 0,
                rawNotes = listOf(
                    // Cross-beat low D2 sustain + DADGAD modal melody
                    RawNoteEvent(midiPitch = 38, startTimeSec = 0.0, endTimeSec = 2.0, confidence = 0.96f),
                    RawNoteEvent(midiPitch = 50, startTimeSec = 0.25, endTimeSec = 0.75, confidence = 0.90f),
                    RawNoteEvent(midiPitch = 57, startTimeSec = 0.50, endTimeSec = 1.00, confidence = 0.92f),
                    RawNoteEvent(midiPitch = 62, startTimeSec = 0.75, endTimeSec = 1.50, confidence = 0.91f),
                    RawNoteEvent(midiPitch = 64, startTimeSec = 1.25, endTimeSec = 1.75, confidence = 0.89f)
                )
            ),
            Case(
                name = "Standard_Capo4",
                tuningMidi = listOf(40, 45, 50, 55, 59, 64),
                capo = 4,
                rawNotes = listOf(
                    // Cross-beat bass G#2 (44 = E2 + capo 4) + E-shape chord notes above capo 4
                    RawNoteEvent(midiPitch = 44, startTimeSec = 0.0, endTimeSec = 1.80, confidence = 0.95f),
                    RawNoteEvent(midiPitch = 51, startTimeSec = 0.25, endTimeSec = 0.75, confidence = 0.90f),
                    RawNoteEvent(midiPitch = 56, startTimeSec = 0.50, endTimeSec = 1.00, confidence = 0.90f),
                    RawNoteEvent(midiPitch = 63, startTimeSec = 0.75, endTimeSec = 1.25, confidence = 0.90f),
                    RawNoteEvent(midiPitch = 68, startTimeSec = 1.00, endTimeSec = 1.60, confidence = 0.92f)
                )
            )
        )

        for (c in cases) {
            val cfg = TranscriptionConfig(
                tuningMidi = c.tuningMidi,
                capoFret = c.capo,
                maxFret = 22,
                manualBpm = 120f,
                subdivision = GridSubdivision.SIXTEENTH
            )
            val cleaned = cleaner.clean(c.rawNotes, cfg)
            val expectedPitches = cleaned.mapTo(hashSetOf()) { it.midiPitch }
            val seq = quantizer.quantize(cleaned, 120f, cfg)
            val score = mapper.mapToTablatureScore(seq, cfg)

            assertTrue(score.events.isNotEmpty(), "Score empty for ${c.name}")
            val maxWrittenFret = cfg.maxFret - cfg.capoFret
            val seenPitches = hashSetOf<Int>()

            for (ev in score.events) {
                val usedStrings = hashSetOf<Int>()
                for (n in ev.notes) {
                    assertTrue(
                        n.stringNumber in 1..c.tuningMidi.size,
                        "Invalid string ${n.stringNumber} in ${c.name}"
                    )
                    assertTrue(
                        n.fret in 0..maxWrittenFret,
                        "Out-of-range written fret ${n.fret} (max=$maxWrittenFret) in ${c.name}"
                    )
                    assertTrue(
                        usedStrings.add(n.stringNumber),
                        "Same-string conflict on string ${n.stringNumber} at M${ev.measure}:${ev.startTick} in ${c.name}"
                    )
                    val sIdx = c.tuningMidi.size - n.stringNumber
                    val soundingMidi = c.tuningMidi[sIdx] + c.capo + n.fret
                    assertTrue(
                        soundingMidi in expectedPitches,
                        "Sounding MIDI $soundingMidi not in expected $expectedPitches for ${c.name}"
                    )
                    seenPitches += soundingMidi
                }
            }
            assertEquals(expectedPitches, seenPitches, "Missing pitches in mapped TAB for ${c.name}")
        }
    }

    @Test
    fun tapTempoTrackerComputesBpmAndResetsAfterGap() {
        val tracker = TapTempoTracker()
        assertNull(tracker.tap(1000L))
        assertEquals(120, tracker.tap(1500L))
        assertEquals(120, tracker.tap(2000L))
        assertEquals(120, tracker.tap(2500L))

        // Gap > 2500ms resets history
        assertNull(tracker.tap(6000L))
        assertEquals(100, tracker.tap(6600L))

        // Clamp upper bound (240 BPM)
        tracker.reset()
        assertNull(tracker.tap(10_000L))
        assertEquals(240, tracker.tap(10_200L))
    }

    @Test
    fun waveformEnvelopeExtractorNormalizesPeaksAndSynthesizesFallback() {
        val sr = 22050
        val pcm = FloatArray(sr * 4)
        // Impulse at 0.5s with amplitude 0.25 and at 1.5s with amplitude 0.50
        pcm[(sr * 0.5).toInt()] = 0.25f
        pcm[(sr * 1.5).toInt()] = -0.50f

        val peaks = WaveformEnvelopeExtractor.extractIntroPeaks(pcm, sampleRate = sr, maxDurationSec = 4.0, binSec = 0.01)
        assertEquals(400, peaks.size)
        assertEquals(0.5f, peaks[50], 0.02f)
        assertEquals(1.0f, peaks[150], 0.02f)
        assertEquals(0.0f, peaks[0], 1e-4f)

        val fallback = WaveformEnvelopeExtractor.synthesizePeaksFromNotes(
            listOf(
                RawNoteEvent(midiPitch = 60, startTimeSec = 0.20, endTimeSec = 0.40, confidence = 0.9f),
                RawNoteEvent(midiPitch = 64, startTimeSec = 1.00, endTimeSec = 1.20, confidence = 0.45f)
            ),
            maxDurationSec = 4.0,
            binSec = 0.01
        )
        assertEquals(400, fallback.size)
        assertTrue(fallback[20] > 0.9f)
        assertTrue(fallback[100] > 0.4f)
    }

    @Test
    fun highPositionFingeringDoesNotApplyLowPositionOpenStringBonus() {
        // High position passage around 12-15th fret containing G3 (MIDI 55, open 3rd string)
        // followed by A4 (69, 1st string 5th or 2nd string 10th or 3rd string 14th) and C5 (72)
        val cfg = TranscriptionConfig(
            tuningMidi = listOf(40, 45, 50, 55, 59, 64),
            capoFret = 0,
            manualBpm = 120f
        )
        val raw = listOf(
            RawNoteEvent(midiPitch = 76, startTimeSec = 0.00, endTimeSec = 0.20, confidence = 0.9f), // E5 -> fret 12 on str 1
            RawNoteEvent(midiPitch = 64, startTimeSec = 0.25, endTimeSec = 0.45, confidence = 0.9f), // E4 -> str 3 fret 9 or str 4 fret 14 vs open str 1
            RawNoteEvent(midiPitch = 76, startTimeSec = 0.50, endTimeSec = 0.70, confidence = 0.9f)  // E5 -> fret 12 on str 1
        )
        val seq = quantizer.quantize(cleaner.clean(raw, cfg), 120f, cfg)
        val score = mapper.mapToTablatureScore(seq, cfg)
        val middleNote = score.events.first { it.startTick == 2 }.notes.single()
        assertTrue(
            middleNote.fret >= 5,
            "Expected high-position E4 between two fret-12 E5s to stay fretted near high position, got string=${middleNote.stringNumber} fret=${middleNote.fret}"
        )
    }

    @Test
    fun extractPitchBendCentsTracksSubSemitoneOffset() {
        val midi = 64 // E4
        val centerBin = (midi - BasicPitchConstants.MIDI_OFFSET) * BasicPitchConstants.CONTOURS_BINS_PER_SEMITONE + 1
        val contours = Array(10) { FloatArray(BasicPitchConstants.N_FREQ_BINS_CONTOURS) }
        for (t in 2 until 8) {
            // Put peak +1.5 bins (~+50 cents) above centerBin
            contours[t][centerBin + 1] = 0.5f
            contours[t][centerBin + 2] = 0.5f
        }
        val bends = BasicPitchPostProcessor.extractPitchBendCents(contours, midi, 2, 8)
        assertEquals(6, bends.size)
        assertTrue(bends.all { it in 40f..60f }, "Expected ~+50 cents bend, got $bends")
    }

    @Test
    fun eighthTimeSignaturesWithTripletGridRoundTripAndRemainEditable() {
        for (num in listOf(3, 5, 6, 7, 9)) {
            val cfg = TranscriptionConfig(
                tuningMidi = listOf(40, 45, 50, 55, 59, 64),
                capoFret = 0,
                manualBpm = 120f,
                timeSignatureNum = num,
                timeSignatureDen = 8,
                subdivision = GridSubdivision.TRIPLET_EIGHTH
            )
            val raw = listOf(
                RawNoteEvent(midiPitch = 52, startTimeSec = 0.0, endTimeSec = 0.5, confidence = 0.9f),
                RawNoteEvent(midiPitch = 55, startTimeSec = 0.6, endTimeSec = 1.2, confidence = 0.9f)
            )
            val seq = quantizer.quantize(cleaner.clean(raw, cfg), 120f, cfg)
            assertEquals(0, (num * 4 * seq.ticksPerBeat) % 8, "measureTicks must divide evenly for $num/8")
            val score = mapper.mapToTablatureScore(seq, cfg)
            val encoded = ScoreDocumentCodec.encodeTablature(
                tab = score,
                tuningId = "standard",
                openMidiNotes = cfg.tuningMidi,
                capo = 0,
                bpm = score.bpm
            )
            val decoded = ScoreDocumentCodec.decode(encoded).getOrThrow() as ImportedScoreDocument.Tablature
            assertEquals(score, decoded.score, "Codec round-trip failed for $num/8 + TRIPLET_EIGHTH")
            // The cell editor labels every grid position. In 6/8 each notated beat is 1.5 ticks.
            val labels = (0 until score.measureTicks).map(decoded.score::beatPositionLabel)
            assertEquals("1", labels.first())
            if (num == 6) {
                assertEquals("1.667", labels[1])
                assertEquals("3", labels[3])
                assertEquals(listOf(0, 2, 3, 5, 6, 8), decoded.score.beatStartTicks())
                assertEquals(8, decoded.score.lastSelectableBeatTick())
            }
        }
    }
}
