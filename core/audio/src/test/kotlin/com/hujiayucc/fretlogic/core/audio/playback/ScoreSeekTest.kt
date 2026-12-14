package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.audio.engine.KarplusStrongSynth
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import kotlin.test.*

class ScoreSeekTest {
    private val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
    private val bank = SoundBankPreset.ACOUSTIC_STEEL
    private val events = (1..4).map { TablatureScoreEvent(it, 0, 2, "PICK", listOf(TablatureNoteEvent(it, it))) }
    private val score = TablatureScore(120, 1, 4, 1f, 2, 2, 4, events)

    private fun tab(start: Int, countIn: Boolean = false, loop: Boolean = false) = ScorePcmRenderer.tablature(
        score, tuning, 0, 120, bank, bank.brightness, loop, countIn, false, start)

    @Test fun projectChordReferenceSoundsLikeItsExplicitFretWithoutRegisteringGlobally() {
        val major = requireNotNull(ChordParser.parse("C")).quality
        val custom = major.copy(id = "local", suffix = "myadd", builtIn = null, aliases = emptyList(), isCustom = true)
        val symbol = "Cmyadd"
        val chord = requireNotNull(ChordParser.parse(symbol, listOf(custom)))
        val voicing = VoicingGenerator.generateShapeOnCapo(chord, tuning, 0, 1).first()
        val string = voicing.strings.first { it.absoluteFret != null }
        val note = TablatureNoteEvent(tuning.stringCount - string.stringIndex, requireNotNull(string.absoluteFret))
        fun samples(n: TablatureNoteEvent, qualities: List<ChordQualitySpec>): ShortArray {
            val input = score.copy(events = listOf(TablatureScoreEvent(1, 0, 2, "PICK", listOf(n))),
                chordMarks = listOf(TablatureChordMark(1, 0, symbol)), playbackQualities = qualities)
            val renderer = ScorePcmRenderer.tablature(input, tuning, 0, 120, bank, bank.brightness, false, false, false)
            return ShortArray(8192).also { renderer.render(it) {} }
        }
        val explicit = samples(note, emptyList())
        val x = note.copy(fret = 0, chordReference = true)
        assertTrue(explicit.any { it.toInt() != 0 })
        assertContentEquals(explicit, samples(x, listOf(custom)))
        assertFalse(explicit.contentEquals(samples(x, emptyList())))
        assertNull(ChordParser.parse(symbol))
    }

    @Test fun practiceWrapsOnTheExactFrameAndStepsOnlyAfterCompletePasses() {
        val plan = PracticeConfig(1, 1, 120, 150, 2, 20, countIn = true)
        val renderer = tab(1, countIn = true, loop = true).practice(plan)
        val starts = mutableListOf<Pair<Long, Int>>()
        val pcm = ShortArray(1024)
        while (starts.size < 5) renderer.renderTimed(pcm) { frame, tick ->
            if (!tick.isCountIn) {
                assertEquals(1, tick.barIndex)
                if (tick.stepIndex == 0) starts += frame to tick.practiceBpm
            }
        }
        assertEquals(listOf(120, 120, 140, 140, 150), starts.map { it.second })
        assertEquals(renderer.sampleRate * 3L / 2, starts[2].first)
        val session = PracticeSession(plan)
        session.interrupted()
        session.wrap()
        assertEquals(0, session.completed)
        session.wrap()
        assertEquals(1, session.completed)
    }

    @Test fun selectedRateDrivesBothScoreClocksIncludingTailAndSeek() {
        val shapes = listOf("C", "D", "E", "F").map { VoicingGenerator.generate(ChordParser.parse(it)!!, tuning).first() }
        val pattern = RhythmPattern("rate-test", beatsPerBar = 1, stepsPerBar = 2,
            steps = listOf(RhythmStep(0, BeatActionType.STRUM_DOWN)))
        for (rate in listOf(22050, 44100, 48000, 96000)) {
            val tab = ScorePcmRenderer.tablature(score, tuning, 0, 120, bank, bank.brightness, false, false, false, sampleRate = rate)
            val chords = ScorePcmRenderer.chords(shapes, pattern, 120, bank, bank.brightness, false, false, false, sampleRate = rate)
            for (renderer in listOf(tab, chords)) {
                renderer.seekToBar(3)
                var frames = 0
                val ticks = mutableListOf<Pair<Long, Int>>()
                val pcm = ShortArray(2048)
                while (!renderer.finished) frames += renderer.renderTimed(pcm) { frame, tick ->
                    assertEquals(3, tick.barIndex)
                    ticks += frame to tick.stepIndex
                }
                assertEquals(rate + rate / 2, frames)
                assertEquals(listOf(0L to 0, (rate + 2L) / 4 to 1), ticks)
            }
        }
    }

    @Test fun seekClearsPreviousVoicesAndResetsOnlyTheAudioClock() {
        val running = tab(0)
        running.render(ShortArray(8192)) {}
        for (target in listOf(3, 1, 1, 0)) {
            running.seekToBar(target)
            val actual = ShortArray(8192)
            val expected = ShortArray(actual.size)
            val ticks = mutableListOf<Pair<Long, PlaybackTick>>()
            running.renderTimed(actual) { frame, tick -> ticks += frame to tick }
            tab(target).render(expected) {}
            assertContentEquals(expected, actual)
            assertTrue(actual.any { it != 0.toShort() })
            assertEquals(listOf(0L to PlaybackTick(target, 0, setOf(5 - target))), ticks)
        }
    }

    @Test fun lastBarPlaysOnceWithItsTailAndCanBeSoughtAgainAfterTheEnd() {
        val renderer = tab(3)
        var frames = 0
        val seen = mutableListOf<PlaybackTick>()
        val buffer = ShortArray(2048)
        while (!renderer.finished) frames += renderer.render(buffer, seen::add)
        assertEquals(24_000 + ScorePcmRenderer.SAMPLE_RATE, frames)
        assertEquals(listOf(3 to 0, 3 to 1), seen.map { it.barIndex to it.stepIndex })
        renderer.seekToBar(0)
        assertFalse(renderer.finished)
        renderer.render(ShortArray(2)) { assertEquals(0, it.barIndex) }
    }

    @Test fun countInRunsOnceOnStartAndLiveSeeksLoopBackToTheFirstBar() {
        val renderer = tab(3, countIn = true, loop = true)
        val seen = mutableListOf<PlaybackTick>()
        renderer.render(ShortArray(2 * 24_001), seen::add)
        assertEquals(listOf(-1, -1, 3), seen.map { it.barIndex })
        seen.clear()
        renderer.seekToBar(3)
        renderer.render(ShortArray(2 * 24_001), seen::add)
        assertEquals(listOf(3, 3, 0), seen.map { it.barIndex })
        assertTrue(seen.none { it.isCountIn })
    }

    @Test fun chordScoresUseOriginalBarNumbersForStereoAndAlternateTunings() {
        val pattern = RhythmPattern("fixture", beatsPerBar = 1, stepsPerBar = 1,
            steps = listOf(RhythmStep(0, BeatActionType.STRUM_DOWN)))
        fun shapes(t: Tuning) = listOf("C", "D", "G").map { VoicingGenerator.generate(ChordParser.parse(it)!!, t).first() }
        val stereo = ScorePcmRenderer.chords(shapes(tuning), pattern, 120, bank, bank.brightness, true, false, false, 2)
        val ticks = mutableListOf<PlaybackTick>()
        stereo.render(ShortArray(2 * 24_001), ticks::add)
        assertEquals(listOf(2, 0), ticks.map { it.barIndex })
        ticks.clear()
        val ukulele = Tuning("uke", null, "Ukulele", listOf(67, 60, 64, 69))
        val mono = RhythmSequencer.ProgressionTimeline(shapes(ukulele), pattern, 120, false, 8000, true, false, 2)
        mono.renderFrames(KarplusStrongSynth(8000), FloatArray(8001), 8001, ticks::add)
        assertEquals(listOf(-1, 2), ticks.map { it.barIndex })
        assertTrue(mono.finished)
    }
}
