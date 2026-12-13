package com.hujiayucc.fretlogic.ui.pages

import com.hujiayucc.fretlogic.core.theory.codec.*

internal data class TabTechniqueEdit(
    val node: Int? = null,
    val source: TablaturePosition? = null,
    val rangeEnd: TablaturePosition? = null,
    val originalRange: TablatureTechniqueSpan? = null
)

internal fun TablatureCellPosition.position() = TablaturePosition(measure, tick, stringNumber)

/** The nearest preceding note on this string is the default source. An imported explicit source wins. */
internal fun TablatureScore.connectionSource(
    original: TablaturePosition, target: TablaturePosition, note: TablatureNoteEvent
): TablaturePosition? {
    if (!note.technique.isConnection) return null
    val previous = techniqueSpans.firstOrNull { it.end == original && it.art == note.art }?.start
    val at = target.absoluteTick(measureTicks)
    val source = events.asSequence().filter { event ->
        val pos = TablaturePosition(event.measure, event.startTick, target.stringNumber)
        pos != original && pos.absoluteTick(measureTicks) < at &&
            (previous == null || pos == previous) && event.notes.any { it.stringNumber == note.stringNumber }
    }.maxWithOrNull(compareBy({ it.measure }, { it.startTick })) ?: return null
    val from = source.notes.first { it.stringNumber == note.stringNumber }
    if (!note.technique.canConnect(from, note)) return null
    return TablaturePosition(source.measure, source.startTick, note.stringNumber)
}

/** Only the note carrying a range marker edits it. Old span-only files use the first eligible string. */
internal fun TablatureScore.rangeForEditor(position: TablaturePosition): TablatureTechniqueSpan? {
    val span = techniqueSpans.firstOrNull { it.start == position.copy(stringNumber = null) } ?: return null
    val notes = events.firstOrNull { it.measure == position.measure && it.startTick == position.tick }?.notes.orEmpty()
    val owner = notes.filter { it.art == span.art }.minByOrNull { it.stringNumber }
        ?: notes.filter { note ->
            note.art == "PICK" && techniqueSpans.none { it.end == position.copy(stringNumber = note.stringNumber) }
        }.minByOrNull { it.stringNumber }
    return span.takeIf { owner?.stringNumber == position.stringNumber }
}

internal fun TablatureScore.rangeAvailable(
    first: TablaturePosition, last: TablaturePosition, original: TablatureTechniqueSpan?
): Boolean {
    val start = first.absoluteTick(measureTicks)
    val end = last.absoluteTick(measureTicks)
    return start < end && techniqueSpans.none { it != original && it.start.stringNumber == null &&
        it.start.absoluteTick(measureTicks) <= end && it.end.absoluteTick(measureTicks) >= start }
}

internal fun TablatureScore.editTabCell(
    position: TablatureCellPosition, originalNote: TablatureNoteEvent?, tick: Int, note: TablatureNoteEvent,
    syncSweep: Boolean, edit: TabTechniqueEdit
): Result<TablatureScore> = runCatching {
    val from = position.position()
    val to = TablaturePosition(position.measure, tick, note.stringNumber)
    val connection = if (note.technique.isConnection) {
        val source = connectionSource(from, to, note)
        require(edit.source == null || edit.source == source)
        require(source != null || (from == to && originalNote?.art == note.art && originalNote.fret == note.fret))
        source?.let { TablatureTechniqueSpan(note.art, it, to) }
    } else null
    require(!note.chordReference || (!note.technique.hasNode && !note.technique.isUnpitched && !note.technique.isConnection))
    require(edit.originalRange == null || rangeForEditor(from) == edit.originalRange)
    val target = copy(techniqueSpans = techniqueSpans.filterNot { it.end == from || it == edit.originalRange })
    var updated = if (originalNote != null) {
        target.withMovedNote(from.measure, from.tick, position.stringNumber, to.measure, tick, note).getOrThrow()
    } else {
        require(events.none { e -> e.measure == to.measure && e.startTick == tick && e.notes.any { it.stringNumber == note.stringNumber } })
        target.withNoteAt(to.measure, tick, note.stringNumber, note).getOrThrow()
    }
    if (syncSweep && (note.technique.isSweep || note.technique == TablatureTechnique.PICK)) {
        val connected = updated.techniqueSpans.mapTo(hashSetOf()) { it.end }
        updated = updated.withEditedEvents(updated.events.map { event ->
            if (event.measure != to.measure || event.startTick != tick) event else event.copy(notes = event.notes.map {
                val protected = to.copy(stringNumber = it.stringNumber) in connected
                if (!protected && (it.technique.isSweep || it.technique == TablatureTechnique.PICK)) it.copy(art = note.art) else it
            })
        }).getOrThrow()
    }
    if (connection != null) updated = updated.withTechniqueSpan(connection).getOrThrow()
    if (edit.rangeEnd != null) {
        val start = to.copy(stringNumber = null)
        require(note.technique.isRange && rangeAvailable(start, edit.rangeEnd, edit.originalRange))
        updated = updated.withTechniqueSpan(TablatureTechniqueSpan(note.art, start, edit.rangeEnd)).getOrThrow()
    }
    updated
}
