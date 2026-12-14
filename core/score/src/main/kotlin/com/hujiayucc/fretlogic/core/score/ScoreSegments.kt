package com.hujiayucc.fretlogic.core.score

import kotlinx.serialization.json.*

/** A length stop can leave a complete page or event inside an unclosed outer array. */
internal class ScoreSegmentBoundary(
    val pages: List<JsonObject>,
    val current: JsonObject?,
    val fragment: String = ""
) : Exception()

private fun JsonObject.number(key: String) = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.events() = this["events"] as? JsonArray ?: badField("events")
private fun JsonElement.measure() = (this as? JsonObject)?.number("measure") ?: badField("events.measure")

/** Locate only direct object children of the named top-level array. Ignore quoted JSON and nested notes. */
private fun arrayCuts(text: String, key: String): Pair<Int, Int> {
    var depth = 0
    var quoted = false
    var escaped = false
    var quoteStart = 0
    var target = false
    var inside = false
    var last = -1
    var open = -1
    for ((i, ch) in text.withIndex()) {
        if (quoted) {
            when {
                escaped -> escaped = false
                ch == '\\' -> escaped = true
                ch == '"' -> {
                    quoted = false
                    if (depth == 1) target = text.substring(quoteStart + 1, i) == key
                }
            }
            continue
        }
        when (ch) {
            '"' -> { quoted = true; quoteStart = i }
            '{', '[' -> {
                if (depth == 1) inside = target && ch == '['
                if (inside && depth == 2 && ch == '{') open = i
                depth++
            }
            '}', ']' -> {
                depth--
                if (inside && depth == 2 && ch == '}') {
                    last = i + 1
                    open = -1
                }
                if (inside && depth == 1) break
            }
        }
    }
    return last to open
}

private fun closedPrefix(text: String, end: Int): JsonObject? {
    if (end < 0) return null
    return ScoreAiJsonExtractor.checkpointObject(text.substring(0, end) + "]}")
}

internal fun splitScoreLimit(raw: String, batch: Boolean): ScoreSegmentBoundary? {
    val start = raw.indexOf('{')
    if (start < 0) return null
    val text = raw.substring(start)
    val pages = mutableListOf<JsonObject>()
    val fragment = if (batch) {
        val (last, open) = arrayCuts(text, "pages")
        if (last >= 0) {
            val array = closedPrefix(text, last)?.get("pages") as? JsonArray ?: return null
            for (item in array) pages += item as? JsonObject ?: return null
        }
        if (open >= 0) text.substring(open) else ""
    } else text
    val eventEnd = arrayCuts(fragment, "events").first
    // A model may put metadata after events. Preserve that suffix via exact continuation.
    val afterEvents = if (eventEnd < 0) "" else fragment.substring(eventEnd).trimStart()
    val page = if (afterEvents.startsWith("]") && afterEvents.drop(1).trimStart().startsWith(",")) null
        else closedPrefix(fragment, eventEnd)
    if (page != null && (page["kind"] as? JsonPrimitive)?.content in setOf("tablature", "tab") &&
        (page.number("measureCount") ?: 0) > 0 && page.events().isNotEmpty()) {
        return ScoreSegmentBoundary(pages, page)
    }
    return if (pages.isEmpty()) null else ScoreSegmentBoundary(pages, null, fragment)
}

internal fun segmentInstructions(page: JsonObject): String {
    val last = page.events().last()
    val timing = listOf("measureCount", "ticksPerBeat", "bpm", "timeSignatureNumerator", "beatUnit")
        .mapNotNull { key -> page.number(key)?.let { "$key=$it" } }.joinToString(", ")
    return """
        Continue this TAB page from local measure ${last.measure()} through ${page.number("measureCount")}, inclusive.
        Keep $timing. Return ONE fresh page JSON object with the original page-local indices.
        The last saved onset is at tick ${last.jsonObject.number("startTick")}. Start AFTER this onset, including any later ticks of that bar.
        Never repeat earlier bars. Include every remaining event in ascending measure and tick order.
        Mark uncertain bars in unknownMeasures. Retain original page layout. Do not return a JSON suffix.
    """.trimIndent()
}

/** Preserve committed notes. Only an identical overlap at the boundary can be replayed. */
internal fun mergeScoreSegment(base: JsonObject?, next: JsonObject, finished: Boolean): JsonObject {
    val count = (base ?: next).number("measureCount") ?: badField("measureCount")
    val boundary = base?.events()?.last()?.measure() ?: 1
    var previous = boundary
    var tick = -1
    val events = base?.events().orEmpty().toMutableList()
    val saved = events.takeLastWhile { it.measure() == boundary }.associateBy { it.jsonObject.number("startTick") }
    val lastSavedTick = saved.keys.filterNotNull().maxOrNull() ?: 0
    for (event in next.events()) {
        val measure = event.measure()
        val start = event.jsonObject.number("startTick") ?: badField("events.startTick")
        if (measure !in previous..count || start < 0 || (measure == previous && start <= tick))
            badField("events")
        previous = measure
        tick = start
        val overlap = if (measure == boundary) saved[start] else null
        if (overlap != null) {
            if (overlap != event) badField("events")
        } else {
            if (measure == boundary && start < lastSavedTick) badField("events.startTick")
            events.add(event)
        }
    }
    if (base == null) return next
    for (key in listOf("kind", "measureCount", "ticksPerBeat", "timeSignatureNumerator", "beatUnit", "bpm",
        "pageNumber", "firstMeasure", "capo", "openMidiNotes", "tuningId")) {
        if (base[key] != null && next[key] != null && base[key] != next[key]) badField(key)
    }
    val fields = (next + base).toMutableMap()
    fields["events"] = JsonArray(events)
    for (key in listOf("chordMarks", "numberedNotationMarks", "measureInstruments", "techniqueSpans",
        "systemEndMeasures", "unknownMeasures")) {
        if (key !in base && key !in next) continue
        val items = ((base[key] as? JsonArray).orEmpty() + (next[key] as? JsonArray).orEmpty()).distinct()
        fields[key] = JsonArray(if (key == "systemEndMeasures") {
            items.sortedBy { (it as? JsonPrimitive)?.intOrNull ?: badField(key) }
        } else items)
    }
    val unknown = (fields["unknownMeasures"] as? JsonArray).orEmpty()
        .map { (it as? JsonPrimitive)?.intOrNull ?: badField("unknownMeasures") }.toSet()
    if (events.size == base.events().size && (!finished || previous < count && count !in unknown))
        throw ScoreOutputLimit("")
    if (finished && previous < count && count !in unknown) badField("events.measure")
    return JsonObject(fields)
}
