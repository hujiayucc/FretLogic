package com.hujiayucc.fretlogic.core.score

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class ScoreSegmentTest {
    private val config = ScoreApiConfig("https://relay.example/v1", "k", "m")
    private val image = ScoreSource.Images(1) { byteArrayOf(1) }
    private fun event(m: Int, tick: Int = 0, fret: Int = m) =
        """{"measure":$m,"startTick":$tick,"notes":[{"stringNumber":1,"fret":$fret}]}"""
    private fun part(vararg events: String) =
        """{"kind":"tablature","measureCount":6,"ticksPerBeat":4,"bpm":93,"events":[${events.joinToString(",")}"""
    private fun cut(vararg events: String): Nothing =
        throw ScoreOutputLimit(part(*events) + """,{"measure":""")

    @Test fun longTabAdvancesBeyondTwoContinuationsWithoutSendingSavedEvents() = runBlocking {
        var calls = 0
        val stages = mutableListOf<ScoreStage>()
        val converter = ScoreConverter({ config }, pause = { fail() }) { _, body, _ ->
            val messages = Json.parseToJsonElement(body).jsonObject.getValue("messages").jsonArray
            assertEquals(2, messages.size)
            if (calls > 0) {
                assertTrue("from local measure $calls through 6" in body)
                assertTrue("ticksPerBeat=4" in body && "bpm=93" in body)
            }
            calls++
            if (calls == 1) cut(event(1))
            if (calls < 6) cut(event(calls - 1), event(calls))
            part(event(5), event(5, 4), event(6)) + "]}"
        }
        val result = converter.convert(image, 96, "C", emptyList(), onStage = { _, _, stage -> stages += stage })
        val score = (result as ConvertedScore.Tab).preview.score
        assertEquals(listOf(1, 2, 3, 4, 5, 5, 6), score.events.map { it.measure })
        assertEquals(5, stages.count { it == ScoreStage.CONTINUE })
        assertEquals(6, calls)
    }

    @Test fun repeatedBoundaryOrConflictingNoteStopsWithoutRestart() = runBlocking {
        for (fret in listOf(1, 9)) {
            var calls = 0
            val converter = ScoreConverter({ config }, pause = { fail() }) { _, _, _ ->
                calls++
                cut(event(1, fret = if (calls == 1) 1 else fret))
            }
            assertFailsWith<ScoreIssue> { converter.convert(image, 96, "C", emptyList()) }
            assertEquals(2, calls)
        }
    }

    @Test fun scannerSkipsQuotedDelimitersAndUnfinishedNestedNotes() {
        val page = """{"kind":"chords","chords":["G"],"note":"} ] \" { ["}"""
        val batch = """{"pages":[$page,${part(event(1))},{"measure":2,"notes":[{"stringNumber":2}"""
        val cut = assertNotNull(splitScoreLimit(batch, true))
        assertEquals(1, cut.pages.size)
        assertEquals(1, cut.current?.get("events")?.jsonArray?.size)
        assertNull(splitScoreLimit("""{"kind":"tablature","measureCount":6,"events":[{"notes":[{}""", false))
    }

    @Test fun finishedPageAtOutputLimitDoesNotNeedAnotherRequestForItsClosingWrapper() = runBlocking {
        var calls = 0
        val page = """{"kind":"chords","chords":["C"]}"""
        val converter = ScoreConverter({ config }, pause = { fail() }) { _, _, _ ->
            calls++
            throw ScoreOutputLimit("""{"pages":[$page,$page""")
        }
        val result = converter.convert(ScoreSource.Images(2) { byteArrayOf(1) }, 96, "C", emptyList())
        assertEquals(listOf("C", "C"), (result as ConvertedScore.Chords).symbols)
        assertEquals(1, calls)
    }

    @Test fun allStreamingLengthSignalsSwitchToMeasureContinuation() = runBlocking {
        val chunk = JsonPrimitive(part(event(1), event(2)) + ",")
        fun stream(vararg data: String) = data.joinToString("") { "data: $it\n\n" }
        val fixtures = mapOf(
            ScoreApiConfig.PROTOCOL_OPENAI_CHAT to stream(
                """{"choices":[{"delta":{"content":$chunk},"finish_reason":"length"}]}"""
            ),
            ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES to stream(
                """{"type":"response.output_text.delta","delta":$chunk}""",
                """{"type":"response.incomplete","response":{"status":"incomplete","incomplete_details":{"reason":"max_output_tokens"}}}"""
            ),
            ScoreApiConfig.PROTOCOL_ANTHROPIC to stream(
                """{"type":"content_block_delta","delta":{"type":"text_delta","text":$chunk}}""",
                """{"type":"message_delta","delta":{"stop_reason":"max_tokens"}}"""
            ),
            ScoreApiConfig.PROTOCOL_GEMINI to stream(
                """{"candidates":[{"content":{"parts":[{"text":$chunk}]},"finishReason":"MAX_TOKENS"}]}"""
            )
        )
        for ((protocol, sse) in fixtures) {
            val settings = ScoreApiConfig("https://relay.example/v1", "k", "m", apiProtocol = protocol)
            var calls = 0
            val result = ScoreConverter({ settings }, pause = { fail() }) { _, body, emit ->
                if (++calls == 1) readScoreReply(sse.reader().buffered(), "text/event-stream", emit, settings.protocol())
                else {
                    assertTrue("from local measure 2 through 6" in body)
                    assertFalse("Continue the truncated JSON" in body)
                    part(event(3), event(4), event(5), event(6)) + "]}"
                }
            }.convert(image, 96, "C", emptyList()) as ConvertedScore.Tab
            assertEquals(2, calls)
            assertEquals((1..6).toList(), result.preview.score.events.map { it.measure })
        }
    }

    @Test fun networkRetryWithoutStoreStaysOnCurrentImage() = runBlocking {
        var calls = 0
        val first = """{"kind":"chords","chords":["G"]}"""
        val converter = ScoreConverter({ config }, pause = {}) { _, body, _ ->
            if (++calls == 1) throw ScoreOutputLimit("""{"pages":[$first,""")
            assertTrue("BAUG" in body && "AQID" !in body)
            if (calls == 2) throw java.net.SocketTimeoutException()
            first
        }
        val images = ScoreSource.Images(2) { i -> ByteArray(3) { (3 * i + it + 1).toByte() } }
        val result = converter.convert(images, 96, "C", emptyList()) as ConvertedScore.Chords
        assertEquals(listOf("G", "G"), result.symbols)
        assertEquals(3, calls)
    }
}
