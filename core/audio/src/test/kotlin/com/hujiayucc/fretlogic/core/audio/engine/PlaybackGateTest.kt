package com.hujiayucc.fretlogic.core.audio.engine

import com.hujiayucc.fretlogic.core.audio.model.AudioBitDepth
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.playback.PcmEncoder
import com.hujiayucc.fretlogic.core.audio.playback.ScorePcmRenderer
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.*

class PlaybackGateTest {
    private open class TestTrack : AudioOutput(48000, 512, PcmEncoder(AudioBitDepth.PCM16, 1024), 2) {
        val held = CountDownLatch(1)
        var resumed = 0
        override val playbackHeadPosition = 0
        override val underrunCount = 0
        override fun holdPlayback() = held.countDown()
        override fun continuePlayback() { resumed++ }
        override fun play() { error("Must not restart or flush the track") }
        override fun pause() = error("Must not stop the track")
        override fun writeBytes(bytes: ByteArray, count: Int) = Unit
        override fun close() = Unit
    }

    @Test fun pausedWriterResumesOnlyForTheSameLiveSession() {
        repeat(3) { action ->
            val gate = PlaybackGate()
            val track = TestTrack()
            gate.start(PlaybackSource.SCORE, 8, 4, true)
            val session = requireNotNull(gate.transport.value)
            assertTrue(session.canSkip)
            assertTrue(gate.setPaused(session.id, true))
            assertFalse(requireNotNull(gate.transport.value).canSkip)
            val finished = CountDownLatch(1)
            val writer = thread(isDaemon = true) {
                gate.checkpoint(track, true)
                finished.countDown()
            }
            try {
                assertTrue(track.held.await(2, TimeUnit.SECONDS))
                assertEquals(1L, finished.count)
                when (action) {
                    0 -> assertTrue(gate.setPaused(session.id, false))
                    1 -> gate.finish()
                    else -> gate.start(PlaybackSource.FILE, 0, 0, true)
                }
                assertTrue(finished.await(2, TimeUnit.SECONDS))
                assertEquals(if (action == 0) 1 else 0, track.resumed)
                if (action != 0) assertFalse(gate.setPaused(session.id, true))
            } finally {
                gate.finish()
                writer.join(2000)
            }
        }
    }

    @Test fun pausingDuringScorePlaybackPreservesEverySampleAndCursorPosition() {
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val bank = SoundBankPreset.ACOUSTIC_STEEL
        val events = (1..2).map { TablatureScoreEvent(it, 0, 2, "PICK", listOf(TablatureNoteEvent(it, it))) }
        val score = TablatureScore(120, 1, 4, 1f, 2, 2, 2, events)

        fun render(pause: Boolean): Pair<ByteArray, List<Pair<Int, Int>>> {
            val gate = PlaybackGate()
            gate.start(PlaybackSource.SCORE, 2, 2, true)
            val id = requireNotNull(gate.transport.value).id
            val output = ByteArrayOutputStream()
            val cursor = mutableListOf<Pair<Int, Int>>()
            var starts = 0
            val track = object : TestTrack() {
                override val playbackHeadPosition: Int get() = output.size() / 4
                override fun play() { starts++ }
                override fun writeBytes(bytes: ByteArray, count: Int) {
                    output.write(bytes, 0, count)
                    if (pause && playbackHeadPosition == 1536) check(gate.setPaused(id, true))
                }
            }
            val renderer = ScorePcmRenderer.tablature(score, tuning, 0, 120, bank, bank.brightness,
                false, false, false, sampleRate = track.sampleRate)
            val task = FutureTask<Unit> {
                streamScore(track, renderer, DoubleArray(1024), { gate.transport.value?.id == id },
                    { bank }, {}, { cursor.add(it.barIndex to it.stepIndex) }, gate)
            }
            val writer = thread(isDaemon = true) { task.run() }
            try {
                if (pause) {
                    assertTrue(track.held.await(3, TimeUnit.SECONDS))
                    assertFalse(task.isDone)
                    assertEquals(1536, track.playbackHeadPosition)
                    assertTrue(gate.setPaused(id, false))
                }
                task.get(5, TimeUnit.SECONDS)
                assertEquals(1, starts)
                assertEquals(if (pause) 1 else 0, track.resumed)
                return output.toByteArray() to cursor
            } finally {
                gate.finish()
                writer.join(2000)
            }
        }

        val continuous = render(false)
        val resumed = render(true)
        assertTrue(continuous.first.size >= 48000 * 4)
        assertEquals(setOf(0, 1), continuous.second.map { it.first }.toSet())
        assertEquals(continuous.second, resumed.second)
        assertContentEquals(continuous.first, resumed.first)
    }

    @Test fun onlySupportedTransportsCanPauseOrSkip() {
        val gate = PlaybackGate()
        gate.start(PlaybackSource.FILE, 0, 0, false)
        val usb = requireNotNull(gate.transport.value)
        assertFalse(gate.setPaused(usb.id, true))
        assertFalse(usb.canSkip)
        gate.start(PlaybackSource.PRACTICE, 3, 8, true)
        val practice = requireNotNull(gate.transport.value)
        assertFalse(practice.canSkip)
        assertFalse(gate.setPaused(usb.id, true))
        assertTrue(gate.setPaused(practice.id, true))
        assertTrue(gate.setPaused(practice.id, false))
        gate.finish()
        assertNull(gate.transport.value)
    }
}
