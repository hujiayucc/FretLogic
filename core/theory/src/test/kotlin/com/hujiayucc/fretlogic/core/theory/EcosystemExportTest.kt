package com.hujiayucc.fretlogic.core.theory

import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import java.io.File
import javax.sound.midi.MidiSystem
import javax.sound.midi.ShortMessage
import kotlin.test.*

class EcosystemExportTest {
    private val tuning = TuningCatalog.get(TuningPresetId.DROP_D)
    private val steel = InstrumentId.ACOUSTIC_STEEL
    private val bass = InstrumentId.FINGERSTYLE_BASS
    private val tab = TablatureScore(120, 4, 4, 4f, 12, 48, 2, listOf(
        TablatureScoreEvent(1, 0, 4, "PICK", listOf(TablatureNoteEvent(6, 0, chordReference = true),
            TablatureNoteEvent(2, 3, durationTicks = 12))),
        TablatureScoreEvent(1, 4, 4, "PICK", listOf(TablatureNoteEvent(1, 2))),
        TablatureScoreEvent(1, 8, 4, "PICK", listOf(TablatureNoteEvent(1, 4, "HAMMER"))),
        TablatureScoreEvent(1, 36, 12, "PICK", listOf(TablatureNoteEvent(1, 5))),
        TablatureScoreEvent(2, 0, 12, "PICK", listOf(TablatureNoteEvent(1, 5, "TIE"))),
        TablatureScoreEvent(2, 12, 12, "PICK", listOf(TablatureNoteEvent(1, 7, "BEND_HALF_UP"))),
        TablatureScoreEvent(2, 24, 12, "PICK", listOf(TablatureNoteEvent(2, 1, "VIBRATO")))
    ), chordMarks = listOf(TablatureChordMark(1, 0, "D")),
        measureInstruments = listOf(MeasureInstruments(1, listOf(steel, bass))))
    private fun sample(format: ScoreFormat) = ExportScore.prepare(tab, tuning, 2, format, steel,
        offsets = mapOf(bass to -12)) { symbol, string -> if (symbol == "D" && string == 6) 0 else null }
    private fun file(extension: String) = File("build/reports/exports/Practice.$extension").apply { parentFile.mkdirs() }

    @Test fun naturalHarmonicKeepsNodeButPlaysSoundingPitch() {
        val standard = TuningCatalog.get(TuningPresetId.STANDARD)
        val notes = listOf(4, 5, 7, 12, 19, 24).mapIndexed { i, node ->
            TablatureScoreEvent(1, i * 4, 4, "HARMONIC", listOf(TablatureNoteEvent(1, node, "HARMONIC")))
        }
        for (format in ScoreFormat.entries) {
            val source = tab.copy(events = notes, chordMarks = emptyList(), measureInstruments = emptyList())
            val score = ExportScore.prepare(source, standard, 0, format, steel)
            assertEquals(listOf(92, 88, 83, 76, 83, 88), score.notes.map { it.pitch })
            assertEquals(if (format == ScoreFormat.MIDI) 6 else 3, score.report.simplified["HARMONIC"])
            val shifted = ExportScore.prepare(source, tuning, 2, format, bass, offsets = mapOf(bass to -12))
            assertEquals(73, shifted.notes[2].pitch)
            val output = java.io.ByteArrayOutputStream()
            if (format == ScoreFormat.MUSIC_XML) {
                MusicXmlExporter.write(score, output)
                val xml = output.toString("UTF-8")
                assertTrue("<step>B</step><octave>5</octave>" in xml)
                assertTrue("<string>1</string><fret>7</fret>" in xml)
                assertTrue("<harmonic><natural/></harmonic>" in xml)
            } else {
                MidiExporter.write(score, output)
                val track = MidiSystem.getSequence(output.toByteArray().inputStream()).tracks[1]
                assertEquals(2, (0 until track.size()).count {
                    val m = track[it].message as? ShortMessage
                    m?.command == ShortMessage.NOTE_ON && m.data1 == 83
                })
            }
        }
    }

    @Test fun overlappingUnisonsRoundTripAcrossChannelsWithoutShortening() {
        val standard = TuningCatalog.get(TuningPresetId.STANDARD)
        val source = tab.copy(events = listOf(
            TablatureScoreEvent(1, 0, 12, "PICK", listOf(TablatureNoteEvent(1, 0, durationTicks = 24))),
            TablatureScoreEvent(1, 12, 12, "CHORD", listOf(TablatureNoteEvent(2, 5), TablatureNoteEvent(3, 9))),
            TablatureScoreEvent(1, 24, 12, "PICK", listOf(TablatureNoteEvent(1, 0)))
        ), chordMarks = emptyList(), measureInstruments = emptyList())
        val score = ExportScore.prepare(source, standard, 0, ScoreFormat.MIDI, steel)
        assertTrue(score.report.exact)
        val bytes = java.io.ByteArrayOutputStream()
        MidiExporter.write(score, bytes)
        val track = MidiSystem.getSequence(bytes.toByteArray().inputStream()).tracks[1]
        val active = mutableMapOf<Int, Long>()
        val programs = mutableSetOf<Int>()
        val spans = mutableListOf<Pair<Long,Long>>()
        for (i in 0 until track.size()) {
            val message = track[i].message as? ShortMessage ?: continue
            assertNotEquals(9, message.channel)
            when (message.command) {
                ShortMessage.PROGRAM_CHANGE -> programs.add(message.channel)
                ShortMessage.NOTE_ON -> {
                    assertEquals(64, message.data1)
                    assertTrue(message.channel in programs)
                    assertNull(active.put(message.channel, track[i].tick))
                }
                ShortMessage.NOTE_OFF -> spans.add(requireNotNull(active.remove(message.channel)) to track[i].tick)
            }
        }
        assertEquals(3, programs.size)
        assertEquals(listOf(0L to 1920L, 960L to 1920L, 960L to 1920L, 1920L to 2880L), spans)
        assertTrue(active.isEmpty())
    }

    @Test fun channelExhaustionIsReportedBeforeWriting() {
        val standard = TuningCatalog.get(TuningPresetId.STANDARD)
        val notes = listOf(0,5,9,14,19,24).mapIndexed { i, fret -> TablatureNoteEvent(i + 1, fret) }
        val source = tab.copy(events = listOf(TablatureScoreEvent(1, 0, 12, "CHORD", notes)),
            chordMarks = emptyList(), measureInstruments = listOf(MeasureInstruments(1, InstrumentId.entries)))
        val plan = ExportScore.prepare(source, standard, 0, ScoreFormat.MIDI, steel)
        assertEquals(15, plan.notes.size)
        assertEquals(15, plan.notes.map { it.channel }.distinct().size)
        assertTrue(plan.notes.none { it.channel == 9 })
        assertEquals(15, plan.report.simplified["OVERLAP"])
    }

    @Test fun standardAndTabMusicXml() {
        val score = sample(ScoreFormat.MUSIC_XML)
        val file = file("musicxml")
        file.outputStream().use { MusicXmlExporter.write(score, it) }
        val xml = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        fun count(tag: String) = xml.getElementsByTagName(tag).length
        assertEquals(2, count("part"))
        assertEquals(4, count("measure"))
        assertEquals(2, count("capo"))
        assertEquals(12, count("staff-tuning"))
        assertEquals(8, count("tie"))
        assertEquals(1, count("bend"))
        assertTrue(count("time-modification") > 0)
        assertEquals(mapOf("VIBRATO" to 1), score.report.simplified)
    }

    @Test fun midiTimingLayersAndTies() {
        val score = sample(ScoreFormat.MIDI)
        val file = file("mid")
        file.outputStream().use { MidiExporter.write(score, it) }
        val sequence = MidiSystem.getSequence(file)
        assertEquals(3, sequence.tracks.size)
        assertEquals(960, sequence.resolution)
        assertEquals(7680L, sequence.tickLength)
        assertEquals(4000000L, sequence.microsecondLength)
        val track = sequence.tracks[1]
        val events = (0 until track.size()).map { track[it] }
        assertTrue(events.any { (it.message as? ShortMessage)?.data1 == 40 && it.tick == 0L })
        assertTrue(events.any { it.tick == 320L })
        assertEquals(2, score.notes.count { it.start == 36 && it.length == 24 })
        assertEquals(1, score.report.simplified["BEND_HALF_UP"])
        assertTrue(score.report.invalidBars.isEmpty())
    }
}
