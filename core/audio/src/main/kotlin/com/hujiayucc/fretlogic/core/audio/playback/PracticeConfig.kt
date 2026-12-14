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
    val bpm get() = config.tempo(completed)
    fun interrupted() { complete = false }
    fun wrap() {
        if (complete) completed++
        complete = true
    }
}
