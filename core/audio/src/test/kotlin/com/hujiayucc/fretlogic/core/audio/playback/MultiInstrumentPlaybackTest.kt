package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId.*
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.*

class MultiInstrumentPlaybackTest {
    private val standard = TuningCatalog.get(TuningPresetId.STANDARD)
    private val rates = listOf(22050, 44100, 48000, 96000)
    private val all = InstrumentId.entries.toList()
    private val groups = (0 until (1 shl all.size)).map { mask ->
        all.filterIndexed { i, _ -> (mask and (1 shl i)) != 0 }
    }
    private val steel = ACOUSTIC_STEEL.soundBank
    private val duet = listOf(ELECTRIC_CLEAN, FINGERSTYLE_BASS)

    private fun note(bar: Int, fret: Int = 5, art: String = "PICK", string: Int = 3, tick: Int = 0) =
        TablatureScoreEvent(bar, tick, 4, art, listOf(TablatureNoteEvent(string, fret, art, .25f)))

    private fun tab(vararg events: TablatureScoreEvent, bars: Int = 2) =
        TablatureScore(120, 1, 4, 1f, 4, 4, bars, events.toList())

    private fun TablatureScore.assign(bar: Int, ids: List<InstrumentId>) = withMeasureInstruments(setOf(bar), ids)

    private fun render(score: TablatureScore, bank: SoundBankPreset = steel, rate: Int = 22050,
        start: Int = 0, sec: Double? = null, speed: Float = 1f, click: Boolean = false, loop: Boolean = false) =
        ScorePcmRenderer.tablature(score, standard, 0, 120, bank, bank.brightness, loop, false, click,
            start, rate, playbackSpeed = speed, startAtSec = sec)

    private fun ScorePcmRenderer.pcm(seconds: Double): ShortArray {
        val frames = (seconds * sampleRate).roundToInt()
        return ShortArray(2 * frames).also {
            assertEquals(frames, render(it) {})
            assertEquals(0, nonFiniteSamples)
            assertTrue(peakBeforePcm <= .891251)
            assertTrue(it.all { v -> abs(v.toInt()) < 29205 })
        }
    }

    @Test fun everyPairOfAssignmentsUsesOnlyItsOwnSelectionOrTheCurrentDefault() {
        assertEquals(32, groups.size)
        assertEquals(SoundBankPreset.entries.toSet(), all.map { it.soundBank }.toSet())
        for (a in groups) for (b in groups) {
            val plan = ScoreInstrumentPlan.tablature(tab().assign(1, a).assign(2, b))
            val chords = ScoreInstrumentPlan.chords(2, listOf(a, b))
            for (global in SoundBankPreset.entries) {
                for (route in listOf(plan, chords)) {
                    assertEquals(a.map { it.soundBank }.ifEmpty { listOf(global) }, route.at(0, global))
                    assertEquals(b.map { it.soundBank }.ifEmpty { listOf(global) }, route.at(1, global))
                }
            }
        }
    }

    @Test fun lateGlobalChangesAffectOnlyUnassignedAttacksEvenWithinOneBar() {
        val score = tab(note(1), note(1, 7, tick = 2), note(2), note(3), bars = 3)
            .assign(2, listOf(ACOUSTIC_STEEL))
        val fixed = render(score.assign(1, listOf(ACOUSTIC_STEEL)).assign(3, duet))
        val control = render(score.assign(1, listOf(ACOUSTIC_STEEL)).assign(3, duet))
        val live = render(score)
        val original = render(score)
        for (renderer in listOf(fixed, control, live, original)) renderer.pcm(.1)
        for (renderer in listOf(fixed, live)) renderer.selectInstrument(ELECTRIC_OVERDRIVE.soundBank)
        assertContentEquals(control.pcm(1.4), fixed.pcm(1.4))
        val changed = live.pcm(.4)
        val prior = original.pcm(.4)
        assertContentEquals(prior.copyOf(6000), changed.copyOf(6000))
        assertFalse(changed.contentEquals(prior))
        live.seekToBar(1)
        assertContentEquals(render(score, start = 1).pcm(.45), live.pcm(.45))
        live.seekToBar(2)
        assertContentEquals(render(score, ELECTRIC_OVERDRIVE.soundBank, start = 2).pcm(.45), live.pcm(.45))
    }

    @Test fun changedInstrumentDoesNotReprocessOrCutTheOldString() {
        for (rate in rates) {
            val song = tab(note(1, art = "LET_RING"), note(2, string = 1))
                .assign(2, listOf(ELECTRIC_OVERDRIVE))
            val old = render(song.copy(events = song.events.take(1)), rate = rate).pcm(1.0)
            val next = render(song.copy(events = song.events.drop(1)), rate = rate).pcm(1.0)
            val mix = render(song, rate = rate).pcm(1.0)
            assertTrue((rate until mix.size).any { abs(old[it].toInt()) > 100 })
            assertTrue((rate until mix.size).any { abs(next[it].toInt()) > 100 })
            // Below the soft knee the floating point buses must sum to within PCM rounding error.
            assertTrue(mix.indices.all { abs(mix[it] - old[it] - next[it]) <= 1 }, "tail or FX leak at $rate")
        }
    }

    @Test fun bothPartsOfADuetAreAudibleAndKeepTheirOwnOctave() {
        val clean = render(tab(note(1)), ELECTRIC_CLEAN.soundBank).pcm(.5)
        val bass = render(tab(note(1)), FINGERSTYLE_BASS.soundBank).pcm(.5)
        val pair = render(tab(note(1)).assign(1, duet)).pcm(.5)
        fun projection(reference: ShortArray): Double {
            val power = reference.sumOf { it.toDouble() * it }
            return reference.indices.sumOf { reference[it].toDouble() * pair[it] } / power
        }
        // C3 and C4 share some harmonics, but neither voice may disappear or play twice.
        assertTrue(projection(clean) in .35..1.0, "clean projection " + projection(clean))
        assertTrue(projection(bass) in .35..1.0, "bass projection " + projection(bass))
    }

    @Test fun seekRestoresDifferentInstrumentsRingingOnTheSameWrittenString() {
        val song = tab(note(1, 3), note(2, 7), bars = 3)
            .assign(1, listOf(ACOUSTIC_STEEL)).assign(2, listOf(ELECTRIC_CLEAN))
            .withTechniqueSpan(TablatureTechniqueSpan("LET_RING", TablaturePosition(1, 0),
                TablaturePosition(3, 2))).getOrThrow()
        for (start in listOf(.5, .617, 1.0)) {
            val a = render(song.copy(events = song.events.take(1)), sec = start).pcm(.2)
            val b = render(song.copy(events = song.events.drop(1)), sec = start).pcm(.2)
            val combined = render(song, sec = start).pcm(.2)
            assertTrue(a.any { abs(it.toInt()) > 100 } && b.any { abs(it.toInt()) > 100 })
            assertTrue(combined.indices.all { abs(combined[it] - a[it] - b[it]) <= 1 }, "Missing layer at $start")
        }
    }

    @Test fun subTickLoopRestoresARingAndNeverEmitsTheFirstBarAtTheEnd() {
        val ring = tab(note(1), bars = 3).assign(1, duet)
            .withTechniqueSpan(TablatureTechniqueSpan("LET_RING", TablaturePosition(1, 0),
                TablaturePosition(3, 2))).getOrThrow()
        for (rate in rates) for (speed in listOf(.5f, .75f, 1f, 1.5f)) {
            val fromA = render(ring, rate = rate, sec = .617, speed = speed)
            val start = fromA.pcm(.2)
            assertTrue(start.any { abs(it.toInt()) > 50 })
            assertContentEquals(start, render(ring, NYLON_CLASSICAL.soundBank, rate, sec = .617, speed = speed).pcm(.2))
            val ticks = mutableListOf<PlaybackTick>()
            val pcm = ShortArray(4096)
            while (!fromA.finished) fromA.render(pcm, ticks::add)
            assertTrue(ticks.isNotEmpty() && ticks.all { it.barIndex in 1..2 })
        }
    }

    @Test fun tiesRetainOriginalLayersAndBendTimeThroughChangesAndSeeks() {
        val tied = tab(note(1, art = "BEND_UP"), note(2, art = "TIE")).assign(1, duet)
        val switched = tied.assign(2, listOf(NYLON_CLASSICAL))
        val held = tied.copy(events = tied.events.take(1))
        for (rate in rates) {
            assertContentEquals(render(held, rate = rate).pcm(1.0), render(switched, rate = rate).pcm(1.0))
            val sought = render(switched, rate = rate)
            sought.pcm(.3)
            sought.seekToBar(1)
            val restarted = sought.pcm(.3)
            assertContentEquals(render(tied, rate = rate, sec = .5).pcm(.3), restarted)
            assertTrue(restarted.any { abs(it.toInt()) > 100 })
            for (speed in listOf(.5f, 1f, 1.5f)) {
                val subTick = render(switched, rate = rate, sec = .617, speed = speed)
                assertEquals(.617, subTick.scoreTimeSecAtPlayedFrames(0), .0001)
                val partial = subTick.pcm(.15)
                assertTrue(partial.any { abs(it.toInt()) > 100 })
                assertContentEquals(render(tied, rate = rate, sec = .617, speed = speed).pcm(.15), partial)
            }
        }
    }

    @Test fun layersDoNotMultiplyTheClickAndHaveNoBoundarySpikes() {
        val rests = tab().assign(1, all).assign(2, duet)
        assertContentEquals(render(tab(), click = true).pcm(2.0), render(rests, click = true).pcm(2.0))
        val chord = TablatureScoreEvent(2, 0, 4, "CHORD", listOf(3, 3, 2, 0, 1, 0).mapIndexed { i, fret ->
            TablatureNoteEvent(6 - i, fret, "ACCENT", 1f)
        })
        for (rate in rates) for (group in groups.drop(1)) {
            val score = tab(note(1, art = "LET_RING"), chord).assign(2, group)
            val data = render(score, rate = rate, click = true).pcm(2.0)
            assertTrue(data[0] == 0.toShort() && data.last() == 0.toShort())
            for (ch in 0..1) {
                var sum = 0L
                for (i in ch until data.size step 2) sum += data[i]
                assertTrue(abs(sum.toDouble()) / (32768.0 * data.size / 2.0) < .001)
                fun step(i: Int) = abs(data[i + ch] - data[i + ch - 2])
                val nearby = (rate - rate / 50 until rate step 2).maxOf(::step)
                assertTrue(step(rate) <= maxOf(656, nearby * 2), "$group $rate step=${step(rate)}")
            }
        }
    }

    @Test fun chordSheetsRouteOnTheSameClockIncludingAlternateTunings() {
        val pattern = RhythmPattern("test", beatsPerBar = 1, stepsPerBar = 1,
            steps = listOf(RhythmStep(0, BeatActionType.STRUM_DOWN)))
        val tunings = listOf(standard, Tuning("uke", openMidiNotes = listOf(67, 60, 64, 69)),
            Tuning("seven", openMidiNotes = listOf(35) + standard.openMidiNotes))
        for (tuning in tunings) {
            val shapes = listOf("C", "G").map { VoicingGenerator.generate(ChordParser.parse(it)!!, tuning).first() }
            fun chords(ids: List<List<InstrumentId>>, bank: SoundBankPreset) = ScorePcmRenderer.chords(
                shapes, pattern, 120, bank, bank.brightness, true, false, false, 1, 22050, instruments = ids)
            val fromBarTwo = chords(listOf(emptyList(), duet), steel)
            val otherDefault = chords(listOf(emptyList(), duet), NYLON_CLASSICAL.soundBank)
            val start = fromBarTwo.pcm(.5)
            assertTrue(start.any { it.toInt() != 0 })
            assertContentEquals(start, otherDefault.pcm(.5))
            assertFalse(fromBarTwo.pcm(.5).contentEquals(otherDefault.pcm(.5)))
        }
    }

    @Test fun wavMatchesStreamingAcrossSlidesLayerChangesAndHeldNotes() {
        val events = listOf(note(1, 3, "LET_RING", 5), note(1, 3, tick = 2), note(2, 7, "SLIDE_UP"),
            note(3, 5, "BEND_UP"), note(4, 5, "TIE"), note(5, 7, "VIBRATO"), note(6, 3, "SLIDE_DOWN"))
        val score = tab(*events.toTypedArray(), bars = 6)
            .assign(1, listOf(ACOUSTIC_STEEL, ELECTRIC_CLEAN)).assign(2, duet)
            .assign(3, listOf(ELECTRIC_OVERDRIVE)).assign(4, listOf(NYLON_CLASSICAL)).assign(5, all)
        for (rate in rates) {
            val wav = File("build/test-audio/ensemble/changes_$rate.wav")
            val exporter = render(score, rate = rate)
            WavExporter.writeScoreStereo16BitWav(wav, exporter)
            val samples = ShortArray(8 * rate)
            ByteBuffer.wrap(wav.readBytes(), 44, samples.size * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
            assertEquals(44L + samples.size * 2L, wav.length())
            assertContentEquals(render(score, rate = rate).pcm(4.0), samples)
            assertEquals(0, exporter.nonFiniteSamples)
            assertTrue(exporter.peakBeforePcm in .001..0.891251)
        }
    }
}
