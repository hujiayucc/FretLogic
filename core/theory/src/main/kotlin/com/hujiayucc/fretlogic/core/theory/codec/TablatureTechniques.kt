package com.hujiayucc.fretlogic.core.theory.codec

import kotlinx.serialization.Serializable

/** Names are stable v1 wire IDs. Never persist the enum ordinal. */
enum class TablatureTechnique {
    PICK, HAMMER, PULL, TIE, SLIDE, SLIDE_UP, SLIDE_DOWN, LEGATO_SLIDE, SLIDE_IN, SLIDE_OUT,
    VIBRATO, VIBRATO_WIDE, STRUM_DOWN, STRUM_UP, ARP_ROLL, ARP_DOWN,
    BEND_UP, BEND_HALF_UP, BEND_QUARTER, BEND_UP_REL, BEND_HOLD_UP, PREBEND, PREBEND_REL, VIB_BEND_TAIL,
    TAP, TRILL, TREMOLO, GRACE_NOTE, HARMONIC, ARTIFICIAL_HARM, PINCH_HARM, TAPPED_HARM, SLAP_HARMONIC,
    PALM_MUTE, LET_RING, DEAD_NOTE, GHOST_NOTE, ACCENT, STACCATO, PERC_SLAP, PERC_TAP, SLAP_STRUM;

    val wireId get() = name
    val isConnection get() = this in connections
    val hasNode get() = this in nodeHarmonics
    val isRange get() = this == PALM_MUTE || this == LET_RING
    val isUnpitched get() = this == DEAD_NOTE || this == PERC_SLAP || this == PERC_TAP
    val isSweep get() = this == STRUM_DOWN || this == STRUM_UP || this == ARP_ROLL || this == ARP_DOWN

    companion object {
        private val connections = setOf(HAMMER, PULL, TIE, SLIDE, SLIDE_UP, SLIDE_DOWN, LEGATO_SLIDE)
        private val nodeHarmonics = setOf(ARTIFICIAL_HARM, PINCH_HARM, TAPPED_HARM, SLAP_HARMONIC)
        private val byWireId = entries.associateBy { it.wireId }
        fun fromWireId(value: String): TablatureTechnique? = byWireId[value]
    }
}

val TablatureNoteEvent.technique: TablatureTechnique
    get() = TablatureTechnique.fromWireId(art) ?: TablatureTechnique.PICK

/** One-based measure and string, zero-based tick. A null string anchors a staff-wide range. */
@Serializable
data class TablaturePosition(val measure: Int, val tick: Int, val stringNumber: Int? = null) {
    fun absoluteTick(measureTicks: Int): Int = (measure - 1) * measureTicks + tick
}

/** Both endpoints are inclusive. Connections belong to the destination note. */
@Serializable
data class TablatureTechniqueSpan(
    val art: String, val start: TablaturePosition, val end: TablaturePosition
) {
    fun remap(transform: (TablaturePosition) -> TablaturePosition?): TablatureTechniqueSpan? {
        val first = transform(start) ?: return null
        val last = transform(end) ?: return null
        return copy(start = first, end = last)
    }

    fun covers(measure: Int, tick: Int): Boolean =
        start.stringNumber == null && (measure > start.measure || measure == start.measure && tick >= start.tick) &&
            (measure < end.measure || measure == end.measure && tick <= end.tick)
}

fun TablatureTechnique.canConnect(from: TablatureNoteEvent, to: TablatureNoteEvent): Boolean {
    if (from.stringNumber != to.stringNumber || from.chordReference || to.chordReference ||
        from.technique.isUnpitched || to.technique.isUnpitched) return false
    return when (this) {
        TablatureTechnique.HAMMER, TablatureTechnique.SLIDE_UP -> to.fret > from.fret
        TablatureTechnique.PULL, TablatureTechnique.SLIDE_DOWN -> to.fret < from.fret
        TablatureTechnique.TIE -> to.fret == from.fret
        TablatureTechnique.SLIDE, TablatureTechnique.LEGATO_SLIDE -> to.fret != from.fret
        else -> false
    }
}

private fun TablatureScore.notesByPosition() = buildMap {
    for (event in events) for (note in event.notes) {
        put(TablaturePosition(event.measure, event.startTick, note.stringNumber), note)
    }
}

private fun TablatureTechniqueSpan.isValid(
    score: TablatureScore, notes: Map<TablaturePosition, TablatureNoteEvent>
): Boolean {
    fun inBounds(p: TablaturePosition) = p.measure in 1..score.measureCount && p.tick in 0 until score.measureTicks
    if (!inBounds(start) || !inBounds(end) || start.absoluteTick(score.measureTicks) >= end.absoluteTick(score.measureTicks)) return false
    val technique = TablatureTechnique.fromWireId(art) ?: return false
    if (technique.isRange) return start.stringNumber == null && end.stringNumber == null
    val from = notes[start] ?: return false
    val to = notes[end] ?: return false
    return (to.art == "PICK" || to.art == art) && technique.canConnect(from, to)
}

internal fun TablatureScore.validateTechniqueSpans() {
    if (techniqueSpans.isEmpty()) return
    val notes = notesByPosition()
    val targets = hashSetOf<TablaturePosition>()
    var lastRangeEnd = -1
    for (span in techniqueSpans.sortedBy { it.start.absoluteTick(measureTicks) }) {
        require(span.isValid(this, notes)) { "Invalid technique span: $span" }
        if (span.start.stringNumber == null) {
            require(span.start.absoluteTick(measureTicks) > lastRangeEnd) { "Overlapping staff techniques" }
            lastRangeEnd = span.end.absoluteTick(measureTicks)
        } else require(targets.add(span.end)) { "Multiple connections to one note" }
    }
}

/** Drop invalidated connections after an edit. Do not reattach their target to a different note. */
internal fun TablatureScore.reconcileConnections(): TablatureScore {
    if (techniqueSpans.isEmpty()) return this
    val notes = notesByPosition()
    val valid = techniqueSpans.filter { it.isValid(this, notes) }
    if (valid.size == techniqueSpans.size) return this
    return copy(techniqueSpans = valid).clearOrphanArts(techniqueSpans - valid.toSet())
}

internal fun TablatureScore.clearOrphanArts(removed: List<TablatureTechniqueSpan>): TablatureScore {
    if (removed.isEmpty()) return this
    val targets = removed.filter { it.end.stringNumber != null }.associate { it.end to it.art }
    return copy(events = events.map { event ->
        val notes = event.notes.map { note ->
            if (targets[TablaturePosition(event.measure, event.startTick, note.stringNumber)] == note.art)
                note.copy(art = "PICK") else note
        }
        if (notes == event.notes) event else event.copy(notes = notes, art = notes.singleOrNull()?.art ?: "CHORD")
    })
}

/** Explicit endpoints win over the adjacent same-string convention used in legacy files. */
fun TablatureScore.noteConnections(): List<TablatureTechniqueSpan> {
    val explicit = techniqueSpans.filter { it.start.stringNumber != null }
    val targets = explicit.mapTo(hashSetOf()) { it.end }
    val previous = mutableMapOf<Int, Pair<TablaturePosition, TablatureNoteEvent>>()
    return buildList {
        addAll(explicit)
        for (event in events.sortedWith(compareBy({ it.measure }, { it.startTick }))) for (note in event.notes) {
            val at = TablaturePosition(event.measure, event.startTick, note.stringNumber)
            val last = previous.put(note.stringNumber, at to note) ?: continue
            if (at !in targets && at.measure <= last.first.measure + 1 && note.technique.canConnect(last.second, note)) {
                add(TablatureTechniqueSpan(note.art, last.first, at))
            }
        }
    }
}

/** Project explicit marks into the same note stream used by live playback, WAV and notation. */
fun TablatureScore.performanceEvents(): List<TablatureScoreEvent> {
    if (techniqueSpans.isEmpty()) return events
    val destinations = techniqueSpans.filter { it.end.stringNumber != null }.associateBy { it.end }
    val regions = techniqueSpans.filter { it.start.stringNumber == null }.sortedBy { it.start.absoluteTick(measureTicks) }
    return events.map { event ->
        val tick = (event.measure - 1) * measureTicks + event.startTick
        val index = regions.binarySearchBy(tick) { it.start.absoluteTick(measureTicks) }
        val region = regions.getOrNull(if (index < 0) -index - 2 else index)?.takeIf { it.covers(event.measure, event.startTick) }
        val notes = event.notes.map { note ->
            val target = destinations[TablaturePosition(event.measure, event.startTick, note.stringNumber)]
            val art = target?.art ?: region?.art
            if (art != null && note.art == "PICK") note.copy(art = art) else note
        }
        event.copy(notes = notes)
    }
}
