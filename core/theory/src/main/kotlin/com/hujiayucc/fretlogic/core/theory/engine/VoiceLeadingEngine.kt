package com.hujiayucc.fretlogic.core.theory.engine

import com.hujiayucc.fretlogic.core.theory.model.BuiltInChordQuality
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.NoteSpelling
import com.hujiayucc.fretlogic.core.theory.model.PitchClass
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.model.VoiceLeadingProfile
import com.hujiayucc.fretlogic.core.theory.model.VoiceLeadingResult
import com.hujiayucc.fretlogic.core.theory.model.VoiceLeadingStepReport
import kotlin.math.abs
import kotlin.math.min

object VoiceLeadingEngine {

    fun optimize(
        progression: Progression,
        tuning: Tuning,
        capo: Int = 0,
        profile: VoiceLeadingProfile = VoiceLeadingProfile.GUITAR_ERGONOMICS,
        keyRoot: NoteSpelling? = null,
        candidatesPerBar: Int = 12
    ): VoiceLeadingResult {
        val bars = progression.bars
        if (bars.isEmpty()) {
            return VoiceLeadingResult(emptyList(), emptyList(), 0f)
        }

        val candidates: List<List<ChordVoicing>> = bars.map { bar ->
            bar.customVoicing?.let { listOf(it) }
                ?: VoicingGenerator.generate(bar.chord, tuning, capo, limit = candidatesPerBar)
        }
        if (candidates.any { it.isEmpty() }) {
            return VoiceLeadingResult(emptyList(), emptyList(), Float.POSITIVE_INFINITY)
        }

        val m = bars.size
        val dp = Array(m) { idx -> FloatArray(candidates[idx].size) { Float.POSITIVE_INFINITY } }
        val prev = Array(m) { idx -> IntArray(candidates[idx].size) { -1 } }

        // Initial cost: slightly prefer higher playabilityScore on bar 0
        for (j in candidates[0].indices) {
            dp[0][j] = -candidates[0][j].playabilityScore * 0.1f
        }

        for (i in 1 until m) {
            for (cur in candidates[i].indices) {
                val vb = candidates[i][cur]
                for (p in candidates[i - 1].indices) {
                    val va = candidates[i - 1][p]
                    val (stepCost, _) = evaluateTransition(
                        barIndex = i,
                        va = va,
                        vb = vb,
                        profile = profile,
                        keyRoot = keyRoot
                    )
                    // Small bias toward playable voicings
                    val candidateTotal = dp[i - 1][p] + stepCost - vb.playabilityScore * 0.05f
                    if (candidateTotal < dp[i][cur]) {
                        dp[i][cur] = candidateTotal
                        prev[i][cur] = p
                    }
                }
            }
        }

        // Backtrack optimal path
        var bestLastIdx = 0
        var bestTotal = Float.POSITIVE_INFINITY
        for (j in candidates[m - 1].indices) {
            if (dp[m - 1][j] < bestTotal) {
                bestTotal = dp[m - 1][j]
                bestLastIdx = j
            }
        }

        val chosen = arrayOfNulls<ChordVoicing>(m)
        var cursor = bestLastIdx
        for (i in m - 1 downTo 0) {
            chosen[i] = candidates[i][cursor]
            cursor = prev[i][cursor]
        }

        val chosenList = chosen.filterNotNull()
        val reports = (1 until m).map { i ->
            evaluateTransition(i, chosenList[i - 1], chosenList[i], profile, keyRoot).second
        }

        return VoiceLeadingResult(
            voicings = chosenList,
            stepReports = reports,
            totalCost = bestTotal
        )
    }

    fun evaluateTransition(
        barIndex: Int,
        va: ChordVoicing,
        vb: ChordVoicing,
        profile: VoiceLeadingProfile,
        keyRoot: NoteSpelling? = null
    ): Pair<Float, VoiceLeadingStepReport> {
        val avgA = averageFret(va)
        val avgB = averageFret(vb)
        val fretDelta = abs(avgB - avgA)

        val n = min(va.strings.size, vb.strings.size)
        var fingerMoveSum = 0f
        for (s in 0 until n) {
            val fa = va.strings[s].absoluteFret
            val fb = vb.strings[s].absoluteFret
            fingerMoveSum += when {
                fa == null && fb == null -> 0f
                fa == null || fb == null -> 1.5f
                else -> abs(fb - fa).toFloat()
            }
        }

        val commonTones = countCommonTones(va, vb)
        val parallels = countParallelFifthsOrOctaves(va, vb)
        val leadingResolved = isLeadingToneResolved(va, vb, keyRoot)

        val strictPenalty = if (profile == VoiceLeadingProfile.STRICT_HARMONY) {
            parallels * 6.0f + if (leadingResolved) -3.5f else 0f
        } else {
            0f
        }

        val cost = 2.0f * fretDelta + fingerMoveSum - 1.5f * commonTones + strictPenalty

        val report = VoiceLeadingStepReport(
            barIndex = barIndex,
            fretDelta = fretDelta,
            parallelFifthsOrOctaves = parallels,
            leadingToneResolved = leadingResolved,
            commonToneCount = commonTones
        )
        return cost to report
    }

    fun averageFret(voicing: ChordVoicing): Float {
        val pressed = voicing.strings.mapNotNull { st ->
            st.absoluteFret?.takeIf { it > voicing.capo }
        }
        return if (pressed.isEmpty()) {
            voicing.capo.toFloat()
        } else {
            pressed.average().toFloat()
        }
    }

    fun countCommonTones(va: ChordVoicing, vb: ChordVoicing): Int {
        val midiCountsA = va.strings.mapNotNull { it.midiNote }.groupingBy { it }.eachCount()
        val midiCountsB = vb.strings.mapNotNull { it.midiNote }.groupingBy { it }.eachCount()
        var common = 0
        for ((midi, cntA) in midiCountsA) {
            val cntB = midiCountsB[midi] ?: 0
            common += min(cntA, cntB)
        }
        return common
    }

    fun countParallelFifthsOrOctaves(va: ChordVoicing, vb: ChordVoicing): Int {
        val notesA = va.strings.mapNotNull { it.midiNote }.sorted()
        val notesB = vb.strings.mapNotNull { it.midiNote }.sorted()
        val pairCount = min(notesA.size, notesB.size)
        if (pairCount < 2) return 0

        var violations = 0
        for (i in 0 until pairCount - 1) {
            for (j in i + 1 until pairCount) {
                if (isParallelFifthOrOctave(notesA[i], notesA[j], notesB[i], notesB[j])) {
                    violations++
                }
            }
        }

        // If sounding string counts differ, also guard outer voices (bass vs soprano)
        if (notesA.size != notesB.size && (notesA.size > pairCount || notesB.size > pairCount)) {
            if (isParallelFifthOrOctave(notesA.first(), notesA.last(), notesB.first(), notesB.last())) {
                violations++
            }
        }

        return violations
    }

    private fun isParallelFifthOrOctave(aLow: Int, aHigh: Int, bLow: Int, bHigh: Int): Boolean {
        val deltaLow = bLow - aLow
        val deltaHigh = bHigh - aHigh
        // Must move in the same direction (neither static nor contrary/oblique)
        if (deltaLow * deltaHigh <= 0) return false

        val intA = aHigh - aLow
        val intB = bHigh - bLow
        val bothFifths = intA > 0 && intB > 0 && intA.mod(12) == 7 && intB.mod(12) == 7
        val bothOctaves = intA > 0 && intB > 0 && intA.mod(12) == 0 && intB.mod(12) == 0
        return bothFifths || bothOctaves
    }

    fun isLeadingToneResolved(
        va: ChordVoicing,
        vb: ChordVoicing,
        keyRoot: NoteSpelling? = null
    ): Boolean {
        val notesB = vb.strings.associateBy { it.stringIndex }

        val tones = va.chord.quality.allIntervals()
        val majorThird = tones.any { it.diatonicSteps.mod(7) == 2 && it.semitones.mod(12) == 4 }
        val suspended = tones.none { it.diatonicSteps.mod(7) == 2 } && tones.any { it.diatonicSteps.mod(7) in 1..3 }
        val hasDominantSeventh = (majorThird || suspended) &&
            tones.any { it.diatonicSteps.mod(7) == 6 && it.semitones.mod(12) == 10 }
        val leadingTonePcs = buildSet {
            if (va.chord.quality.builtIn == BuiltInChordQuality.MAJOR || majorThird && hasDominantSeventh) {
                add(va.chord.root.pitchClass + 4)
            }
            keyRoot?.let { add(it.pitchClass + 11) }
        }

        val targetRootPc = vb.chord.root.pitchClass
        val chordSeventhPc = va.chord.root.pitchClass + 10
        val targetThirds = vb.chord.quality.allIntervals()
            .filter { it.diatonicSteps.mod(7) == 2 }
            .map { targetRootPc + it.semitones }
        return va.strings.any { voice ->
            val from = voice.midiNote ?: return@any false
            val to = notesB[voice.stringIndex]?.midiNote ?: return@any false
            val fromPc = PitchClass(from.mod(12))
            val toPc = PitchClass(to.mod(12))
            (fromPc in leadingTonePcs && to - from == 1 && toPc == targetRootPc) ||
                (hasDominantSeventh && fromPc == chordSeventhPc &&
                    from - to in 1..2 && toPc in targetThirds)
        }
    }
}
