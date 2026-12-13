package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.audio.playback.WavExporter.renderSingleNote
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.model.StrumMode
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.*

class ChordPerformanceTest {
    private val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
    private val bank = SoundBankPreset.ACOUSTIC_STEEL

    @Test fun instrumentChangeReachesSubsequentScoreNotesAndEachPreviewSoundsDifferent() {
        val notes = (1..2).map { bar -> TablatureScoreEvent(bar, 0, 8, "PICK", listOf(TablatureNoteEvent(6, 0))) }
        val score = TablatureScore(120, 1, 4, 1f, 8, 8, 2, notes)
        fun renderer(preset: SoundBankPreset, start: Int) = ScorePcmRenderer.tablature(
            score, tuning, 0, 120, preset, preset.brightness, false, false, false, start
        )
        val previewAttacks = SoundBankPreset.entries.map { renderSingleNote(40, 0.15f, preset = it).toList() }
        assertEquals(SoundBankPreset.entries.size, previewAttacks.distinct().size)
        val scoreAttacks = mutableListOf<List<Short>>()
        for (instrument in SoundBankPreset.entries) {
            val fresh = ShortArray(8192).also { renderer(instrument, 1).render(it) {} }
            assertTrue(fresh.any { it != 0.toShort() })
            scoreAttacks += fresh.toList()

            val initial = if (instrument == bank) SoundBankPreset.FINGERSTYLE_BASS else bank
            val running = renderer(initial, 0)
            running.render(ShortArray(12000 * 2)) {}
            running.selectInstrument(instrument)
            val held = ShortArray(12000 * 2)
            running.render(held) {}
            assertTrue(held.takeLast(2048).any { it != 0.toShort() })
            val switched = ShortArray(fresh.size)
            val ticks = mutableListOf<Pair<Int, Int>>()
            running.render(switched) { ticks += it.barIndex to it.stepIndex }
            assertEquals(1 to 0, ticks.first())
            // A global change and an equivalent written change must preserve the same old room tail.
            val written = score.withMeasureInstruments(setOf(2), listOf(InstrumentId.valueOf(instrument.name)))
            val comparison = ScorePcmRenderer.tablature(written, tuning, 0, 120, initial, initial.brightness,
                false, false, false)
            comparison.render(ShortArray(48000)) {}
            val withTail = ShortArray(fresh.size)
            comparison.render(withTail) {}
            assertContentEquals(withTail, switched)
            assertFalse(fresh.copyOfRange(1024, fresh.size).contentEquals(switched.copyOfRange(1024, switched.size)))
            running.seekToBar(1)
            running.render(switched) {}
            assertContentEquals(fresh, switched)
        }
        assertEquals(SoundBankPreset.entries.size, scoreAttacks.distinct().size)
    }

    @Test fun overdriveAddsLevelDependentHarmonicsAtEveryPlaybackRate() {
        for (rate in listOf(22050, 44100, 48000, 96000)) {
            fun thirdToFundamental(level: Double): Double {
                val amp = OverdriveAmp(rate)
                assertEquals(0.0, amp.process(0.0))
                var fundamentalSin = 0.0
                var fundamentalCos = 0.0
                var thirdSin = 0.0
                var thirdCos = 0.0
                for (frame in 0 until rate / 5) {
                    val phase = 2 * PI * 220 * frame / rate
                    val out = amp.process(level * sin(phase))
                    if (frame >= rate / 10) {
                        fundamentalSin += out * sin(phase)
                        fundamentalCos += out * cos(phase)
                        thirdSin += out * sin(3 * phase)
                        thirdCos += out * cos(3 * phase)
                    }
                }
                return kotlin.math.hypot(thirdSin, thirdCos) / kotlin.math.hypot(fundamentalSin, fundamentalCos)
            }
            val soft = thirdToFundamental(0.025)
            val loud = thirdToFundamental(0.7)
            assertTrue(loud > 0.12 && loud > 5 * soft, "Third harmonic at $rate Hz: soft=$soft, loud=$loud")
        }
    }

    @Test fun sweepFollowsTempoAndLightensTheBassOnUpstrokes() {
        val chord = VoicingGenerator.generate(ChordParser.parse("E")!!, tuning).first()
        fun stroke(mode: StrumMode, bpm: Int) = RhythmSequencer.planVoicingStrum(chord, mode, 0.8f, 5, bpm)
        val down = stroke(StrumMode.DOWN, 96)
        val up = stroke(StrumMode.UP, 96)
        assertTrue(down.first().velocity > up.last().velocity)
        assertTrue(up.first().velocity > up.last().velocity)
        assertTrue(up.last().delayMs < down.last().delayMs)
        assertTrue(stroke(StrumMode.DOWN, 160).last().delayMs < stroke(StrumMode.DOWN, 60).last().delayMs)
        assertEquals(up, stroke(StrumMode.UP, 96))
    }

    @Test fun soundingStringContinuesUntilThePickActuallyArrives() {
        fun sustained(repick: Boolean): ShortArray {
            val synth = ScoreSynth(intArrayOf(0, 64, 59, 55, 50, 45, 40), 0, ScoreSynth.Instrument.STEEL_ACOUSTIC, 0.0)
            val mixer = ScoreMixer(48000)
            mixer.prepare(bank, synth)
            mixer.attack(bank, 1)
            synth.pick(3, 4, 0.5, ScoreSynth.Art.PICK, 0.0, 0.8, 0.0)
            mixer.render(ShortArray(7200), 0, 3600, -1, false, 0, false)
            if (repick) synth.pick(3, 7, 0.5, ScoreSynth.Art.PICK, 0.0125, 0.8, 0.0)
            return ShortArray(6000).also { mixer.render(it, 0, it.size / 2, -1, false, 0, false) }
        }
        val ringing = sustained(false)
        val swept = sustained(true)
        assertContentEquals(ringing.copyOf(1200), swept.copyOf(1200))
        assertFalse(ringing.contentEquals(swept))
    }

    @Test fun chordChangeReleasesOnlyPitchesThatLeaveTheirString() {
        fun afterChange(fretOnBass: Int): ShortArray {
            val synth = ScoreSynth(intArrayOf(0, 64, 59, 55, 50, 45, 40), 0, ScoreSynth.Instrument.STEEL_ACOUSTIC, 0.0)
            val mixer = ScoreMixer(48000)
            mixer.prepare(bank, synth)
            mixer.attack(bank, 1)
            synth.pick(6, 3, 1.0, ScoreSynth.Art.PICK, 0.0, 0.9, 0.0)
            mixer.render(ShortArray(9600), 0, 4800, -1, false, 0, false)
            if (fretOnBass >= -1) synth.changeChord(intArrayOf(fretOnBass, 2, 0, 0, 3, 3))
            return ShortArray(24000).also { mixer.render(it, 0, it.size / 2, -1, false, 0, false) }
        }
        fun energy(pcm: ShortArray) = pcm.takeLast(4800).sumOf { it.toDouble() * it }
        val held = afterChange(3)
        assertContentEquals(afterChange(-2), held)
        assertTrue(energy(afterChange(1)) < energy(held) * 0.05)
        assertContentEquals(afterChange(1), afterChange(-1))
    }

    @Test fun writtenSweepsStartOnTheIndicatedStringAndLeavePlainChordsTogether() {
        fun render(art: String, strings: List<Int>): ShortArray {
            val notes = strings.map { TablatureNoteEvent(it, 0, art) }
            val score = TablatureScore(120, 4, 4, 4f, 8, 32, 1,
                listOf(TablatureScoreEvent(1, 0, 32, "CHORD", notes)))
            val renderer = ScorePcmRenderer.tablature(score, tuning, 0, 120, bank, bank.brightness, false, false, false)
            return ShortArray(4096).also { renderer.render(it) {} }
        }
        val strings = listOf(2, 6, 1, 4)
        for ((art, first) in listOf("STRUM_DOWN" to 6, "STRUM_UP" to 1, "ARP_ROLL" to 6, "ARP_DOWN" to 1)) {
            val chord = render(art, strings)
            val firstAlone = render(art, listOf(first))
            assertContentEquals(firstAlone.copyOf(256), chord.copyOf(256))
            assertFalse(chord.contentEquals(firstAlone))
        }
        assertFalse(render("PICK", strings).copyOf(256).contentEquals(render("PICK", listOf(6)).copyOf(256)))
    }
}
