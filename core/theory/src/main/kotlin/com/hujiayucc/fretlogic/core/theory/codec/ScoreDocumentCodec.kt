package com.hujiayucc.fretlogic.core.theory.codec

import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.Progression
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

data class TablatureDraftMetadata(
    val isAiDraft: Boolean = false,
    val sourceAudioUri: String? = null,
    val transcribeCacheId: String? = null,
    val transcribeEditHistoryId: String? = null
)

data class ScoreInstrument(
    val tuningId: String? = null,
    val openMidiNotes: List<Int>? = null,
    val capo: Int? = null
)

sealed interface ImportedScoreDocument {
    val instrument: ScoreInstrument
    val bpm: Int

    data class Tablature(
        val score: TablatureScore,
        val preview: TablatureImportPreview,
        val draftMetadata: TablatureDraftMetadata? = null,
        override val instrument: ScoreInstrument = ScoreInstrument()
    ) : ImportedScoreDocument {
        override val bpm: Int get() = score.bpm
    }

    data class ChordSheet(
        val progression: Progression,
        override val bpm: Int,
        override val instrument: ScoreInstrument = ScoreInstrument()
    ) : ImportedScoreDocument
}

/** Round-trip JSON encoder/decoder for `fretlogic-score` exports (both TAB and chord sheets). */
object ScoreDocumentCodec {
    private val json = JsonProgressionCodec.json
    private val validNoteArts = TablatureTechnique.entries.mapTo(linkedSetOf()) { it.wireId }
    private val validEventArts = validNoteArts + "CHORD"

    fun looksLikeScoreJson(raw: String): Boolean {
        val trimmed = raw.trimStart()
        if (!trimmed.startsWith("{")) return false
        val root = runCatching { Json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull() ?: return false
        return (root["format"] as? JsonPrimitive)?.contentOrNull == "fretlogic-score"
    }

    fun encodeTablature(
        tab: TablatureScore,
        tuningId: String,
        openMidiNotes: List<Int>,
        capo: Int,
        bpm: Int,
        draftMetadata: TablatureDraftMetadata? = null
    ): String = buildJsonObject {
        put("format", "fretlogic-score")
        put("schemaVersion", 1)
        put("bpm", bpm)
        put("capo", capo)
        put("tuningId", tuningId)
        putJsonArray("openMidiNotes") { openMidiNotes.forEach { add(it) } }
        put("kind", "tablature")
        if (draftMetadata?.isAiDraft == true) {
            put("isAiDraft", true)
            draftMetadata.sourceAudioUri?.takeIf(String::isNotBlank)?.let { put("sourceAudioUri", it) }
            draftMetadata.transcribeCacheId?.takeIf(String::isNotBlank)?.let { put("transcribeCacheId", it) }
            draftMetadata.transcribeEditHistoryId?.takeIf(String::isNotBlank)?.let { put("transcribeEditHistoryId", it) }
        }
        put("timeSignatureNumerator", tab.timeSignatureNumerator)
        put("beatUnit", tab.beatUnit)
        put("beatsPerBar", tab.beatsPerBar)
        put("ticksPerBeat", tab.ticksPerBeat)
        put("measureTicks", tab.measureTicks)
        put("measureCount", tab.measureCount)
        val assignments = tab.measureInstruments.validatedAssignments(tab.measureCount)
        if (assignments.isNotEmpty()) put("measureInstruments", json.encodeToJsonElement(assignments))
        putJsonArray("systemEndMeasures") { tab.systemEndMeasures.forEach { add(it) } }
        putJsonArray("chordMarks") {
            tab.chordMarks.forEach { mark ->
                addJsonObject {
                    put("measure", mark.measure)
                    put("startTick", mark.startTick)
                    put("chordSymbol", mark.chordSymbol)
                }
            }
        }
        if (tab.numberedNotationMarks.isNotEmpty()) putJsonArray("numberedNotationMarks") {
            tab.numberedNotationMarks.forEach { mark ->
                addJsonObject {
                    put("measure", mark.measure)
                    put("startTick", mark.startTick)
                    put("kind", mark.kind.name)
                    if (mark.value.isNotEmpty()) put("value", mark.value)
                }
            }
        }
        if (tab.techniqueSpans.isNotEmpty()) putJsonArray("techniqueSpans") {
            tab.techniqueSpans.forEach { span ->
                addJsonObject {
                    put("art", span.art)
                    putJsonObject("start") {
                        put("measure", span.start.measure)
                        put("tick", span.start.tick)
                        span.start.stringNumber?.let { put("stringNumber", it) }
                    }
                    putJsonObject("end") {
                        put("measure", span.end.measure)
                        put("tick", span.end.tick)
                        span.end.stringNumber?.let { put("stringNumber", it) }
                    }
                }
            }
        }
        putJsonArray("events") {
            tab.events.forEach { event ->
                addJsonObject {
                    put("measure", event.measure)
                    put("startTick", event.startTick)
                    put("durationTicks", event.durationTicks)
                    put("art", event.art)
                    putJsonArray("notes") {
                        event.notes.forEach { note ->
                            addJsonObject {
                                put("stringNumber", note.stringNumber)
                                put("fret", note.fret)
                                put("art", note.art)
                                put("velocity", note.velocity)
                                put("chordReference", note.chordReference)
                                note.durationTicks?.let { put("durationTicks", it) }
                                note.harmonicNodeFret?.let { put("harmonicNodeFret", it) }
                            }
                        }
                    }
                }
            }
        }
    }.toString()

    fun encodeProgression(
        progression: Progression,
        tuningId: String,
        openMidiNotes: List<Int>,
        capo: Int,
        bpm: Int
    ): String = buildJsonObject {
        put("format", "fretlogic-score")
        put("schemaVersion", 1)
        put("bpm", bpm)
        put("capo", capo)
        put("tuningId", tuningId)
        putJsonArray("openMidiNotes") { openMidiNotes.forEach { add(it) } }
        put("kind", "chordProgression")
        put("progression", json.parseToJsonElement(JsonProgressionCodec.encode(progression)))
    }.toString()

    fun decode(
        raw: String,
        customQualities: List<ChordQualitySpec> = emptyList()
    ): Result<ImportedScoreDocument> = runCatching {
        val root = json.parseToJsonElement(raw).jsonObject
        require(root.string("format") == "fretlogic-score") { "Unsupported score format" }
        require(root.int("schemaVersion") == 1) { "Unsupported score schema version" }
        val bpm = root.int("bpm") ?: error("Missing bpm")
        val instrument = ScoreInstrument(
            tuningId = root.optional("tuningId")?.let {
                require(it is JsonPrimitive && it.isString && it.content.isNotBlank())
                it.content
            },
            openMidiNotes = root.optional("openMidiNotes")?.let {
                require(it is JsonArray && it.isNotEmpty())
                it.map { note -> requireNotNull((note as? JsonPrimitive)?.intOrNull).also { require(it in 12..108) } }
            },
            capo = root.optional("capo")?.let {
                requireNotNull((it as? JsonPrimitive)?.intOrNull).also { require(it in 0..11) }
            }
        )
        when (root.string("kind")) {
            "tablature" -> {
                require(bpm in 40..240) { "Tempo out of range" }
                val numerator = root.int("timeSignatureNumerator") ?: error("Missing numerator")
                val beatUnit = root.int("beatUnit") ?: error("Missing beatUnit")
                val ticksPerBeat = root.int("ticksPerBeat") ?: error("Missing ticksPerBeat")
                val measureTicks = root.int("measureTicks") ?: error("Missing measureTicks")
                val measureCount = root.int("measureCount") ?: error("Missing measureCount")
                require(numerator in 1..16 && beatUnit in setOf(2, 4, 8, 16) && ticksPerBeat in 1..16)
                require(measureCount > 0)
                val expectedMeasureTicks = (numerator * 4 * ticksPerBeat) / beatUnit
                require((numerator * 4 * ticksPerBeat) % beatUnit == 0 && expectedMeasureTicks == measureTicks)
                val beatsPerBar = numerator * 4f / beatUnit

                val systemEnds = (root["systemEndMeasures"] as? JsonArray).orEmpty().mapNotNull {
                    (it as? JsonPrimitive)?.intOrNull
                }.filter { it in 1..measureCount }.distinct().sorted()
                    .ifEmpty { listOf(measureCount) }

                val chordMarks = (root["chordMarks"] as? JsonArray).orEmpty().map { element ->
                    val obj = element.jsonObject
                    val measure = obj.int("measure") ?: error("Missing chord mark measure")
                    val startTick = obj.int("startTick") ?: error("Missing chord mark startTick")
                    val symbol = obj.string("chordSymbol") ?: error("Missing chordSymbol")
                    require(measure in 1..measureCount && startTick in 0 until measureTicks)
                    val parsedChord = ChordParser.parse(symbol, customQualities)
                        ?: error("Unsupported chord symbol: $symbol")
                    TablatureChordMark(measure, startTick, parsedChord.displayName())
                }.sortedWith(compareBy<TablatureChordMark> { it.measure }.thenBy { it.startTick })
                require(chordMarks.map { it.measure to it.startTick }.distinct().size == chordMarks.size) {
                    "Duplicate chord mark on the same beat"
                }
                val numberedNotationMarks = (root["numberedNotationMarks"] as? JsonArray).orEmpty().map { element ->
                    val obj = element.jsonObject
                    val measure = obj.int("measure") ?: error("Missing numbered-notation mark measure")
                    val startTick = obj.int("startTick") ?: error("Missing numbered-notation mark startTick")
                    val kindName = obj.string("kind") ?: error("Missing numbered-notation mark kind")
                    val kind = runCatching { NumberedNotationMarkKind.valueOf(kindName) }
                        .getOrElse { error("Unsupported numbered-notation mark kind: $kindName") }
                    NumberedNotationScoreMark(measure, startTick, kind, obj.string("value").orEmpty())
                        .validated(measureCount, measureTicks)
                }.sortedWith(numberedNotationMarkOrder)
                require(numberedNotationMarks.distinctBy(NumberedNotationScoreMark::position).size == numberedNotationMarks.size) {
                    "Duplicate numbered-notation mark on the same beat"
                }
                val techniqueSpans = root.optional("techniqueSpans")?.let { require(it is JsonArray); it }.orEmpty().map { element ->
                    val obj = element.jsonObject
                    val art = obj.string("art") ?: error("Missing technique span art")
                    fun readPosition(key: String): TablaturePosition {
                        val position = obj[key]?.jsonObject ?: error("Missing technique span $key")
                        return TablaturePosition(
                            measure = position.int("measure") ?: error("Missing technique span measure"),
                            tick = position.int("tick") ?: error("Missing technique span tick"),
                            stringNumber = position.optional("stringNumber")?.let { requireNotNull(position.int("stringNumber")) }
                        )
                    }
                    TablatureTechniqueSpan(art, readPosition("start"), readPosition("end"))
                }

                val events = (root["events"] as? JsonArray).orEmpty().mapNotNull { element ->
                    val obj = element.jsonObject
                    val measure = obj.int("measure") ?: error("Missing event measure")
                    val startTick = obj.int("startTick") ?: error("Missing event startTick")
                    val durationTicks = obj.int("durationTicks") ?: 1
                    val art = obj.string("art") ?: "PICK"
                    val notes = (obj["notes"] as? JsonArray).orEmpty().map { noteEl ->
                        val noteObj = noteEl.jsonObject
                        val stringNumber = noteObj.int("stringNumber") ?: error("Missing stringNumber")
                        val fret = noteObj.int("fret") ?: error("Missing fret")
                        val noteArt = noteObj.string("art") ?: "PICK"
                        require(noteArt in validNoteArts) { "Unsupported note technique: $noteArt" }
                        val velocity = (noteObj["velocity"] as? JsonPrimitive)?.floatOrNull ?: 0.85f
                        val chordReference = (noteObj["chordReference"] as? JsonPrimitive)?.booleanOrNull ?: false
                        val noteDuration = noteObj.int("durationTicks")
                        val harmonicNodeFret = noteObj.optional("harmonicNodeFret")?.let {
                            requireNotNull(noteObj.int("harmonicNodeFret"))
                        }
                        TablatureNoteEvent(stringNumber, fret, noteArt, velocity, chordReference, noteDuration, harmonicNodeFret)
                    }
                    if (notes.isEmpty()) {
                        require(art == "REST") { "Unsupported rest event technique: $art" }
                        null
                    } else {
                        require(art in validEventArts) { "Unsupported event technique: $art" }
                        TablatureScoreEvent(measure, startTick, durationTicks, art, notes)
                    }
                }

                val baseScore = TablatureScore(
                    bpm = bpm,
                    timeSignatureNumerator = numerator,
                    beatUnit = beatUnit,
                    beatsPerBar = beatsPerBar,
                    ticksPerBeat = ticksPerBeat,
                    measureTicks = measureTicks,
                    measureCount = measureCount,
                    events = emptyList(),
                    systemEndMeasures = systemEnds,
                    measureInstruments = root.optional("measureInstruments")?.let {
                        json.decodeFromJsonElement<List<MeasureInstruments>>(it).validatedAssignments(measureCount)
                    }.orEmpty(),
                    chordMarks = chordMarks,
                    numberedNotationMarks = numberedNotationMarks
                )
                val validated = baseScore.withEditedEvents(events).getOrThrow().copy(techniqueSpans = techniqueSpans)
                validated.validateTechniqueSpans()
                val noteMeasures = validated.events.filter { it.notes.isNotEmpty() }.mapTo(hashSetOf()) { it.measure }
                val rests = (1..validated.measureCount).filterNot { it in noteMeasures }.toSet()
                val isAiDraft = (root["isAiDraft"] as? JsonPrimitive)?.booleanOrNull == true
                val draftMeta = if (isAiDraft) {
                    TablatureDraftMetadata(
                        isAiDraft = true,
                        sourceAudioUri = root.string("sourceAudioUri"),
                        transcribeCacheId = root.string("transcribeCacheId"),
                        transcribeEditHistoryId = root.string("transcribeEditHistoryId")
                    )
                } else null
                ImportedScoreDocument.Tablature(
                    score = validated,
                    preview = TablatureImportPreview(
                        score = validated,
                        ignoredNumbers = 0,
                        confirmedRestMeasures = rests,
                        pageEndMeasures = listOf(validated.measureCount)
                    ),
                    draftMetadata = draftMeta,
                    instrument = instrument
                )
            }
            "chordProgression" -> {
                val progressionElement = root["progression"] ?: error("Missing progression")
                val progression = JsonProgressionCodec.decode(json.encodeToString(progressionElement)).getOrThrow()
                ImportedScoreDocument.ChordSheet(progression, bpm.coerceIn(40, 200), instrument)
            }
            else -> error("Unsupported score document kind")
        }
    }

    private fun JsonObject.optional(key: String) = get(key)?.takeUnless { it == JsonNull }

    private fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(key: String): Int? = (get(key) as? JsonPrimitive)?.intOrNull
}
