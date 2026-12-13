package com.hujiayucc.fretlogic.core.score

import com.hujiayucc.fretlogic.core.score.R
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.ChordSpec
import java.util.Locale
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.*

enum class ScoreStage(val label: Int) {
    PREPARE(R.string.ai_stage_prepare), RECEIVE(R.string.ai_stage_receive), RETRY_WAIT(R.string.ai_stage_retry),
    CONTINUE(R.string.ai_stage_continue), PARSE(R.string.ai_stage_parse),
    VALIDATE(R.string.ai_stage_validate), MERGE(R.string.ai_stage_merge)
}

open class ScoreIssue(val reason: Int, vararg val arguments: Any) : Exception()
class ScoreOutputLimit(val partial: String) : ScoreIssue(R.string.ai_issue_limit)

internal val scoreTechniques = setOf("PICK", "HAMMER", "PULL", "SLIDE", "SLIDE_IN", "SLIDE_OUT", "VIBRATO",
    "STRUM_DOWN", "STRUM_UP", "ARP_ROLL", "ARP_DOWN", "BEND_UP", "BEND_HALF_UP", "BEND_QUARTER", "BEND_UP_REL",
    "BEND_HOLD_UP", "PREBEND_REL", "VIB_BEND_TAIL", "TAP", "TRILL", "HARMONIC", "PALM_MUTE", "LET_RING", "DEAD_NOTE")

internal data class TranscribedPage(
    val inputPage: Int,
    val pageNumber: Int?,
    val bpm: Int?,
    val meter: Pair<Int, Int>?,
    val chords: List<String>? = null,
    val chordSpecs: List<ChordSpec>? = null,
    val ends: List<Int> = emptyList(),
    val rests: Set<Int> = emptySet(),
    val events: List<TablatureScoreEvent> = emptyList(),
    val firstMeasure: Int? = null
)

internal fun badField(path: String): Nothing = throw ScoreIssue(R.string.ai_issue_field, path)

internal fun parseScoreObject(content: String): JsonObject {
    val text = content.trim().removePrefix("\uFEFF").trimStart()
    // Some models wrap a complete document in one Markdown fence despite the JSON-only prompt.
    val json = if (text.startsWith("```")) {
        val firstLine = text.substringBefore('\n').trimEnd()
        if (firstLine.lowercase(Locale.ROOT) !in setOf("```", "```json") || !text.endsWith("\n```")) {
            throw ScoreIssue(R.string.ai_issue_json)
        }
        text.substringAfter('\n').removeSuffix("```").trimEnd()
    } else text
    val element = try { Json.parseToJsonElement(json) } catch (_: SerializationException) {
        throw ScoreIssue(R.string.ai_issue_json)
    }
    return element as? JsonObject ?: badField("$")
}

private fun JsonElement?.integer(): Int? = (this as? JsonPrimitive)?.intOrNull

private fun JsonObject.optionalInt(key: String): Int? {
    val value = get(key) ?: return null
    return if (value == JsonNull) null else value.integer() ?: badField(key)
}

private fun JsonObject.meter(): Pair<Int, Int>? {
    val value = get("meter") ?: return null
    if (value == JsonNull) return null
    val parts = when (value) {
        is JsonArray -> value.map { it.integer() }
        is JsonPrimitive -> value.content.split('/').map { it.trim().toIntOrNull() }
        else -> badField("meter")
    }
    val top = parts.getOrNull(0)
    val bottom = parts.getOrNull(1)
    if (parts.size != 2 || top == null || top !in 1..16 || bottom == null || bottom !in setOf(2, 4, 8, 16)) {
        throw ScoreIssue(R.string.ai_issue_meter)
    }
    return top to bottom
}

internal fun readScorePage(root: JsonObject, inputPage: Int, qualities: List<ChordQualitySpec>): TranscribedPage {
    val number = root.optionalInt("pageNumber")
    if (number != null && number <= 0) badField("pageNumber")
    val firstMeasure = root.optionalInt("firstMeasure")
    if (firstMeasure != null && firstMeasure <= 0) badField("firstMeasure")
    val kind = (root["kind"] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase(Locale.ROOT)
    if (kind == "unreadable") throw ScoreIssue(R.string.ai_issue_unreadable)
    if (kind == "chords") {
        if ((root["systems"] ?: JsonNull) != JsonNull) badField("systems")
        val list = root["chords"] as? JsonArray ?: badField("chords")
        if (list.isEmpty()) badField("chords")
        val specs = readChordSpecs(list, qualities)
        return TranscribedPage(
            inputPage,
            number,
            null,
            null,
            chords = specs.map(ChordSpec::displayName),
            chordSpecs = specs,
            firstMeasure = firstMeasure
        )
    }
    if (kind != "tab") badField("kind")
    if ((root["chords"] ?: JsonNull) != JsonNull) badField("chords")
    val bpm = root.optionalInt("bpm")
    if (bpm != null && bpm !in 40..240) throw ScoreIssue(R.string.ai_issue_bpm, bpm)
    val meter = root.meter()
    val systems = root["systems"] as? JsonArray ?: badField("systems")
    if (systems.isEmpty()) badField("systems")
    val ends = mutableListOf<Int>()
    val rests = mutableSetOf<Int>()
    val events = mutableListOf<TablatureScoreEvent>()
    var measure = 0
    for ((row, value) in systems.withIndex()) {
        val rowPath = "systems[$row]"
        val bars = (if (value is JsonObject) value["measures"] else value) as? JsonArray ?: badField(rowPath)
        if (bars.isEmpty()) badField(rowPath)
        for ((bar, measureValue) in bars.withIndex()) {
            measure++
            if (measureValue == JsonNull) continue
            val barPath = "$rowPath[$bar]"
            val notes = (if (measureValue is JsonObject) measureValue["notes"] else measureValue) as? JsonArray ?: badField(barPath)
            if (notes.isEmpty()) rests += measure
            events += readMeasureNotes(notes, measure, barPath)
        }
        ends += measure
    }
    return TranscribedPage(inputPage, number, bpm, meter, ends = ends, rests = rests, events = events, firstMeasure = firstMeasure)
}

internal fun readChordSymbols(list: JsonArray, qualities: List<ChordQualitySpec>): List<String> =
    readChordSpecs(list, qualities).map(ChordSpec::displayName)

private fun readChordSpecs(list: JsonArray, qualities: List<ChordQualitySpec>): List<ChordSpec> {
    val unsupported = linkedMapOf<String, Int>()
    val chords = list.mapIndexed { index, value ->
        val symbol = (value as? JsonPrimitive)?.contentOrNull?.trim() ?: badField("chords[$index]")
        val chord = ChordParser.parse(symbol, qualities)
        if (chord == null) unsupported.putIfAbsent(symbol, index + 1)
        chord
    }
    if (unsupported.size == 1) {
        val (symbol, index) = unsupported.entries.first()
        throw ScoreIssue(R.string.ai_issue_chord, index, symbol.take(32))
    }
    if (unsupported.isNotEmpty()) {
        val locations = unsupported.entries.joinToString(" · ") { (symbol, index) -> "#$index ${symbol.take(32)}" }
        throw ScoreIssue(R.plurals.ai_issue_chords, unsupported.size, locations)
    }
    return chords.mapNotNull { it }
}

internal fun readMeasureNotes(notes: JsonArray, measure: Int, barPath: String): List<TablatureScoreEvent> {
    val events = mutableListOf<TablatureScoreEvent>()
    val occupied = mutableMapOf<Pair<Int, Int>, TablatureNoteEvent>()
    for ((i, item) in notes.withIndex()) {
        val path = "$barPath[$i]"
        val tuple = when (item) {
            is JsonArray -> item
            is JsonObject -> listOf(item["tick"], item["string"], item["fret"], item["art"])
            else -> badField(path)
        }
        if (tuple.size !in 3..4) badField(path)
        val tick = tuple[0].integer() ?: badField("$path.tick")
        val string = tuple[1].integer() ?: badField("$path.string")
        val fret = tuple[2].integer() ?: badField("$path.fret")
        val rawArt = tuple.getOrNull(3)
        val art = if (rawArt == null || rawArt == JsonNull) "PICK"
            else (rawArt as? JsonPrimitive)?.content?.trim()?.uppercase(Locale.ROOT) ?: badField("$path.art")
        if (string !in 1..6 || fret !in 0..24) throw ScoreIssue(R.string.ai_issue_position, measure, i + 1, string, fret)
        if (art !in scoreTechniques) throw ScoreIssue(R.string.ai_issue_technique, measure, i + 1, art.take(32))
        val note = TablatureNoteEvent(string, fret, art)
        val previous = occupied.put(tick to string, note)
        if (previous != null && previous != note) throw ScoreIssue(R.string.ai_issue_collision, measure, tick, string)
        if (previous == null) events += TablatureScoreEvent(measure, tick, 1, art, listOf(note))
    }
    return events
}
