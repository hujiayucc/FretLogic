package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.technique

/** A tie extends the lifetime of the string, never the clock of the original gesture. */
internal data class StringGate(val origin: Int, val through: Int, val stop: Int?)

/** Per-string ownership also prevents a stale note-off from stopping a subsequent pluck. */
internal fun TablatureScore.stringGates(events: List<TablatureScoreEvent>): Map<Pair<Int, Int>, StringGate> {
    val ties = techniqueSpans.filter { it.art == "TIE" }.associate {
        (it.end.absoluteTick(measureTicks) to it.end.stringNumber) to it.start.absoluteTick(measureTicks)
    }
    val gates = mutableMapOf<Pair<Int, Int>, StringGate>()
    val previous = mutableMapOf<Int, Pair<Int, Int>>()
    val chains = mutableMapOf<Pair<Int, Int>, MutableList<Int>>()
    for (event in events.sortedWith(compareBy({ it.measure }, { it.startTick }))) {
        val tick = (event.measure - 1) * measureTicks + event.startTick
        for (note in event.notes) {
            val string = note.stringNumber
            val last = previous[string]
            val tied = note.art == "TIE" && last?.second == note.fret &&
                (ties[tick to string] ?: last.first) == last.first
            val origin = if (tied) gates.getValue(last.first to string).origin else tick
            val stop = note.durationTicks?.let { tick + it }
            val gate = StringGate(origin, tick, stop)
            gates[tick to string] = gate
            if (tied) chains.getOrPut(origin to string) { mutableListOf(origin) }.add(tick)
            if (note.technique.isUnpitched) previous.remove(string)
            else previous[string] = tick to note.fret
        }
    }
    for ((start, ticks) in chains) {
        val gate = gates.getValue(ticks.last() to start.second)
        for (tick in ticks) gates[tick to start.second] = gate
    }
    return gates
}
