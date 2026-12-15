package com.hujiayucc.fretlogic.core.audio.engine

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PlaybackSource { PROGRESSION, SCORE, PRACTICE, FILE }

/** A session stays active while paused. Its id rejects controls from a previous notification. */
data class PlaybackTransport(
    val id: Long,
    val source: PlaybackSource,
    val barCount: Int,
    val stepsPerBar: Int,
    val canPause: Boolean,
    val paused: Boolean = false
) {
    val canSkip: Boolean get() = !paused && barCount > 1 && source != PlaybackSource.PRACTICE
}

internal class PlaybackGate {
    private val lock = ReentrantLock()
    private val resumed = lock.newCondition()
    private val state = MutableStateFlow<PlaybackTransport?>(null)
    val transport = state.asStateFlow()
    private var nextId = 0L

    fun start(source: PlaybackSource, bars: Int, steps: Int, canPause: Boolean) = lock.withLock {
        state.value = PlaybackTransport(++nextId, source, bars, steps, canPause)
        resumed.signalAll()
    }

    fun setPaused(id: Long, paused: Boolean): Boolean = lock.withLock {
        val active = state.value ?: return false
        if (active.id != id || !active.canPause) return false
        if (active.paused != paused) state.value = active.copy(paused = paused)
        if (!paused) resumed.signalAll()
        true
    }

    fun finish() = lock.withLock {
        state.value = null
        resumed.signalAll()
    }

    // Only the writer thread calls this, outside the track/timeline locks. In the normal
    // playing case there is no lock, allocation or system audio call per buffer.
    fun checkpoint(output: AudioOutput, started: Boolean) {
        val session = state.value ?: return
        if (!session.paused) return
        if (started) output.holdPlayback()
        val resume = lock.withLock {
            while (state.value?.id == session.id && state.value?.paused == true) resumed.await()
            state.value?.id == session.id
        }
        if (started && resume) output.continuePlayback()
    }
}
