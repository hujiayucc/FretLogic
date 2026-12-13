package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.audio.engine.KarplusStrongSynth
import com.hujiayucc.fretlogic.core.audio.engine.StringDelay
import com.hujiayucc.fretlogic.core.audio.engine.interpolateDelay
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.model.writtenOffset
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import java.io.File
import kotlin.math.*
import kotlin.test.*

class AudioRegressionTest {
    private val standard = TuningCatalog.get(TuningPresetId.STANDARD)
    private val rates = listOf(22050, 44100, 96000)
    private val instruments = SoundBankPreset.entries
    private val bass = SoundBankPreset.FINGERSTYLE_BASS

    private fun note(tick: Int, fret: Int, art: String = "PICK", string: Int = 3, length: Int? = null) =
        TablatureScoreEvent(1 + tick / 16, tick % 16, 8, art,
            listOf(TablatureNoteEvent(string, fret, art, durationTicks = length)))

    private fun score(vararg events: TablatureScoreEvent, bars: Int = 2) =
        TablatureScore(120, 4, 4, 4f, 4, 16, bars, events.toList())

    private fun renderer(tab: TablatureScore, bank: SoundBankPreset, rate: Int, tuning: Tuning = standard,
        click: Boolean = false, start: Int = 0) =
        ScorePcmRenderer.tablature(tab, tuning, 0, 120, bank, bank.brightness, false, false, click, start, rate)

    private fun render(tab: TablatureScore, bank: SoundBankPreset, rate: Int, seconds: Double,
        tuning: Tuning = standard, click: Boolean = false, start: Int = 0): ShortArray {
        val pcm = renderer(tab, bank, rate, tuning, click, start)
        val result = ShortArray(2 * (rate * seconds).roundToInt())
        assertEquals(result.size / 2, pcm.render(result) {})
        assertEquals(0, pcm.nonFiniteSamples)
        assertTrue(pcm.peakBeforePcm in .001..0.89125, "$bank $rate peak=${pcm.peakBeforePcm}")
        return result
    }

    @Test fun fractionalDelayTracksLoopPhaseAcrossTheFretboard() {
        for (rate in rates + 48000) for (midi in 12..88) {
            val hz = 440 * 2.0.pow((midi - 69) / 12.0)
            val line = StringDelay().apply { tune(rate, hz, 6.0, 1.8) }
            assertTrue(line.whole in 2 until StringDelay.CAPACITY - 3)
            assertTrue(line.pole in 0f..<1f && line.feedback in 0f..<1f && abs(line.allPass) < 1)
            val w = 2 * PI * hz / rate
            val phase = atan2(line.pole * sin(w), 1 - line.pole * cos(w)) +
                2 * atan((1.0 - line.allPass) / (1.0 + line.allPass) * tan(w / 2))
            assertEquals(2 * PI, line.whole * w + phase, .000001)
        }
        val ring = FloatArray(16) { i -> ((16 - i) % 16).toFloat().pow(3) }
        assertEquals(4.25f.pow(3), ring.interpolateDelay(0, 4.25), .0001f)
    }

    @Test fun writtenBassTransposesOnceAndAbsoluteMidiIsUnchanged() {
        val octaveDown = Tuning("bass", openMidiNotes = standard.openMidiNotes.map { it - 12 })
        for (tuning in TuningCatalog.builtInTunings) {
            assertEquals(-12, bass.writtenOffset(tuning))
            for (bank in instruments - bass) assertEquals(0, bank.writtenOffset(tuning))
        }
        assertEquals(0, bass.writtenOffset(octaveDown))
        assertEquals(0, bass.writtenOffset(null))
        val open = score(note(0, 0, string = 6))
        for (rate in rates) {
            assertContentEquals(render(open, bass, rate, .5), render(open, bass, rate, .5, octaveDown))
        }
    }

    @Test fun longTiesContinueAcrossBarsAndSeekStartsANewVoice() {
        for (bank in instruments) for (rate in rates) {
            val event = note(0, 15, string = 1)
            val next = note(16, 15, string = 1)
            val tied = score(event, next).withTechniqueSpan(TablatureTechniqueSpan(
                "TIE", TablaturePosition(1, 0, 1), TablaturePosition(2, 0, 1))).getOrThrow()
            val held = render(tied, bank, rate, 2.15)
            assertContentEquals(render(score(event), bank, rate, 2.15), held, "$bank $rate")
            assertFalse(held.contentEquals(render(score(event, next), bank, rate, 2.15)))
            assertContentEquals(render(score(event), bank, rate, .08), render(tied, bank, rate, .08, start = 1))
        }
    }

    @Test fun tiesKeepBendClockAndExplicitGatesBelongToOnePluck() {
        for (bank in instruments) for (rate in rates) {
            val start = note(0, 5, "BEND_UP", length = 2)
            val tied = score(start, note(2, 5, "TIE", length = 12))
            val reference = score(start.copy(durationTicks = 2, notes = listOf(TablatureNoteEvent(3, 5, "BEND_UP"))))
            assertContentEquals(render(reference, bank, rate, .7), render(tied, bank, rate, .7), "$bank $rate")
            val short = render(score(note(0, 5, length = 1)), bank, rate, .5)
            val long = render(score(note(0, 5, length = 8)), bank, rate, .5)
            fun tail(pcm: ShortArray) = (rate * 3 / 4 until pcm.size).sumOf { pcm[it].toDouble().pow(2) }
            assertTrue(tail(short) < .05 * tail(long), "$bank $rate")
            val reattack = note(1, 9, length = 8)
            assertContentEquals(render(score(note(0, 5, length = 3), reattack), bank, rate, .7),
                render(score(note(0, 5, length = 5), reattack), bank, rate, .7))
        }
    }

    @Test fun fullChordsHaveHeadroomThroughTheSecondAndThirdClicks() {
        for (bank in instruments) for (rate in rates) for (shape in listOf("332010", "020000", "799877")) {
            for (art in listOf("STRUM_DOWN", "ACCENT")) {
                val notes = shape.mapIndexed { index, fret -> TablatureNoteEvent(6 - index, fret.digitToInt(), art, 1f) }
                val pcm = render(score(TablatureScoreEvent(1, 0, 16, "CHORD", notes), bars = 1),
                    bank, rate, 3.0, click = true)
                for (channel in 0..1) {
                    var total = 0L
                    for (i in channel until pcm.size step 2) total += pcm[i]
                    assertTrue(abs(total.toDouble()) / (pcm.size / 2) / 32768 < .001, "$bank $rate $shape $art")
                }
            }
        }
    }

    @Test fun changingRateKeepsTheCurrentStringAudibleWithAContinuousFirstFrame() {
        for (bank in instruments) for (next in listOf(22050, 96000)) {
            val synth = KarplusStrongSynth().apply { soundBank = bank; brightness = bank.brightness }
            synth.triggerNote(60, stringIndex = 3)
            val before = FloatArray(6615)
            synth.renderBuffer(before, before.size)
            synth.reconfigure(next, 6)
            val after = FloatArray(next / 10)
            synth.renderBuffer(after, after.size)
            assertEquals(before.last(), after.first(), .00001f)
            assertTrue(after.takeLast(next / 20).maxOf { abs(it) } > .005f)
            assertEquals(0, synth.nonFiniteSamples)
        }
    }

    @Test fun changingRateDuringABendPreservesTheHighFretTarget() {
        for (from in rates) for (to in rates) {
            if (from == to) continue
            val bank = SoundBankPreset.ELECTRIC_CLEAN
            val synth = KarplusStrongSynth(from).apply { soundBank = bank; brightness = bank.brightness }
            synth.triggerTabNote(79, .85f, 5, TablatureTechnique.BEND_UP, 1.0, null)
            val before = FloatArray(from / 5)
            synth.renderBuffer(before, before.size)
            synth.reconfigure(to, 6)
            val after = FloatArray(to * 4 / 5)
            synth.renderBuffer(after, after.size)
            assertEquals(before.last(), after.first(), .00001f)
            // The bend reaches A5 after 0.5 s. Compare the settled fundamental to both tolerance edges.
            fun amplitude(cents: Double): Double {
                val omega = 2 * PI * 880 * 2.0.pow(cents / 1200) / to
                val n = after.size / 2
                var re = 0.0
                var im = 0.0
                for (i in 0 until n) {
                    val v = after[n + i] * (1 - cos(2 * PI * i / n))
                    re += v * cos(omega * i)
                    im += v * sin(omega * i)
                }
                return 2 * hypot(re, im) / n
            }
            val peak = amplitude(0.0)
            assertTrue(peak > .001 && peak > maxOf(amplitude(-5.0), amplitude(5.0)), "$from -> $to, A5=$peak")
            assertEquals(0, synth.nonFiniteSamples)
        }
    }

    @Test fun outputStageRejectsNonFiniteInputAndRecoversWithoutBias() {
        for (rate in rates) {
            val stage = OutputStage(rate)
            for (x in listOf(Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)) {
                assertEquals(0.0, stage.process(x))
            }
            assertEquals(3, stage.nonFinite())
            repeat(rate) { assertTrue(abs(stage.process(if (it % 2 == 0) 2.0 else -1.8)) <= .885) }
            repeat(rate) { stage.process(.2) }
            assertEquals(0.0, stage.process(.2), .000001)
            assertTrue(stage.peak() in .7..0.89125)
        }
    }

    @Test fun overdriveRejectsInBandFoldbackAtLowPower() {
        val rate = 22050
        val amp = OverdriveAmp(rate)
        val samples = DoubleArray(rate * 2) { amp.process(.4 * sin(2 * PI * 3919 * it / rate)) }
        fun level(hz: Int): Double {
            var re = 0.0
            var im = 0.0
            for (i in rate until samples.size) {
                val phase = 2 * PI * hz * i / rate
                re += samples[i] * cos(phase)
                im += samples[i] * sin(phase)
            }
            return hypot(re, im)
        }
        assertTrue(level(3919) > 1)
        assertTrue(level(rate - 5 * 3919) < .002 * level(3919))
    }

    @Test fun timelineUsesDistinctStrokesAndArticulations() {
        val rate = 22050
        fun clip(art: String, strings: List<Int>): FloatArray {
            val notes = strings.map { TablatureNoteEvent(it, 5, art) }
            val tab = score(TablatureScoreEvent(1, 0, 8, art, notes))
            val timeline = RhythmSequencer.TablatureTimeline(tab, standard, 0, 120, false, rate, false, false)
            return FloatArray(rate).also { timeline.renderFrames(KarplusStrongSynth(rate), it, 0, it.size) {} }
        }
        val strokes = listOf("STRUM_UP", "STRUM_DOWN", "ARP_ROLL", "ARP_DOWN")
        assertEquals(4, strokes.map { clip(it, (1..6).toList()).contentHashCode() }.distinct().size)
        for ((a, b) in listOf("PICK" to "TREMOLO", "GRACE_NOTE" to "SLIDE_IN", "PERC_SLAP" to "DEAD_NOTE",
            "TAPPED_HARM" to "ARTIFICIAL_HARM", "TAPPED_HARM" to "SLAP_HARMONIC")) {
            assertFalse(clip(a, listOf(3)).contentEquals(clip(b, listOf(3))), "$a vs $b")
        }
    }

    @Test fun timelineReleasesOnlyTheStringWhoseGateExpired() {
        val rate = 22050
        val event = TablatureScoreEvent(1, 0, 8, "CHORD", listOf(
            TablatureNoteEvent(6, 0, durationTicks = 1), TablatureNoteEvent(3, 5, durationTicks = 6)))
        val timeline = RhythmSequencer.TablatureTimeline(score(event), standard, 0, 120, false, rate, false, false)
        val x = FloatArray(rate)
        timeline.renderFrames(KarplusStrongSynth(rate), x, 0, x.size) {}
        assertTrue((rate / 2 until rate * 2 / 3).maxOf { abs(x[it]) } > .01)
        assertTrue(x.takeLast(rate / 10).maxOf { abs(it) } < .001)
    }

    @Test fun renderWoundStringsAndBassAttackForPitchChecks() {
        val directory = File("build/test-audio/matrix")
        val steel = SoundBankPreset.ACOUSTIC_STEEL
        for (rate in rates) {
            // The low A recording can lose its fundamental while its upper partials stay in tune.
            for (midi in 43..47) {
                val event = if (midi < 45) note(0, midi - 40, string = 6) else note(0, midi - 45, string = 5)
                val stereo = renderer(score(event, bars = 1), steel, rate)
                val name = "${steel.name}_${rate}_$midi.wav"
                WavExporter.writeScoreStereo16BitWav(File(directory, "score_$name"), stereo)
                assertEquals(0, stereo.nonFiniteSamples)
                val mono = WavExporter.renderSingleNote(midi, 1f, rate, steel)
                WavExporter.writeMono16BitWav(File(directory, "preview_$name"), mono, rate)
            }
            val staccato = renderer(score(note(0, 5, "STACCATO"), bars = 1), bass, rate)
            WavExporter.writeScoreStereo16BitWav(File(directory, "bass_staccato_$rate.wav"), staccato)
            assertEquals(0, staccato.nonFiniteSamples)
        }
    }

    @Test fun renderCalibratedWavMatrixForRegressionChecks() {
        val directory = File("build/test-audio/matrix")
        // Compare the same sounding pitches even when the selected instrument is a bass.
        val exact = Tuning("concert", openMidiNotes = standard.openMidiNotes)
        for (bank in instruments) for (rate in rates) {
            val seconds = if (bank.recordings == null) 18 else 8
            for ((midi, string, fret) in listOf(Triple(40, 6, 0), Triple(60, 3, 5), Triple(79, 1, 15))) {
                val name = "${bank.name}_${rate}_$midi"
                val stereo = renderer(score(note(0, fret, string = string), bars = seconds / 2), bank, rate, exact)
                WavExporter.writeScoreStereo16BitWav(File(directory, "score_$name.wav"), stereo)
                assertEquals(0, stereo.nonFiniteSamples)
                val mono = WavExporter.renderSingleNote(midi, seconds.toFloat(), rate, bank)
                assertTrue(mono.all { it.isFinite() && abs(it) < .891251f })
                WavExporter.writeMono16BitWav(File(directory, "preview_$name.wav"), mono, rate)
            }
            for (art in listOf("HARMONIC", "PALM_MUTE")) {
                val ev = if (art == "HARMONIC") note(0, 12, art, 1) else note(0, 5, art)
                val tab = score(ev, bars = 1)
                val name = "${bank.name}_${rate}_$art.wav"
                WavExporter.writeScoreStereo16BitWav(File(directory, "score_$name"), renderer(tab, bank, rate, exact))
                val timeline = RhythmSequencer.TablatureTimeline(tab, exact, 0, 120, false, rate, false, false)
                val synth = KarplusStrongSynth(rate).apply { soundBank = bank; brightness = bank.brightness }
                val pcm = FloatArray(2 * rate + rate / 10)
                timeline.renderFrames(synth, pcm, 0, pcm.size) {}
                assertEquals(0, synth.nonFiniteSamples)
                WavExporter.writeMono16BitWav(File(directory, "timeline_$name"), pcm, rate)
            }
            if (bank == bass) {
                val low = renderer(score(note(0, 0, string = 6)), bass, rate)
                WavExporter.writeScoreStereo16BitWav(File(directory, "bass_E1_$rate.wav"), low)
            }
        }
    }
}
