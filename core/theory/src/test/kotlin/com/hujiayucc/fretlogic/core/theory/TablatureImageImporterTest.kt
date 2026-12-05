package com.hujiayucc.fretlogic.core.theory

import com.hujiayucc.fretlogic.core.theory.codec.TablatureChordHint
import com.hujiayucc.fretlogic.core.theory.codec.TablatureImageImporter
import com.hujiayucc.fretlogic.core.theory.codec.TablatureMeasureHint
import com.hujiayucc.fretlogic.core.theory.codec.TablatureOcrToken
import com.hujiayucc.fretlogic.core.theory.codec.TablatureStaffSystem
import com.hujiayucc.fretlogic.core.theory.codec.TablatureStemHint
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechniqueHint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TablatureImageImporterTest {
    @Test
    fun mapsFretNumbersToStringRowsAndMeasureTime() {
        val staff = TablatureStaffSystem(
            stringLineY = listOf(100f, 110f, 120f, 130f, 140f, 150f),
            measureBoundariesX = listOf(0f, 100f, 200f)
        )
        val tokens = listOf(
            TablatureOcrToken("2", 19f, 118f, 25f, 122f),
            TablatureOcrToken("H", 20f, 118f, 24f, 122f),
            TablatureOcrToken("12-4", 119f, 148f, 159f, 152f),
            TablatureOcrToken("verse 3", 30f, 200f, 70f, 208f)
        )

        val result = TablatureImageImporter.parse(tokens, listOf(staff), bpm = 72).getOrThrow()
        val notes = result.score.events.flatMap { event ->
            event.notes.map { event.measure to it }
        }

        assertEquals(2, result.score.measureCount)
        assertEquals(72, result.score.bpm)
        assertEquals(3, notes.size)
        assertEquals(3, notes[0].second.stringNumber)
        assertEquals(2, notes[0].second.fret)
        assertEquals("HAMMER", notes[0].second.art)
        assertEquals(1, notes[0].first)
        assertEquals(6, notes[1].second.stringNumber)
        assertEquals(12, notes[1].second.fret)
        assertEquals(2, notes[1].first)
        assertEquals(6, notes[2].second.stringNumber)
        assertEquals(4, notes[2].second.fret)
        assertEquals(2, notes[2].first)
        assertTrue(result.score.events.all { it.durationTicks > 0 })
        assertEquals(
            listOf(16, 16),
            result.score.events.groupBy { it.measure }.toSortedMap().values.map { measure ->
                measure.sumOf { it.durationTicks }
            }
        )
    }

    @Test
    fun keepsPrintedSystemBreaksThroughEditingAndPageMerge() {
        val top = TablatureStaffSystem((0..5).map { 100f + 10f * it }, listOf(0f, 100f, 200f))
        val bottom = TablatureStaffSystem((0..5).map { 200f + 10f * it }, listOf(0f, 120f))
        val note = TablatureOcrToken("3", 10f, 98f, 16f, 102f)
        val page = TablatureImageImporter.parse(listOf(note), listOf(top, bottom)).getOrThrow()
        assertEquals(listOf(2, 3), page.score.systemEndMeasures)
        val merged = TablatureImageImporter.mergePages(listOf(page, page)).getOrThrow().score
        val edited = merged.withEditedEvents(merged.events).getOrThrow()
        assertEquals(listOf(2, 3, 5, 6), edited.systemEndMeasures)
    }

    @Test
    fun rejectsTextWithoutFretNumbersOnTheStaff() {
        val staff = TablatureStaffSystem(
            stringLineY = listOf(100f, 110f, 120f, 130f, 140f, 150f),
            measureBoundariesX = listOf(0f, 100f)
        )

        assertTrue(
            TablatureImageImporter.parse(
                listOf(TablatureOcrToken("TAB", 20f, 118f, 50f, 122f)),
                listOf(staff)
            ).isFailure
        )
    }

    @Test
    fun convertsSixEightToThreeQuarterNoteBeatsPerMeasure() {
        val staff = TablatureStaffSystem(
            stringLineY = listOf(100f, 110f, 120f, 130f, 140f, 150f),
            measureBoundariesX = listOf(0f, 100f)
        )

        val result = TablatureImageImporter.parse(
            tokens = listOf(TablatureOcrToken("5", 15f, 98f, 20f, 102f)),
            systems = listOf(staff),
            timeSignatureNumerator = 6,
            beatUnit = 8
        ).getOrThrow()

        assertEquals(3f, result.score.beatsPerBar)
        assertEquals(12, result.score.measureTicks)
        assertEquals(12, result.score.events.sumOf { it.durationTicks })
    }

    @Test
    fun editedOnsetsRegenerateRestsAndRejectTwoNotesOnTheSameString() {
        val staff = TablatureStaffSystem(
            stringLineY = listOf(100f, 110f, 120f, 130f, 140f, 150f),
            measureBoundariesX = listOf(0f, 100f)
        )
        val score = TablatureImageImporter.parse(
            listOf(
                TablatureOcrToken("5", 10f, 98f, 14f, 102f),
                TablatureOcrToken("7", 14f, 98f, 18f, 102f)
            ), listOf(staff)
        ).getOrThrow().score
        val (first, second) = score.events.filter { it.notes.isNotEmpty() }
        assertTrue(first.startTick < second.startTick)

        val edited = score.withEditedEvents(listOf(first.copy(startTick = 8), second.copy(startTick = 12))).getOrThrow()
        assertEquals(listOf(0, 8, 12), edited.events.map { it.startTick })
        assertEquals(listOf(8, 4, 4), edited.events.map { it.durationTicks })
        assertTrue(score.withEditedEvents(listOf(first, second.copy(startTick = first.startTick))).isFailure)
    }

    @Test
    fun rhythmicHintsAssignOpeningRestTripletsAndArticulations() {
        val staff = TablatureStaffSystem(
            stringLineY = listOf(100f, 110f, 120f, 130f, 140f, 150f),
            measureBoundariesX = listOf(0f, 400f)
        )
        val tokens = listOf(
            TablatureOcrToken("9", 60f, 138f, 70f, 142f),
            TablatureOcrToken("7", 100f, 128f, 110f, 132f),
            TablatureOcrToken("9", 140f, 128f, 150f, 132f),
            TablatureOcrToken("11", 180f, 128f, 195f, 132f),
            TablatureOcrToken("9", 220f, 118f, 230f, 122f),
            TablatureOcrToken("10", 260f, 108f, 275f, 112f),
            TablatureOcrToken("11", 260f, 118f, 275f, 122f),
            TablatureOcrToken("9", 310f, 108f, 320f, 112f),
            TablatureOcrToken("9", 310f, 118f, 320f, 122f),
            TablatureOcrToken("/", 48f, 138f, 56f, 142f),
            TablatureOcrToken("sl.", 160f, 80f, 175f, 90f)
        )
        val hints = listOf(
            com.hujiayucc.fretlogic.core.theory.codec.TablatureMeasureHint(
                measure = 1,
                openingRestBeats = 0.25f,
                stems = listOf(
                    com.hujiayucc.fretlogic.core.theory.codec.TablatureStemHint(65f, 0.25f),
                    com.hujiayucc.fretlogic.core.theory.codec.TablatureStemHint(105f, 0.25f),
                    com.hujiayucc.fretlogic.core.theory.codec.TablatureStemHint(145f, 0.25f),
                    com.hujiayucc.fretlogic.core.theory.codec.TablatureStemHint(187f, 0.25f),
                    com.hujiayucc.fretlogic.core.theory.codec.TablatureStemHint(225f, 0.25f),
                    com.hujiayucc.fretlogic.core.theory.codec.TablatureStemHint(267f, 0.50f),
                    com.hujiayucc.fretlogic.core.theory.codec.TablatureStemHint(315f, 2.00f)
                )
            )
        )
        val score = TablatureImageImporter.parse(
            tokens = tokens,
            systems = listOf(staff),
            bpm = 72,
            ticksPerBeat = 8,
            measureHints = hints
        ).getOrThrow().score

        val sounding = score.events.filter { it.notes.isNotEmpty() }
        assertEquals(listOf(2, 4, 6, 8, 10, 12, 16), sounding.map { it.startTick })
        assertEquals(listOf(2, 2, 2, 2, 2, 4, 16), sounding.map { it.durationTicks })
        assertEquals("SLIDE_IN", sounding[0].notes.single().art)
        assertEquals("SLIDE", sounding[3].notes.single().art)
        assertEquals(2, sounding[5].notes.size)
        assertEquals(2, sounding[6].notes.size)
    }

    @Test
    fun graphicalSlurArcsDeadNotesDashedSpansAndBendTipReconciliationResolveWithoutOcrLetters() {
        val staff = TablatureStaffSystem(
            stringLineY = listOf(100f, 112f, 124f, 136f, 148f, 160f),
            measureBoundariesX = listOf(0f, 520f)
        )
        val tokens = listOf(
            // Ascending 5 -> 7 with NO 'H' text (resolved via SLUR_ARC)
            TablatureOcrToken("5", 40f, 122f, 50f, 126f),
            TablatureOcrToken("7", 80f, 122f, 90f, 126f),
            // Descending 9 -> 7 with NO 'P' text (resolved via SLUR_ARC)
            TablatureOcrToken("9", 130f, 122f, 140f, 126f),
            TablatureOcrToken("7", 170f, 122f, 180f, 126f),
            // Dead note cross 'X'
            TablatureOcrToken("X", 220f, 134f, 232f, 138f),
            // Palm mute span label + 2 notes covered by SPAN_DASH
            TablatureOcrToken("PM", 265f, 70f, 285f, 82f),
            TablatureOcrToken("2", 270f, 146f, 280f, 150f),
            TablatureOcrToken("2", 315f, 146f, 325f, 150f),
            // Wide BEND_HOLD_UP starting at 370 (fret 14) with displaced 'full' at tip x=435 near next note 455 (fret 12)
            TablatureOcrToken("14", 365f, 98f, 380f, 102f),
            TablatureOcrToken("full", 425f, 65f, 445f, 78f),
            TablatureOcrToken("12", 450f, 98f, 465f, 102f)
        )
        val techniqueHints = listOf(
            com.hujiayucc.fretlogic.core.theory.codec.TablatureTechniqueHint(1, 45f, "SLUR_ARC", stringNumber = 3, spanEndX = 85f),
            com.hujiayucc.fretlogic.core.theory.codec.TablatureTechniqueHint(1, 135f, "SLUR_ARC", stringNumber = 3, spanEndX = 175f),
            com.hujiayucc.fretlogic.core.theory.codec.TablatureTechniqueHint(1, 290f, "SPAN_DASH", spanEndX = 330f),
            com.hujiayucc.fretlogic.core.theory.codec.TablatureTechniqueHint(1, 372f, "BEND_HOLD_UP", spanEndX = 435f)
        )
        val score = TablatureImageImporter.parse(
            tokens = tokens,
            systems = listOf(staff),
            bpm = 100,
            ticksPerBeat = 8,
            techniqueHints = techniqueHints
        ).getOrThrow().score

        val sounding = score.events.filter { it.notes.isNotEmpty() }.map { it.notes.single() }
        assertEquals(9, sounding.size)
        assertEquals("HAMMER", sounding[1].art)
        assertEquals("PULL", sounding[3].art)
        assertEquals("DEAD_NOTE", sounding[4].art)
        assertEquals(0, sounding[4].fret)
        assertEquals("PALM_MUTE", sounding[5].art)
        assertEquals("PALM_MUTE", sounding[6].art)
        // Wide bend curve reconciles displaced 'full' back to fret 14 rather than stealing fret 12
        assertEquals("BEND_HOLD_UP", sounding.first { it.fret == 14 }.art)
        assertEquals("PICK", sounding.last().art)
    }

    @Test
    fun confirmedRestMeasuresPropagateAcrossParseAndMergePages() {
        val sys = TablatureStaffSystem(
            stringLineY = listOf(100f, 112f, 124f, 136f, 148f, 160f),
            measureBoundariesX = listOf(50f, 250f, 450f)
        )
        val p1 = TablatureImageImporter.parse(
            tokens = listOf(TablatureOcrToken("5", 100f, 110f, 112f, 114f)),
            systems = listOf(sys),
            bpm = 84,
            ticksPerBeat = 8,
            measureHints = listOf(com.hujiayucc.fretlogic.core.theory.codec.TablatureMeasureHint(measure = 2, isConfirmedRest = true))
        ).getOrThrow()
        assertEquals(setOf(2), p1.confirmedRestMeasures)

        val p2 = TablatureImageImporter.parse(
            tokens = listOf(TablatureOcrToken("7", 300f, 110f, 312f, 114f)),
            systems = listOf(sys),
            bpm = 84,
            ticksPerBeat = 8,
            measureHints = listOf(com.hujiayucc.fretlogic.core.theory.codec.TablatureMeasureHint(measure = 1, isConfirmedRest = true))
        ).getOrThrow()
        assertEquals(setOf(1), p2.confirmedRestMeasures)

        val merged = TablatureImageImporter.mergePages(listOf(p1, p2)).getOrThrow()
        assertEquals(setOf(2, 3), merged.confirmedRestMeasures)
    }

    @Test
    fun mapsChordDiagramsAcrossCrossesRollsRestsAndHarmonicSpans() {
        val staff = TablatureStaffSystem(
            stringLineY = listOf(100f, 112f, 124f, 136f, 148f, 160f),
            measureBoundariesX = listOf(50f, 350f, 650f)
        )
        val chords = listOf(
            TablatureChordHint(measure = 1, x = 80f, name = "A(5)", stringFrets = listOf(5, 7, 7, 6, 5, 0)),
            TablatureChordHint(measure = 1, x = 200f, name = "Bm7", stringFrets = listOf(null, 2, 4, 2, 3, 2))
        )
        val tokens = buildList {
            // Roll 1 under A(5) across all 6 strings
            staff.stringLineY.forEach { sy ->
                add(TablatureOcrToken("ROLL", 84f, sy - 4f, 88f, sy + 4f))
            }
            // Cross on string 3 under A(5)
            add(TablatureOcrToken("X", 132f, 120f, 140f, 128f))
            // Roll 2 under Bm7 (mutes string 6)
            staff.stringLineY.forEach { sy ->
                add(TablatureOcrToken("ROLL", 204f, sy - 4f, 208f, sy + 4f))
            }
            // Measure 2: carried Bm7 cross before Harm dashed span covering two explicit harmonics
            add(TablatureOcrToken("X", 382f, 108f, 390f, 116f))
            add(TablatureOcrToken("7", 446f, 132f, 454f, 140f))
            add(TablatureOcrToken("12", 506f, 96f, 520f, 104f))
            add(TablatureOcrToken("Harm------------", 442f, 76f, 536f, 88f))
        }
        val measureHints = listOf(
            TablatureMeasureHint(
                measure = 2,
                stems = listOf(
                    TablatureStemHint(386f, 1f),
                    TablatureStemHint(450f, 1f),
                    TablatureStemHint(513f, 1f)
                ),
                rests = listOf(TablatureStemHint(590f, 1f))
            )
        )
        val score = TablatureImageImporter.parse(
            tokens = tokens,
            systems = listOf(staff),
            bpm = 96,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            ticksPerBeat = 8,
            measureHints = measureHints,
            chords = chords
        ).getOrThrow().score

        val m1Sounding = score.events.filter { it.measure == 1 && it.notes.isNotEmpty() }
        assertEquals(3, m1Sounding.size)
        assertEquals(
            mapOf(1 to 0, 2 to 5, 3 to 6, 4 to 7, 5 to 7, 6 to 5),
            m1Sounding[0].notes.associate { it.stringNumber to it.fret }
        )
        assertTrue(m1Sounding[0].notes.all { it.art == "ARP_ROLL" })
        assertTrue(m1Sounding[2].notes.all { it.art == "ARP_ROLL" })
        assertEquals(listOf(6), m1Sounding[1].notes.map { it.fret })
        assertEquals(
            mapOf(1 to 2, 2 to 3, 3 to 2, 4 to 4, 5 to 2),
            m1Sounding[2].notes.associate { it.stringNumber to it.fret }
        )

        val m2All = score.events.filter { it.measure == 2 }
        val m2Sounding = m2All.filter { it.notes.isNotEmpty() }
        assertEquals(3, m2Sounding.size)
        assertEquals("PICK", m2Sounding[0].notes.single().art)
        assertEquals(3, m2Sounding[0].notes.single().fret)
        assertEquals("HARMONIC", m2Sounding[1].notes.single().art)
        assertEquals(7, m2Sounding[1].notes.single().fret)
        assertEquals("HARMONIC", m2Sounding[2].notes.single().art)
        assertEquals(12, m2Sounding[2].notes.single().fret)
        assertEquals(listOf(0, 8, 16), m2Sounding.map { it.startTick })
        assertEquals(32, m2All.sumOf { it.durationTicks })
    }
}
