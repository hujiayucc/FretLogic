package com.hujiayucc.fretlogic.core.score

import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId
import java.net.SocketTimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*

class ScoreAiReplyParserTest {
    private val compactChords = """{"kind":"chords","chords":["C","G7"]}"""

    @Test
    fun extractsLastValidFenceAndScansAroundCommentaryThinkBlocksAndEscapedBraces() {
        val content = """
            |\uFEFF<think>Checking braces { and arrays [ ] in the analysis.</think>
            |The score is below.
            |```json
            |{"kind":"chords","chords":["C"]}
            |```
            |Additional note with {unquoted text}.
            |```JSON
            |{"kind":"chords","chords":["G"],"title":"quoted } ] and \\\" braces",}
            |```
            |Done.
        """.trimMargin().replace("\\uFEFF", "\uFEFF")
        val parsed = parseScoreObject(content)
        assertEquals(Json.parseToJsonElement("""["G"]"""), parsed["chords"])
        assertEquals("quoted } ] and \\\" braces", parsed["title"]!!.contentValue())
    }

    @Test
    fun scannerBalancesArraysAndObjectsWithoutTreatingQuotedDelimitersAsStructure() {
        val quotedJson = JsonPrimitive("""{"kind":"chords","chords":["WRONG"]}""").toString()
        val root = parseScoreObject(
            "Preamble {not json} quoted $quotedJson then {\"kind\":\"chords\",\"chords\":[\"C}\\\"[]\"],\"nested\":{\"x\":[1,2,],},} trailing text"
        )
        assertEquals("chords", root["kind"]!!.contentValue())
        assertTrue(root["nested"].toString().contains("\"x\""))
    }

    @Test
    fun allProviderEnvelopesKeepReasoningSeparateFromMarkdownWrappedContent() {
        val content = "Before <think>reasoning { [ ] }</think>\n```json\n$compactChords\n``` after"
        val quotedContent = JsonPrimitive(content).toString()
        val fixtures = listOf(
            ScoreApiProtocol.CHAT_COMPLETIONS to """{"choices":[{"finish_reason":"stop","message":{"reasoning_content":"thought {x}","content":$quotedContent}}]}""",
            ScoreApiProtocol.RESPONSES to """{"status":"completed","output":[{"type":"reasoning","summary":[{"text":"thought {x}"}]},{"type":"message","content":[{"type":"output_text","text":$quotedContent}]}]}""",
            ScoreApiProtocol.ANTHROPIC_MESSAGES to """{"stop_reason":"end_turn","content":[{"type":"thinking","thinking":"thought {x}"},{"type":"text","text":$quotedContent}]}""",
            ScoreApiProtocol.GEMINI_NATIVE to """[{"candidates":[{"content":{"parts":[{"text":"thought {x}","thought":true}]}}]},{"candidates":[{"content":{"parts":[{"text":$quotedContent}]},"finishReason":"STOP"}]}]"""
        )
        fixtures.forEach { (protocol, envelope) ->
            val deltas = mutableListOf<ScoreStreamDelta>()
            val extracted = readScoreReply(envelope.reader().buffered(), "application/json", deltas::add, protocol)
            assertEquals(Json.parseToJsonElement(compactChords).jsonObject, parseScoreObject(extracted))
            assertTrue(deltas.any { it.kind == ScoreStreamKind.THOUGHT && "thought" in it.text })
            assertFalse(deltas.any { it.kind == ScoreStreamKind.SCORE && "thought {x}" in it.text })
        }
    }

    @Test
    fun completeJsonAtOutputLimitSkipsContinuationForEveryProtocol() = runBlocking {
        val configs = listOf(
            ScoreApiConfig("https://example.invalid/v1/chat/completions", "k", "m", apiProtocol = ScoreApiConfig.PROTOCOL_OPENAI_CHAT),
            ScoreApiConfig("https://example.invalid/v1/responses", "k", "m", apiProtocol = ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES),
            ScoreApiConfig("https://example.invalid/v1/messages", "k", "m", apiProtocol = ScoreApiConfig.PROTOCOL_ANTHROPIC),
            ScoreApiConfig("https://generativelanguage.googleapis.com", "k", "m", apiProtocol = ScoreApiConfig.PROTOCOL_GEMINI)
        )
        configs.forEach { config ->
            var calls = 0
            val result = ScoreConverter({ config }, pause = {}) { _, _, emit ->
                calls++
                emit(ScoreStreamDelta(ScoreStreamKind.THOUGHT, "Reasoning includes {braces}"))
                emit(ScoreStreamDelta(ScoreStreamKind.SCORE, compactChords))
                throw ScoreOutputLimit(compactChords)
            }.convert(ScoreSource.Text("chords"), 96, "C", emptyList()) as ConvertedScore.Chords
            assertEquals(1, calls, config.resolvedProtocol().name)
            assertEquals(listOf("C", "G7"), result.symbols, config.resolvedProtocol().name)
        }
    }

    @Test
    fun unreadablePageInBatchIsRetriedIndividuallyBeforeFailingImport() = runBlocking {
        val config = ScoreApiConfig(
            "https://example.invalid/v1/responses",
            "k",
            "vision-model",
            apiProtocol = ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES
        )
        val batch = buildJsonObject {
            putJsonArray("pages") {
                add(buildJsonObject { put("kind", "unreadable") })
                add(Json.parseToJsonElement("""{"kind":"tab","pageNumber":2,"systems":[[[[0,1,5]]]]}"""))
            }
        }.toString()
        val recovered = """{"kind":"tab","pageNumber":1,"systems":[[[[0,1,3]]]]}"""
        var requests = 0
        val converter = ScoreConverter({ config }, pause = {}) { _, body, emit ->
            requests++
            if (requests == 2) {
                val request = Json.parseToJsonElement(body).jsonObject
                assertTrue("multiple images" !in request.getValue("instructions").jsonPrimitive.content)
                val input = request.getValue("input").jsonArray
                assertEquals(1, input.size)
                assertEquals(1, input.single().jsonObject.getValue("content").jsonArray.size)
                emit(ScoreStreamDelta(ScoreStreamKind.SCORE, recovered))
                recovered
            } else {
                emit(ScoreStreamDelta(ScoreStreamKind.SCORE, batch))
                batch
            }
        }

        val result = converter.convert(
            ScoreSource.Images(2) { byteArrayOf(it.toByte()) },
            96,
            "C",
            emptyList()
        ) as ConvertedScore.Tab

        assertEquals(2, requests)
        assertEquals(listOf(3, 5), result.preview.score.events.flatMap { it.notes }.map { it.fret })
    }

    @Test
    fun unreadableMarkerDoesNotDiscardReadableLegacyChordContent() = runBlocking {
        val replies = listOf(
            """{"kind":"unreadable","reason":"partly obscured","chords":["C","G7"]}""",
            """{"format":"fretlogic-score","schemaVersion":1,"kind":"unreadable","reason":"partly obscured","chords":["C","G7"]}"""
        )
        replies.forEach { reply ->
            val result = ScoreConverter(
                { ScoreApiConfig("https://example.invalid/v1", "k", "m") }, pause = {}
            ) { _, _, _ -> reply }.convert(ScoreSource.Text("read the chord sheet"), 96, "C", emptyList())
                as ConvertedScore.Chords
            assertEquals(listOf("C", "G7"), result.symbols)
        }
    }

    @Test
    fun missingStreamingTerminalMarkerProducesAnExplicitDisconnectForEveryProtocol() {
        val quotedScore = JsonPrimitive(compactChords).toString()
        val frames = listOf(
            ScoreApiProtocol.CHAT_COMPLETIONS to "data: {\"choices\":[{\"delta\":{\"content\":$quotedScore}}]}\n\n",
            ScoreApiProtocol.RESPONSES to "event: response.output_text.delta\ndata: {\"type\":\"response.output_text.delta\",\"delta\":$quotedScore}\n\n",
            ScoreApiProtocol.ANTHROPIC_MESSAGES to "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":$quotedScore}}\n\n",
            ScoreApiProtocol.GEMINI_NATIVE to "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":$quotedScore}]},\"finishReason\":\"FINISH_REASON_UNSPECIFIED\"}]}\n\n"
        )
        frames.forEach { (protocol, frame) ->
            val failure = assertFailsWith<ScoreIssue> {
                readScoreReply(frame.reader().buffered(), "text/event-stream", {}, protocol)
            }
            assertEquals(R.string.ai_issue_disconnect, failure.reason, protocol.name)
        }
    }

    @Test
    fun fullScoreDocumentPreservesModernFieldsAndNormalizesTechniqueAndInstrumentAliases() = runBlocking {
        val document = """
            {
              "format":"FRETLOGIC-SCORE", "schemaVersion":1, "kind":"TABLATURE", "bpm":96,
              "tuningId":"standard", "openMidiNotes":[40,45,50,55,59,64], "capo":2,
              "timeSignatureNumerator":4, "beatUnit":4, "beatsPerBar":4, "ticksPerBeat":4,
              "measureTicks":16, "measureCount":2, "systemEndMeasures":[1,2],
              "measureInstruments":[{"measure":2,"instruments":["electric-clean"]}],
              "chordMarks":[{"measure":1,"startTick":0,"chordSymbol":"C"}],
              "numberedNotationMarks":[{"measure":1,"startTick":0,"kind":"REPEAT-START"}],
              "techniqueSpans":[{"art":"hammer-on","start":{"measure":1,"tick":0,"stringNumber":1},"end":{"measure":1,"tick":4,"stringNumber":1}}],
              "events":[
                {"measure":1,"startTick":0,"durationTicks":4,"art":"pick","notes":[{"stringNumber":1,"fret":3,"art":"pick","velocity":0.72,"chordReference":false}]},
                {"measure":1,"startTick":4,"durationTicks":3,"art":"hammer-on","notes":[{"stringNumber":1,"fret":5,"art":"hammer-on","velocity":0.91,"chordReference":false,"durationTicks":2}]},
                {"measure":2,"startTick":0,"durationTicks":4,"art":"pick","notes":[{"stringNumber":2,"fret":7,"art":"pick","velocity":0.65,"chordReference":true}]}
              ]
            }
        """.trimIndent()
        val result = ScoreConverter({ ScoreApiConfig("https://example.invalid/v1", "k", "m") }, pause = {}) { _, _, _ -> document }
            .convert(ScoreSource.Text("tablature"), 96, "C", emptyList()) as ConvertedScore.Tab
        val score = result.preview.score
        assertEquals(4, score.ticksPerBeat)
        assertEquals(16, score.measureTicks)
        assertEquals(listOf(1, 2), score.systemEndMeasures)
        assertEquals("C", score.chordMarks.single().chordSymbol)
        assertEquals("REPEAT_START", score.numberedNotationMarks.single().kind.name)
        assertEquals("HAMMER", score.techniqueSpans.single().art)
        assertEquals(listOf(InstrumentId.ELECTRIC_CLEAN), score.measureInstruments.single().instruments)
        assertEquals(0.72f, score.events.single { it.startTick == 0 && it.measure == 1 }.notes.single().velocity)
        assertEquals(2, score.events.single { it.startTick == 4 }.notes.single().durationTicks)
        assertTrue(score.events.single { it.measure == 2 }.notes.single().chordReference)
        assertEquals("standard", result.instrument.tuningId)
        assertEquals(listOf(40, 45, 50, 55, 59, 64), result.instrument.openMidiNotes)
        assertEquals(2, result.instrument.capo)
    }

    @Test
    fun missingOptionalModernFieldsAndEmptyInstrumentConfigurationFallBackSafely() = runBlocking {
        val minimal = """{"format":"fretlogic-score","kind":"tablature","events":[{"measure":1,"startTick":0,"notes":[{"stringNumber":1,"fret":0}]}],"measureInstruments":{}}"""
        val tab = ScoreConverter({ ScoreApiConfig("https://example.invalid/v1", "k", "m") }, pause = {}) { _, _, _ -> minimal }
            .convert(ScoreSource.Text("tablature"), 100, "C", emptyList()) as ConvertedScore.Tab
        assertEquals(emptyList(), tab.preview.score.techniqueSpans)
        assertEquals(emptyList(), tab.preview.score.measureInstruments)
        val note = tab.preview.score.events.single().notes.single()
        assertEquals(TablatureTechnique.PICK.wireId, note.art)
        assertEquals(0.85f, note.velocity)
        assertFalse(note.chordReference)
        assertNull(tab.instrument.tuningId)
        assertNull(tab.instrument.openMidiNotes)
        assertNull(tab.instrument.capo)
    }

    @Test
    fun unsupportedFutureDocumentSchemaIsNotSilentlyDowngraded() = runBlocking {
        val future = """{"format":"fretlogic-score","schemaVersion":2,"kind":"tablature","events":[{"measure":1,"startTick":0,"notes":[{"stringNumber":1,"fret":0}]}]}"""
        val failure = assertFailsWith<ScoreIssue> {
            ScoreConverter({ ScoreApiConfig("https://example.invalid/v1", "k", "m") }, pause = {}) { _, _, _ -> future }
                .convert(ScoreSource.Text("tablature"), 100, "C", emptyList())
        }
        assertEquals(R.string.ai_issue_score_document, failure.reason)

        val futureMarkedUnreadable = """{"format":"fretlogic-score","schemaVersion":2,"kind":"unreadable","chords":["C"]}"""
        val markedFailure = assertFailsWith<ScoreIssue> {
            ScoreConverter({ ScoreApiConfig("https://example.invalid/v1", "k", "m") }, pause = {}) { _, _, _ -> futureMarkedUnreadable }
                .convert(ScoreSource.Text("chords"), 100, "C", emptyList())
        }
        assertEquals(R.string.ai_issue_score_document, markedFailure.reason)
    }

    @Test
    fun allRestFullScoreDocumentsStillFailPlayableScoreValidation() = runBlocking {
        val rests = """{"format":"fretlogic-score","kind":"tablature","bpm":96,"timeSignatureNumerator":4,"beatUnit":4,"ticksPerBeat":4,"measureTicks":16,"measureCount":1,"events":[{"measure":1,"startTick":0,"durationTicks":16,"art":"REST","notes":[] }]}"""
        val failure = assertFailsWith<ScoreIssue> {
            ScoreConverter({ ScoreApiConfig("https://example.invalid/v1", "k", "m") }, pause = {}) { _, _, _ -> rests }
                .convert(ScoreSource.Text("tablature"), 100, "C", emptyList())
        }
        assertEquals(R.string.ai_issue_no_notes, failure.reason)
    }

    @Test
    fun diagnosticMetadataExcludesExceptionMessages() {
        val secretMessage = "https://private.invalid/path?key=SECRET API key SECRET_TOKEN"
        val failure = IllegalStateException(secretMessage)
        val diagnostic = scoreFailureDiagnostic(failure, ScoreStage.PARSE, ScoreApiProtocol.RESPONSES)
        assertEquals("request_failed", diagnostic.summaryCode)
        assertEquals("IllegalStateException", diagnostic.exceptionType)
        assertFalse(diagnostic.toString().contains("SECRET"))
        val timeout = scoreFailureDiagnostic(SocketTimeoutException(secretMessage), ScoreStage.RECEIVE, null)
        assertEquals("SocketTimeoutException", timeout.exceptionType)
        assertFalse(timeout.toString().contains("private.invalid"))

        val unreadable = ScoreIssue(R.string.ai_issue_unreadable)
        unreadable.attachPageContext(
            page = 2,
            pageCount = 3,
            image = ScoreImageInfo(1654, 2338, 1654, 2338, 432_029),
            apiKey = "local-secret-key",
            response = buildJsonObject {
                put("kind", "unreadable")
                put("reason", "Could not read this image. local-secret-key https://private.invalid/x")
                put("privateField", "must not appear")
                putJsonArray("pages") { add(1); add(2) }
            }
        )
        val detail = scoreFailureDiagnostic(unreadable, ScoreStage.VALIDATE, ScoreApiProtocol.RESPONSES)
        assertEquals(2, detail.page)
        assertEquals(3, detail.pageCount)
        assertEquals(432_029, detail.image?.encodedBytes)
        val reason = requireNotNull(detail.modelReason)
        assertTrue(reason.contains("[redacted]"))
        assertFalse(reason.contains("local-secret-key"))
        assertFalse(reason.contains("private.invalid"))
        assertFalse(detail.responseSummary!!.contains("privateField"))
    }

    private fun kotlinx.serialization.json.JsonElement.contentValue() = Json.parseToJsonElement(toString()).let {
        (it as? JsonPrimitive)?.content ?: error("Expected a string JSON value")
    }
}
