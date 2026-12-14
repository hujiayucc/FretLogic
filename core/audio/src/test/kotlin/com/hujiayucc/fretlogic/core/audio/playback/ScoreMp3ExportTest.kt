package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.RhythmPatternId
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.test.*

class ScoreMp3ExportTest {
    private val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
    private val bank = SoundBankPreset.ACOUSTIC_STEEL
    private fun tab() = ScorePcmRenderer.tablature(
        TablatureScore(120, 4, 4, 4f, 4, 16, 1, listOf(
            TablatureScoreEvent(1, 0, 8, "PICK", listOf(TablatureNoteEvent(6, 3))),
            TablatureScoreEvent(1, 8, 8, "PICK", listOf(TablatureNoteEvent(1, 5)))
        )), tuning, 0, 120, bank, bank.brightness, false, false, false
    )

    @Test fun tabAndChordSheetProduceCompleteStereoFrames() {
        val shape = VoicingGenerator.generate(requireNotNull(ChordParser.parse("C")), tuning, 0, 1).first()
        val chords = ScorePcmRenderer.chords(listOf(shape), PresetCatalog.getRhythmPattern(RhythmPatternId.FOLK_STRUM),
            120, bank, bank.brightness, false, false, false)
        for ((name, renderer) in listOf("tab" to tab(), "chords" to chords)) {
            val file = File("build/verification/mp3/$name.mp3")
            file.parentFile?.mkdirs()
            file.outputStream().buffered().use { Mp3Exporter.writeScore(it, renderer) }
            val bytes = file.readBytes()
            // 192 kbps at 48 kHz is exactly 576 bytes per 1152-sample MPEG-1 Layer III frame.
            assertEquals(0, bytes.size % 576)
            assertTrue(bytes.size / 576 in 125..128, "Unexpected frame count for $name: ${bytes.size / 576}")
            for (i in bytes.indices step 576) {
                assertEquals(0xff, bytes[i].toInt() and 255)
                assertEquals(0xfa, bytes[i + 1].toInt() and 0xfe)
                assertEquals(0xb4, bytes[i + 2].toInt() and 0xfc)
                assertNotEquals(3, (bytes[i + 3].toInt() and 255) ushr 6)
            }
        }
    }

    @Test fun cancellationStopsRenderingBeforeTheEnd() {
        val source = tab()
        var calls = 0
        assertFailsWith<CancellationException> {
            Mp3Exporter.writeScore(ByteArrayOutputStream(), source) {
                if (++calls == 8) throw CancellationException()
            }
        }
        assertFalse(source.finished)
        assertEquals(8, calls)
    }
}
