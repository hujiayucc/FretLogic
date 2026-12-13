package com.hujiayucc.fretlogic.core.audio

import com.hujiayucc.fretlogic.core.audio.engine.KarplusStrongSynth
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.model.StrumMode
import com.hujiayucc.fretlogic.core.audio.playback.RhythmSequencer
import com.hujiayucc.fretlogic.core.audio.playback.WavExporter
import com.hujiayucc.fretlogic.core.audio.playback.triggerPluck
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.ArpeggioTarget
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick
import com.hujiayucc.fretlogic.core.theory.model.RhythmPatternId
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import java.io.File
import kotlin.math.abs
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AudioEngineTest {

    private val standard = TuningCatalog.get(TuningPresetId.STANDARD)
    private val outDir = File("build/test-audio")

    @Test
    fun exportAllAcceptanceWavSamplesAndVerifyZeroClipping() {
        outDir.mkdirs()

        // 1. C_major_strum.wav
        val cChord = ChordParser.parse("C")!!
        val cVoicing = VoicingGenerator.generate(cChord, standard, 0).first()
        val cStrum = WavExporter.renderVoicingStrum(cVoicing, durationSec = 2.0f, sampleRate = 44100, strumMode = StrumMode.DOWN)
        assertTrue(cStrum.all { abs(it) < 1.0f })
        WavExporter.writeMono16BitWav(File(outDir, "C_major_strum.wav"), cStrum, 44100)

        // 2. A4_440.wav (MIDI 69 = 440.0 Hz)
        val a4 = WavExporter.renderSingleNote(midi = 69, durationSec = 2.0f, sampleRate = 44100, maxVoices = 12)
        assertTrue(a4.all { abs(it) < 1.0f })
        WavExporter.writeMono16BitWav(File(outDir, "A4_440.wav"), a4, 44100)

        // 3. high_fret_sustain.wav (1st string 15th fret G5 = MIDI 79 ~ 783.99 Hz)
        val highFret = WavExporter.renderSingleNote(
            midi = 79,
            durationSec = 2.5f,
            sampleRate = 44100,
            preset = SoundBankPreset.ACOUSTIC_STEEL,
            maxVoices = 12
        )
        assertTrue(highFret.all { abs(it) < 1.0f })
        WavExporter.writeMono16BitWav(File(outDir, "high_fret_sustain.wav"), highFret, 44100)

        // 4. rapid_switch_fade.wav (C -> F rapid switch at 0.15s)
        val fChord = ChordParser.parse("F")!!
        val fVoicing = VoicingGenerator.generate(fChord, standard, 0).first()
        val rapidSwitch = WavExporter.renderRapidVoicingSwitch(cVoicing, fVoicing, switchAtSec = 0.15f, totalDurationSec = 1.5f, sampleRate = 44100)
        assertTrue(rapidSwitch.all { abs(it) < 1.0f })
        WavExporter.writeMono16BitWav(File(outDir, "rapid_switch_fade.wav"), rapidSwitch, 44100)

        // 5. low_power_22k.wav (22,050 Hz, 6 voices, A4 440 Hz)
        val lowPower = WavExporter.renderSingleNote(midi = 69, durationSec = 2.0f, sampleRate = 22050, maxVoices = 6)
        assertTrue(lowPower.all { abs(it) < 1.0f })
        WavExporter.writeMono16BitWav(File(outDir, "low_power_22k.wav"), lowPower, 22050)
    }

    @Test fun ultraRatePreviewKeepsLowBassAndHighFretInTune() {
        val rate = 96000
        for (midi in listOf(28, 79)) {
            val signal = WavExporter.renderSingleNote(midi, 1f, rate, SoundBankPreset.ELECTRIC_CLEAN)
            val hz = 440.0 * Math.pow(2.0, (midi - 69) / 12.0)
            fun energy(frequency: Double): Double {
                var re = 0.0
                var im = 0.0
                for (i in 0 until rate / 2) {
                    val angle = 2 * PI * frequency * i / rate
                    val v = signal[rate / 8 + i] * (1 - cos(4 * PI * i / rate))
                    re += v * cos(angle)
                    im += v * sin(angle)
                }
                return re * re + im * im
            }
            assertTrue(energy(hz) > 3 * maxOf(energy(hz * 0.9), energy(hz * 1.1)), "MIDI $midi at 96 kHz")
        }
    }

    @Test
    fun lowPower22kThroughputExceeds10xRealtime() {
        val synth = KarplusStrongSynth(sampleRateHz = 22050, maxActiveVoices = 6)
        val buf = FloatArray(1024)
        // Render 5 seconds of 6-voice polyphonic audio
        val totalChunks = (22050 * 5) / 1024

        // Warm up JIT briefly
        repeat(10) {
            synth.triggerNote(48 + (it % 12), 0.85f, it % 6)
            synth.renderBuffer(buf, 1024)
        }

        val startNs = System.nanoTime()
        for (i in 0 until 6) {
            synth.triggerNote(48 + i * 4, 0.85f, i)
        }
        for (c in 0 until totalChunks) {
            synth.renderBuffer(buf, 1024)
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        val speedup = 5000.0 / elapsedMs.coerceAtLeast(0.1)
        assertTrue(speedup >= 10.0, "Expected >=10x realtime throughput on LOW_POWER_22K_6V, got ${speedup}x (${elapsedMs}ms for 5s)")
    }

    @Test
    fun arpeggioTargetsAdaptDynamicallyAcross4And6And7Strings() {
        val cChord = ChordParser.parse("C")!!

        // 4-string bass/baritone
        val bass4 = Tuning("bass4", null, "Bass4", listOf(28, 33, 38, 43))
        val v4 = VoicingGenerator.generate(cChord, bass4, 0).first()
        ArpeggioTarget.entries.forEach { target ->
            val idx = RhythmSequencer.resolveArpeggioString(target, v4)
            assertNotNull(idx)
            assertTrue(idx in 0 until 4)
        }

        // 6-string standard
        val v6 = VoicingGenerator.generate(cChord, standard, 0).first()
        assertEquals(1, RhythmSequencer.resolveArpeggioString(ArpeggioTarget.BASS, v6))
        assertEquals(3, RhythmSequencer.resolveArpeggioString(ArpeggioTarget.TREBLE_LOW, v6))
        assertEquals(4, RhythmSequencer.resolveArpeggioString(ArpeggioTarget.TREBLE_MID, v6))
        assertEquals(5, RhythmSequencer.resolveArpeggioString(ArpeggioTarget.TREBLE_HIGH, v6))

        // 7-string extended
        val guitar7 = Tuning("guitar7", null, "7-String", listOf(35, 40, 45, 50, 55, 59, 64))
        val v7 = VoicingGenerator.generate(cChord, guitar7, 0).first()
        assertEquals(6, RhythmSequencer.resolveArpeggioString(ArpeggioTarget.TREBLE_HIGH, v7))
    }

    @Test
    fun arpeggioPreviewFollowsT3231323FromTheSoundingBass() {
        for ((symbol, bassIndex) in listOf("C" to 1, "D" to 2, "E" to 0)) {
            val chord = ChordParser.parse(symbol)!!
            val voicing = VoicingGenerator.generate(chord, standard).first()
            val plan = RhythmSequencer.planVoicingStrum(voicing, StrumMode.ARPEGGIO)
            assertEquals(listOf(bassIndex, 3, 4, 3, 5, 3, 4, 3), plan.map { it.stringIndex }, symbol)
            assertEquals(voicing.strings.mapNotNull { it.midiNote }.min(), plan.first().midiNote)
            assertEquals(List(8) { it * 312.5f }, plan.map { it.delayMs })
            val faster = RhythmSequencer.planVoicingStrum(voicing, StrumMode.ARPEGGIO, bpm = 120)
            assertEquals(List(8) { it * 250f }, faster.map { it.delayMs })
        }
    }

    @Test
    fun brightnessChangesTheSpectrumOfAnAlreadyPlayingNote() {
        for (sampleRate in listOf(22050, 44100)) {
            val sampleCount = sampleRate / 8
            fun render(brightness: Float): FloatArray {
                val synth = KarplusStrongSynth(sampleRate, 6)
                val samples = FloatArray(sampleCount)
                synth.triggerNote(midi = 69)
                synth.renderBuffer(samples, sampleCount)
                synth.brightness = brightness
                synth.renderBuffer(samples, sampleCount)
                return samples
            }
            fun relativeTreble(samples: FloatArray): Double {
                fun energy(frequency: Int): Double {
                    val angle = 2 * Math.PI * frequency / sampleRate
                    var real = 0.0
                    var imaginary = 0.0
                    samples.forEachIndexed { index, sample ->
                        val windowed = sample * (1 - kotlin.math.cos(2 * Math.PI * index / samples.lastIndex))
                        real += windowed * kotlin.math.cos(angle * index)
                        imaginary += windowed * kotlin.math.sin(angle * index)
                    }
                    return real * real + imaginary * imaginary
                }
                return (4..10).sumOf { energy(it * 440) } / energy(440)
            }
            val dark = relativeTreble(render(0f))
            val bright = relativeTreble(render(1f))
            assertTrue(bright > dark * 3, "Expected stronger upper harmonics at ${sampleRate} Hz: $bright vs $dark")
        }
    }

    @Test
    fun strumKeepsStringOrderAndSoftensTheChordAttack() {
        val voicing = VoicingGenerator.generate(ChordParser.parse("E")!!, standard).first()
        val sounding = voicing.strings.filter { it.midiNote != null }.map { it.stringIndex }
        for (mode in listOf(StrumMode.DOWN, StrumMode.UP)) {
            val plans = RhythmSequencer.planVoicingStrum(voicing, mode)
            assertEquals(if (mode == StrumMode.DOWN) sounding else sounding.asReversed(), plans.map { it.stringIndex })
            assertTrue(plans.zipWithNext().all { (previous, next) -> next.delayMs > previous.delayMs })
            assertTrue(plans.last().delayMs < 36f)

            val samples = WavExporter.renderVoicingStrum(voicing, durationSec = 0.12f, strumMode = mode)
            val signalEnergy = samples.sumOf { it.toDouble() * it }
            val differenceEnergy = (1 until samples.size).sumOf { index ->
                val difference = (samples[index] - samples[index - 1]).toDouble()
                difference * difference
            }
            assertEquals(0f, samples.first())
            assertTrue(signalEnergy > 0.0 && differenceEnergy / signalEnergy < 0.04,
                "Expected a smooth $mode attack, got a normalized difference energy of ${differenceEnergy / signalEnergy}")
        }
    }

    @Test
    fun sampleRateChangeKeepsPlaybackPositionAndPendingPlucks() {
        val voicing = VoicingGenerator.generate(ChordParser.parse("C")!!, standard).first()
        val pattern = PresetCatalog.getRhythmPattern(RhythmPatternId.FOLK_STRUM)
        val synth = KarplusStrongSynth(44100, 12)
        val timeline = RhythmSequencer.ProgressionTimeline(
            listOf(voicing, voicing), pattern, 120, false, 44100, false, false
        )
        val ticks = mutableListOf<PlaybackTick>()
        val framesBeforeChange = 128
        timeline.renderFrames(synth, FloatArray(framesBeforeChange), framesBeforeChange, ticks::add)
        assertEquals(listOf(0), ticks.map { it.stepIndex })

        synth.reconfigure(22050, 6)
        timeline.changeSampleRate(22050)
        val remainingStrum = FloatArray(5200)
        timeline.renderFrames(synth, remainingStrum, remainingStrum.size, ticks::add)
        val plan = RhythmSequencer.planRhythmStep(pattern.steps.first(), voicing, humanizeSeed = 0, bpm = timeline.clampedBpm)
        val nextOnset = (plan[1].delayMs.toDouble() * 44.1).roundToInt().let {
            ((it * .5).roundToInt() - framesBeforeChange / 2)
        }
        assertTrue(nextOnset > 0)
        val firstOnly = KarplusStrongSynth(44100, 12)
        firstOnly.triggerPluck(plan.first())
        firstOnly.renderBuffer(FloatArray(framesBeforeChange), framesBeforeChange)
        firstOnly.reconfigure(22050, 6)
        val reference = FloatArray(remainingStrum.size)
        firstOnly.renderBuffer(reference, reference.size)
        assertTrue(reference.take(nextOnset).any { abs(it) > 0.001f })
        assertTrue((0 until nextOnset).all { remainingStrum[it] == reference[it] })
        assertTrue((nextOnset until nextOnset + 128).any { abs(remainingStrum[it] - reference[it]) > 0.001f })
        timeline.renderFrames(synth, FloatArray(1024), 1024, ticks::add)
        assertEquals(listOf(0, 1), ticks.map { it.stepIndex })
    }

    @Test
    fun tablatureTimelinePlaysOnsetEventsAndEmitsStringProgress() {
        val score = TablatureScore(
            bpm = 120,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 1,
            events = listOf(
                TablatureScoreEvent(1, 0, 4, "PICK", listOf(TablatureNoteEvent(1, 0))),
                TablatureScoreEvent(1, 4, 4, "HAMMER", listOf(TablatureNoteEvent(2, 2, "HAMMER"))),
                TablatureScoreEvent(1, 8, 8, "REST", emptyList())
            )
        )
        val synth = KarplusStrongSynth(sampleRateHz = 8000, maxActiveVoices = 6)
        val timeline = RhythmSequencer.TablatureTimeline(
            score = score,
            tuning = standard,
            capo = 0,
            bpm = 120,
            loop = false,
            sampleRate = 8000,
            countInEnabled = false,
            metronomeEnabled = false
        )
        val ticks = mutableListOf<PlaybackTick>()
        val samples = FloatArray(17_000)

        timeline.renderFrames(synth, samples, 0, 16_000, ticks::add)
        timeline.renderFrames(synth, samples, 16_000, 1_000, ticks::add)

        assertTrue(samples.any { abs(it) > 0.001f })
        assertTrue(samples.asList().subList(10_000, 16_000).all { abs(it) < 0.0001f })
        assertEquals(5, ticks.first().activeStrings.single())
        assertEquals(4, ticks.first { it.stepIndex == 4 }.activeStrings.single())
        assertEquals((0..15).toList(), ticks.filterNot { it.isCountIn }.map { it.stepIndex })
        assertTrue(timeline.finished)
    }

    @Test
    fun tabArticulationsChangeTheSoundingPitch() {
        val sampleRate = 22050
        fun amplitude(samples: FloatArray, start: Int, count: Int, hz: Double): Double {
            var sine = 0.0
            var cosine = 0.0
            for (i in 0 until count) {
                val weight = 0.5 - 0.5 * cos(2 * PI * i / count)
                val angle = 2 * PI * i * hz / sampleRate
                sine += samples[start + i] * weight * sin(angle)
                cosine += samples[start + i] * weight * cos(angle)
            }
            return sine * sine + cosine * cosine
        }

        fun secondNote(source: Int, target: Int, art: String, totalSamples: Int = sampleRate): FloatArray {
            val synth = KarplusStrongSynth(sampleRate)
            val score = TablatureScore(120, 4, 4, 4f, 4, 16, 1, listOf(
                TablatureScoreEvent(1, 0, 4, "PICK", listOf(TablatureNoteEvent(1, source))),
                TablatureScoreEvent(1, 4, 12, art, listOf(TablatureNoteEvent(1, target, art)))
            ))
            val timeline = RhythmSequencer.TablatureTimeline(score, standard, 0, 120, false, sampleRate, false, false)
            return FloatArray(totalSamples).also { timeline.renderFrames(synth, it, 0, it.size) {} }
        }

        val e4 = 329.63
        val fSharp4 = 369.99
        for ((source, target, art) in listOf(Triple(0, 2, "HAMMER"), Triple(2, 0, "PULL"), Triple(0, 2, "SLIDE"))) {
            val samples = secondNote(source, target, art)
            val expected = if (target == 0) e4 else fSharp4
            val previous = if (source == 0) e4 else fSharp4
            assertTrue(amplitude(samples, 14500, 4096, expected) > 10 * amplitude(samples, 14500, 4096, previous), art)
        }
        val bend = secondNote(0, 0, "BEND_UP")
        assertTrue(amplitude(bend, 18500, 3000, fSharp4) > 10 * amplitude(bend, 18500, 3000, e4))
        val vibrato = secondNote(0, 0, "VIBRATO")
        val straight = secondNote(0, 0, "PICK")
        fun modulation(samples: FloatArray) = amplitude(samples, 12000, 9000, e4 + 5.8) /
            amplitude(samples, 12000, 9000, e4)
        assertTrue(modulation(vibrato) > 2 * modulation(straight))

        val bendRel = secondNote(0, 0, "BEND_UP_REL", sampleRate * 2)
        assertTrue(amplitude(bendRel, 25000, 3500, fSharp4) > 3 * amplitude(bendRel, 25000, 3500, e4), "BEND_UP_REL peak")
        assertTrue(amplitude(bendRel, 38500, 3500, e4) > 3 * amplitude(bendRel, 38500, 3500, fSharp4), "BEND_UP_REL release")

        val slideIn = secondNote(0, 2, "SLIDE_IN")
        assertTrue(amplitude(slideIn, 15000, 4096, fSharp4) > 8 * amplitude(slideIn, 15000, 4096, e4), "SLIDE_IN target")

        val vibBendTail = secondNote(0, 0, "VIB_BEND_TAIL", sampleRate * 2)
        assertTrue(amplitude(vibBendTail, 38500, 3500, fSharp4) > 3 * amplitude(vibBendTail, 38500, 3500, e4), "VIB_BEND_TAIL tail")

        val palmMute = secondNote(0, 0, "PALM_MUTE")
        assertTrue(amplitude(palmMute, 12000, 2000, e4) > 3 * amplitude(palmMute, 12000, 2000, fSharp4), "PALM_MUTE keeps fundamental")

        val harmonic = secondNote(0, 0, "HARMONIC")
        assertTrue(amplitude(harmonic, 13500, 3500, e4 * 2.0) > 2 * amplitude(harmonic, 13500, 3500, e4), "HARMONIC octave chime")
    }

    @Test
    fun progressionSequencerSupportsCountInAndAllBuiltInPatterns() {
        val c = VoicingGenerator.generate(ChordParser.parse("C")!!, standard, 0).first()
        val g = VoicingGenerator.generate(ChordParser.parse("G")!!, standard, 0).first()

        RhythmPatternId.entries.forEach { patternId ->
            val pattern = PresetCatalog.getRhythmPattern(patternId)
            val ticks = mutableListOf<PlaybackTick>()
            val audio = WavExporter.renderProgression(
                voicings = listOf(c, g),
                pattern = pattern,
                bpm = 120,
                durationSec = 6.5f,
                sampleRate = 22050,
                maxVoices = 6,
                countIn = true,
                metronome = true,
                ticksOut = ticks
            )
            assertTrue(audio.all { abs(it) < 1.0f })
            val countInTicks = ticks.filter { it.isCountIn }
            assertEquals(8, countInTicks.size)
            assertTrue(countInTicks.all { it.barIndex == -1 })
            val musicalTicks = ticks.filter { !it.isCountIn }
            assertEquals(16, musicalTicks.size)
            assertTrue(musicalTicks.any { it.barIndex == 0 } && musicalTicks.any { it.barIndex == 1 })
        }
    }
}
