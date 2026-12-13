package com.hujiayucc.fretlogic.core.transcribe.mapping

import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.transcribe.api.*
import kotlin.math.roundToInt

enum class RecomputeConflictReason {
    EDIT_HISTORY_MISSING, MEASURE_STRUCTURE_CHANGED, NOTE_POSITION_AMBIGUOUS,
    FINGERING_UNAVAILABLE, EDIT_COLLISION, DURATION_OUT_OF_RANGE
}

data class RecomputeConflict(val reason: RecomputeConflictReason, val measures: Set<Int>)

sealed interface ScoreRebaseResult {
    val score: TablatureScore
    val history: TranscriptionEditHistory
    data class Merged(override val score: TablatureScore, override val history: TranscriptionEditHistory) : ScoreRebaseResult
    data class Conflicts(
        override val score: TablatureScore,
        override val history: TranscriptionEditHistory,
        val conflicts: List<RecomputeConflict>
    ) : ScoreRebaseResult
}

/** Merge a document against the last machine output. The machine baseline never includes manual edits. */
object TranscriptionScoreRebaser {
    fun rebase(
        base: TablatureScore, edited: TablatureScore, oldConfig: TranscriptionConfig,
        generated: TablatureScore, newConfig: TranscriptionConfig
    ) = merge(TranscriptionEditHistory(config = oldConfig, score = base), edited,
        TranscriptionEditHistory(config = newConfig, score = generated))

    fun merge(
        old: TranscriptionEditHistory?, edited: TablatureScore, fresh: TranscriptionEditHistory
    ): ScoreRebaseResult {
        if (old == null) return ScoreRebaseResult.Conflicts(fresh.score, fresh,
            listOf(RecomputeConflict(RecomputeConflictReason.EDIT_HISTORY_MISSING, emptySet())))
        return Merge(old, edited, fresh).applyChanges()
    }

    private data class Cell(val measure: Int, val tick: Int, val string: Int)
    private fun TablatureScore.cells() = buildMap {
        for (event in events) for (note in event.notes) put(Cell(event.measure, event.startTick, note.stringNumber), note)
    }

    private class Merge(
        val old: TranscriptionEditHistory, val document: TablatureScore, val fresh: TranscriptionEditHistory
    ) {
        val base = old.score
        val target = fresh.score
        val config = fresh.config
        val conflicts = mutableMapOf<RecomputeConflictReason, MutableSet<Int>>()
        val removed = old.removedSources.toMutableSet()
        val timedNotes = old.manualNotes.associateBy { Cell(it.measure, it.tick, it.note.stringNumber) }
        val preservedNotes = mutableListOf<ManualNote>()
        val markTimes = mutableListOf<MarkTime>()
        val previousMarks = old.markTimes.associateBy { Triple(it.measure, it.tick, it.kind) }
        val deletedChords = old.deletedChords.toMutableSet()
        val inferred = target.cells()
        val output = inferred.toMutableMap()
        val sources = old.origins.associate { Cell(it.measure, it.tick, it.stringNumber) to it.ids }
        val origins = fresh.origins.associate { Cell(it.measure, it.tick, it.stringNumber) to it.ids }
        val newCells = origins.entries.flatMap { (cell, ids) -> ids.map { it to cell } }.groupBy({ it.first }, { it.second })
        val oldStep = 60.0 / (base.bpm * base.ticksPerBeat)
        val step = 60.0 / (target.bpm * target.ticksPerBeat)

        private fun conflict(reason: RecomputeConflictReason, measure: Int) {
            conflicts.getOrPut(reason) { mutableSetOf() }.add(measure)
        }

        private fun seconds(measure: Int, tick: Int) =
            old.config.gridOffsetSec + ((measure - 1) * base.measureTicks + tick) * oldStep

        private fun position(measure: Int, time: Double): Pair<Int, Int>? {
            val global = ((time - config.gridOffsetSec) / step).roundToInt()
            if (global !in 0 until target.measureCount * target.measureTicks) {
                conflict(RecomputeConflictReason.NOTE_POSITION_AMBIGUOUS, measure)
                return null
            }
            return global / target.measureTicks + 1 to global % target.measureTicks
        }

        fun applyChanges(): ScoreRebaseResult {
            val structural = old.structureChangedAt ?: if (base.measureCount != document.measureCount ||
                base.timeSignatureNumerator != document.timeSignatureNumerator || base.beatUnit != document.beatUnit ||
                base.ticksPerBeat != document.ticksPerBeat) 1 else null
            if (structural != null) conflict(RecomputeConflictReason.MEASURE_STRUCTURE_CHANGED, structural)
            // Structural operations invalidate subsequent positions. Only carry edits from before the cut.
            val edited = if (structural == null) document else {
                val original = old.beforeStructure ?: base
                // Measures before the earliest structural change still have the original coordinates.
                original.copy(
                    events = original.events.filter { it.measure >= structural } +
                        document.events.filter { it.measure < structural },
                    measureInstruments = original.measureInstruments.filter { it.measure >= structural } +
                        document.measureInstruments.filter { it.measure < structural },
                    chordMarks = original.chordMarks.filter { it.measure >= structural } +
                        document.chordMarks.filter { it.measure < structural },
                    techniqueSpans = original.techniqueSpans.filter { it.end.measure >= structural } +
                        document.techniqueSpans.filter { it.end.measure < structural },
                    numberedNotationMarks = original.numberedNotationMarks.filter { it.measure >= structural } +
                        document.numberedNotationMarks.filter { it.measure < structural }
                )
            }
            val marked = mergeMarks(edited).copy(measureInstruments = mergeInstruments(edited))
            val before = base.cells()
            val after = edited.cells()
            val additions = mutableListOf<Triple<ManualNote, List<Int>, Cell>>()
            val placements = mutableMapOf<Cell, Cell>()
            val tieIds = sources.filterKeys { before[it]?.art == "TIE" }.values.flatten().toSet()
            val changedTies = sources.filter { (cell, _) ->
                before[cell]?.art == "TIE" && after[cell] != before[cell] && after[cell] != null
            }.values.flatten().toSet()
            origins.forEach { (cell, ids) ->
                if (ids.any { it in removed }) {
                    if (ids.all { it in removed }) output.remove(cell)
                    else conflict(RecomputeConflictReason.NOTE_POSITION_AMBIGUOUS, cell.measure)
                }
            }
            for (cell in before.keys + after.keys) {
                val was = before[cell]
                val now = after[cell]
                val prior = timedNotes[cell]
                if (was == now && prior == null) continue
                val time = prior?.time ?: seconds(cell.measure, cell.tick)
                val ids = sources[cell].orEmpty()
                val matching = ids.flatMap { newCells[it].orEmpty() }.distinct()
                if (ids.any { it in changedTies } || (now != null && ids.any { it in tieIds }) ||
                    (now != null && matching.size > 1) ||
                    matching.any { hit -> origins[hit].orEmpty().any { it !in ids } }) {
                    conflict(RecomputeConflictReason.NOTE_POSITION_AMBIGUOUS, cell.measure)
                    continue
                }
                if (was != null) {
                    if (was.art == "TIE" && sources.any { (key, origin) ->
                            origin == ids && before[key]?.art != "TIE" && after[key] != null
                        }) {
                        conflict(RecomputeConflictReason.NOTE_POSITION_AMBIGUOUS, cell.measure)
                        continue
                    }
                    if (ids.isNotEmpty()) {
                        removed.addAll(ids)
                        matching.forEach(output::remove)
                    } else {
                        val (bar, tick) = position(cell.measure, time) ?: continue
                        val midi = pitch(was, old.config)
                        val matches = output.filter { (key, n) ->
                            key.measure == bar && key.tick == tick && pitch(n, config) == midi
                        }.keys
                        if (matches.size > 1) {
                            conflict(RecomputeConflictReason.NOTE_POSITION_AMBIGUOUS, cell.measure)
                            continue
                        }
                        matches.singleOrNull()?.let(output::remove)
                    }
                }
                if (now != null) {
                    val anchor = matching.firstOrNull().takeIf { prior == null }
                    val (bar, tick) = anchor?.let { it.measure to it.tick } ?: position(cell.measure, time) ?: continue
                    val seconds = if (prior != null && prior.note.durationTicks == now.durationTicks) prior.duration
                        else now.durationTicks?.times(oldStep)
                    additions += Triple(ManualNote(bar, tick, now, time, seconds), ids, cell)
                }
            }
            val byTime = output.keys.groupBy { it.measure to it.tick }
                .mapValues { (_, cells) -> cells.mapTo(mutableSetOf()) { it.string } }.toMutableMap()
            for ((change, ids, sourceCell) in additions) {
                // A rejected replacement must leave the inferred note in the candidate.
                fun reject(reason: RecomputeConflictReason) {
                    conflict(reason, change.measure)
                    for (id in ids) {
                        if (id in old.removedSources) continue
                        removed.remove(id)
                        for (original in newCells[id].orEmpty()) {
                            val occupied = byTime.getOrPut(original.measure to original.tick) { mutableSetOf() }
                            if (occupied.add(original.string)) output[original] = inferred.getValue(original)
                        }
                    }
                }
                val note = change.note
                val cell = Cell(change.measure, change.tick, note.stringNumber)
                val occupied = byTime.getOrPut(cell.measure to cell.tick) { mutableSetOf() }
                val moved = if (note.chordReference) reference(marked, cell, note) else place(note, occupied)
                if (moved == null || moved.stringNumber in occupied) {
                    reject(if (moved == null) RecomputeConflictReason.FINGERING_UNAVAILABLE
                        else RecomputeConflictReason.EDIT_COLLISION)
                    continue
                }
                val duration = change.duration?.let { (it / step).roundToInt().coerceAtLeast(1) }
                if (duration != null && duration > target.measureTicks - cell.tick) {
                    reject(RecomputeConflictReason.DURATION_OUT_OF_RANGE)
                    continue
                }
                occupied += moved.stringNumber
                val placed = moved.copy(durationTicks = duration)
                val destination = cell.copy(string = moved.stringNumber)
                placements[sourceCell] = destination
                output[destination] = placed
                preservedNotes += change.copy(note = placed)
            }
            val events = output.map { (cell, note) ->
                TablatureScoreEvent(cell.measure, cell.tick, 1, note.art, listOf(note))
            }
            val merged = mergeSpans(edited, marked.withEditedEvents(events).getOrThrow(), placements, after)
            val history = fresh.copy(removedSources = removed, manualNotes = preservedNotes,
                markTimes = markTimes, deletedChords = deletedChords)
            return if (conflicts.isEmpty()) ScoreRebaseResult.Merged(merged, history)
            else ScoreRebaseResult.Conflicts(merged, history, conflicts.map { RecomputeConflict(it.key, it.value) })
        }

        private fun mergeSpans(
            edited: TablatureScore, score: TablatureScore,
            placements: Map<Cell, Cell>, priorNotes: Map<Cell, TablatureNoteEvent>
        ): TablatureScore {
            if (edited.techniqueSpans.isEmpty()) return score
            val byOnset = output.keys.groupBy { it.measure to it.tick }
            fun endpoint(point: TablaturePosition): TablaturePosition? {
                val string = point.stringNumber
                if (string == null) {
                    val previous = previousMarks[Triple(point.measure, point.tick, "staffTechnique")]
                    val time = previous?.time ?: seconds(point.measure, point.tick)
                    val (bar, tick) = position(point.measure, time) ?: return null
                    markTimes += MarkTime(bar, tick, "staffTechnique", time)
                    return TablaturePosition(bar, tick)
                }
                val cell = Cell(point.measure, point.tick, string)
                val moved = placements[cell] ?: run {
                    val ids = sources[cell].orEmpty()
                    if (ids.isNotEmpty()) {
                        ids.flatMap { newCells[it].orEmpty() }.distinct().singleOrNull()?.takeIf { hit ->
                            hit in output && origins[hit].orEmpty().all { it in ids }
                        }
                    } else {
                        val note = priorNotes[cell] ?: return null
                        val at = position(point.measure, seconds(point.measure, point.tick)) ?: return null
                        byOnset[at].orEmpty().singleOrNull { pitch(output.getValue(it), config) == pitch(note, old.config) }
                    }
                } ?: return null
                return TablaturePosition(moved.measure, moved.tick, moved.string)
            }
            var result = score
            val used = mutableSetOf<TablaturePosition>()
            for (span in edited.techniqueSpans) {
                val mapped = span.remap(::endpoint)
                val updated = if (mapped != null && used.add(mapped.end)) result.withTechniqueSpan(mapped).getOrNull() else null
                if (updated == null) conflict(RecomputeConflictReason.NOTE_POSITION_AMBIGUOUS, span.start.measure)
                else result = updated
            }
            return result
        }

        private fun pitch(note: TablatureNoteEvent, cfg: TranscriptionConfig) =
            cfg.tuningMidi.getOrNull(cfg.tuningMidi.size - note.stringNumber)?.plus(cfg.capoFret + note.fret)

        private fun place(note: TablatureNoteEvent, occupied: Set<Int>): TablatureNoteEvent? {
            val midi = pitch(note, old.config) ?: return null
            val candidates = config.tuningMidi.mapIndexedNotNull { i, open ->
                val string = config.tuningMidi.size - i
                val fret = midi - open - config.capoFret
                if (string in 1..6 && string !in occupied && fret in 0..(config.maxFret - config.capoFret)) {
                    note.copy(stringNumber = string, fret = fret,
                        harmonicNodeFret = note.harmonicNodeFret?.let { it + fret - note.fret })
                } else null
            }
            return candidates.find { it.stringNumber == note.stringNumber } ?: candidates.singleOrNull()
        }

        private fun reference(score: TablatureScore, cell: Cell, note: TablatureNoteEvent): TablatureNoteEvent? {
            val symbol = score.effectiveChordMarkFor(cell.measure, cell.tick)?.chordSymbol ?: return null
            val chord = ChordParser.parse(symbol) ?: return null
            val tuning = Tuning(id = "rebase", openMidiNotes = config.tuningMidi)
            val voicing = VoicingGenerator.generateShapeOnCapo(chord, tuning, config.capoFret, 1).firstOrNull()
            return note.takeIf { voicing?.strings?.getOrNull(tuning.stringCount - it.stringNumber)?.midiNote != null }
        }

        private fun mergeInstruments(edited: TablatureScore): List<MeasureInstruments> {
            if (edited.measureInstruments.isEmpty()) return emptyList()
            val result = sortedMapOf<Int, MeasureInstruments>()
            for (entry in edited.measureInstruments) {
                val time = previousMarks[Triple(entry.measure, 0, "instruments")]?.time ?: seconds(entry.measure, 0)
                val (bar, _) = position(entry.measure, time) ?: continue
                val prior = result[bar]
                if (prior == null) {
                    result[bar] = entry.copy(measure = bar)
                    markTimes += MarkTime(bar, 0, "instruments", time)
                } else if (prior.instruments != entry.instruments) {
                    conflict(RecomputeConflictReason.EDIT_COLLISION, entry.measure)
                }
            }
            return result.values.toList()
        }

        private fun mergeMarks(edited: TablatureScore): TablatureScore {
            val before = base.chordMarks.associateBy { it.measure to it.startTick }
            val after = edited.chordMarks.associateBy { it.measure to it.startTick }
            val chords = target.chordMarks.associateBy { it.measure to it.startTick }.toMutableMap()
            val claimed = mutableSetOf<Pair<Int, Int>>()
            for (time in old.deletedChords) {
                position(1, time)?.let(chords::remove)
            }
            for (key in before.keys + after.keys) {
                val prior = previousMarks[Triple(key.first, key.second, "chord")]
                if (before[key] == after[key] && prior == null) continue
                val time = prior?.time ?: seconds(key.first, key.second)
                val pos = position(key.first, time) ?: continue
                if (!claimed.add(pos)) {
                    conflict(RecomputeConflictReason.EDIT_COLLISION, key.first)
                    continue
                }
                val value = after[key]
                if (value == null) {
                    deletedChords += time
                    chords.remove(pos)
                } else {
                    deletedChords -= time
                    markTimes += MarkTime(pos.first, pos.second, "chord", time)
                    chords[pos] = value.copy(measure = pos.first, startTick = pos.second)
                }
            }
            var score = target.copy(chordMarks = chords.values.sortedWith(compareBy({ it.measure }, { it.startTick })))
            val seen = mutableSetOf<Triple<Int, Int, NumberedNotationMarkKind>>()
            for (mark in edited.numberedNotationMarks) {
                val prior = previousMarks[Triple(mark.measure, mark.startTick, mark.kind.name)]
                val time = prior?.time ?: seconds(mark.measure, mark.startTick)
                val (bar, tick) = position(mark.measure, time) ?: continue
                val start = if (mark.kind.atMeasureBoundary) 0 else tick
                if (!seen.add(Triple(bar, start, mark.kind))) {
                    conflict(RecomputeConflictReason.EDIT_COLLISION, bar)
                    continue
                }
                markTimes += MarkTime(bar, start, mark.kind.name, time)
                score = score.withNumberedNotationMark(mark.copy(measure = bar, startTick = start)).getOrThrow()
            }
            return score
        }
    }
}
