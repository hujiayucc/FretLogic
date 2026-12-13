package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import kotlin.math.abs
import kotlin.test.*

class TablatureArticulationTest {
    private val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
    private val bank = SoundBankPreset.ACOUSTIC_STEEL
    private val empty = TablatureScore(120, 4, 4, 4f, 4, 16, 1, emptyList())
    private fun render(score: TablatureScore, frames: Int = 16000, tick: Int = 0): ShortArray {
        val pcm = ScorePcmRenderer.tablature(score, tuning, 0, 120, bank, bank.brightness, false,
            false, false, startTickInBar = tick)
        return ShortArray(frames * 2).also { pcm.render(it) {} }
    }
    private fun note(art: String, node: Int? = null) =
        empty.withNoteAt(1, 0, 1, TablatureNoteEvent(1, 5, art, harmonicNodeFret = node)).getOrThrow()

    @Test fun registeredTechniquesSurviveExportAndProduceAudio() {
        for (technique in TablatureTechnique.entries) {
            val json = ScoreDocumentCodec.encodeTablature(note(technique.name), "standard", tuning.openMidiNotes, 0, 120)
            val decoded = assertIs<ImportedScoreDocument.Tablature>(ScoreDocumentCodec.decode(json).getOrThrow())
            assertTrue(render(decoded.score, 4096).any { it.toInt() != 0 }, technique.name)
        }
        assertContentEquals(render(note("PICK")), render(note("UNRECOGNIZED_IN_MEMORY")))
    }

    @Test fun tiesKeepTheOscillatorAndStillSoundWhenSeekingIntoTheContinuation() {
        val single = note("PICK")
        val pair = single.withNoteAt(1, 1, 1, TablatureNoteEvent(1, 5)).getOrThrow()
        val tied = pair.withTechniqueSpan(TablatureTechniqueSpan("TIE", TablaturePosition(1, 0, 1),
            TablaturePosition(1, 1, 1))).getOrThrow()
        assertContentEquals(render(single), render(tied))
        assertFalse(render(pair).contentEquals(render(tied)))
        assertTrue(render(tied, tick = 1).any { it.toInt() != 0 })
    }

    @Test fun harmonicNodesDynamicsBendsAndPercussionReachTheSynth() {
        val plain = render(note("PICK"))
        fun energy(samples: ShortArray) = samples.sumOf { abs(it.toInt()).toLong() }
        assertTrue(energy(render(note("GHOST_NOTE"))) < energy(plain))
        assertTrue(energy(render(note("ACCENT"))) > energy(plain))
        assertTrue(energy(render(note("DEAD_NOTE"))) < energy(plain))
        assertContentEquals(render(note("ARTIFICIAL_HARM")), render(note("ARTIFICIAL_HARM", 17)))
        assertFalse(render(note("ARTIFICIAL_HARM", 12)).contentEquals(render(note("ARTIFICIAL_HARM", 17))))
        for ((a, b) in listOf("BEND_QUARTER" to "BEND_HALF_UP", "PREBEND" to "PREBEND_REL",
            "VIBRATO" to "VIBRATO_WIDE", "PERC_SLAP" to "PERC_TAP", "PALM_MUTE" to "PICK",
            "SLIDE_IN" to "SLIDE_OUT", "PINCH_HARM" to "TAPPED_HARM")) {
            assertFalse(render(note(a), 48000).contentEquals(render(note(b), 48000)), a)
        }
    }
}
