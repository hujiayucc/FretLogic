package com.hujiayucc.fretlogic.core.audio.engine

import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.playback.ScorePcmRenderer
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick

private data class TimedTick(val frame: Long, val position: PlaybackTick)

internal fun streamScore(
    output: AudioOutput, score: ScorePcmRenderer, pcm: DoubleArray, current: () -> Boolean,
    instrument: () -> SoundBankPreset, onFrames: (Long) -> Unit, emitTick: (PlaybackTick) -> Unit,
    gate: PlaybackGate? = null
) {
    score.prepareLiveDefaults()
    val ticks = ArrayDeque<TimedTick>()
    var lastHead = 0L
    var played = 0L
    fun updatePosition() {
        val head = output.playbackHeadPosition.toLong() and 0xffffffffL
        played += (head - lastHead) and 0xffffffffL
        lastHead = head
        onFrames(played)
        while (current() && ticks.isNotEmpty() && ticks.first().frame <= played) emitTick(ticks.removeFirst().position)
    }
    // Start before a blocking write could overfill a stopped track.
    val blockFrames = pcm.size / 2
    val prefill = minOf(12 * blockFrames, output.bufferSizeInFrames / blockFrames * blockFrames)
        .coerceAtLeast(1)
    var totalFrames = 0L
    var started = false
    while (current() && !score.finished) {
        gate?.checkpoint(output, started)
        if (!current()) return
        score.selectInstrument(instrument())
        val frames = score.renderTimed(pcm) { frame, tick -> ticks.addLast(TimedTick(frame, tick)) }
        var copied = 0
        while (current() && copied < frames * 2) {
            val n = output.write(pcm, copied, frames * 2 - copied)
            if (n <= 0) return
            copied += n
        }
        totalFrames += frames
        // Prime the device buffer before starting the audio clock.
        if (!started && (totalFrames >= prefill || score.finished)) {
            output.play()
            started = true
        }
        if (started) updatePosition()
    }
    // A streaming track keeps requesting samples until it is stopped. Queue a short
    // silent guard after the musical tail so draining the last frame is not an underrun.
    if (current() && score.finished) {
        pcm.fill(0.0)
        repeat(2) {
            var offset = 0
            while (current() && offset < pcm.size) {
                val n = output.write(pcm, offset, pcm.size - offset)
                if (n <= 0) return
                offset += n
            }
        }
    }
    while (current() && played < totalFrames) {
        gate?.checkpoint(output, started)
        if (!current()) return
        Thread.sleep(8)
        updatePosition()
    }
}
