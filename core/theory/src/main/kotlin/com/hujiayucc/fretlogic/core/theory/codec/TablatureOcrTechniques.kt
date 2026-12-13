package com.hujiayucc.fretlogic.core.theory.codec

import kotlin.math.abs
import kotlin.math.roundToInt

internal val dashedSpanToken = Regex("^([a-z.]+)[-–—~_.]{2,}$")
internal fun resolveChordCrossAndRollNotes(
    rawNotes: List<RawNote>,
    chords: List<TablatureChordHint>,
    measureCount: Int
): List<RawNote> {
    if (chords.isEmpty() && rawNotes.none { it.art == "ROLL" }) return rawNotes
    val chordsByMeasure = chords.groupBy { it.measure - 1 }
    val notesByMeasure = rawNotes.groupBy { it.measureIndex }
    var activeChord: TablatureChordHint? = null
    val resolved = mutableListOf<RawNote>()

    for (mIdx in 0 until measureCount) {
        val mChords = chordsByMeasure[mIdx].orEmpty().sortedBy { it.x }
        val mNotes = notesByMeasure[mIdx].orEmpty().sortedBy { it.x }

        fun chordForX(x: Float, spacing: Float): TablatureChordHint? {
            if (mChords.isEmpty()) return activeChord
            val prior = mChords.lastOrNull { it.x <= x + spacing * 0.45f }
            if (prior != null) return prior
            val first = mChords.first()
            return if (activeChord == null || first.x <= x + spacing * 2.2f) first else activeChord
        }

        val (rolls, regulars) = mNotes.partition { it.art == "ROLL" }
        for (note in regulars) {
            if (note.art != "DEAD_NOTE") {
                resolved += note
                continue
            }
            val chord = chordForX(note.x, note.lineSpacing)
            val fret = chord?.stringFrets?.getOrNull(6 - note.stringNumber)
            resolved += if (fret != null) note.copy(fret = fret, art = "PICK") else note
        }
        for ((_, group) in rolls.groupBy { (it.x / (it.lineSpacing * 0.4f).coerceAtLeast(1f)).roundToInt() }) {
            val anchor = group.first()
            val chord = chordForX(anchor.x, anchor.lineSpacing)
            if (chord != null) {
                val mapped = group.mapNotNull { note ->
                    val fret = chord.stringFrets.getOrNull(6 - note.stringNumber) ?: return@mapNotNull null
                    note.copy(fret = fret, art = "ARP_ROLL")
                }
                if (mapped.isNotEmpty()) {
                    resolved += mapped
                } else {
                    resolved += group.maxByOrNull { it.stringNumber }!!.copy(fret = 0, art = "DEAD_NOTE")
                }
            } else {
                val rep = group.firstOrNull { it.stringNumber == 5 } ?: group.maxByOrNull { it.stringNumber }!!
                resolved += rep.copy(fret = 0, art = "DEAD_NOTE")
            }
        }
        if (mChords.isNotEmpty()) activeChord = mChords.last()
    }
    return resolved
}

internal fun techniqueFor(text: String): String? {
    val normalized = text.trim().lowercase()
    val base = dashedSpanToken.matchEntire(normalized)?.groupValues?.get(1) ?: normalized
    return when (base.trimEnd('.')) {
        "h", "ho", "hammer" -> "HAMMER"
        "p", "po", "pull" -> "PULL"
        "t", "tap" -> "TAP"
        "sl", "s", "slide", "/", "\\" -> "SLIDE"
        "slur_arc" -> "SLUR_ARC"
        "slide_in", "/in" -> "SLIDE_IN"
        "slide_out", "\\out" -> "SLIDE_OUT"
        "bend_rel", "br" -> "BEND_UP_REL"
        "bend_hold", "bh" -> "BEND_HOLD_UP"
        "prebend_rel", "pb" -> "PREBEND_REL"
        "vib_bend", "vb" -> "VIB_BEND_TAIL"
        "bend_half", "1/2", "half" -> "BEND_HALF_UP"
        "bend_quarter", "1/4" -> "BEND_QUARTER"
        "full", "bend" -> "BEND_UP"
        "vib", "vibrato", "~", "～" -> "VIBRATO"
        "tr", "trill" -> "TRILL"
        "pm", "p.m", "palm_mute" -> "PALM_MUTE"
        "nh", "n.h", "harm", "harmonic" -> "HARMONIC"
        "ah", "a.h" -> "ARTIFICIAL_HARM"
        "ph", "p.h" -> "PINCH_HARM"
        "th", "t.h" -> "TAPPED_HARM"
        "let_ring", "letring", "let ring" -> "LET_RING"
        "tie" -> "TIE"
        "dead", "mute" -> "DEAD_NOTE"
        else -> null
    }
}

internal fun applyTechniques(notes: List<RawNote>, rawMarkers: List<TechniqueMarker>): List<RawNote> {
    val applied = notes.filter { it.art != "PICK" }.associateWithTo(mutableMapOf()) { it.art }
    val spacing = notes.firstOrNull()?.lineSpacing ?: 16f
    val markers = normalizeSpanMarkers(rawMarkers, notes, spacing)
    val strings = notes.groupBy { it.stringNumber }.values.map { row -> row.sortedBy { it.x } }
    val sortedMarkers = markers.sortedBy { it.x }

    // Pass 1: Explicit single-note SLIDE_IN, SLIDE_OUT, and non-span HARMONIC hints
    for (marker in sortedMarkers) {
        val isHarmonic = marker.art == "HARMONIC" || TablatureTechnique.fromWireId(marker.art)?.hasNode == true
        val isHarmonicSpan = isHarmonic && marker.spanEndX != null && marker.spanEndX > marker.x + spacing * 1.5f
        if ((!isHarmonic && marker.art !in setOf("SLIDE_IN", "SLIDE_OUT")) || isHarmonicSpan) continue
        val pool = if (marker.stringNumber != null) {
            notes.filter { it.stringNumber == marker.stringNumber }
        } else notes
        val target = pool.filter { note ->
            note !in applied && abs(note.x - marker.x) <= spacing * 1.4f && when (marker.art) {
                "SLIDE_IN" -> note.x >= marker.x - spacing * 0.55f
                "SLIDE_OUT" -> note.x <= marker.x + spacing * 0.55f
                else -> true
            }
        }.minByOrNull { abs(it.x - marker.x) }
        if (target != null) applied[target] = marker.art
    }

    // Pass 1B: Bind explicit string-scoped or legato pairs (HAMMER, PULL, SLIDE)
    for (marker in sortedMarkers) {
        if (marker.art !in setOf("HAMMER", "PULL", "SLIDE")) continue
        val candidateRows = if (marker.stringNumber != null) {
            strings.filter { it.first().stringNumber == marker.stringNumber }
        } else {
            strings
        }
        val maxSpan = if (marker.art == "HAMMER" || marker.art == "PULL") 5.2f else 4.5f
        val pair = candidateRows.flatMap { it.zipWithNext() }
            .filter { (from, to) ->
                val direction = to.fret - from.fret
                to.x - from.x <= spacing * maxSpan &&
                    marker.x >= from.x - spacing * 0.65f && marker.x <= to.x + spacing * 0.65f &&
                    when (marker.art) {
                        "HAMMER" -> direction > 0
                        "PULL" -> direction < 0
                        else -> direction != 0
                    }
            }
            .filter { (_, to) -> to !in applied }
            .minByOrNull { (from, to) -> abs((from.x + to.x) / 2f - marker.x) }

        if (pair != null) {
            applied[pair.second] = marker.art
            continue
        }

        if (marker.art == "SLIDE") {
            val targetPool = if (marker.stringNumber != null) {
                notes.filter { it.stringNumber == marker.stringNumber }
            } else {
                notes
            }
            val rightNote = targetPool
                .filter { note -> note !in applied && note.x >= marker.x && note.x - marker.x <= spacing * 2.0f }
                .minByOrNull { it.x - marker.x }
            if (rightNote != null) {
                val hasPrecedingOnSameString = notes.any {
                    it.stringNumber == rightNote.stringNumber && it.x < rightNote.x &&
                        rightNote.x - it.x <= spacing * 3.5f
                }
                applied[rightNote] = if (hasPrecedingOnSameString) "SLIDE" else "SLIDE_IN"
                continue
            }
        }

        if (marker.art in setOf("HAMMER", "PULL") && marker.stringNumber == null) continue
        val fallback = (if (marker.stringNumber != null) {
            notes.filter { it.stringNumber == marker.stringNumber }
        } else notes)
            .filter { it !in applied && abs(marker.x - it.x) <= spacing * 1.5f }
            .minByOrNull { abs(marker.x - it.x) }
        if (fallback != null) applied[fallback] = marker.art
    }

    // Pass 1C: Resolve purely graphical slur/tie arches (⌒ / ︶) where OCR dropped or score omits H/P letters
    for (marker in sortedMarkers) {
        if (marker.art != "SLUR_ARC") continue
        val endX = marker.spanEndX ?: continue
        val preferredRows = if (marker.stringNumber != null) {
            val exact = strings.filter { it.first().stringNumber == marker.stringNumber }
            exact.ifEmpty { strings }
        } else strings
        fun matchesArcSpan(from: RawNote, to: RawNote): Boolean =
            to.x - from.x <= spacing * 5.6f &&
                abs(from.x - marker.x) <= spacing * 1.25f &&
                abs(to.x - endX) <= spacing * 1.25f
        val candidatePool = preferredRows.flatMap { it.zipWithNext() }
            .filter { (from, to) -> matchesArcSpan(from, to) }
            .ifEmpty {
                strings.flatMap { it.zipWithNext() }.filter { (from, to) -> matchesArcSpan(from, to) }
            }
        val pair = candidatePool.minByOrNull { (from, to) ->
            abs(from.x - marker.x) + abs(to.x - endX)
        } ?: continue
        if (pair.second in applied) continue
        applied[pair.second] = when {
            pair.second.fret > pair.first.fret -> "HAMMER"
            pair.second.fret < pair.first.fret -> "PULL"
            else -> "TIE"
        }
    }

    // Pass 2: Bind vibrato markers (including span coverage)
    for (marker in sortedMarkers) {
        if (marker.art != "VIBRATO") continue
        val endX = marker.spanEndX
        val anchor = if (endX != null && endX > marker.x) {
            notes.filter { note ->
                note.x >= marker.x - spacing * 2.5f && note.x <= endX
            }.minByOrNull { abs(marker.x - it.x) }
        } else {
            notes.filter { note ->
                abs(marker.x - note.x) <= spacing * 2.5f
            }.minByOrNull { abs(marker.x - it.x) }
        }
        if (anchor != null && anchor !in applied) {
            applied[anchor] = "VIBRATO"
        }
    }

    // Pass 3: Bind multi-note spans (PALM_MUTE, LET_RING, TRILL, dashed HARMONIC) and individual bends / remaining techniques
    val spanArts = setOf("PALM_MUTE", "LET_RING", "TRILL", "HARMONIC", "ARTIFICIAL_HARM", "PINCH_HARM", "TAPPED_HARM")
    val bendArts = setOf("BEND_UP", "BEND_UP_REL", "BEND_HOLD_UP", "PREBEND_REL", "BEND_HALF_UP", "BEND_QUARTER", "VIB_BEND_TAIL")
    val skipArts = setOf("HAMMER", "PULL", "SLIDE", "SLIDE_IN", "SLIDE_OUT", "SLUR_ARC", "VIBRATO", "SPAN_DASH")
    for (marker in sortedMarkers) {
        if (marker.art in skipArts) continue
        val endX = marker.spanEndX
        if (marker.art in spanArts && endX != null && endX > marker.x + spacing * 1.5f) {
            notes.filter { note ->
                note !in applied && note.x >= marker.x - spacing * 0.90f && note.x <= endX + spacing * 0.65f
            }.forEach { note -> applied[note] = marker.art }
            continue
        }
        if (marker.art == "HARMONIC" || TablatureTechnique.fromWireId(marker.art)?.hasNode == true) continue
        val isBend = marker.art in bendArts
        val maxRightSpan = if (isBend && endX != null) maxOf(spacing * 5.0f, endX - marker.x + spacing) else spacing * 5.0f
        val anchor = notes.filter { note ->
            val delta = marker.x - note.x
            val inRange = if (isBend) {
                delta >= -spacing * 0.65f && delta <= maxRightSpan
            } else {
                abs(delta) <= spacing * 1.5f
            }
            val alreadyBend = applied[note] in bendArts
            inRange && !(isBend && alreadyBend)
        }.minByOrNull { note ->
            val dist = abs(marker.x - note.x)
            if (applied[note] == null || applied[note] == "VIBRATO") dist else dist + spacing * 2f
        }
        if (anchor != null) {
            val existing = applied[anchor]
            applied[anchor] = if (existing == "VIBRATO" && marker.art in setOf("BEND_UP", "BEND_HOLD_UP", "VIB_BEND_TAIL")) {
                "VIB_BEND_TAIL"
            } else {
                marker.art
            }
        }
    }
    return notes.map { note -> note.copy(art = applied[note] ?: "PICK") }
}

private fun normalizeSpanMarkers(
    rawMarkers: List<TechniqueMarker>,
    notes: List<RawNote>,
    spacing: Float
): List<TechniqueMarker> {
    val bendArts = setOf("BEND_UP", "BEND_UP_REL", "BEND_HOLD_UP", "PREBEND_REL", "BEND_HALF_UP", "BEND_QUARTER", "VIB_BEND_TAIL")
    val result = rawMarkers.toMutableList()
    val consumedIndices = HashSet<Int>()

    // Expand PALM_MUTE / LET_RING / TRILL spans to trailing dashed lines
    for ((dIdx, dash) in result.withIndex()) {
        if (dash.art != "SPAN_DASH") continue
        val endX = dash.spanEndX ?: continue
        val ownerIdx = result.indices.firstOrNull { idx ->
            val m = result[idx]
            m.art in setOf("PALM_MUTE", "LET_RING", "TRILL", "HARMONIC") &&
                m.x >= dash.x - spacing * 3.5f && m.x <= endX + spacing * 0.5f
        }
        if (ownerIdx != null) {
            val owner = result[ownerIdx]
            result[ownerIdx] = owner.copy(spanEndX = maxOf(owner.spanEndX ?: owner.x, endX))
        }
        consumedIndices += dIdx
    }

    // Reconcile bend tip OCR labels ('full', '1/2', '1/4') with geometric bend-arrow roots
    for (cIdx in result.indices) {
        if (cIdx in consumedIndices) continue
        val curve = result[cIdx]
        if (curve.art !in bendArts || curve.spanEndX == null) continue
        var refinedArt = curve.art
        for (lIdx in result.indices) {
            if (lIdx == cIdx || lIdx in consumedIndices) continue
            val lbl = result[lIdx]
            if (lbl.art in bendArts && lbl.spanEndX == null &&
                lbl.x >= curve.x - spacing * 0.65f && lbl.x <= curve.spanEndX + spacing * 1.15f
            ) {
                if (lbl.art == "BEND_HALF_UP" || lbl.art == "BEND_QUARTER") {
                    refinedArt = lbl.art
                }
                consumedIndices += lIdx
            }
        }
        result[cIdx] = curve.copy(art = refinedArt)
    }

    // Fuse long vibrato tails abutting a right-end bend peak into VIB_BEND_TAIL
    for (vIdx in result.indices) {
        if (vIdx in consumedIndices) continue
        val vib = result[vIdx]
        if (vib.art != "VIBRATO") continue
        val vibEnd = vib.spanEndX ?: vib.x
        val bIdx = result.indices.firstOrNull { idx ->
            idx !in consumedIndices && result[idx].art in bendArts &&
                result[idx].x >= vib.x && result[idx].x <= vibEnd + spacing * 2.5f
        } ?: continue
        val bend = result[bIdx]
        val intermediateNote = notes.any { it.x > vib.x + spacing * 0.8f && it.x < bend.x - spacing * 0.45f }
        if (!intermediateNote) {
            result[vIdx] = vib.copy(art = "VIB_BEND_TAIL")
            consumedIndices += bIdx
        }
    }

    return result.filterIndexed { idx, _ -> idx !in consumedIndices }
}

internal data class RawNote(
    val measureIndex: Int,
    val tick: Int,
    val x: Float,
    val stringNumber: Int,
    val fret: Int,
    val lineSpacing: Float,
    val art: String = "PICK"
)

internal data class TechniqueMarker(
    val measureIndex: Int,
    val x: Float,
    val art: String,
    val stringNumber: Int? = null,
    val spanEndX: Float? = null
)
