package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.transcribe.api.NoteOrigin
import com.hujiayucc.fretlogic.core.transcribe.api.PlayingStyle
import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.mapping.ViterbiTabMapper
import com.hujiayucc.fretlogic.core.transcribe.postprocess.DefaultGuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.postprocess.ReferenceGuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.rhythm.DefaultRhythmQuantizer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.math.nextDown
import kotlin.math.nextUp
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Data class equality alone canonicalizes different NaN payloads.
internal fun assertSameEvents(expected: List<RawNoteEvent>, actual: List<RawNoteEvent>, context: String) {
    assertEquals(expected.size, actual.size, context)
    for (i in expected.indices) {
        val a = expected[i]
        val b = actual[i]
        check(
            a == b && a.startTimeSec.toRawBits() == b.startTimeSec.toRawBits() &&
                a.endTimeSec.toRawBits() == b.endTimeSec.toRawBits() &&
                a.confidence.toRawBits() == b.confidence.toRawBits() &&
                a.onsetStrength.toRawBits() == b.onsetStrength.toRawBits() &&
                a.pitchBendCents.indices.all { a.pitchBendCents[it].toRawBits() == b.pitchBendCents[it].toRawBits() }
        ) { "$context event $i differs (including raw bits): expected $a, got $b" }
    }
}

class NoteCleanerDifferentialTest {
    private val reference = ReferenceGuitarNoteCleaner()
    private val cleaner = DefaultGuitarNoteCleaner()
    private val standard = TranscriptionConfig()
    private val tunings = listOf(
        standard.tuningMidi, listOf(38, 45, 50, 55, 59, 64), listOf(40, 40, 52),
        listOf(45), listOf(64, 59, 55, 50, 45, 40)
    )

    private fun compare(
        notes: List<RawNoteEvent>,
        config: TranscriptionConfig = standard,
        context: String = "clean"
    ): List<RawNoteEvent> {
        val snapshot = notes.map { it.copy(sourceIds = it.sourceIds.toList(), pitchBendCents = it.pitchBendCents.toList()) }
        val expected = reference.clean(snapshot, config)
        val actual = cleaner.clean(notes, config)
        assertSameEvents(expected, actual, context)
        assertSameEvents(expected, cleaner.clean(notes, config), "$context repeat")
        assertSameEvents(snapshot, notes, "$context input")
        return actual
    }

    @Test
    fun strictSustainBoundariesKeepTheOriginalAdditionOrder() {
        // At 0.1 the algebraically rearranged subtraction would pass the 50 ms test.
        assertTrue((0.1 + 0.05) - 0.1 > 0.05)
        for (start in listOf(0.0, 0.1, -1.0, 3600.0)) {
            val activation = start + 0.05
            val end = start + 0.5
            val sustain = RawNoteEvent(46, start, end, 0.55f)
            for (boundary in listOf(activation, end)) {
                for (time in listOf(boundary.nextDown(), boundary, boundary.nextUp())) {
                    val query = RawNoteEvent(45, time, time + 0.1, 0.31f)
                    val result = compare(listOf(query, sustain), context = "start=$start time=$time")
                    assertEquals(time <= activation || time >= end, query in result)
                }
            }
        }
    }

    @Test
    fun samePitchCannotMaskEvenWithTwoLongSustains() {
        val first = RawNoteEvent(45, 0.0, 5.0, 0.8f)
        val next = first.copy(startTimeSec = 0.1, endTimeSec = 4.0)
        val weak = RawNoteEvent(45, 0.5, 0.7, 0.3f, sourceIds = listOf(17))
        val other = RawNoteEvent(43, 0.2, 0.6, 0.6f)
        for (end in listOf(0.5, 0.6, 5.0, 6.0)) {
            val result = compare(listOf(weak, next, other.copy(endTimeSec = end), first))
            // A surviving weak fragment is merged into 'next'.
            assertEquals(end == 0.5, result.any { 17 in it.sourceIds })
        }
    }

    @Test
    fun maximaCanChangePitchAndShorterSustainsMustNotReplaceThem() {
        val result = compare(
            listOf(
                RawNoteEvent(45, 0.0, 1.2, 0.8f),
                RawNoteEvent(50, 0.1, 0.8, 0.8f),
                RawNoteEvent(50, 0.2, 2.0, 0.8f),
                RawNoteEvent(50, 0.3, 0.5, 0.8f),
                RawNoteEvent(50, 0.9, 1.1, 0.3f, sourceIds = listOf(1)),
                RawNoteEvent(50, 1.4, 1.6, 0.3f, sourceIds = listOf(2)),
                RawNoteEvent(45, 1.5, 1.7, 0.3f, sourceIds = listOf(3))
            )
        )
        assertEquals(listOf(2), result.flatMap { it.sourceIds })
    }

    @Test
    fun suppressedHarmonicCannotMaskALaterOpenString() {
        val query = RawNoteEvent(45, 0.5, 0.7, 0.32f)
        val base = RawNoteEvent(41, 0.0, 0.12, 0.95f)
        val ghost = RawNoteEvent(53, 0.01, 1.2, 0.56f)
        assertEquals(listOf(base, query), compare(listOf(ghost, query, base)))
    }

    @Test
    fun confidenceAndOnsetThresholds() {
        val strengths = listOf(-1f, 0f, Float.NaN, 0.1f, 0.38f.nextDown(), 0.38f, 0.38f.nextUp(), 0.9f)
        val confidences = listOf(0.38f, 0.45f).flatMap { listOf(it.nextDown(), it, it.nextUp()) }
        for (style in PlayingStyle.entries) {
            val config = standard.copy(playingStyle = style)
            for (confidence in listOf(0.55f.nextDown(), 0.55f, 0.55f.nextUp())) {
                val sustain = RawNoteEvent(48, 0.0, 1.0, confidence)
                for (level in confidences) for (strength in strengths) for (anchored in listOf(true, false)) {
                    val query = RawNoteEvent(45, 0.2, 0.4, level, onsetStrength = strength, isOnsetAnchored = anchored)
                    compare(listOf(sustain, query), config, "$style sustain=$confidence query=$query")
                }
            }
        }
    }

    @Test
    fun openStringsFollowTuningAndCapo() {
        for (tuning in tunings) for (capo in listOf(0, 1, 5, 11)) for (style in PlayingStyle.entries) {
            val config = TranscriptionConfig(tuningMidi = tuning, capoFret = capo, playingStyle = style)
            val pitch = tuning.min() + capo
            val sustain = RawNoteEvent(pitch + 1, 0.0, 0.9, 0.8f)
            val weak = RawNoteEvent(pitch, 0.2, 0.3, 0.3f)
            assertEquals(listOf(sustain), compare(listOf(weak, sustain), config, "$tuning $capo $style"))
        }
    }

    @Test
    fun strictMergeGapsAcrossStyles() {
        // Ending at zero isolates each representable gap from subtraction rounding.
        val head = RawNoteEvent(46, -0.25, 0.0, 0.8f)
        for (style in PlayingStyle.entries) for (anchored in listOf(false, true)) {
            for (threshold in listOf(0.045, 0.060, 0.220)) {
                for (gap in listOf(threshold.nextDown(), threshold, threshold.nextUp())) {
                    val tail = RawNoteEvent(46, gap, gap + 0.2, 0.4f, isOnsetAnchored = anchored)
                    compare(listOf(tail, head), standard.copy(playingStyle = style), "$style $anchored $gap")
                }
            }
        }
    }

    @Test
    fun longChainPreservesDuplicateIdsAndHeadFields() {
        val notes = List(1025) { i ->
            RawNoteEvent(48, i * 0.1, i * 0.1 + 0.2, if (i == 700) 0.95f else 0.6f,
                pitchBendCents = listOf(i.toFloat()), isOnsetAnchored = false, sourceIds = listOf(i, i))
        }
        val merged = compare(notes.reversed()).single()
        assertEquals(notes.first().copy(
            endTimeSec = notes.last().endTimeSec,
            confidence = 0.95f,
            sourceIds = notes.flatMap { it.sourceIds }
        ), merged)
    }

    @Test
    fun equalStartsAndStrongRetriggersKeepSeparateIdBuffers() {
        val ids = mutableListOf(3, 3)
        val head = RawNoteEvent(48, 0.0, 1.0, 0.7f, sourceIds = ids)
        val tail = head.copy(confidence = 0.4f, sourceIds = listOf(4))
        val result = compare(listOf(head, tail, head, tail.copy(sourceIds = listOf(5))))
        ids.add(9)
        assertEquals(listOf(listOf(3, 3, 4), listOf(3, 3, 5)), result.map { it.sourceIds })
    }

    @Test
    fun nonFiniteValuesAndSignedZero() {
        val bends = listOf(-0f, Float.fromBits(0x7fc01234))
        val note = RawNoteEvent(46, -0.0, 1.0, 0.8f, bends, Float.fromBits(0x7fc04321))
        compare(listOf(
            note.copy(startTimeSec = 0.0), note, note.copy(startTimeSec = Double.NaN),
            note.copy(midiPitch = 47, startTimeSec = Double.NEGATIVE_INFINITY, endTimeSec = Double.POSITIVE_INFINITY),
            RawNoteEvent(45, 1.2, 1.4, 0.32f), note.copy(confidence = Float.NaN)
        ))
    }

    @Test
    fun emptyAndFilteredInputs() {
        compare(emptyList())
        compare(listOf(RawNoteEvent(3, 0.0, 1.0, 0.9f), RawNoteEvent(45, 0.0, 0.01, 0.8f)))
        compare(listOf(RawNoteEvent(44, 0.0, 0.2, 0.35f)), standard.copy(cleanerMinConfidence = 0.8f))
    }

    @Test
    fun polyphonyKeepsExtremesStableTiesAndLookahead() {
        val chord = (40..49).map { RawNoteEvent(it, 0.0, 0.5, 0.8f) }
        assertEquals(listOf(40, 41, 42, 43, 44, 49), compare(chord.reversed()).map { it.midiPitch })
        assertEquals(listOf(40, 49), compare(chord, standard.copy(tuningMidi = listOf(40))).map { it.midiPitch })
        val lookahead = chord.mapIndexed { i, n -> n.copy(
            startTimeSec = when (i) {
                0 -> 0.0
                9 -> 0.015.nextUp()
                else -> 0.015
            },
            endTimeSec = if (i == 0) 0.015 else 0.5
        ) }
        compare(lookahead, standard.copy(minNoteDurationMs = 0))
    }

    @Test
    fun seededRandomStreams() {
        repeat(6000) { seed ->
            val rng = Random(seed)
            val config = TranscriptionConfig(
                tuningMidi = tunings.random(rng), capoFret = rng.nextInt(12), maxFret = rng.nextInt(12, 25),
                minNoteDurationMs = rng.nextInt(0, 101), playingStyle = PlayingStyle.entries.random(rng),
                cleanerMinConfidence = if (seed % 5 == 0) rng.nextFloat() else 0f
            )
            val notes = List(rng.nextInt(1, 81)) { id ->
                val open = config.tuningMidi.random(rng) + config.capoFret
                val pitch = if (rng.nextBoolean()) open else rng.nextInt(34, 90)
                val start = rng.nextInt(100) * if (seed % 2 == 0) 0.005 else 0.05
                RawNoteEvent(
                    pitch, start, start + rng.nextInt(1, 150) * 0.01,
                    if (id % 3 == 0) 0.32f else rng.nextFloat(),
                    pitchBendCents = listOf(rng.nextFloat(), -0f),
                    onsetStrength = if (rng.nextBoolean()) rng.nextFloat() else 0f,
                    isOnsetAnchored = rng.nextBoolean(), sourceIds = listOf(id, id % 5)
                )
            }
            compare(notes, config, "seed=$seed")
        }
    }

    @Test
    fun archivedEventsPreserveQuantizationAndTabOrigins() {
        val quantizer = DefaultRhythmQuantizer()
        val mapper = ViterbiTabMapper()
        val cases = GoldenSampleFixtures.allCases()
        assertTrue(cases.isNotEmpty())
        for (case in cases) {
            val file = File("src/test/resources/golden/${case.id}.golden.json")
            val events = Json.parseToJsonElement(file.readText()).jsonObject.getValue("notes")
            val notes = Json.decodeFromJsonElement<List<RawNoteEvent>>(events)
                .mapIndexed { i, note -> note.copy(sourceIds = listOf(i)) }
            assertTrue(notes.isNotEmpty())
            for (style in PlayingStyle.entries) {
                val config = TranscriptionConfig(
                    tuningMidi = case.tuning.openMidiNotes, capoFret = case.capo, playingStyle = style, manualBpm = 120f
                )
                val context = "${case.id} $style"
                val cleaned = compare(notes, config, context)
                val expected = quantizer.quantize(reference.clean(notes, config), 120f, config)
                val actual = quantizer.quantize(cleaned, 120f, config)
                assertEquals(expected, actual, context)
                val before = mutableListOf<NoteOrigin>()
                val after = mutableListOf<NoteOrigin>()
                assertEquals(
                    mapper.mapWithOrigins(expected, config, before::add),
                    mapper.mapWithOrigins(actual, config, after::add),
                    context
                )
                assertEquals(before, after, context)
            }
        }
    }
}
