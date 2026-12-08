package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

class DualTrackSyncClockTest {

    private val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
    private val bank = SoundBankPreset.ACOUSTIC_STEEL

    private fun buildThreeMinuteScore(): TablatureScore {
        // 120 BPM, 4/4 => 2.0 sec/bar => 90 bars = 180.0 sec
        val events = (1..90).map { measure ->
            TablatureScoreEvent(
                measure = measure,
                startTick = 0,
                durationTicks = 4,
                art = "PICK",
                notes = listOf(TablatureNoteEvent(stringNumber = 1, fret = measure % 12))
            )
        }
        return TablatureScore(
            bpm = 120,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 90,
            events = events
        )
    }

    @Test
    fun startAtSecSupportsSubTickStartAndSpeedScaledClockOverThreeMinutes() {
        val score = buildThreeMinuteScore()
        val sampleRate = 22050

        // Sub-tick start at 60.25s (bar 31, fractional tick inside beat 1)
        val subTickRenderer = ScorePcmRenderer.tablature(
            score = score,
            tuning = tuning,
            capo = 0,
            bpm = 120,
            bank = bank,
            brightness = bank.brightness,
            loop = false,
            countIn = false,
            metronome = false,
            sampleRate = sampleRate,
            playbackSpeed = 1.0f,
            startAtSec = 60.25
        )
        assertTrue(
            abs(subTickRenderer.scoreTimeSecAtPlayedFrames(0L) - 60.25) < 0.002,
            "Expected sub-tick start ~60.25s, got ${subTickRenderer.scoreTimeSecAtPlayedFrames(0L)}"
        )

        // Speed-scaled clock drift test across 180s timeline (0.75x and 0.5x)
        for (speed in listOf(0.75f, 0.5f)) {
            val renderer = ScorePcmRenderer.tablature(
                score = score,
                tuning = tuning,
                capo = 0,
                bpm = 120,
                bank = bank,
                brightness = bank.brightness,
                loop = false,
                countIn = false,
                metronome = false,
                sampleRate = sampleRate,
                playbackSpeed = speed,
                startAtSec = 0.0
            )
            val buf = ShortArray(4096)
            var totalFrames = 0L
            var maxDriftSec = 0.0
            val nextCheckpointFrames = sampleRate * 10L
            var checkpoint = nextCheckpointFrames

            while (!renderer.finished) {
                val rendered = renderer.render(buf) {}
                if (rendered <= 0) break
                totalFrames += rendered.toLong()
                if (totalFrames >= checkpoint) {
                    val actualScoreTime = renderer.scoreTimeSecAtPlayedFrames(totalFrames)
                    val expectedScoreTime = (totalFrames.toDouble() / sampleRate) * speed
                    val drift = abs(actualScoreTime - expectedScoreTime)
                    if (drift > maxDriftSec) maxDriftSec = drift
                    checkpoint += nextCheckpointFrames
                }
                // Stop once score timeline reaches >= 180.0s
                if ((totalFrames.toDouble() / sampleRate) * speed >= 180.0) break
            }

            assertTrue(
                renderer.scoreTimeSecAtPlayedFrames(totalFrames) >= 179.5,
                "Expected clock to reach >=179.5s at speed=$speed, reached ${renderer.scoreTimeSecAtPlayedFrames(totalFrames)}"
            )
            assertTrue(
                maxDriftSec < 0.030,
                "Dual-track sync clock drift at speed=$speed over 180s exceeded 30ms: ${maxDriftSec * 1000.0}ms"
            )
        }
    }
}
