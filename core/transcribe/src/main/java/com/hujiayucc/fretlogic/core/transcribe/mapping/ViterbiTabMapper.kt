package com.hujiayucc.fretlogic.core.transcribe.mapping

import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.transcribe.api.QuantizedNote
import com.hujiayucc.fretlogic.core.transcribe.api.QuantizedSequence
import com.hujiayucc.fretlogic.core.transcribe.api.TabMapper
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import kotlin.math.abs

class ViterbiTabMapper : TabMapper {

    private data class PlacedNote(
        val note: QuantizedNote,
        val stringIdx: Int,
        val writtenFret: Int
    )

    private data class SliceState(
        val placed: List<PlacedNote>,
        val anchorFret: Float,
        val staticCost: Float
    )

    override fun mapToTablatureScore(
        sequence: QuantizedSequence,
        config: TranscriptionConfig
    ): TablatureScore {
        val beatsPerBar = sequence.timeSignatureNum * 4f / sequence.beatUnit
        val detectedChords = if (config.detectChords) {
            ChromaChordDetector.detectMeasureChords(sequence)
        } else {
            emptyList()
        }
        val baseScore = TablatureScore(
            bpm = sequence.bpm,
            timeSignatureNumerator = sequence.timeSignatureNum,
            beatUnit = sequence.beatUnit,
            beatsPerBar = beatsPerBar,
            ticksPerBeat = sequence.ticksPerBeat,
            measureTicks = sequence.measureTicks,
            measureCount = sequence.measureCount,
            events = emptyList(),
            systemEndMeasures = listOf(sequence.measureCount),
            chordMarks = detectedChords
        )
        if (sequence.notes.isEmpty()) return baseScore

        val stringCount = config.tuningMidi.size
        val maxWrittenFret = (config.maxFret - config.capoFret).coerceAtLeast(12)
        val slices = sequence.notes
            .groupBy { (it.measure - 1) * sequence.measureTicks + it.startTick }
            .toSortedMap()
            .entries
            .toList()

        val candidatesPerSlice = slices.map { (_, sliceNotes) ->
            val capped = sliceNotes
                .sortedByDescending { it.velocity }
                .distinctBy { it.midiPitch }
                .take(stringCount)
            generateSliceCandidates(capped, config.tuningMidi, config.capoFret, maxWrittenFret)
        }

        val n = slices.size
        val dp = Array(n) { i -> FloatArray(candidatesPerSlice[i].size) { Float.POSITIVE_INFINITY } }
        val prev = Array(n) { i -> IntArray(candidatesPerSlice[i].size) { -1 } }

        for (j in candidatesPerSlice[0].indices) {
            dp[0][j] = candidatesPerSlice[0][j].staticCost
        }

        for (i in 1 until n) {
            val prevGlobalTick = slices[i - 1].key
            val curGlobalTick = slices[i].key
            val prevStates = candidatesPerSlice[i - 1]
            val curStates = candidatesPerSlice[i]

            for (curIdx in curStates.indices) {
                val cur = curStates[curIdx]
                for (pIdx in prevStates.indices) {
                    val prevState = prevStates[pIdx]
                    val transCost = transitionCost(prevState, cur, prevGlobalTick, curGlobalTick)
                    val total = dp[i - 1][pIdx] + transCost + cur.staticCost
                    if (total < dp[i][curIdx]) {
                        dp[i][curIdx] = total
                        prev[i][curIdx] = pIdx
                    }
                }
            }
        }

        var bestIdx = dp[n - 1].indices.minByOrNull { dp[n - 1][it] } ?: 0
        val chosen = arrayOfNulls<SliceState>(n)
        for (i in n - 1 downTo 0) {
            chosen[i] = candidatesPerSlice[i][bestIdx]
            bestIdx = prev[i][bestIdx].coerceAtLeast(0)
        }

        val scoreEvents = slices.mapIndexedNotNull { idx, (_, sliceNotes) ->
            val state = chosen[idx] ?: return@mapIndexedNotNull null
            if (state.placed.isEmpty()) return@mapIndexedNotNull null
            val first = sliceNotes.first()
            val eventDur = state.placed.minOf { it.note.durationTicks }
            val noteEvents = state.placed
                .sortedByDescending { it.stringIdx }
                .map { p ->
                    TablatureNoteEvent(
                        stringNumber = stringCount - p.stringIdx,
                        fret = p.writtenFret,
                        art = if (p.note.isTiedContinuation) "TIE" else "PICK",
                        velocity = p.note.velocity,
                        chordReference = false,
                        durationTicks = p.note.durationTicks
                    )
                }
            val eventArt = when {
                noteEvents.all { it.art == "TIE" } -> "TIE"
                noteEvents.size > 1 -> "CHORD"
                else -> "PICK"
            }
            TablatureScoreEvent(
                measure = first.measure,
                startTick = first.startTick,
                durationTicks = eventDur,
                art = eventArt,
                notes = noteEvents
            )
        }

        return baseScore.withEditedEvents(scoreEvents).getOrThrow()
    }

    private fun generateSliceCandidates(
        notes: List<QuantizedNote>,
        tuningMidi: List<Int>,
        capoFret: Int,
        maxWrittenFret: Int,
        topK: Int = 24
    ): List<SliceState> {
        val perNoteOptions = notes.map { n ->
            tuningMidi.indices.mapNotNull { s ->
                val fret = n.midiPitch - (tuningMidi[s] + capoFret)
                if (fret in 0..maxWrittenFret) PlacedNote(n, s, fret) else null
            }
        }

        val results = mutableListOf<SliceState>()
        val usedStrings = BooleanArray(tuningMidi.size)
        val current = mutableListOf<PlacedNote>()

        fun dfs(idx: Int) {
            if (idx == perNoteOptions.size) {
                if (current.isEmpty()) return
                val fretted = current.map { it.writtenFret }.filter { it > 0 }
                val span = if (fretted.isEmpty()) 0 else (fretted.max() - fretted.min())
                val maxAllowedSpan = if ((fretted.minOrNull() ?: 0) >= 12) 5 else 4
                if (span > maxAllowedSpan) return

                val avgFret = if (fretted.isEmpty()) 0f else fretted.average().toFloat()
                val openCount = current.count { it.writtenFret == 0 }
                val lowPositionOpenBonus = if (fretted.isEmpty() || fretted.max() <= 4) 0.8f * openCount else 0f
                val staticCost = 1.6f * span + 0.35f * avgFret - lowPositionOpenBonus
                results += SliceState(current.toList(), avgFret, staticCost)
                return
            }

            val options = perNoteOptions[idx]
            if (options.isEmpty()) {
                dfs(idx + 1)
                return
            }
            for (opt in options) {
                if (!usedStrings[opt.stringIdx]) {
                    usedStrings[opt.stringIdx] = true
                    current += opt
                    dfs(idx + 1)
                    current.removeAt(current.lastIndex)
                    usedStrings[opt.stringIdx] = false
                }
            }
        }

        dfs(0)
        if (results.isEmpty()) {
            val fallback = mutableListOf<PlacedNote>()
            val taken = BooleanArray(tuningMidi.size)
            for (opts in perNoteOptions) {
                val pick = opts.firstOrNull { !taken[it.stringIdx] } ?: continue
                taken[pick.stringIdx] = true
                fallback += pick
            }
            val fretted = fallback.map { it.writtenFret }.filter { it > 0 }
            val avg = if (fretted.isEmpty()) 0f else fretted.average().toFloat()
            results += SliceState(fallback, avg, 20f)
        }
        return results.sortedBy { it.staticCost }.take(topK)
    }

    private fun transitionCost(
        prev: SliceState,
        cur: SliceState,
        prevTick: Int,
        curTick: Int
    ): Float {
        var cost = 1.2f * abs(cur.anchorFret - prev.anchorFret)

        if (prev.placed.size == 1 && cur.placed.size == 1) {
            val stringJump = abs(cur.placed[0].stringIdx - prev.placed[0].stringIdx)
            if (stringJump > 1) cost += (stringJump - 1) * 1.1f
        }

        for (p in prev.placed) {
            val prevEndTick = prevTick + p.note.durationTicks
            if (prevEndTick > curTick) {
                val clash = cur.placed.firstOrNull { it.stringIdx == p.stringIdx }
                if (clash != null && !(clash.note.isTiedContinuation && clash.note.midiPitch == p.note.midiPitch)) {
                    cost += 4.5f
                }
            }
        }
        return cost
    }
}
