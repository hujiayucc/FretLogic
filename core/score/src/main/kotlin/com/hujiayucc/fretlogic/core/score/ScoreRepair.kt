package com.hujiayucc.fretlogic.core.score

import com.hujiayucc.fretlogic.core.score.R
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import kotlinx.serialization.json.*

data class RepairedScore(val score: ConvertedScore, val changedPositions: List<Int>)

internal fun repairInstructions(draft: ConvertedScore): String {
    val format = when (draft) {
        is ConvertedScore.Chords -> """For chord sheets, {"repairs":[{"index":2,"chords":["G7"]}]} replaces the second chord.
            Use absolute chord symbols. The replacement may contain multiple chords or be empty."""
        is ConvertedScore.Tab -> """For TAB, {"repairs":[{"index":2,"notes":[[0,1,3],[8,2,1,"HAMMER"]]}]} replaces
            all notes in measure 2. The tuple contains tick, string (1 is highest), fret (0–24) and optional technique.
            Use the supplied tick resolution and meter. In the draft [] is a confirmed rest and null is an unreadable measure.
            Each replacement must contain an array of notes, or [] for a confirmed silent bar.
            Preserve simultaneous notes, timing, and printed measure order. Allowed techniques: ${scoreTechniques.joinToString()}."""
    }
    return """Review the supplied structured guitar draft for clear recognition errors. You only have the draft.
        Keep ambiguous passages and intentional dissonance. Do not invent notes for unreadable measures.
        Return only JSON containing changed positions. Each index is one-based and refers to the input draft.
        If no reliable correction is needed, return {"repairs":[]}. $format""".trimIndent()
}

internal fun repairPayload(draft: ConvertedScore): JsonObject = buildJsonObject {
    when (draft) {
        is ConvertedScore.Chords -> {
            put("kind", "chords")
            putJsonArray("chords") { draft.symbols.forEach { add(it) } }
        }
        is ConvertedScore.Tab -> {
            val preview = draft.preview
            val score = preview.score
            put("kind", "tab")
            put("bpm", score.bpm)
            putJsonArray("meter") { add(score.timeSignatureNumerator); add(score.beatUnit) }
            put("ticksPerBeat", score.ticksPerBeat)
            put("measureTicks", score.measureTicks)
            val events = score.events.filter { it.notes.isNotEmpty() }.groupBy { it.measure }
            putJsonArray("measures") {
                for (measure in 1..score.measureCount) {
                    if (measure !in events && measure !in preview.confirmedRestMeasures) add(JsonNull)
                    else addJsonArray {
                        for (event in events[measure].orEmpty()) for (note in event.notes) {
                            addJsonArray {
                                add(event.startTick); add(note.stringNumber); add(note.fret)
                                if (note.art != "PICK") add(note.art)
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun applyScoreRepairs(draft: ConvertedScore, root: JsonObject, qualities: List<ChordQualitySpec>): RepairedScore {
    val repairs = root["repairs"] as? JsonArray ?: badField("repairs")
    if (repairs.isEmpty()) return RepairedScore(draft, emptyList())
    val limit = when (draft) {
        is ConvertedScore.Chords -> draft.symbols.size
        is ConvertedScore.Tab -> draft.preview.score.measureCount
    }
    val replacements = mutableMapOf<Int, JsonArray>()
    val field = if (draft is ConvertedScore.Tab) "notes" else "chords"
    for ((i, item) in repairs.withIndex()) {
        val entry = item as? JsonObject ?: badField("repairs[$i]")
        val index = (entry["index"] as? JsonPrimitive)?.intOrNull ?: badField("repairs[$i].index")
        if (index !in 1..limit || index in replacements) badField("repairs[$i].index")
        replacements[index] = entry[field] as? JsonArray ?: badField("repairs[$i].$field")
    }
    val changed = mutableListOf<Int>()
    val result = when (draft) {
        is ConvertedScore.Chords -> {
            val symbols = draft.symbols.flatMapIndexed { i, symbol ->
                val replacement = replacements[i + 1]?.let { readChordSymbols(it, qualities) } ?: listOf(symbol)
                if (replacement != listOf(symbol)) changed += i + 1
                replacement
            }
            if (symbols.isEmpty()) badField("chords")
            var size = 0
            val ends = draft.pageEnds.toSet()
            val newEnds = mutableListOf<Int>()
            for (index in 1..draft.symbols.size) {
                size += replacements[index]?.size ?: 1
                if (index in ends && size > (newEnds.lastOrNull() ?: 0)) newEnds += size
            }
            ConvertedScore.Chords(symbols, newEnds)
        }
        is ConvertedScore.Tab -> {
            val preview = draft.preview
            val score = preview.score
            val rests = preview.confirmedRestMeasures.toMutableSet()
            val original = score.events.groupBy { it.measure }
            val events = mutableListOf<TablatureScoreEvent>()
            for (measure in 1..score.measureCount) {
                val old = original[measure].orEmpty()
                val replacement = replacements[measure]
                if (replacement == null) {
                    events += old
                    continue
                }
                val oldNotes = old.flatMap { event -> event.notes.map { (event.startTick to it.stringNumber) to it } }.toMap()
                val notes = readMeasureNotes(replacement, measure, "measure[$measure].notes").map { event ->
                    if (event.startTick !in 0 until score.measureTicks)
                        throw ScoreIssue(R.string.ai_issue_tick, measure, event.startTick, score.measureTicks - 1)
                    val note = event.notes.single()
                    val previous = oldNotes[event.startTick to note.stringNumber]
                    val velocity = previous?.velocity ?: note.velocity
                    val durationTicks = previous?.durationTicks ?: note.durationTicks
                    val chordReference = previous?.chordReference == true && note.fret == previous.fret
                    event.copy(notes = listOf(note.copy(
                        velocity = velocity,
                        chordReference = chordReference,
                        harmonicNodeFret = previous?.takeIf { it.art == note.art && it.fret == note.fret }?.harmonicNodeFret,
                        durationTicks = durationTicks
                    )))
                }
                val newNotes = notes.associate { (it.startTick to it.notes.single().stringNumber) to it.notes.single() }
                if (oldNotes != newNotes || (notes.isEmpty() && measure !in rests)) changed += measure
                if (notes.isEmpty()) rests.add(measure) else rests.remove(measure)
                events += notes
            }
            if (events.none { it.notes.isNotEmpty() }) throw ScoreIssue(R.string.ai_issue_no_notes)
            ConvertedScore.Tab(preview.copy(score = score.withEditedEvents(events).getOrThrow(), confirmedRestMeasures = rests))
        }
    }
    return RepairedScore(if (changed.isEmpty()) draft else result, changed)
}
