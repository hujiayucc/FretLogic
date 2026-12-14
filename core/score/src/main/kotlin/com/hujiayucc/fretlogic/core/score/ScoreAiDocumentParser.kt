package com.hujiayucc.fretlogic.core.score

import com.hujiayucc.fretlogic.core.theory.codec.ImportedScoreDocument
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId
import java.util.Locale
import kotlinx.serialization.json.*

/** Per-page metadata that is not part of the persistent score document schema. */
internal data class ScoreAiDocumentDto(
    val pageNumber: Int?,
    val firstMeasure: Int?,
    val bpm: Int?,
    val meter: Pair<Int, Int>?,
    val unknownMeasures: Set<Int>,
    val document: ImportedScoreDocument
)

/** Normalizes only AI replies before handing them to the unchanged persistent score codec. */
internal fun parseScoreAiDocument(
    root: JsonObject,
    qualities: List<com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec>,
    defaultBpm: Int
): ScoreAiDocumentDto? {
    val format = root.stringValue("format")
    val rawKind = root.stringValue("kind")?.trim()?.lowercase(Locale.ROOT)
    val readableDespiteUnreadable = rawKind == "unreadable" && hasReadableScoreData(root)
    val legacyFormat = format == null || format.equals("fretlogic-score", ignoreCase = true)
    val legacyVersion = root["schemaVersion"] == null || root["schemaVersion"] == JsonNull ||
        root.intValue("schemaVersion") == 1
    val legacyReadablePayload = rawKind == "unreadable" && legacyFormat && legacyVersion && root["events"] == null &&
        root["progression"] == null &&
        (root.arrayValue("chords")?.isNotEmpty() == true || root.arrayValue("systems")?.isNotEmpty() == true)
    // Legacy compact replies use `chords` or `systems`, while the modern score codec expects
    // `progression` or `events`. Let readScorePage's compatible legacy parser consume them.
    if (legacyReadablePayload) return null
    if (format?.equals("fretlogic-score", ignoreCase = true) != true &&
        rawKind !in setOf("tablature", "chordprogression") &&
        !(rawKind == "tab" && root["events"] != null) &&
        !(rawKind == "chords" && root["progression"] != null) &&
        !readableDespiteUnreadable) return null
    if (rawKind == "unreadable" && !readableDespiteUnreadable) return null
    val explicitMeter = parseExplicitMeter(root)

    val normalizedRoot = if (readableDespiteUnreadable) {
        val inferredKind = when {
            root.arrayValue("chords")?.isNotEmpty() == true && root["progression"] != null -> "chordProgression"
            root.arrayValue("chords")?.isNotEmpty() == true -> "chords"
            root.arrayValue("events")?.isNotEmpty() == true -> "tablature"
            else -> rawKind
        }
        JsonObject(root + ("kind" to JsonPrimitive(inferredKind)))
    } else root
    val normalized = normalizeAiScoreDocument(normalizedRoot, defaultBpm)
    val document = ScoreDocumentCodec.decode(normalized.toString(), qualities).getOrElse {
        throw ScoreIssue(R.string.ai_issue_score_document)
    }
    val bpm = root.intValue("bpm")
    if (bpm != null && bpm !in 40..240) throw ScoreIssue(R.string.ai_issue_bpm, bpm)
    val measureCount = (document as? ImportedScoreDocument.Tablature)?.score?.measureCount ?: 0
    val explicitNotes = root.arrayValue("events").orEmpty().mapNotNull { element ->
        val event = element as? JsonObject ?: return@mapNotNull null
        val measure = event.intValue("measure") ?: return@mapNotNull null
        if (event.arrayValue("notes")?.isNotEmpty() == true) measure else null
    }.toSet()
    val explicitRests = root.arrayValue("events").orEmpty().mapNotNull { element ->
        val event = element as? JsonObject ?: return@mapNotNull null
        val art = event.stringValue("art") ?: event.stringValue("technique")
        if (!art.equals("REST", ignoreCase = true)) return@mapNotNull null
        // The document codec synthesizes rests, so check explicit rest evidence before using it.
        val measure = event.intValue("measure") ?: badField("events.measure")
        if (measure !in 1..measureCount || event.arrayValue("notes")?.isNotEmpty() == true)
            badField("events.REST")
        measure
    }.toSet()
    val inferredUnknown = if (measureCount > 0) {
        (1..measureCount).filterNotTo(linkedSetOf()) { it in explicitNotes || it in explicitRests }
    } else emptySet()
    val unknownMeasures = root.arrayValue("unknownMeasures")?.mapIndexed { index, value ->
        val measure = (value as? JsonPrimitive)?.intOrNull
            ?: throw ScoreIssue(R.string.ai_issue_field, "unknownMeasures[$index]")
        if (measure !in 1..measureCount) throw ScoreIssue(R.string.ai_issue_field, "unknownMeasures[$index]")
        measure
    }?.toSet().orEmpty() + inferredUnknown
    return ScoreAiDocumentDto(root.intValue("pageNumber"), root.intValue("firstMeasure"), bpm, explicitMeter,
        unknownMeasures, document)
}

internal fun hasReadableScoreData(root: JsonObject): Boolean {
    if (root.arrayValue("chords")?.isNotEmpty() == true) return true
    if (root.arrayValue("events").orEmpty().any { element ->
            val event = element as? JsonObject ?: return@any false
            event.arrayValue("notes")?.isNotEmpty() == true ||
                event.stringValue("art")?.equals("REST", ignoreCase = true) == true
        }) return true
    return root.arrayValue("systems").orEmpty().any { system ->
        val measures = (system as? JsonObject)?.arrayValue("measures") ?: system as? JsonArray
        measures.orEmpty().any { measure ->
            when (measure) {
                is JsonArray -> measure.isNotEmpty()
                is JsonObject -> measure.arrayValue("notes")?.isNotEmpty() == true
                else -> false
            }
        }
    }
}

private fun parseExplicitMeter(root: JsonObject): Pair<Int, Int>? {
    val rawMeter = root["meter"]?.takeUnless { it == JsonNull }
    val parts = when (rawMeter) {
        is JsonArray -> {
            if (rawMeter.size != 2) throw ScoreIssue(R.string.ai_issue_meter)
            rawMeter.map { (it as? JsonPrimitive)?.intOrNull ?: throw ScoreIssue(R.string.ai_issue_meter) }
        }
        is JsonPrimitive -> rawMeter.contentOrNull?.split('/')?.also {
            if (it.size != 2) throw ScoreIssue(R.string.ai_issue_meter)
        }?.map { it.trim().toIntOrNull() ?: throw ScoreIssue(R.string.ai_issue_meter) }
        null -> null
        else -> throw ScoreIssue(R.string.ai_issue_meter)
    }
    val explicitNumerator = root["timeSignatureNumerator"]?.takeUnless { it == JsonNull }
    val explicitDenominator = (root["beatUnit"] ?: root["timeSignatureDenominator"])?.takeUnless { it == JsonNull }
    val hasMeter = explicitNumerator != null || explicitDenominator != null || rawMeter != null
    if (!hasMeter) return null
    val numerator = (explicitNumerator as? JsonPrimitive)?.intOrNull ?: parts?.getOrNull(0)
    val denominator = (explicitDenominator as? JsonPrimitive)?.intOrNull ?: parts?.getOrNull(1)
    if (numerator == null || numerator !in 1..16 || denominator == null || denominator !in setOf(2, 4, 8, 16)) {
        throw ScoreIssue(R.string.ai_issue_meter)
    }
    return numerator to denominator
}

private fun normalizeAiScoreDocument(root: JsonObject, defaultBpm: Int): JsonObject {
    val kind = root.stringValue("kind")?.trim()?.lowercase(Locale.ROOT)
    val explicitMeter = parseExplicitMeter(root)
    val result = buildJsonObject {
        root.forEach { (key, value) ->
            when (key) {
                "format" -> put(key, "fretlogic-score")
                "schemaVersion" -> put(key, value)
                "kind" -> when (kind) {
                    "tab", "tablature" -> put(key, "tablature")
                    "chordprogression", "chords" -> put(key, "chordProgression")
                    else -> put(key, value)
                }
                "measureInstruments" -> normalizeMeasureInstruments(value)?.let { put(key, it) }
                "events" -> put(key, normalizeEvents(value))
                "techniqueSpans" -> put(key, normalizeTechniqueSpans(value))
                "openMidiNotes" -> normalizeOpenMidiNotes(value)?.let { put(key, it) }
                "tuningId" -> (value as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
                    ?.let { put(key, it) }
                "capo" -> (value as? JsonPrimitive)?.intOrNull?.takeIf { it in 0..11 }?.let { put(key, it) }
                "timeSignatureNumerator", "beatUnit", "ticksPerBeat", "measureTicks", "measureCount",
                "beatsPerBar", "bpm", "systemEndMeasures", "chordMarks", "numberedNotationMarks",
                "progression", "isAiDraft", "sourceAudioUri", "transcribeCacheId", "transcribeEditHistoryId" ->
                    put(key, normalizeKnownField(key, value))
                else -> put(key, normalizeNested(value, key))
            }
        }
        put("format", "fretlogic-score")
        if (root["schemaVersion"] == null) put("schemaVersion", 1)
        if (kind in setOf("tab", "tablature")) {
            val numerator = explicitMeter?.first ?: 4
            val denominator = explicitMeter?.second ?: 4
            // The transcription prompt defines eight ticks per quarter note as its default grid.
            val ticksPerBeat = root.intValue("ticksPerBeat") ?: 8
            val measureCount = root.intValue("measureCount") ?: inferMeasureCount(root)
            val measureTicks = root.intValue("measureTicks")
                ?: ((numerator * 4 * ticksPerBeat) / denominator.coerceAtLeast(1))
            put("kind", "tablature")
            put("bpm", root.intValue("bpm") ?: defaultBpm)
            put("timeSignatureNumerator", numerator)
            put("beatUnit", denominator)
            val beatsPerBar = root.floatValue("beatsPerBar") ?: numerator * 4f / denominator.coerceAtLeast(1)
            put("beatsPerBar", beatsPerBar)
            put("ticksPerBeat", ticksPerBeat)
            put("measureTicks", measureTicks)
            put("measureCount", measureCount)
            if (root["systemEndMeasures"] == null) putJsonArray("systemEndMeasures") { add(measureCount) }
            if (root["events"] == null) putJsonArray("events") { }
            if (root["chordMarks"] == null) putJsonArray("chordMarks") { }
            if (root["numberedNotationMarks"] == null) putJsonArray("numberedNotationMarks") { }
            if (root["techniqueSpans"] == null) putJsonArray("techniqueSpans") { }
            if (root["measureInstruments"] == null) putJsonArray("measureInstruments") { }
        } else {
            put("kind", "chordProgression")
            put("bpm", root.intValue("bpm") ?: defaultBpm)
        }
    }
    return result
}

private fun normalizeKnownField(key: String, value: JsonElement): JsonElement = when (key) {
    "bpm" -> value
    "systemEndMeasures" -> (value as? JsonArray)?.let { array ->
        JsonArray(array.mapNotNull { (it as? JsonPrimitive)?.intOrNull?.let(::JsonPrimitive) })
    } ?: JsonArray(emptyList())
    "chordMarks" -> normalizeObjectArray(value) { obj -> obj }
    "numberedNotationMarks" -> normalizeObjectArray(value) { obj ->
        val kind = obj.stringValue("kind")?.let(::canonicalIdentifier)
        if (kind == null) obj else JsonObject(obj + ("kind" to JsonPrimitive(kind)))
    }
    else -> normalizeNested(value, key)
}

private fun normalizeObjectArray(value: JsonElement, transform: (JsonObject) -> JsonObject): JsonElement =
    (value as? JsonArray)?.let { array -> JsonArray(array.map { (it as? JsonObject)?.let(transform) ?: it }) }
        ?: JsonArray(emptyList())

private fun normalizeEvents(value: JsonElement): JsonElement =
    (value as? JsonArray)?.let { events ->
        JsonArray(events.mapNotNull { element ->
            val event = element as? JsonObject ?: return@mapNotNull element
            val eventArt = (event["art"] ?: event["technique"]) as? JsonPrimitive
            val explicitRest = eventArt?.contentOrNull?.equals("REST", ignoreCase = true) == true
            val rawNotes = event["notes"] as? JsonArray
            // Models often emit a blank event stub for an unreadable measure. Keep explicit
            // rests and malformed non-array note data for validation, while skipping empty stubs.
            val notesField = event["notes"]
            if (!explicitRest && (notesField == null || notesField == JsonNull ||
                    (rawNotes != null && rawNotes.isEmpty()))) return@mapNotNull null
            val normalized = event.toMutableMap()
            if ("startTick" !in normalized && "tick" in normalized) normalized["startTick"] = normalized.remove("tick")!!
            if ("durationTicks" !in normalized && "duration" in normalized) normalized["durationTicks"] = normalized.remove("duration")!!
            val art = (normalized["art"] ?: normalized["technique"]) as? JsonPrimitive
            if (art != null) normalized["art"] = JsonPrimitive(canonicalScoreTechnique(art.content))
            if ("art" !in normalized) normalized["art"] = JsonPrimitive("PICK")
            val notes = normalized["notes"] as? JsonArray
            if (notes != null) normalized["notes"] = JsonArray(notes.map { noteElement ->
                val note = noteElement as? JsonObject ?: return@map noteElement
                val fields = note.toMutableMap()
                if ("stringNumber" !in fields && "string" in fields) fields["stringNumber"] = fields.remove("string")!!
                val noteArt = (fields["art"] ?: fields["technique"]) as? JsonPrimitive
                if (noteArt != null) fields["art"] = JsonPrimitive(canonicalScoreTechnique(noteArt.content))
                if ("art" !in fields) fields["art"] = JsonPrimitive("PICK")
                if ("velocity" !in fields) fields["velocity"] = JsonPrimitive(0.85f)
                if ("chordReference" !in fields) fields["chordReference"] = JsonPrimitive(false)
                JsonObject(fields)
            })
            JsonObject(normalized)
        })
    } ?: JsonArray(emptyList())

private fun normalizeTechniqueSpans(value: JsonElement): JsonElement =
    (value as? JsonArray)?.let { spans ->
        JsonArray(spans.map { element ->
            val span = element as? JsonObject ?: return@map element
            val art = span.stringValue("art") ?: span.stringValue("technique") ?: return@map span
            JsonObject(span + ("art" to JsonPrimitive(canonicalScoreTechnique(art))))
        })
    } ?: JsonArray(emptyList())

private fun normalizeMeasureInstruments(value: JsonElement): JsonElement? {
    val assignments = value as? JsonArray ?: return null
    val result = assignments.mapNotNull assignmentLoop@{ element ->
        val assignment = element as? JsonObject ?: return@assignmentLoop null
        val measure = assignment.intValue("measure")?.takeIf { it > 0 } ?: return@assignmentLoop null
        val instruments = assignment.arrayValue("instruments")?.mapNotNull instrumentLoop@{ instrument ->
            val id = (instrument as? JsonPrimitive)?.contentOrNull?.let(::canonicalIdentifier)
                ?: return@instrumentLoop null
            InstrumentId.entries.firstOrNull { it.name == id }?.name?.let(::JsonPrimitive)
        }.orEmpty()
        if (instruments.isEmpty()) return@assignmentLoop null
        buildJsonObject {
            put("measure", measure)
            putJsonArray("instruments") { instruments.forEach(::add) }
        }
    }
    return if (result.isEmpty()) null else JsonArray(result)
}

private fun normalizeOpenMidiNotes(value: JsonElement): JsonElement? {
    val notes = value as? JsonArray ?: return null
    if (notes.isEmpty()) return null
    if (notes.any { (it as? JsonPrimitive)?.intOrNull !in 12..108 }) return null
    return notes
}

private fun normalizeNested(value: JsonElement, key: String): JsonElement = when (value) {
    is JsonObject -> JsonObject(value.mapValues { (childKey, childValue) ->
        when (childKey) {
            "art", "technique" -> (childValue as? JsonPrimitive)?.contentOrNull
                ?.let { JsonPrimitive(canonicalScoreTechnique(it)) } ?: childValue
            "kind" -> (childValue as? JsonPrimitive)?.contentOrNull
                ?.let { JsonPrimitive(canonicalIdentifier(it)) } ?: childValue
            else -> normalizeNested(childValue, childKey)
        }
    })
    is JsonArray -> JsonArray(value.map { normalizeNested(it, key) })
    else -> value
}

internal fun canonicalScoreTechnique(raw: String): String {
    val key = canonicalIdentifier(raw)
    val alias = when (key) {
        "PLUCK", "NORMAL", "PICKING" -> "PICK"
        "HAMMER_ON", "HAMMERON" -> "HAMMER"
        "PULL_OFF", "PULLOFF" -> "PULL"
        "SLIDEUP" -> "SLIDE_UP"
        "SLIDEDOWN" -> "SLIDE_DOWN"
        "LEGATO", "LEGATOSLIDE" -> "LEGATO_SLIDE"
        "BEND", "BENDUP" -> "BEND_UP"
        "HALF_BEND", "BEND_HALF" -> "BEND_HALF_UP"
        "QUARTER_BEND", "BEND_QUARTER_TONE" -> "BEND_QUARTER"
        "PRE_BEND" -> "PREBEND"
        "PALMMUTE" -> "PALM_MUTE"
        "LETRING" -> "LET_RING"
        "DEAD" -> "DEAD_NOTE"
        "GHOST" -> "GHOST_NOTE"
        "ARTIFICIAL_HARMONIC" -> "ARTIFICIAL_HARM"
        "PINCH_HARMONIC" -> "PINCH_HARM"
        "TAPPED_HARMONIC" -> "TAPPED_HARM"
        else -> key
    }
    return TablatureTechnique.entries.firstOrNull { it.wireId == alias }?.wireId ?: alias
}

private fun canonicalIdentifier(value: String): String = value.trim().uppercase(Locale.ROOT)
    .replace(Regex("[\\s-]+"), "_")
    .replace(Regex("_+"), "_")

private fun inferMeasureCount(root: JsonObject): Int {
    val highestEvent = root.arrayValue("events").orEmpty().mapNotNull { (it as? JsonObject)?.intValue("measure") }.maxOrNull() ?: 0
    val highestEnd = root.arrayValue("systemEndMeasures").orEmpty().mapNotNull { (it as? JsonPrimitive)?.intOrNull }.maxOrNull() ?: 0
    return maxOf(highestEvent, highestEnd, 1)
}

private fun JsonObject.stringValue(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.intValue(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.floatValue(key: String): Float? = (this[key] as? JsonPrimitive)?.floatOrNull
private fun JsonObject.arrayValue(key: String): JsonArray? = this[key] as? JsonArray
