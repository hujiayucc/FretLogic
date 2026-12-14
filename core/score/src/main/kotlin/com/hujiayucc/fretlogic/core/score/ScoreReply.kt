package com.hujiayucc.fretlogic.core.score

import com.hujiayucc.fretlogic.core.score.R
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.codec.ImportedScoreDocument
import com.hujiayucc.fretlogic.core.theory.codec.ScoreInstrument
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.ChordSpec
import com.hujiayucc.fretlogic.core.theory.model.Progression
import java.util.Locale
import kotlinx.serialization.json.*

enum class ScoreStage(val label: Int) {
    PREPARE(R.string.ai_stage_prepare), RECEIVE(R.string.ai_stage_receive),
    PARTIAL_READBACK(R.string.ai_stage_partial_readback), RETRY_WAIT(R.string.ai_stage_retry),
    CONTINUE(R.string.ai_stage_continue), PARSE(R.string.ai_stage_parse),
    VALIDATE(R.string.ai_stage_validate), MERGE(R.string.ai_stage_merge)
}

open class ScoreIssue(val reason: Int, vararg val arguments: Any) : Exception() {
    var diagnosticPage: Int? = null
    var diagnosticPageCount: Int? = null
    var diagnosticImage: ScoreImageInfo? = null
    var diagnosticModelReason: String? = null
    var diagnosticModelIssue: String? = null
    var diagnosticResponseSummary: String? = null
}

internal fun Throwable.attachPageContext(
    page: Int,
    pageCount: Int,
    image: ScoreImageInfo?,
    apiKey: String,
    response: JsonObject? = null
) {
    val issue = this as? ScoreIssue ?: return
    if (page > 0) {
        issue.diagnosticPage = page
        issue.diagnosticPageCount = pageCount
        issue.diagnosticImage = image
    }
    if (response != null) {
        issue.diagnosticModelReason = safeModelDiagnostic(response["reason"], apiKey)
        issue.diagnosticModelIssue = safeModelDiagnostic(response["issue"], apiKey)
        val knownKeys = setOf("format", "schemaVersion", "kind", "reason", "issue", "pageNumber", "firstMeasure",
            "bpm", "meter", "systems", "events", "chords", "pages", "unknownMeasures")
        val keys = response.keys.filter { it in knownKeys }.sorted().joinToString(",")
        val shape = listOf("pages", "systems", "events", "chords").mapNotNull { key ->
            (response[key] as? JsonArray)?.let { "$key=${it.size}" }
        }.joinToString(" ")
        val kind = safeModelDiagnostic(response["kind"], apiKey)?.let { "kind=$it " }.orEmpty()
        issue.diagnosticResponseSummary = "fields=[$keys] ${kind}${shape}".trim().take(240)
    }
}

private fun safeModelDiagnostic(value: JsonElement?, apiKey: String): String? {
    val raw = (value as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
    return (if (apiKey.isNotEmpty()) raw.replace(apiKey, "[redacted]", ignoreCase = false) else raw)
        .replace(Regex("(?i)https?://\\S+"), "[redacted URL]")
        .replace(Regex("(?i)data:[^\\s,]+,[A-Za-z0-9+/=_-]+"), "[redacted image data]")
        .replace(Regex("(?i)(api[-_ ]?key|authorization|bearer)\\s*[:=]?\\s*[^\\s,;]+"), "$1 [redacted]")
        .replace(Regex("\\b[A-Za-z0-9_-]{32,}\\b"), "[redacted token]")
        .filterNot { it.isISOControl() && it != '\n' }
        .take(240)
}
class ScoreOutputLimit(val partial: String) : ScoreIssue(R.string.ai_issue_limit)

internal val scoreTechniques = TablatureTechnique.entries.mapTo(linkedSetOf()) { it.wireId }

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
    val firstMeasure: Int? = null,
    val scoreTemplate: TablatureScore? = null,
    val instrument: ScoreInstrument = ScoreInstrument(),
    val progression: Progression? = null,
    val unknownMeasures: Set<Int> = emptySet()
)

internal fun badField(path: String): Nothing = throw ScoreIssue(R.string.ai_issue_field, path)

internal fun parseScoreObject(content: String): JsonObject {
    return ScoreAiJsonExtractor.extractObject(content)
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

internal fun readScorePage(
    root: JsonObject,
    inputPage: Int,
    qualities: List<ChordQualitySpec>,
    defaultBpm: Int = 96
): TranscribedPage {
    val aiDocument = parseScoreAiDocument(root, qualities, defaultBpm)
    if (aiDocument != null) {
        return when (val document = aiDocument.document) {
            is ImportedScoreDocument.Tablature -> TranscribedPage(
                inputPage = inputPage,
                pageNumber = aiDocument.pageNumber,
                bpm = aiDocument.bpm,
                meter = aiDocument.meter,
                ends = (document.score.systemEndMeasures + document.score.measureCount).distinct().sorted(),
                rests = document.preview.confirmedRestMeasures - aiDocument.unknownMeasures,
                events = document.score.events,
                firstMeasure = aiDocument.firstMeasure,
                scoreTemplate = document.score,
                instrument = document.instrument,
                unknownMeasures = aiDocument.unknownMeasures
            )
            is ImportedScoreDocument.ChordSheet -> TranscribedPage(
                inputPage = inputPage,
                pageNumber = aiDocument.pageNumber,
                bpm = aiDocument.bpm,
                meter = null,
                chords = document.progression.bars.map { it.chord.displayName() },
                chordSpecs = document.progression.bars.map { it.chord },
                ends = listOf(document.progression.bars.size),
                firstMeasure = aiDocument.firstMeasure,
                instrument = document.instrument,
                progression = document.progression
            )
        }
    }
    val number = root.optionalInt("pageNumber")
    if (number != null && number <= 0) badField("pageNumber")
    val firstMeasure = root.optionalInt("firstMeasure")
    if (firstMeasure != null && firstMeasure <= 0) badField("firstMeasure")
    val rawKind = (root["kind"] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase(Locale.ROOT)
    val legacyFormat = root["format"] == null || root["format"] == JsonNull ||
        (root["format"] as? JsonPrimitive)?.contentOrNull?.equals("fretlogic-score", ignoreCase = true) == true
    val legacyVersion = root["schemaVersion"] == null || root["schemaVersion"] == JsonNull ||
        root.optionalInt("schemaVersion") == 1
    val kind = if (rawKind == "unreadable" && hasReadableScoreData(root) &&
        root["events"] == null && root["progression"] == null && legacyFormat && legacyVersion
    ) {
        when {
            (root["chords"] as? JsonArray)?.isNotEmpty() == true -> "chords"
            (root["systems"] as? JsonArray)?.isNotEmpty() == true -> "tab"
            else -> rawKind
        }
    } else rawKind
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
            is JsonObject -> listOf(
                item["tick"] ?: item["startTick"],
                item["string"] ?: item["stringNumber"],
                item["fret"],
                item["art"] ?: item["technique"]
            )
            else -> badField(path)
        }
        if (tuple.size !in 3..4) badField(path)
        val tick = tuple[0].integer() ?: badField("$path.tick")
        val string = tuple[1].integer() ?: badField("$path.string")
        val fret = tuple[2].integer() ?: badField("$path.fret")
        val rawArt = tuple.getOrNull(3)
        val art = if (rawArt == null || rawArt == JsonNull) "PICK"
            else (rawArt as? JsonPrimitive)?.content?.trim()?.let(::canonicalScoreTechnique) ?: badField("$path.art")
        if (string !in 1..6 || fret !in 0..24) throw ScoreIssue(R.string.ai_issue_position, measure, i + 1, string, fret)
        if (art !in scoreTechniques) throw ScoreIssue(R.string.ai_issue_technique, measure, i + 1, art.take(32))
        val note = TablatureNoteEvent(string, fret, art)
        val previous = occupied.put(tick to string, note)
        if (previous != null && previous != note) throw ScoreIssue(R.string.ai_issue_collision, measure, tick, string)
        if (previous == null) events += TablatureScoreEvent(measure, tick, 1, art, listOf(note))
    }
    return events
}
