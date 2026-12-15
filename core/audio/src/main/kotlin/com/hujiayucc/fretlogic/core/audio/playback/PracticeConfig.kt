package com.hujiayucc.fretlogic.core.audio.playback

/** Inclusive, zero-based bars. No document tempo is modified. */
data class PracticeConfig(
    val first: Int, val last: Int, val initialBpm: Int, val targetBpm: Int,
    val repeats: Int = 3, val step: Int = 5, val countIn: Boolean = false
) {
    init {
        require(first >= 0 && last >= first && initialBpm in 20..240 && targetBpm in initialBpm..240)
        require(repeats in 1..99 && step in 0..100)
    }
    fun tempo(completed: Int) = minOf(targetBpm.toLong(), initialBpm + completed.toLong() / repeats * step).toInt()
}

class PracticeSession(val config: PracticeConfig) {
    var completed = 0
        private set
    private var complete = true
    private val requested = java.util.concurrent.atomic.AtomicInteger()
    private var baseTempo = config.initialBpm
    private var baseRound = 0
    val bpm get() = minOf(config.targetBpm.toLong(),
        baseTempo + (completed - baseRound).toLong() / config.repeats * config.step).toInt()

    /** Keep the current beat grid intact. The audio thread applies the last request at the next wrap. */
    fun nextTempo(bpm: Int): Boolean {
        if (bpm !in 20..config.targetBpm) return false
        requested.set(bpm)
        return true
    }
    fun interrupted() { complete = false }
    fun wrap() {
        if (complete) completed++
        val change = requested.getAndSet(0)
        if (change != 0) {
            baseTempo = change
            baseRound = completed
        }
        complete = true
    }
}
