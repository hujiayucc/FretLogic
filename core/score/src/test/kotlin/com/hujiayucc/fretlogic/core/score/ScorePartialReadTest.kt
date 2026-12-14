package com.hujiayucc.fretlogic.core.score

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*

class ScorePartialReadTest {
    private val config = ScoreApiConfig(
        "https://example.invalid/v1/responses", "key", "score-model",
        apiProtocol = ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES
    )

    private fun page(events: String = """[{"measure":1,"startTick":0,"durationTicks":1,"art":"PICK","notes":[{"stringNumber":1,"fret":3}]}]""", fields: String = "") = """
        {
          "format":"fretlogic-score","schemaVersion":1,"kind":"tablature",
          "measureCount":2,"systemEndMeasures":[2],"events":$events$fields
        }
    """.trimIndent()

    private fun modernPage(measureCount: Int, noteMeasures: IntRange): String = buildJsonObject {
        put("format", "fretlogic-score")
        put("schemaVersion", 1)
        put("kind", "tablature")
        put("bpm", 96)
        put("timeSignatureNumerator", 4)
        put("beatUnit", 4)
        put("ticksPerBeat", 8)
        put("measureTicks", 32)
        put("measureCount", measureCount)
        putJsonArray("systemEndMeasures") { add(measureCount) }
        putJsonArray("events") {
            noteMeasures.forEach { measure ->
                addJsonObject {
                    put("measure", measure)
                    put("startTick", 0)
                    put("durationTicks", 1)
                    put("art", "PICK")
                    putJsonArray("notes") {
                        addJsonObject {
                            put("stringNumber", 1)
                            put("fret", measure % 12)
                            put("art", "PICK")
                            put("velocity", 0.85)
                            put("chordReference", false)
                        }
                    }
                }
            }
        }
        putJsonArray("chordMarks") { }
        putJsonArray("numberedNotationMarks") { }
        putJsonArray("techniqueSpans") { }
        putJsonArray("measureInstruments") { }
    }.toString()

    @Test
    fun modernUnknownMeasuresAndBlankEventsAreNotConvertedToConfirmedRests() {
        val events = """[{"measure":1,"startTick":0,"durationTicks":1,"art":"PICK","notes":[{"stringNumber":1,"fret":3}]},{"measure":2,"startTick":0,"durationTicks":1}]"""
        val root = Json.parseToJsonElement(page(events, ",\"unknownMeasures\":[2]")).jsonObject
        val parsed = readScorePage(root, 1, emptyList())
        assertEquals(setOf(2), parseScoreAiDocument(root, emptyList(), 96)?.unknownMeasures)
        assertTrue(parsed.events.any { it.notes.singleOrNull()?.fret == 3 })
        assertTrue(parsed.rests.isEmpty())
        assertNull(parsed.bpm)
        assertNull(parsed.meter)
    }

    @Test
    fun explicitlyMarkedRestRemainsConfirmedForModernDocument() {
        val events = """[{"measure":1,"startTick":0,"durationTicks":1,"art":"PICK","notes":[{"stringNumber":1,"fret":3}]},{"measure":2,"startTick":0,"durationTicks":32,"art":"REST","notes":[]}]"""
        val root = Json.parseToJsonElement(page(events)).jsonObject
        assertEquals(setOf(2), readScorePage(root, 1, emptyList()).rests)
    }

    @Test
    fun omittedModernMeasureIsNotAssumedToBeSilent() {
        val root = Json.parseToJsonElement(page()).jsonObject
        assertTrue(readScorePage(root, 1, emptyList()).rests.isEmpty())
        assertEquals(setOf(2), parseScoreAiDocument(root, emptyList(), 96)?.unknownMeasures)
    }

    @Test
    fun unreadableLabelDoesNotDiscardReadableModernOrLegacyScoreData() {
        val modern = page().replace("\"kind\":\"tablature\"", "\"kind\":\"unreadable\"")
        assertTrue(readScorePage(Json.parseToJsonElement(modern).jsonObject, 1, emptyList()).events.isNotEmpty())
        val legacy = """{"kind":"unreadable","systems":[[[[0,1,3]]]]}"""
        assertTrue(readScorePage(Json.parseToJsonElement(legacy).jsonObject, 1, emptyList()).events.isNotEmpty())
        listOf(
            """{"format":"fretlogic-score","kind":"unreadable","events":[]}""",
            """{"format":"fretlogic-score","kind":"unreadable","measureCount":1,"events":[{"measure":1,"notes":[]}] }""",
            """{"kind":"unreadable","systems":[[{"notes":[]}]]}"""
        ).forEach { unreadable ->
            val failure = assertFailsWith<ScoreIssue> {
                readScorePage(Json.parseToJsonElement(unreadable).jsonObject, 1, emptyList())
            }
            assertEquals(R.string.ai_issue_unreadable, failure.reason)
        }
    }

    @Test
    fun malformedModernNotesAndMeterKeepSpecificValidationFailures() {
        val malformedNotes = """{"format":"fretlogic-score","kind":"tablature","measureCount":1,"events":[{"measure":1,"startTick":0,"notes":"bad"}]}"""
        val notesFailure = assertFailsWith<ScoreIssue> {
            readScorePage(Json.parseToJsonElement(malformedNotes).jsonObject, 1, emptyList())
        }
        assertEquals(R.string.ai_issue_score_document, notesFailure.reason)
        val malformedMeter = """{"format":"fretlogic-score","kind":"tablature","meter":{"top":4},"events":[{"measure":1,"startTick":0,"notes":[{"stringNumber":1,"fret":1}]}]}"""
        val meterFailure = assertFailsWith<ScoreIssue> {
            readScorePage(Json.parseToJsonElement(malformedMeter).jsonObject, 1, emptyList())
        }
        assertEquals(R.string.ai_issue_meter, meterFailure.reason)
    }

    @Test
    fun missingModernTempoAndMeterDoNotConflictWithExplicitOtherPageValues() = runBlocking {
        val implicit = page()
        val explicit = page().replace("\"measureCount\":2", "\"bpm\":120,\"meter\":\"3/4\",\"measureCount\":2")
        val response = buildJsonObject {
            putJsonArray("pages") {
                add(Json.parseToJsonElement(implicit))
                add(Json.parseToJsonElement(explicit))
            }
        }.toString()
        val converted = ScoreConverter({ config }, pause = {}) { _, _, emit ->
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, response))
            response
        }.convert(ScoreSource.Images(2) { byteArrayOf(it.toByte()) }, 96, "C", emptyList()) as ConvertedScore.Tab
        assertEquals(120, converted.preview.score.bpm)
        assertEquals(3, converted.preview.score.timeSignatureNumerator)
        assertEquals(4, converted.preview.score.beatUnit)
    }

    @Test
    fun omittedModernResolutionUsesEightTicksAndStillRejectsAConflictingExplicitGrid() = runBlocking {
        val implicit = page()
        val explicitEight = page().replace("\"measureCount\":2", "\"ticksPerBeat\":8,\"measureCount\":2")
        val compatiblePages = buildJsonObject {
            putJsonArray("pages") {
                add(Json.parseToJsonElement(implicit))
                add(Json.parseToJsonElement(explicitEight))
            }
        }.toString()
        val compatible = ScoreConverter({ config }, pause = {}) { _, _, emit ->
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, compatiblePages))
            compatiblePages
        }.convert(ScoreSource.Images(2) { byteArrayOf(it.toByte()) }, 96, "C", emptyList()) as ConvertedScore.Tab
        assertEquals(8, compatible.preview.score.ticksPerBeat)

        val explicitFour = page().replace("\"measureCount\":2", "\"ticksPerBeat\":4,\"measureTicks\":16,\"measureCount\":2")
        val conflictingPages = buildJsonObject {
            putJsonArray("pages") {
                add(Json.parseToJsonElement(implicit))
                add(Json.parseToJsonElement(explicitFour))
            }
        }.toString()
        val conflict = assertFailsWith<ScoreIssue> {
            ScoreConverter({ config }, pause = {}) { _, _, emit ->
                emit(ScoreStreamDelta(ScoreStreamKind.SCORE, conflictingPages))
                conflictingPages
            }.convert(ScoreSource.Images(2) { byteArrayOf(it.toByte()) }, 96, "C", emptyList())
        }
        assertEquals(R.string.ai_issue_resolution_change, conflict.reason)
        assertEquals(2, conflict.diagnosticPage)
    }

    @Test
    fun instrumentAndScoreTypeConflictsStayExplicitMergeErrors() = runBlocking {
        val capoTwo = page().replace("\"measureCount\":2", "\"capo\":2,\"measureCount\":2")
        val capoFive = page().replace("\"measureCount\":2", "\"capo\":5,\"measureCount\":2")
        var requests = 0
        val instrumentConflict = assertFailsWith<ScoreIssue> {
            ScoreConverter({ config }, pause = {}) { _, _, emit ->
                requests++
                val response = buildJsonObject { putJsonArray("pages") {
                    add(Json.parseToJsonElement(capoTwo))
                    add(Json.parseToJsonElement(capoFive))
                } }.toString()
                emit(ScoreStreamDelta(ScoreStreamKind.SCORE, response))
                response
            }.convert(ScoreSource.Images(2) { byteArrayOf(it.toByte()) }, 96, "C", emptyList())
        }
        assertEquals(R.string.ai_issue_instrument_change, instrumentConflict.reason)
        assertEquals(2, instrumentConflict.diagnosticPage)
        assertEquals(1, requests)

        requests = 0
        val mixedConflict = assertFailsWith<ScoreIssue> {
            ScoreConverter({ config }, pause = {}) { _, _, emit ->
                requests++
                val response = buildJsonObject { putJsonArray("pages") {
                    add(Json.parseToJsonElement(page()))
                    add(Json.parseToJsonElement("""{"kind":"chords","chords":["C"]}"""))
                } }.toString()
                emit(ScoreStreamDelta(ScoreStreamKind.SCORE, response))
                response
            }.convert(ScoreSource.Images(2) { byteArrayOf(it.toByte()) }, 96, "C", emptyList())
        }
        assertEquals(R.string.ai_issue_mixed, mixedConflict.reason)
        assertEquals(1, requests)
    }

    @Test
    fun largeRunOfMissingMeasuresIsRereadInIsolationAndOnlyMissingMeasuresAreFilled() = runBlocking {
        val firstPage = modernPage(1, 1..1)
        val partialPage = modernPage(12, 1..7)
        val recoveredPage = modernPage(12, 1..12)
        val batch = buildJsonObject {
            putJsonArray("pages") {
                add(Json.parseToJsonElement(firstPage))
                add(Json.parseToJsonElement(partialPage))
            }
        }.toString()
        val recoveryFretNumbers = mutableListOf<Int>()
        val stages = mutableListOf<Triple<Int, Int, ScoreStage>>()
        var requests = 0
        val converted = ScoreConverter({ config }, pause = {}) { _, body, emit ->
            requests++
            val request = Json.parseToJsonElement(body).jsonObject
            val response = if (requests == 1) {
                batch
            } else {
                assertTrue("multiple images" !in request.getValue("instructions").jsonPrimitive.content)
                assertTrue("only the missing one-based measure indices 8–12" in
                    request.getValue("instructions").jsonPrimitive.content)
                val content = request.getValue("input").jsonArray.single().jsonObject
                    .getValue("content").jsonArray
                assertEquals(1, content.size)
                val url = content.single().jsonObject.getValue("image_url").jsonPrimitive.content
                assertTrue(byteArrayOf(2).contentEquals(Base64.getDecoder().decode(url.substringAfter(','))))
                recoveredPage
            }
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, response))
            if (requests == 2) {
                val parsed = readScorePage(Json.parseToJsonElement(response).jsonObject, 2, emptyList())
                recoveryFretNumbers += parsed.events.mapNotNull { it.notes.singleOrNull()?.fret }
            }
            response
        }.convert(ScoreSource.Images(2) { byteArrayOf((it + 1).toByte()) }, 96, "C", emptyList(),
            onStage = { page, count, stage -> stages += Triple(page, count, stage) }) as ConvertedScore.Tab

        assertEquals(2, requests)
        assertEquals((1..12).map { it % 12 }, recoveryFretNumbers)
        assertEquals((1..13).toList(), converted.preview.score.events.map { it.measure }.sorted())
        assertTrue(converted.preview.confirmedRestMeasures.isEmpty())
        assertTrue(2 to 2 to ScoreStage.PARTIAL_READBACK in stages.map { it.first to it.second to it.third })
    }

    @Test fun targetedReadbackKeepsExistingNotesAndSuppliesOriginalGrid() = runBlocking {
        val first = modernPage(1, 1..1)
        val partial = modernPage(4, 1..2).dropLast(1) + ""","unknownMeasures":[2,3,4]}"""
        val recovered = modernPage(4, 2..4).replace(""""fret":2""", """"fret":9""")
        var calls = 0
        val converted = ScoreConverter({ config }, pause = {}) { _, body, _ ->
            val prompt = Json.parseToJsonElement(body).jsonObject.getValue("instructions").jsonPrimitive.content
            if (++calls == 1) {
                assertTrue("exactly 2 objects" in prompt && "at 1 on EACH page" in prompt)
                """{"pages":[$first,$partial]}"""
            } else {
                for (expected in listOf("measureCount=4", "ticksPerBeat=8", "timeSignatureNumerator=4",
                    "beatUnit=4", "bpm=96", "[2,0,1,2]")) assertTrue(expected in prompt, expected)
                recovered
            }
        }.convert(ScoreSource.Images(2) { byteArrayOf(1) }, 96, "C", emptyList()) as ConvertedScore.Tab
        assertEquals(2, calls)
        assertEquals(listOf(1, 1, 2, 3, 4), converted.preview.score.events.flatMap { it.notes }.map { it.fret })
    }

    @Test fun explicitRestsMustUseLocalMeasureNumbers() {
        val events = """[{"measure":9,"startTick":0,"durationTicks":32,"art":"REST","notes":[]}]"""
        assertFailsWith<ScoreIssue> { readScorePage(parseScoreObject(page(events)), 2, emptyList()) }
    }
}
