package com.hujiayucc.fretlogic.core.theory

import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationDuration
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotation
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationPitch
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationRest
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationTuplet
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NumberedNotationTest {
    @Test
    fun pitchUsesTonicAsDoAndTracksOctaves() {
        assertEquals(NumberedNotationPitch(1, "", 0), NumberedNotation.pitch(48, 0, ScaleMode.MAJOR))
        assertEquals(NumberedNotationPitch(1, "", 1), NumberedNotation.pitch(60, 0, ScaleMode.MAJOR))
        assertEquals(NumberedNotationPitch(7, "", 0), NumberedNotation.pitch(59, 0, ScaleMode.MAJOR))
        assertEquals(NumberedNotationPitch(3, "", -1), NumberedNotation.pitch(40, 0, ScaleMode.MAJOR))
    }

    @Test
    fun pitchUsesChromaticAccidentalsAndEachScaleMode() {
        assertEquals(NumberedNotationPitch(1, "♯", 1), NumberedNotation.pitch(61, 0, ScaleMode.MAJOR))
        assertEquals(NumberedNotationPitch(2, "♭", 1), NumberedNotation.pitch(61, 0, ScaleMode.MAJOR, preferFlats = true))
        assertEquals(NumberedNotationPitch(1, "", 1), NumberedNotation.pitch(69, 9, ScaleMode.NATURAL_MINOR))
        assertEquals(NumberedNotationPitch(3, "", 1), NumberedNotation.pitch(72, 9, ScaleMode.HARMONIC_MINOR))
        assertEquals(NumberedNotationPitch(3, "", 1), NumberedNotation.pitch(63, 0, ScaleMode.DORIAN))
        assertEquals(NumberedNotationPitch(2, "", 1), NumberedNotation.pitch(64, 2, ScaleMode.DORIAN))
        assertEquals(NumberedNotationPitch(1, "♭", 1),
            NumberedNotation.pitch(59, 0, ScaleMode.NATURAL_MINOR, preferFlats = true))
        assertEquals(NumberedNotationPitch(1, "♭", 2),
            NumberedNotation.pitch(71, 0, ScaleMode.NATURAL_MINOR, preferFlats = true))
    }

    @Test
    fun durationMapsStandardValuesDotsAndExactFractions() {
        assertEquals(0, NumberedNotation.duration(4, 4).underlines)
        assertEquals(1, NumberedNotation.duration(2, 4).underlines)
        assertEquals(2, NumberedNotation.duration(1, 4).underlines)
        assertEquals(1, NumberedNotation.duration(8, 4).augmentationLines)
        assertEquals(3, NumberedNotation.duration(16, 4).augmentationLines)
        assertEquals(7, NumberedNotation.duration(32, 4).augmentationLines)
        assertEquals(1, NumberedNotation.duration(6, 4).dots)
        assertEquals(NumberedNotationDuration(augmentationLines = 2), NumberedNotation.duration(12, 4))
        assertEquals(NumberedNotationDuration(augmentationLines = 5), NumberedNotation.duration(24, 4))
        assertEquals(2, NumberedNotation.duration(7, 4).dots)
        assertEquals(1, NumberedNotation.duration(7, 8).underlines)
        assertEquals(2, NumberedNotation.duration(7, 8).dots)
        assertEquals("1/12", NumberedNotation.duration(1, 3).fraction)
    }

    @Test
    fun contiguousTripletsUseOrdinaryWrittenValuesAndAGroupNumber() {
        assertEquals(
            listOf(NumberedNotationTuplet(0, 8, 3, NumberedNotationDuration(underlines = 1))),
            NumberedNotation.tuplets(mapOf(0 to 4, 4 to 4, 8 to 4), ticksPerBeat = 12)
        )
        assertEquals(emptyList(),
            NumberedNotation.tuplets(mapOf(0 to 4, 4 to 4, 9 to 4), ticksPerBeat = 12))
        assertEquals(listOf(NumberedNotationRest(0, 4), NumberedNotationRest(4, 4), NumberedNotationRest(8, 4)),
            NumberedNotation.writtenRests(emptyList(), measureTicks = 12, ticksPerBeat = 4))
        assertEquals(listOf(NumberedNotationRest(0, 4), NumberedNotationRest(4, 4),
            NumberedNotationRest(8, 4), NumberedNotationRest(12, 4)),
            NumberedNotation.writtenRests(emptyList(), measureTicks = 16, ticksPerBeat = 4))
        assertEquals(listOf(NumberedNotationRest(0, 4), NumberedNotationRest(4, 1)),
            NumberedNotation.writtenRests(emptyList(), measureTicks = 5, ticksPerBeat = 4))
        assertEquals(listOf(NumberedNotationRest(2, 2), NumberedNotationRest(4, 4),
            NumberedNotationRest(8, 4), NumberedNotationRest(12, 4)),
            NumberedNotation.writtenRests(
                listOf(TablatureScoreEvent(1, 0, 2, "PICK", listOf(TablatureNoteEvent(1, 0)))),
                measureTicks = 16,
                ticksPerBeat = 4
            ))
        assertEquals(
            listOf(NumberedNotationRest(3, 3), NumberedNotationRest(6, 6), NumberedNotationRest(12, 6),
                NumberedNotationRest(18, 6), NumberedNotationRest(24, 6), NumberedNotationRest(30, 6)),
            NumberedNotation.writtenRests(
                listOf(TablatureScoreEvent(1, 0, 3, "PICK", listOf(TablatureNoteEvent(1, 0)))),
                measureTicks = 36,
                ticksPerBeat = 12,
                ticksPerMeterBeat = 6
            )
        )
    }

    @Test
    fun contiguousSextupletsAreRecognizedBeforeTripletPrefixes() {
        val notes = (0..5).associate { it * 2 to 2 }

        assertEquals(
            listOf(NumberedNotationTuplet(0, 10, 6, NumberedNotationDuration(underlines = 2))),
            NumberedNotation.tuplets(notes, ticksPerBeat = 12)
        )
    }

    @Test
    fun restsCoverLeadingGapsInternalGapsAndTrailingGaps() {
        val events = listOf(
            TablatureScoreEvent(1, 2, 3, "PICK", listOf(TablatureNoteEvent(1, 0, durationTicks = 1))),
            TablatureScoreEvent(1, 6, 2, "PICK", listOf(TablatureNoteEvent(2, 2)))
        )

        assertEquals(
            listOf(NumberedNotationRest(0, 2), NumberedNotationRest(3, 3), NumberedNotationRest(8, 2)),
            NumberedNotation.rests(events, measureTicks = 10)
        )
        assertEquals(listOf(NumberedNotationRest(0, 10)), NumberedNotation.rests(emptyList(), measureTicks = 10))
    }

    @Test
    fun writtenRestsAvoidLongAugmentationLinesAndRepresentTripletGridExactly() {
        val twoTwoRest = NumberedNotation.writtenRests(
            emptyList(), measureTicks = 16, ticksPerBeat = 4, ticksPerMeterBeat = 8
        )
        assertEquals(listOf(NumberedNotationRest(0, 4), NumberedNotationRest(4, 4),
            NumberedNotationRest(8, 4), NumberedNotationRest(12, 4)), twoTwoRest)

        val tripletGridRest = NumberedNotation.writtenRests(
            listOf(TablatureScoreEvent(1, 0, 4, "PICK", listOf(TablatureNoteEvent(1, 0)))),
            measureTicks = 12,
            ticksPerBeat = 12
        )
        assertEquals(listOf(
            NumberedNotationRest(4, 8, NumberedNotationDuration(), tupletCount = 3)
        ), tripletGridRest)
        assertTrue(tripletGridRest.all { rest ->
            val glyph = rest.writtenDuration ?: NumberedNotation.duration(rest.durationTicks, ticksPerBeat = 12)
            glyph.fraction == null && glyph.augmentationLines == 0
        })
        assertEquals(8, tripletGridRest.sumOf(NumberedNotationRest::durationTicks))
    }

    @Test
    fun writtenRestsUseCumulativeRoundedBoundariesForFractionalMeterBeats() {
        val rests = NumberedNotation.writtenRests(
            emptyList(),
            measureTicks = 6,
            ticksPerBeat = 3,
            ticksPerMeterBeat = 0,
            ticksPerMeterBeatNumerator = 12,
            ticksPerMeterBeatDenominator = 8
        )

        assertEquals(listOf(
            NumberedNotationRest(0, 2, NumberedNotationDuration(), tupletCount = 3),
            NumberedNotationRest(2, 1, NumberedNotationDuration(underlines = 1), tupletCount = 3),
            NumberedNotationRest(3, 2, NumberedNotationDuration(), tupletCount = 3),
            NumberedNotationRest(5, 1, NumberedNotationDuration(underlines = 1), tupletCount = 3)
        ), rests)
        assertEquals(6, rests.sumOf(NumberedNotationRest::durationTicks))
    }

    @Test
    fun writtenRestsAvoidFractionGlyphsAcrossSupportedBeatResolutions() {
        for (ticksPerBeat in 1..16) {
            for (restTicks in 1..ticksPerBeat) {
                val events = if (restTicks == ticksPerBeat) emptyList() else listOf(
                    TablatureScoreEvent(
                        1, restTicks, ticksPerBeat - restTicks, "PICK", listOf(TablatureNoteEvent(1, 0))
                    )
                )
                val rests = NumberedNotation.writtenRests(events, ticksPerBeat, ticksPerBeat)

                assertEquals(restTicks, rests.sumOf(NumberedNotationRest::durationTicks))
                assertTrue(rests.all { rest ->
                    val glyph = rest.writtenDuration ?: NumberedNotation.duration(rest.durationTicks, ticksPerBeat)
                    glyph.fraction == null && glyph.augmentationLines == 0
                }, "Unexpected fractional rest for $restTicks ticks at resolution $ticksPerBeat")
            }
        }
    }
}
