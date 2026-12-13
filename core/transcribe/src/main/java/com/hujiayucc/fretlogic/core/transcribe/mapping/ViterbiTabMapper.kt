package com.hujiayucc.fretlogic.core.transcribe.mapping

import com.hujiayucc.fretlogic.core.theory.codec.TablatureChordMark
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.transcribe.api.NoteOrigin
import com.hujiayucc.fretlogic.core.transcribe.api.PlayingStyle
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
        val frettedAnchor: Float?,
        val staticCost: Float
    )

    override fun mapToTablatureScore(
        sequence: QuantizedSequence,
        config: TranscriptionConfig
    ): TablatureScore = mapWithOrigins(sequence, config) {}

    override fun mapWithOrigins(
        sequence: QuantizedSequence,
        config: TranscriptionConfig,
        record: (NoteOrigin) -> Unit
    ): TablatureScore {
        val beatsPerBar = sequence.timeSignatureNum * 4f / sequence.beatUnit
        val chordRegions = if (config.detectChords) {
            ChromaChordDetector.detectChordRegions(sequence)
        } else {
            emptyList()
        }
        val detectedChords = buildList {
            var lastSymbol: String? = null
            for (r in chordRegions) {
                if (r.symbol != lastSymbol) {
                    add(TablatureChordMark(measure = r.measure, startTick = r.startTick, chordSymbol = r.symbol))
                    lastSymbol = r.symbol
                }
            }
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

        val regionByGlobalRange = chordRegions.map { r ->
            val startG = (r.measure - 1) * sequence.measureTicks + r.startTick
            val endG = (r.measure - 1) * sequence.measureTicks + r.endTick
            Triple(startG, endG, r)
        }
        fun regionAt(globalTick: Int): ChordRegion? =
            regionByGlobalRange.firstOrNull { (s, e, _) -> globalTick in s until e }?.third

        val candidatesPerSlice = slices.map { (globalTick, sliceNotes) ->
            val capped = sliceNotes
                .sortedByDescending { it.velocity }
                .distinctBy { it.midiPitch }
                .take(stringCount)
            generateSliceCandidates(
                notes = capped,
                tuningMidi = config.tuningMidi,
                capoFret = config.capoFret,
                maxWrittenFret = maxWrittenFret,
                activeChord = regionAt(globalTick)
            )
        }

        val n = slices.size
        val dp = Array(n) { i -> FloatArray(candidatesPerSlice[i].size) { Float.POSITIVE_INFINITY } }
        val prev = Array(n) { i -> IntArray(candidatesPerSlice[i].size) { -1 } }
        val effAnchor = Array(n) { i -> arrayOfNulls<Float>(candidatesPerSlice[i].size) }

        for (j in candidatesPerSlice[0].indices) {
            val state = candidatesPerSlice[0][j]
            val initialOpenBonus = if (state.frettedAnchor == null) 0.8f * state.placed.size else 0f
            dp[0][j] = state.staticCost - initialOpenBonus
            effAnchor[0][j] = state.frettedAnchor
        }

        for (i in 1 until n) {
            val prevGlobalTick = slices[i - 1].key
            val curGlobalTick = slices[i].key
            val prevStates = candidatesPerSlice[i - 1]
            val curStates = candidatesPerSlice[i]

            for (curIdx in curStates.indices) {
                val cur = curStates[curIdx]
                var bestPrevIdx = 0
                for (pIdx in prevStates.indices) {
                    val prevState = prevStates[pIdx]
                    val transCost = transitionCost(
                        prev = prevState,
                        prevEffAnchor = effAnchor[i - 1][pIdx],
                        cur = cur,
                        prevTick = prevGlobalTick,
                        curTick = curGlobalTick
                    )
                    val total = dp[i - 1][pIdx] + transCost + cur.staticCost
                    if (total < dp[i][curIdx]) {
                        dp[i][curIdx] = total
                        prev[i][curIdx] = pIdx
                        bestPrevIdx = pIdx
                    }
                }
                effAnchor[i][curIdx] = cur.frettedAnchor ?: effAnchor[i - 1][bestPrevIdx]
            }
        }

        var bestIdx = dp[n - 1].indices.minByOrNull { dp[n - 1][it] } ?: 0
        val chosen = arrayOfNulls<SliceState>(n)
        for (i in n - 1 downTo 0) {
            chosen[i] = candidatesPerSlice[i][bestIdx]
            bestIdx = prev[i][bestIdx].coerceAtLeast(0)
        }

        val allowLetRing = config.playingStyle != PlayingStyle.STRUMMING
        val minLetRingTicks = sequence.ticksPerBeat * 2

        val scoreEvents = slices.mapIndexedNotNull { idx, (sliceGlobalTick, sliceNotes) ->
            val state = chosen[idx] ?: return@mapIndexedNotNull null
            if (state.placed.isEmpty()) return@mapIndexedNotNull null
            val first = sliceNotes.first()
            val nextSliceTick = if (idx + 1 < slices.size) slices[idx + 1].key else Int.MAX_VALUE
            val eventDur = state.placed.minOf { it.note.durationTicks }
            val noteEvents = state.placed
                .sortedByDescending { it.stringIdx }
                .map { p ->
                    val isBassLetRing = allowLetRing &&
                        !p.note.isTiedContinuation &&
                        p.stringIdx in 0..2 &&
                        p.note.durationTicks >= minLetRingTicks &&
                        nextSliceTick < sliceGlobalTick + p.note.durationTicks
                    val noteArt = when {
                        p.note.isTiedContinuation -> "TIE"
                        isBassLetRing -> "LET_RING"
                        else -> "PICK"
                    }
                    if (p.note.sourceIds.isNotEmpty()) {
                        record(NoteOrigin(first.measure, first.startTick, stringCount - p.stringIdx, p.note.sourceIds))
                    }
                    TablatureNoteEvent(
                        stringNumber = stringCount - p.stringIdx,
                        fret = p.writtenFret,
                        art = noteArt,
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
        activeChord: ChordRegion? = null,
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

                val frettedAnchor = if (fretted.isEmpty()) null else fretted.average().toFloat()
                val avgFret = frettedAnchor ?: 0f
                val openCount = current.count { it.writtenFret == 0 }
                val lowPositionOpenBonus = if (fretted.isNotEmpty() && fretted.max() <= 4) 0.8f * openCount else 0f

                var woundHighFretPenalty = 0f
                for (p in current) {
                    if (p.stringIdx <= 1 && p.writtenFret > 14) {
                        woundHighFretPenalty += 0.9f * (p.writtenFret - 14)
                    }
                }

                val chordAffinityBonus = if (activeChord != null &&
                    current.all { ((it.note.midiPitch % 12) + 12) % 12 in activeChord.pitchClasses } &&
                    (fretted.isEmpty() || fretted.max() <= 5 || span <= 3)
                ) {
                    0.45f
                } else {
                    0f
                }

                val staticCost = 1.6f * span +
                    0.35f * avgFret +
                    woundHighFretPenalty -
                    lowPositionOpenBonus -
                    chordAffinityBonus
                results += SliceState(current.toList(), frettedAnchor, staticCost)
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
            val avg = if (fretted.isEmpty()) null else fretted.average().toFloat()
            results += SliceState(fallback, avg, 20f)
        }
        return results.sortedBy { it.staticCost }.take(topK)
    }

    private fun transitionCost(
        prev: SliceState,
        prevEffAnchor: Float?,
        cur: SliceState,
        prevTick: Int,
        curTick: Int
    ): Float {
        var cost = when {
            cur.frettedAnchor != null && prevEffAnchor != null ->
                1.2f * abs(cur.frettedAnchor - prevEffAnchor)
            cur.frettedAnchor == null && (prevEffAnchor == null || prevEffAnchor <= 4f) ->
                -0.8f * cur.placed.size
            cur.frettedAnchor == null && prevEffAnchor != null && prevEffAnchor >= 7f -> {
                val baseOpenCost = 1.1f * (prevEffAnchor - 4f)
                val sameStringLift = if (cur.placed.any { c -> prev.placed.any { p -> p.stringIdx == c.stringIdx && p.writtenFret >= 7 } }) {
                    4.5f
                } else {
                    0f
                }
                baseOpenCost + sameStringLift
            }
            else -> 0f
        }

        if (prev.placed.size == 1 && cur.placed.size == 1) {
            val stringJump = abs(cur.placed[0].stringIdx - prev.placed[0].stringIdx)
            if (stringJump > 1) {
                cost += (stringJump - 1) * 1.1f
            } else if (abs(cur.placed[0].writtenFret - prev.placed[0].writtenFret) <= 4) {
                cost -= 0.3f
            }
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
