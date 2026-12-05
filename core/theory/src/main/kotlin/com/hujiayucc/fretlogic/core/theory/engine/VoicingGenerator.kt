package com.hujiayucc.fretlogic.core.theory.engine

import com.hujiayucc.fretlogic.core.theory.model.Barre
import com.hujiayucc.fretlogic.core.theory.model.BuiltInChordQuality
import com.hujiayucc.fretlogic.core.theory.model.ChordSpec
import com.hujiayucc.fretlogic.core.theory.model.ChordToneRole
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.DegradationReason
import com.hujiayucc.fretlogic.core.theory.model.Finger
import com.hujiayucc.fretlogic.core.theory.model.PitchClass
import com.hujiayucc.fretlogic.core.theory.model.StringState
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.model.VoicingTag
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling
import kotlin.math.max
import kotlin.math.min

object VoicingGenerator {

    private const val MAX_BOARD_FRET = 15

    /**
     * Classic open/standard chord templates strictly gated to STANDARD tuning + Capo 0.
     * Key = (BuiltInChordQuality, rootPitchClass, bassPitchClass), Value = list of fret templates.
     */
    private data class StandardTemplateKey(
        val quality: BuiltInChordQuality,
        val rootPc: Int,
        val bassPc: Int
    )

    private val STANDARD_CAPO0_TEMPLATES: Map<StandardTemplateKey, List<List<Int?>>> = buildMap {
        fun add(q: BuiltInChordQuality, rootPc: Int, frets: List<Int?>, bassPc: Int = rootPc) {
            val k = StandardTemplateKey(q, rootPc, bassPc)
            put(k, getOrDefault(k, emptyList()) + listOf(frets))
        }
        // Major
        add(BuiltInChordQuality.MAJOR, 0, listOf(null, 3, 2, 0, 1, 0)) // C
        add(BuiltInChordQuality.MAJOR, 7, listOf(3, 2, 0, 0, 0, 3))    // G
        add(BuiltInChordQuality.MAJOR, 7, listOf(3, 2, 0, 0, 3, 3))    // G (4-finger)
        add(BuiltInChordQuality.MAJOR, 2, listOf(null, null, 0, 2, 3, 2)) // D
        add(BuiltInChordQuality.MAJOR, 9, listOf(null, 0, 2, 2, 2, 0)) // A
        add(BuiltInChordQuality.MAJOR, 4, listOf(0, 2, 2, 1, 0, 0))    // E
        add(BuiltInChordQuality.MAJOR, 5, listOf(1, 3, 3, 2, 1, 1))    // F
        add(BuiltInChordQuality.MAJOR, 11, listOf(null, 2, 4, 4, 4, 2)) // B
        // Minor
        add(BuiltInChordQuality.MINOR, 9, listOf(null, 0, 2, 2, 1, 0)) // Am
        add(BuiltInChordQuality.MINOR, 4, listOf(0, 2, 2, 0, 0, 0))    // Em
        add(BuiltInChordQuality.MINOR, 2, listOf(null, null, 0, 2, 3, 1)) // Dm
        add(BuiltInChordQuality.MINOR, 11, listOf(null, 2, 4, 4, 3, 2)) // Bm
        add(BuiltInChordQuality.MINOR, 6, listOf(2, 4, 4, 2, 2, 2))    // F#m
        add(BuiltInChordQuality.MINOR, 1, listOf(null, 4, 6, 6, 5, 4)) // C#m
        // Dominant 7 & Minor 7 & Major 7
        add(BuiltInChordQuality.DOM7, 7, listOf(3, 2, 0, 0, 0, 1))     // G7
        add(BuiltInChordQuality.DOM7, 0, listOf(null, 3, 2, 3, 1, 0))  // C7
        add(BuiltInChordQuality.DOM7, 2, listOf(null, null, 0, 2, 1, 2)) // D7
        add(BuiltInChordQuality.DOM7, 9, listOf(null, 0, 2, 0, 2, 0))  // A7
        add(BuiltInChordQuality.DOM7, 4, listOf(0, 2, 0, 1, 0, 0))     // E7
        add(BuiltInChordQuality.DOM7, 11, listOf(null, 2, 1, 2, 0, 2)) // B7
        add(BuiltInChordQuality.MIN7, 9, listOf(null, 0, 2, 0, 1, 0))  // Am7
        add(BuiltInChordQuality.MIN7, 4, listOf(0, 2, 0, 0, 0, 0))     // Em7
        add(BuiltInChordQuality.MIN7, 4, listOf(0, 2, 2, 0, 3, 0))     // Em7 alt
        add(BuiltInChordQuality.MIN7, 2, listOf(null, null, 0, 2, 1, 1)) // Dm7
        add(BuiltInChordQuality.MAJ7, 0, listOf(null, 3, 2, 0, 0, 0))  // Cmaj7
        add(BuiltInChordQuality.MAJ7, 5, listOf(null, null, 3, 2, 1, 0)) // Fmaj7
        add(BuiltInChordQuality.MAJ7, 7, listOf(3, 2, 0, 0, 0, 2))     // Gmaj7
        add(BuiltInChordQuality.MAJ7, 2, listOf(null, null, 0, 2, 2, 2)) // Dmaj7
        add(BuiltInChordQuality.MAJ7, 9, listOf(null, 0, 2, 1, 2, 0))  // Amaj7
        add(BuiltInChordQuality.MAJ7, 4, listOf(0, 2, 1, 1, 0, 0))     // Emaj7
        // Sus, Add9, 6, Power, Half-Dim
        add(BuiltInChordQuality.SUS4, 2, listOf(null, null, 0, 2, 3, 3)) // Dsus4
        add(BuiltInChordQuality.SUS2, 2, listOf(null, null, 0, 2, 3, 0)) // Dsus2
        add(BuiltInChordQuality.SUS4, 9, listOf(null, 0, 2, 2, 3, 0))    // Asus4
        add(BuiltInChordQuality.SUS2, 9, listOf(null, 0, 2, 2, 0, 0))    // Asus2
        add(BuiltInChordQuality.SUS4, 0, listOf(null, 3, 3, 0, 1, 1))    // Csus4
        add(BuiltInChordQuality.ADD9, 0, listOf(null, 3, 2, 0, 3, 0))    // Cadd9
        add(BuiltInChordQuality.ADD9, 0, listOf(null, 3, 2, 0, 3, 3))    // Cadd9 (G-top)
        add(BuiltInChordQuality.SIX, 0, listOf(null, 3, 2, 2, 1, 0))     // C6
        add(BuiltInChordQuality.MINOR_SIX, 9, listOf(null, 0, 2, 2, 1, 2)) // Am6
        add(BuiltInChordQuality.POWER, 4, listOf(0, 2, 2, null, null, null)) // E5
        add(BuiltInChordQuality.HALF_DIM7, 6, listOf(2, null, 2, 2, 1, null)) // F#m7b5
        // Slash inversions
        add(BuiltInChordQuality.MAJOR, 2, listOf(2, 0, 0, 2, 3, 2), bassPc = 6) // D/F#
        add(BuiltInChordQuality.MAJOR, 2, listOf(2, null, 0, 2, 3, 2), bassPc = 6) // D/F# muted A
        add(BuiltInChordQuality.MAJOR, 0, listOf(3, 3, 2, 0, 1, 0), bassPc = 7) // C/G
        add(BuiltInChordQuality.MAJOR, 7, listOf(null, 2, 0, 0, 0, 3), bassPc = 11) // G/B
    }

    fun generate(
        chord: ChordSpec,
        tuning: Tuning = com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog.get(TuningPresetId.STANDARD),
        capo: Int = 0,
        limit: Int = 20
    ): List<ChordVoicing> {
        require(capo in 0..11) { "Capo must be in 0..11, got $capo" }
        return generateWithinRange(chord, tuning, capo, MAX_BOARD_FRET, limit)
    }

    /**
     * Ranks the equivalent shapes at the nut, then moves them to the physical capo.
     * [chord] is the sounding chord. The fret limit still applies to the physical fretboard.
     */
    fun generateForShape(chord: ChordSpec, tuning: Tuning, capo: Int, limit: Int = 20): List<ChordVoicing> {
        require(capo in 0..11) { "Capo must be in 0..11, got $capo" }
        if (capo == 0) return generate(chord, tuning, limit = limit)
        val shape = chord.transposedBySemitones(-capo)
        return generateWithinRange(shape, tuning, 0, MAX_BOARD_FRET - capo, limit).map { voicing ->
            shiftVoicingToCapo(voicing, chord, capo)
        }
    }

    /**
     * Generates voicings for a written capo-relative [shapeChord] (e.g. an Em chord mark on a TAB
     * sheet played with a capo) and transposes the sounding pitches by [capo] semitones.
     */
    fun generateShapeOnCapo(shapeChord: ChordSpec, tuning: Tuning, capo: Int, limit: Int = 20): List<ChordVoicing> {
        require(capo in 0..11) { "Capo must be in 0..11, got $capo" }
        if (capo == 0) return generate(shapeChord, tuning, limit = limit)
        val baseVoicings = generateWithinRange(shapeChord, tuning, 0, MAX_BOARD_FRET - capo, limit)
            .ifEmpty { generateWithinRange(shapeChord, tuning, 0, MAX_BOARD_FRET, limit) }
        val soundingChord = shapeChord.transposedBySemitones(capo)
        return baseVoicings.map { voicing -> shiftVoicingToCapo(voicing, soundingChord, capo) }
    }

    private fun shiftVoicingToCapo(
        voicing: ChordVoicing,
        soundingChord: ChordSpec,
        capo: Int
    ): ChordVoicing = voicing.copy(
        chord = soundingChord,
        capo = capo,
        strings = voicing.strings.map { string ->
            string.copy(
                absoluteFret = string.absoluteFret?.plus(capo),
                midiNote = string.midiNote?.plus(capo)
            )
        },
        barres = voicing.barres.map { it.copy(absoluteFret = it.absoluteFret + capo) }
    )

    private fun generateWithinRange(
        chord: ChordSpec,
        tuning: Tuning,
        capo: Int,
        maxSearchFret: Int,
        limit: Int
    ): List<ChordVoicing> {
        val standard = searchVoicings(
            chord = chord,
            tuning = tuning,
            capo = capo,
            maxSearchFret = maxSearchFret,
            allowOmitFifth = false,
            extraSpan = 0
        )
        if (standard.isNotEmpty()) {
            return standard.take(limit)
        }

        // Degradation pass 1: allow omitting pure 5th (7 semitones) if applicable
        val canOmitFifth = chord.quality.requiredIntervals.any { it.semitones.mod(12) == 7 } ||
            chord.quality.optionalIntervals.any { it.semitones.mod(12) == 7 }
        if (canOmitFifth && chord.quality.builtIn != BuiltInChordQuality.POWER) {
            val omittedFifth = searchVoicings(
                chord = chord,
                tuning = tuning,
                capo = capo,
                maxSearchFret = maxSearchFret,
                allowOmitFifth = true,
                extraSpan = 0
            )
            if (omittedFifth.isNotEmpty()) {
                return omittedFifth.take(limit)
            }
        }

        // Degradation pass 2: extend fret span by +1 (and optionally omit 5th)
        val extended = searchVoicings(
            chord = chord,
            tuning = tuning,
            capo = capo,
            maxSearchFret = maxSearchFret,
            allowOmitFifth = canOmitFifth && chord.quality.builtIn != BuiltInChordQuality.POWER,
            extraSpan = 1
        )
        return extended.take(limit)
    }

    private fun searchVoicings(
        chord: ChordSpec,
        tuning: Tuning,
        capo: Int,
        maxSearchFret: Int,
        allowOmitFifth: Boolean,
        extraSpan: Int
    ): List<ChordVoicing> {
        val n = tuning.stringCount
        val targetBassPc = (chord.bass ?: chord.root).pitchClass
        val requiredPcs = buildSet {
            chord.quality.requiredIntervals.forEach { interval ->
                if (!(allowOmitFifth && interval.semitones.mod(12) == 7)) {
                    add(chord.root.pitchClass + interval.semitones)
                }
            }
            chord.bass?.let { add(it.pitchClass) }
        }
        val allowedPcs = chord.allowedPitchClasses()
        val minSounding = when {
            n <= 2 -> n
            chord.quality.builtIn == BuiltInChordQuality.POWER -> 2
            else -> min(3, n)
        }

        // Precompute role lookup by PitchClass
        val pcRoles = buildRoleMap(chord)
        val openPcs = IntArray(n) { s -> (tuning.openMidiNotes[s] + capo).mod(12) }

        val seenPatterns = HashMap<List<Int?>, ChordVoicing>()

        fun considerCandidate(frets: List<Int?>, usedExtraSpan: Boolean, omittedFifthUsed: Boolean) {
            val builtList = buildValidVoicings(
                chord = chord,
                tuning = tuning,
                capo = capo,
                frets = frets,
                pcRoles = pcRoles,
                usedExtraSpan = usedExtraSpan,
                omittedFifthUsed = omittedFifthUsed
            )
            for (voicing in builtList) {
                val existing = seenPatterns[frets]
                if (existing == null || voicing.playabilityScore > existing.playabilityScore) {
                    seenPatterns[frets] = voicing
                }
            }
        }

        // Enumerate fret windows [wStart .. wEnd] + pure-open pattern
        val candidatesPerString = Array<MutableList<Int?>>(n) { mutableListOf() }

        // First: all-open / relative-open only (no pressed frets > capo)
        run {
            for (s in 0 until n) {
                candidatesPerString[s].clear()
                candidatesPerString[s].add(null)
                if (PitchClass(openPcs[s]) in allowedPcs) {
                    candidatesPerString[s].add(capo)
                }
            }
            dfsAssign(
                s = 0,
                n = n,
                candidates = candidatesPerString,
                current = arrayOfNulls(n),
                soundingCount = 0,
                lowestMidi = Int.MAX_VALUE,
                presentPcsMask = 0,
                openMidiNotes = tuning.openMidiNotes,
                targetBassPc = targetBassPc,
                requiredPcs = requiredPcs,
                minSounding = minSounding
            ) { frets, omittedFifth ->
                considerCandidate(frets, usedExtraSpan = false, omittedFifthUsed = omittedFifth)
            }
        }

        // Windowed pressed-fret search
        for (wStart in (capo + 1)..maxSearchFret) {
            val relPos = wStart - capo
            val baseSpan = if (relPos >= 7) 5 else 4
            val maxSpan = baseSpan + extraSpan
            val wEnd = min(maxSearchFret, wStart + maxSpan - 1)

            for (s in 0 until n) {
                val list = candidatesPerString[s]
                list.clear()
                list.add(null)
                if (PitchClass(openPcs[s]) in allowedPcs) {
                    list.add(capo)
                }
                for (f in wStart..wEnd) {
                    val pc = PitchClass((tuning.openMidiNotes[s] + f).mod(12))
                    if (pc in allowedPcs) {
                        list.add(f)
                    }
                }
            }

            dfsAssign(
                s = 0,
                n = n,
                candidates = candidatesPerString,
                current = arrayOfNulls(n),
                soundingCount = 0,
                lowestMidi = Int.MAX_VALUE,
                presentPcsMask = 0,
                openMidiNotes = tuning.openMidiNotes,
                targetBassPc = targetBassPc,
                requiredPcs = requiredPcs,
                minSounding = minSounding
            ) { frets, omittedFifth ->
                val pressed = frets.filterNotNull().filter { it > capo }
                if (pressed.isEmpty()) return@dfsAssign
                val span = (pressed.max() - pressed.min()) + 1
                // Require at least one note on wStart so each shape is discovered at its tightest window
                if (pressed.min() != wStart) return@dfsAssign
                val usedExtra = span > baseSpan
                considerCandidate(frets, usedExtraSpan = usedExtra, omittedFifthUsed = omittedFifth)
            }
        }

        return seenPatterns.values
            .sortedByDescending { it.playabilityScore }
    }

    private fun dfsAssign(
        s: Int,
        n: Int,
        candidates: Array<MutableList<Int?>>,
        current: Array<Int?>,
        soundingCount: Int,
        lowestMidi: Int,
        presentPcsMask: Int,
        openMidiNotes: List<Int>,
        targetBassPc: PitchClass,
        requiredPcs: Set<PitchClass>,
        minSounding: Int,
        onMatch: (List<Int?>, Boolean) -> Unit
    ) {
        if (soundingCount + (n - s) < minSounding) return
        if (s == n) {
            if (soundingCount < minSounding) return
            if (lowestMidi.mod(12) != targetBassPc.value) return
            for (req in requiredPcs) {
                if ((presentPcsMask and (1 shl req.value)) == 0) return
            }
            onMatch(current.toList(), false)
            return
        }

        val opts = candidates[s]
        for (i in 0 until opts.size) {
            val f = opts[i]
            current[s] = f
            val nextSounding = if (f == null) soundingCount else soundingCount + 1
            val midi = if (f == null) Int.MAX_VALUE else openMidiNotes[s] + f
            val nextMask = if (f == null) presentPcsMask else presentPcsMask or (1 shl midi.mod(12))
            dfsAssign(
                s = s + 1,
                n = n,
                candidates = candidates,
                current = current,
                soundingCount = nextSounding,
                lowestMidi = min(lowestMidi, midi),
                presentPcsMask = nextMask,
                openMidiNotes = openMidiNotes,
                targetBassPc = targetBassPc,
                requiredPcs = requiredPcs,
                minSounding = minSounding,
                onMatch = onMatch
            )
        }
    }

    private fun buildValidVoicings(
        chord: ChordSpec,
        tuning: Tuning,
        capo: Int,
        frets: List<Int?>,
        pcRoles: Map<PitchClass, ChordToneRole>,
        usedExtraSpan: Boolean,
        omittedFifthUsed: Boolean
    ): List<ChordVoicing> {
        val n = tuning.stringCount
        val pressedIndices = (0 until n).filter { s ->
            val f = frets[s]
            f != null && f > capo
        }

        val allReqPcs = chord.requiredPitchClasses()
        val presentPcs = frets.mapIndexedNotNull { s, f ->
            f?.let { PitchClass((tuning.openMidiNotes[s] + it).mod(12)) }
        }.toSet()
        val actuallyOmittedFifth = omittedFifthUsed || !allReqPcs.all { it in presentPcs }

        val degradation = buildSet {
            if (actuallyOmittedFifth) add(DegradationReason.OMITTED_FIFTH)
            if (usedExtraSpan) add(DegradationReason.EXTENDED_FRET_SPAN)
        }

        val results = mutableListOf<ChordVoicing>()

        if (pressedIndices.isEmpty()) {
            // Pure relative-open voicing
            results += assembleVoicing(
                chord = chord,
                tuning = tuning,
                capo = capo,
                frets = frets,
                fingers = arrayOfNulls(n),
                barres = emptyList(),
                pcRoles = pcRoles,
                degradation = degradation,
                usedThumb = false
            )
            return results
        }

        val fMin = pressedIndices.minOf { frets[it]!! }
        val fMax = pressedIndices.maxOf { frets[it]!! }
        val minRelFret = fMin - capo
        val maxRelFret = fMax - capo

        // Variant 1: Plain non-barre (if <= 4 pressed notes)
        if (pressedIndices.size <= 4) {
            val fingers = arrayOfNulls<Finger>(n)
            val available = listOf(Finger.INDEX, Finger.MIDDLE, Finger.RING, Finger.PINKY)
            val sorted = pressedIndices.sortedWith(compareBy({ frets[it]!! }, { it }))
            sorted.forEachIndexed { idx, strIdx ->
                fingers[strIdx] = available[idx]
            }
            results += assembleVoicing(
                chord = chord,
                tuning = tuning,
                capo = capo,
                frets = frets,
                fingers = fingers,
                barres = emptyList(),
                pcRoles = pcRoles,
                degradation = degradation,
                usedThumb = false
            )
        }

        // Variant 2: Barre at fMin (if >= 2 notes at fMin, no open or muted strings inside [from..to], remaining <= 3)
        val atFMin = pressedIndices.filter { frets[it] == fMin }
        if (atFMin.size >= 2) {
            val fromStr = atFMin.first()
            val toStr = atFMin.last()
            val validSpan = (fromStr..toStr).all { s ->
                val f = frets[s]
                f != null && f >= fMin
            }
            val remaining = pressedIndices.filter { frets[it]!! > fMin }
            if (validSpan && remaining.size <= 3) {
                val fingers = arrayOfNulls<Finger>(n)
                atFMin.forEach { fingers[it] = Finger.INDEX }
                val available = listOf(Finger.MIDDLE, Finger.RING, Finger.PINKY)
                remaining.sortedWith(compareBy({ frets[it]!! }, { it }))
                    .forEachIndexed { idx, strIdx ->
                        fingers[strIdx] = available[idx]
                    }
                results += assembleVoicing(
                    chord = chord,
                    tuning = tuning,
                    capo = capo,
                    frets = frets,
                    fingers = fingers,
                    barres = listOf(Barre(fMin, fromStr, toStr, Finger.INDEX)),
                    pcRoles = pcRoles,
                    degradation = degradation,
                    usedThumb = false
                )
            }
        }

        // Variant 3: Thumb-bass on lowest string (stringIndex == 0) when string 0 is pressed
        if (n >= 4 && frets[0] != null && frets[0]!! > capo) {
            val nonThumbPressed = pressedIndices.filter { it != 0 }
            if (nonThumbPressed.size <= 3) {
                val thumbFret = frets[0]!!
                val maxNonThumb = nonThumbPressed.maxOfOrNull { frets[it]!! } ?: thumbFret
                val minNonThumb = nonThumbPressed.minOfOrNull { frets[it]!! } ?: thumbFret
                // Thumb is physically ergonomic near top of neck or within 2 frets of lowest finger
                if (thumbFret <= maxNonThumb + 1 && thumbFret >= minNonThumb - 2) {
                    val fingers = arrayOfNulls<Finger>(n)
                    fingers[0] = Finger.THUMB
                    val available = listOf(Finger.INDEX, Finger.MIDDLE, Finger.RING, Finger.PINKY)
                    nonThumbPressed.sortedWith(compareBy({ frets[it]!! }, { it }))
                        .forEachIndexed { idx, strIdx ->
                            fingers[strIdx] = available[idx]
                        }
                    results += assembleVoicing(
                        chord = chord,
                        tuning = tuning,
                        capo = capo,
                        frets = frets,
                        fingers = fingers,
                        barres = emptyList(),
                        pcRoles = pcRoles,
                        degradation = degradation,
                        usedThumb = true
                    )
                }
            }
        }

        return results
    }

    private fun assembleVoicing(
        chord: ChordSpec,
        tuning: Tuning,
        capo: Int,
        frets: List<Int?>,
        fingers: Array<Finger?>,
        barres: List<Barre>,
        pcRoles: Map<PitchClass, ChordToneRole>,
        degradation: Set<DegradationReason>,
        usedThumb: Boolean
    ): ChordVoicing {
        val n = tuning.stringCount
        val lowestSoundingIdx = frets.indices.minBy { s ->
            frets[s]?.let { tuning.openMidiNotes[s] + it } ?: Int.MAX_VALUE
        }
        val states = (0 until n).map { s ->
            val f = frets[s]
            if (f == null) {
                StringState(stringIndex = s, absoluteFret = null, finger = null, midiNote = null, role = null)
            } else {
                val midi = tuning.openMidiNotes[s] + f
                val pc = PitchClass(midi.mod(12))
                val role = if (s == lowestSoundingIdx && chord.bass != null && chord.bass.pitchClass != chord.root.pitchClass) {
                    pcRoles[pc] ?: ChordToneRole.BASS_OVERRIDE
                } else {
                    pcRoles[pc]
                }
                StringState(
                    stringIndex = s,
                    absoluteFret = f,
                    finger = if (f == capo) null else fingers[s],
                    midiNote = midi,
                    role = role
                )
            }
        }

        val pressedRelFrets = states.mapNotNull { st ->
            st.absoluteFret?.takeIf { it > capo }?.let { it - capo }
        }
        val maxRel = pressedRelFrets.maxOrNull() ?: 0
        val minRel = pressedRelFrets.minOrNull() ?: 1
        val baseDisplayFret = if (maxRel <= 4) 1 else minRel
        val fretRowCount = if (maxRel <= 4) 4 else max(4, maxRel - baseDisplayFret + 1)

        val tags = computeTags(chord, tuning, capo, states, barres, usedThumb)
        val score = scoreVoicing(chord, tuning, capo, states, barres, degradation, usedThumb)

        return ChordVoicing(
            chord = chord,
            tuning = tuning,
            capo = capo,
            baseDisplayFret = baseDisplayFret,
            fretRowCount = fretRowCount,
            strings = states,
            barres = barres,
            playabilityScore = score,
            degradationReasons = degradation,
            tags = tags
        )
    }

    private fun computeTags(
        chord: ChordSpec,
        tuning: Tuning,
        capo: Int,
        states: List<StringState>,
        barres: List<Barre>,
        usedThumb: Boolean
    ): Set<VoicingTag> {
        val tags = linkedSetOf<VoicingTag>()
        if (states.any { it.absoluteFret == capo }) tags += VoicingTag.OPEN
        if (barres.isNotEmpty()) tags += VoicingTag.BARRE
        if (usedThumb) tags += VoicingTag.THUMB_BASS

        if (tuning.stringCount >= 6) {
            val lowestSounding = states.firstOrNull { it.absoluteFret != null }
            val rootString = states.firstOrNull {
                it.absoluteFret != null &&
                    PitchClass((it.midiNote!!).mod(12)) == chord.root.pitchClass
            }
            if (lowestSounding != null && rootString != null) {
                val rootRel = rootString.absoluteFret!! - capo
                val avgHigherRel = states
                    .filter { it.stringIndex > rootString.stringIndex && it.absoluteFret != null }
                    .map { it.absoluteFret!! - capo }
                    .average()
                    .takeIf { !it.isNaN() } ?: rootRel.toDouble()

                when (rootString.stringIndex) {
                    0 -> tags += if (avgHigherRel < rootRel) VoicingTag.G_SHAPE else VoicingTag.E_SHAPE
                    1 -> tags += if (avgHigherRel < rootRel) VoicingTag.C_SHAPE else VoicingTag.A_SHAPE
                    2 -> tags += VoicingTag.D_SHAPE
                }
            }
        }
        return tags
    }

    private fun scoreVoicing(
        chord: ChordSpec,
        tuning: Tuning,
        capo: Int,
        states: List<StringState>,
        barres: List<Barre>,
        degradation: Set<DegradationReason>,
        usedThumb: Boolean
    ): Float {
        val n = tuning.stringCount
        var score = 100f

        val sounding = states.filter { it.absoluteFret != null }
        val openCount = sounding.count { it.absoluteFret == capo }
        val pressed = sounding.filter { it.absoluteFret!! > capo }
        val relPressed = pressed.map { it.absoluteFret!! - capo }
        val avgRelFret = if (relPressed.isEmpty()) 0f else relPressed.average().toFloat()
        val span = if (relPressed.isEmpty()) 0 else relPressed.max() - relPressed.min()

        // Interior mute penalty (muted string between lowest and highest sounding strings)
        val firstSoundIdx = states.indexOfFirst { it.absoluteFret != null }
        val lastSoundIdx = states.indexOfLast { it.absoluteFret != null }
        var interiorMutes = 0
        var leadingHighMutes = 0
        if (firstSoundIdx in 0..lastSoundIdx) {
            for (s in firstSoundIdx..lastSoundIdx) {
                if (states[s].absoluteFret == null) interiorMutes++
            }
            leadingHighMutes = (n - 1) - lastSoundIdx
        }

        // Generic ergonomic scoring (tuning & capo agnostic)
        score += sounding.size * 5.5f
        score += openCount * 4.5f
        score -= avgRelFret * 2.8f
        score -= span * 2.4f
        score -= interiorMutes * 14f
        score -= leadingHighMutes * 5f
        score -= pressed.size * 1.4f
        if (openCount > 0 && relPressed.isNotEmpty()) {
            val minRel = relPressed.min()
            if (minRel > 5) {
                score -= (minRel - 5) * 4.5f
            }
        }
        if (barres.isNotEmpty()) {
            score -= 4.5f
            val barreSpan = barres.sumOf { it.toString - it.fromString + 1 }
            score += barreSpan * 0.4f
        }
        if (usedThumb) {
            score -= if (interiorMutes > 0) 6f else 2f
        }

        // Bonus for playing root on lowest string unless bass override requested
        val lowestPc = PitchClass(sounding.minOf { it.midiNote!! }.mod(12))
        if (chord.bass == null && lowestPc == chord.root.pitchClass) {
            score += 3f
        }

        // Degradation penalties
        if (DegradationReason.OMITTED_FIFTH in degradation) score -= 12f
        if (DegradationReason.EXTENDED_FRET_SPAN in degradation) score -= 10f

        // Strict gating: standard-tuning Capo-0 classic template bonus
        if (tuning.presetId == TuningPresetId.STANDARD && capo == 0) {
            val builtIn = chord.quality.builtIn
            val bassPc = (chord.bass ?: chord.root).pitchClass.value
            if (builtIn != null) {
                val key = StandardTemplateKey(builtIn, chord.root.pitchClass.value, bassPc)
                val templates = STANDARD_CAPO0_TEMPLATES[key]
                val rawFrets = states.map { it.absoluteFret }
                if (templates != null && templates.any { it == rawFrets }) {
                    score += 35f
                }
            }
        }

        return score
    }

    private fun buildRoleMap(chord: ChordSpec): Map<PitchClass, ChordToneRole> {
        val map = linkedMapOf<PitchClass, ChordToneRole>()
        chord.quality.requiredIntervals.forEach { interval ->
            val pc = chord.root.pitchClass + interval.semitones
            map.putIfAbsent(pc, PitchSpelling.roleForInterval(interval))
        }
        chord.quality.optionalIntervals.forEach { interval ->
            val pc = chord.root.pitchClass + interval.semitones
            map.putIfAbsent(pc, PitchSpelling.roleForInterval(interval))
        }
        return map
    }
}
