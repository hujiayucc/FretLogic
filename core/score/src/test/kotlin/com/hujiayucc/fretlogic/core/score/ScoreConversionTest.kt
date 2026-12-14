package com.hujiayucc.fretlogic.core.score

import com.hujiayucc.fretlogic.core.score.*
import java.io.DataInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URL
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Test

class ScoreConversionTest {
    private val config = ScoreApiConfig("https://example.invalid/proxy/v1/", "test-only", "test-model", "low")
    private val source = ScoreSource.Text("e|--0--3--|\nLyrics inside the selected score")
    private val chordPage = """{"kind":"chords","chords":["Am","G7","F"]}"""
    private suspend fun ScoreConverter.read(input: ScoreSource = source) = convert(input, 100, "C MAJOR", emptyList())

    private fun envelope(patch: String, finish: String = "stop"): String = buildJsonObject {
        putJsonArray("choices") {
            addJsonObject {
                put("finish_reason", finish)
                putJsonObject("message") { put("content", patch) }
            }
        }
    }.toString()

    @Test fun endpointRequiresHttpsAndRejectsEmbeddedCredentials() {
        assertEquals("https://example.invalid/proxy/v1/chat/completions", config.endpoint().toString())
        assertEquals("https://host/v1/chat/completions", ScoreApiConfig("https://host", "key", "model").endpoint().toString())
        assertEquals("https://host/v1/chat/completions", ScoreApiConfig("https://host/", "key", "model").endpoint().toString())
        assertEquals("https://host/v1/chat/completions", ScoreApiConfig("https://host/v", "key", "model").endpoint().toString())
        assertEquals("https://host/v1/chat/completions", ScoreApiConfig("https://host/v1", "key", "model").endpoint().toString())
        assertEquals("https://host/v1/responses", ScoreApiConfig("https://host/v1/responses", "key", "model").endpoint().toString())
        assertEquals("https://host/v1/models", scoreModelsEndpoint("https://host/v1/responses").toString())
        assertEquals("https://host/v1/models", scoreModelsEndpoint("https://host/v1/chat/completions").toString())
        assertEquals("https://host/proxy/v1/models", scoreModelsEndpoint("https://host/proxy/v1").toString())
        assertEquals("https://host/v1/models", scoreModelsEndpoint("https://host/v").toString())
        assertEquals("http://host/v1/chat/completions", ScoreApiConfig("http://host", "key", "model").endpoint().toString())
        listOf("https://key@host", "https://host/?key=abc", "https://host/#part", "/v1").forEach {
            assertFails { ScoreApiConfig(it, "key", "model").endpoint() }
        }
        assertFails { ScoreApiConfig("https://host", "test\nHeader", "model").endpoint() }
    }

    @Test fun modelListUsesModelsEndpointAndBearerAuthentication() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            val request = async(Dispatchers.IO) {
                server.accept().use { socket ->
                    socket.soTimeout = 5_000
                    val input = DataInputStream(socket.getInputStream().buffered())
                    val requestLine = input.readAsciiLine()
                    val headers = generateSequence { input.readAsciiLine()?.takeIf(String::isNotEmpty) }
                        .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                    val body = """{"object":"list","data":[{"id":"model-z"},{"id":"model-a"},{"id":"model-z"},{"name":"ignored"}]}"""
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.encodeToByteArray().size}\r\nConnection: close\r\n\r\n".encodeToByteArray())
                        write(body.encodeToByteArray())
                        flush()
                    }
                    requestLine to headers["authorization"]
                }
            }
            val models = fetchScoreModels("http://127.0.0.1:${server.localPort}/proxy/v1/responses", "test-key")
            assertEquals(listOf("model-a", "model-z"), models)
            val (line, authorization) = request.await()
            assertEquals("GET /proxy/v1/models HTTP/1.1", line)
            assertEquals("Bearer test-key", authorization)
        }
    }

    @Test fun httpRequestTransmitsTheOriginalTextAndBuildsNewChords() = verifyTextRequest(config)

    @Test fun aiCreationUsesTheTextPromptAndReturnsPlayableTab() = runBlocking {
        val reply = """{"kind":"tab","bpm":96,"meter":[4,4],"systems":[[[[0,1,3],[8,2,1]],[]]]}"""
        val converter = ScoreConverter({ config }, pause = {}) { _, body, emit ->
            val request = Json.parseToJsonElement(body).jsonObject
            val prompt = request.getValue("messages").jsonArray.last().jsonObject
                .getValue("content").jsonPrimitive.content
            assertEquals("Write a short C folk intro", prompt)
            val instructions = request.getValue("messages").jsonArray.first().jsonObject
                .getValue("content").jsonPrimitive.content
            assertTrue("Compose an original" in instructions)
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, reply))
            reply
        }
        val result = converter.createTablature(
            prompt = "Write a short C folk intro",
            defaultBpm = 96,
            key = "C MAJOR",
            qualities = emptyList()
        )
        assertEquals(2, result.preview.score.measureCount)
        assertEquals(listOf(3, 1), result.preview.score.events.filter { it.notes.isNotEmpty() }
            .flatMap { it.notes }.map { it.fret })
    }

    @Test fun keylessServiceReceivesNoAuthorizationHeader() =
        verifyTextRequest(ScoreApiConfig(config.baseUrl, "", config.model, config.effort))

    private fun verifyTextRequest(config: ScoreApiConfig) = runBlocking {
        val firstDelta = CompletableDeferred<String>()
        val split = chordPage.indexOf(',')
        fun frame(value: String) = "data: " + buildJsonObject {
            putJsonArray("choices") { addJsonObject { putJsonObject("delta") { put("content", value) } } }
        } + "\r\n\r\n"
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            val received = async(Dispatchers.IO) {
                server.accept().use { socket ->
                    socket.soTimeout = 5_000
                    val input = DataInputStream(socket.getInputStream().buffered())
                    val requestLine = input.readAsciiLine()
                    val headers = generateSequence { input.readAsciiLine()?.takeIf(String::isNotEmpty) }
                        .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                    val body = ByteArray(headers.getValue("content-length").toInt())
                    input.readFully(body)
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream; charset=utf-8\r\nConnection: close\r\n\r\n".encodeToByteArray())
                        write(frame(chordPage.substring(0, split)).encodeToByteArray())
                        flush()
                        // This would time out if the client buffered the body until EOF.
                        assertEquals(chordPage.substring(0, split), withTimeout(3_000) { firstDelta.await() })
                        write(frame(chordPage.substring(split)).encodeToByteArray())
                        write("data: [DONE]\r\n\r\n".encodeToByteArray())
                        flush()
                    }
                    Triple(requestLine, headers["authorization"], body.decodeToString())
                }
            }
            val converter = ScoreConverter({ config }, pause = {}) { settings, body, emit ->
                postScoreRequest(settings, body, emit) {
                    URL("http://127.0.0.1:${server.localPort}${settings.endpoint().path}").openConnection() as HttpURLConnection
                }
            }
            val result = converter.convert(source, 100, "C MAJOR", emptyList(), onOutput = { page, total, delta ->
                assertEquals(1, page)
                assertEquals(1, total)
                if (delta.kind == ScoreStreamKind.SCORE && delta.text.isNotEmpty()) firstDelta.complete(delta.text)
            })
            val (line, authorization, body) = received.await()
            assertEquals("POST /proxy/v1/chat/completions HTTP/1.1", line)
            if (config.apiKey.isEmpty()) assertNull(authorization) else assertEquals("Bearer test-only", authorization)
            assertFalse(body.contains("test-only"))
            val request = Json.parseToJsonElement(body).jsonObject
            assertEquals(true, request.getValue("stream").jsonPrimitive.boolean)
            assertEquals("test-model", request.getValue("model").jsonPrimitive.content)
            assertEquals("low", request.getValue("reasoning_effort").jsonPrimitive.content)
            val music = request.getValue("messages").jsonArray.last().jsonObject.getValue("content").jsonPrimitive.content
            assertEquals(source.text, music)
            assertEquals(listOf("Am", "G7", "F"), (result as ConvertedScore.Chords).symbols)
        }
    }

    @Test fun validatesEndOfStreamAndSupportsSingleJsonResponses() {
        val chunk = """data: {"choices":[{"delta":{"content":"part"}}]}""" + "\n\n"
        val bad = listOf(chunk, chunk + """data: {"error":{"message":"unavailable"}}""" + "\n\n",
            chunk + """data: {"choices":[{"delta":{},"finish_reason":"length"}]}""" + "\n\n")
        bad.forEach { assertFails { readScoreReply(it.reader().buffered(), "text/event-stream", { }) } }
        val events = mutableListOf<String>()
        val skipped = """: heartbeat
            |
            |data: {"choices":[{"delta":{"role":"assistant","reasoning_content":"internal"}}]}
            |
            |data: {"choices":[]}
            |
            |""".trimMargin()
        assertEquals("part", readScoreReply((skipped + chunk + "data: [DONE]\n\n").reader().buffered(), null, { events += it.text }))
        assertEquals(listOf("internal", "part"), events)
        assertEquals(chordPage, readScoreReply(envelope(chordPage).reader().buffered(), "application/json", {}))
        assertFails { readScoreReply(envelope(chordPage, "length").reader().buffered(), "application/json", {}) }
    }

    @Test fun inlineThoughtsCanCrossEveryChunkBoundaryWithoutChangingQuotedScoreText() {
        val expected = """{"title":"<think>example</think>","kind":"chords","chords":["C"]}"""
        val wire = "<ThiNk>part one</think><analysis> / two</ANALYSIS>" + expected
        for (width in 1..wire.length) {
            val thoughts = StringBuilder()
            val result = StringBuilder()
            val splitter = StreamingThoughtSplitter { delta ->
                (if (delta.kind == ScoreStreamKind.SCORE) result else thoughts).append(delta.text)
            }
            wire.chunked(width).forEach(splitter::score)
            splitter.finish()
            assertEquals(expected, result.toString())
            assertEquals("part one / two", thoughts.toString())
        }
    }

    @Test fun stopEventCompletesEvenIfProviderKeepsTheStreamOpen() {
        val terminal = """data: {"choices":[{"delta":{"content":"last"},"finish_reason":"stop"}]}"""
        val reader = object : java.io.BufferedReader(java.io.StringReader("$terminal\r\n\r\n")) {
            override fun readLine(): String = super.readLine() ?: error("Read past the terminal stop event")
        }
        val deltas = mutableListOf<String>()
        assertEquals("last", readScoreReply(reader, "text/event-stream", { deltas += it.text }))
        assertEquals(listOf("last"), deltas)
    }

    @Test fun cancelUnblocksAnHttpStreamThatWentSilentAfterItsFirstDelta() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5000
            val seen = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val peer = launch(Dispatchers.IO) {
                server.accept().use { socket ->
                    val input = DataInputStream(socket.getInputStream().buffered())
                    input.readAsciiLine()
                    val headers = generateSequence { input.readAsciiLine()?.takeIf(String::isNotEmpty) }
                        .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                    input.readFully(ByteArray(headers.getValue("content-length").toInt()))
                    val prefix = "HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n"
                    val event = """data: {"choices":[{"delta":{"content":"first"}}]}""" + "\n\n"
                    socket.getOutputStream().apply { write((prefix + event).encodeToByteArray()); flush() }
                    release.await()
                }
            }
            val request = launch {
                postScoreRequest(config, "{}", { seen.complete(Unit) }) {
                    URL("http://127.0.0.1:${server.localPort}/v1/chat/completions").openConnection() as HttpURLConnection
                }
            }
            try {
                withTimeout(5000) { seen.await() }
                withTimeout(3000) { request.cancelAndJoin() }
                assertTrue(request.isCancelled)
            } finally {
                release.complete(Unit)
                peer.join()
            }
        }
    }

    @Test fun redirectsAndHttpErrorsRemainRetryable() = runBlocking {
        for (code in listOf(307, 401, 429, 500)) {
            val connection = object : HttpURLConnection(URL("https://example.invalid")) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getOutputStream() = java.io.ByteArrayOutputStream()
                override fun getResponseCode() = code
            }
            val converter = ScoreConverter({ config }, pause = {}) { settings, body, emit ->
                postScoreRequest(settings, body, emit) { connection }
            }
            assertEquals(code, assertFailsWith<ScoreHttpException> { converter.read() }.status)
            assertFalse(connection.instanceFollowRedirects)
        }
    }

    @Test fun multiPageImagesAreTranscribedFromPixelsThenOrderedWithPrintedBreaks() = runBlocking {
        val second = """{"kind":"tab","pageNumber":2,"systems":[[[[8,2,7,"HAMMER"]],null]]}"""
        val first = """{"kind":"tab","pageNumber":1,"bpm":72,"meter":[6,8],"systems":[[[[0,1,3],[0,6,0]]],[[]]]}"""
        var imageCount = 0
        var calls = 0
        val converter = ScoreConverter({ config }, pause = {}) { _, body, emit ->
            calls++
            val message = Json.parseToJsonElement(body).jsonObject.getValue("messages").jsonArray.last().jsonObject
            val parts = message.getValue("content").jsonArray
            assertEquals(2, parts.size)
            for (index in parts.indices) {
                val part = parts[index].jsonObject
                assertEquals("image_url", part.getValue("type").jsonPrimitive.content)
                val url = part.getValue("image_url").jsonObject.getValue("url").jsonPrimitive.content
                assertEquals("data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(byteArrayOf(index.toByte())), url)
                imageCount++
            }
            val response = buildJsonObject {
                putJsonArray("pages") {
                    add(Json.parseToJsonElement(second))
                    add(Json.parseToJsonElement(first))
                }
            }.toString()
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, response))
            response
        }
        val converted = converter.read(ScoreSource.Images(2) { byteArrayOf(it.toByte()) }) as ConvertedScore.Tab
        assertEquals(1, calls)
        assertEquals(2, imageCount)
        val score = converted.preview.score
        assertEquals(72, score.bpm)
        assertEquals(24, score.measureTicks)
        assertEquals(4, score.measureCount)
        assertEquals(listOf(1, 2, 4), score.systemEndMeasures)
        assertEquals(setOf(2), converted.preview.confirmedRestMeasures)
        val events = score.events.filter { it.notes.isNotEmpty() }
        assertEquals(listOf(1, 3), events.map { it.measure })
        assertEquals(listOf(1, 6), events.first().notes.map { it.stringNumber })
        assertEquals("HAMMER", events.last().notes.single().art)
    }

    @Test fun nonContinuousPrintedMeasureNumbersPreserveUserSelectedPageOrder() = runBlocking {
        val later = """{"kind":"tab","firstMeasure":9,"systems":[[[[0,2,7]]]]}"""
        val earlier = """{"kind":"tab","firstMeasure":1,"systems":[[[[0,1,3]]]]}"""
        var calls = 0
        val converter = ScoreConverter({ config }, pause = {}) { _, _, emit ->
            calls++
            val result = buildJsonObject { putJsonArray("pages") {
                add(Json.parseToJsonElement(later))
                add(Json.parseToJsonElement(earlier))
            } }.toString()
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, result))
            result
        }
        val result = converter.convert(ScoreSource.Images(2) { byteArrayOf(it.toByte()) }, 96, "C", emptyList()) as ConvertedScore.Tab
        assertEquals(1, calls)
        assertEquals(listOf(7, 3), result.preview.score.events.flatMap { it.notes }.map { it.fret })
    }

    @Test fun rejectsIncompleteOrInvalidScoresBeforeImport() = runBlocking {
        fun tab(notes: String) = """{"kind":"tab","systems":[[[$notes]]]}"""
        val bad = listOf(tab("[32,1,0]"), tab("[-1,1,0]"), tab("[0,7,0]"), tab("[0,1,25]"),
            tab("[0,1,1],[0,1,3]"), tab("""[0,1,2,"typo"]"""), """{"kind":"tab","systems":[[[]]]}""",
            """{"edits":[]}""", """{"kind":"chords","chords":["bogus"]}""", "invalid JSON")
        for (reply in bad) assertFails { ScoreConverter({ config }, pause = {}) { _, _, _ -> reply }.read() }
    }

    @Test fun convertsThe23rdMinorEleventhAndReportsOtherUnknownSymbolsTogether() = runBlocking {
        val symbols = List(22) { "C" } + listOf("F#m11", "D9sus4", "G7(b9,#11)/B")
        suspend fun convertChords(chords: List<String>): List<String> {
            val page = buildJsonObject {
                put("kind", "chords")
                putJsonArray("chords") { chords.forEach { add(it) } }
            }
            return (ScoreConverter({ config }, pause = {}) { _, _, _ -> page.toString() }.read() as ConvertedScore.Chords).symbols
        }
        assertEquals(symbols, convertChords(symbols))
        val failure = assertFailsWith<ScoreIssue> {
            convertChords(symbols + listOf("F#mQ", "Gwhat", "F#mQ"))
        }
        assertEquals(R.plurals.ai_issue_chords, failure.reason)
        assertEquals(listOf(2, "#26 F#mQ · #27 Gwhat"), failure.arguments.toList())
    }

    @Test fun missingConfigDoesNotReadImagesAndRetryReusesOriginalInput() = runBlocking {
        val missing = ScoreConverter({ null }) { _, _, _ -> error("unexpected request") }
        assertFailsWith<MissingScoreApiConfig> { missing.read(ScoreSource.Images(1) { error("unexpected read") }) }
        var attempts = 0
        val converter = ScoreConverter({ config }, pause = {}) { _, _, emit ->
            attempts++
            if (attempts == 1) throw SocketTimeoutException()
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, chordPage))
            chordPage
        }
        assertEquals("G7", (converter.read() as ConvertedScore.Chords).symbols[1])
        assertEquals(2, attempts)
    }

    @Test fun cancellationStopsBeforeReadingTheNextPage() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val seen = mutableListOf<Int>()
        val converter = ScoreConverter({ config }, pause = {}) { _, _, _ ->
            started.complete(Unit)
            awaitCancellation()
        }
        val job = launch { converter.read(ScoreSource.Images(2) { seen += it; byteArrayOf(1) }) }
        withTimeout(3_000) { started.await() }
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertEquals(listOf(0, 1), seen)
    }
    @Test fun resumesLengthLimitedSseWithoutLosingNotes() = runBlocking {
        val complete = """{"kind":"tab","pageNumber":1,"systems":[[[[0,2,9,"SLIDE"]]]]}"""
        val prefix = complete.substringBefore("SLIDE")
        val output = StringBuilder()
        val stages = mutableListOf<Pair<Int, ScoreStage>>()
        var calls = 0
        val converter = ScoreConverter({ config }, pause = {}) { _, body, emit ->
            val messages = Json.parseToJsonElement(body).jsonObject.getValue("messages").jsonArray
            when (++calls) {
                1 -> {
                    val frame = buildJsonObject { putJsonArray("choices") { addJsonObject {
                        putJsonObject("delta") { put("content", prefix) }
                        put("finish_reason", "length")
                    } } }
                    readScoreReply("data: $frame\n\n".reader().buffered(), "text/event-stream", emit)
                }
                else -> {
                    assertEquals(2, calls)
                    assertEquals(listOf("system", "user", "assistant", "user"),
                        messages.map { it.jsonObject.getValue("role").jsonPrimitive.content })
                    assertEquals(prefix, messages[2].jsonObject.getValue("content").jsonPrimitive.content)
                    val rest = complete.removePrefix(prefix)
                    emit(ScoreStreamDelta(ScoreStreamKind.SCORE, rest))
                    rest
                }
            }
        }
        val result = converter.convert(ScoreSource.Text("guitar tab"), 96, "C MAJOR", emptyList(),
            onStage = { page, _, stage -> stages += page to stage },
            onOutput = { page, _, delta -> if (page == 1 && delta.kind == ScoreStreamKind.SCORE) output.append(delta.text) }) as ConvertedScore.Tab
        assertEquals(complete, output.toString())
        assertEquals(2, calls)
        assertTrue(1 to ScoreStage.CONTINUE in stages)
        assertEquals(listOf(9), result.preview.score.events.flatMap { it.notes }.map { it.fret })
    }

    @Test fun completedScoreDoesNotRestartOnLocalValidationError() = runBlocking {
        for (input in listOf(source, ScoreSource.Images(1) { byteArrayOf(1) })) {
            var calls = 0
            val converter = ScoreConverter({ config }, pause = { fail("Must not retry local validation") }) { _, _, emit ->
                calls++
                val invalid = """{"kind":"tab","systems":[[[[0,7,3]]]]}"""
                emit(ScoreStreamDelta(ScoreStreamKind.SCORE, invalid))
                invalid
            }
            assertEquals(R.string.ai_issue_position, assertFailsWith<ScoreIssue> { converter.read(input) }.reason)
            assertEquals(1, calls)
        }
    }

    @Test fun completeScoreBeforeDisconnectOrOutputLimitRequiresNoContinuation() = runBlocking {
        for (failure in listOf(SocketTimeoutException(), ScoreIssue(R.string.ai_issue_disconnect),
            ScoreOutputLimit("$chordPage\nEnd of transcription."))) {
            var calls = 0
            val converter = ScoreConverter({ config }, pause = { fail("Already complete") }) { _, _, emit ->
                calls++
                emit(ScoreStreamDelta(ScoreStreamKind.SCORE, chordPage))
                throw failure
            }
            assertEquals(listOf("Am", "G7", "F"), (converter.read() as ConvertedScore.Chords).symbols)
            assertEquals(1, calls)
        }
    }

    @Test fun lateResponsesSummaryDoesNotReopenThinkingOrSkipTerminalErrors() {
        val score = """data: {"type":"response.output_text.delta","delta":${JsonPrimitive(chordPage)}}"""
        val late = """data: {"type":"response.reasoning_summary_text.delta","delta":"late"}"""
        val end = """data: {"type":"response.completed","response":{"status":"completed","output":[{"type":"reasoning","summary":[{"text":"late"}]}]}}"""
        val deltas = mutableListOf<ScoreStreamDelta>()
        fun read(terminal: String) = readScoreReply(
            "$score\n\n$late\n\n$terminal\n\n".reader().buffered(), "text/event-stream", deltas::add,
            ScoreApiProtocol.RESPONSES
        )
        assertEquals(chordPage, read(end))
        assertEquals(listOf(ScoreStreamDelta(ScoreStreamKind.SCORE, chordPage)), deltas)
        assertEquals(R.string.ai_issue_refusal, assertFailsWith<ScoreIssue> {
            read("""data: {"type":"response.refusal.delta","delta":"refused"}""")
        }.reason)
    }

    @Test fun boundedContinuationAndInterruptedStreamsCannotReturnPartialScores() = runBlocking {
        var attempts = 0
        val limited = ScoreConverter({ config }, pause = {}) { _, _, emit ->
            attempts++
            val prefix = if (attempts == 1) """{"kind":"tab","systems":[""" else "["
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, prefix))
            throw ScoreOutputLimit(prefix)
        }
        assertEquals(R.string.ai_issue_limit, assertFailsWith<ScoreOutputLimit> { limited.read() }.reason)
        assertEquals(3, attempts, "The bounded continuation loop must not restart from scratch")
        val part = """data: {"choices":[{"delta":{"content":"partial"}}]}""" + "\n\n"
        val received = mutableListOf<String>()
        val err = assertFailsWith<ScoreIssue> { readScoreReply(part.reader().buffered(), null, { received += it.text }) }
        assertEquals(R.string.ai_issue_disconnect, err.reason)
        assertEquals(listOf("partial"), received)
        val nonStream = mutableListOf<String>()
        val limit = assertFailsWith<ScoreOutputLimit> {
            readScoreReply(envelope("{", "length").reader().buffered(), "application/json", { nonStream += it.text })
        }
        assertEquals("{", limit.partial)
        assertEquals(listOf("{"), nonStream)
    }

    @Test fun acceptsFencesMetadataAndEquivalentRepresentationsWithoutInventingNotes() = runBlocking {
        val body = """{"kind":"TAB","title":"study","meter":"6/8","bpm":72,"systems":[{"measures":[{"notes":[
            {"tick":0,"string":2,"fret":9,"art":"slide"},[0,2,9,"SLIDE"],[8,3,0,null]
        ]},[],null]}]}"""
        val tab = ScoreConverter({ config }, pause = {}) { _, _, _ -> "\uFEFF```JSON\r\n$body\r\n```" }.read() as ConvertedScore.Tab
        assertEquals(24, tab.preview.score.measureTicks)
        assertEquals(3, tab.preview.score.measureCount)
        assertEquals(setOf(2), tab.preview.confirmedRestMeasures)
        assertEquals(listOf("SLIDE", "PICK"), tab.preview.score.events.flatMap { it.notes }.map { it.art })
    }

    @Test fun reportsPhaseFieldAndOriginalInputPageOnFailure() = runBlocking {
        val good = """{"kind":"tab","pageNumber":2,"meter":[4,4],"systems":[[[[0,1,0]]]]}"""
        suspend fun failure(page: String): Pair<ScoreIssue, Pair<Int, ScoreStage>> {
            var calls = 0
            var lastStage = 0 to ScoreStage.PREPARE
            val issue = assertFailsWith<ScoreIssue> {
                ScoreConverter({ config }, pause = {}) { _, _, emit ->
                    calls++
                    val response = if (calls == 1) buildJsonObject {
                        putJsonArray("pages") {
                            add(Json.parseToJsonElement(good))
                            addJsonObject { put("kind", "unreadable") }
                        }
                    }.toString() else page
                    emit(ScoreStreamDelta(ScoreStreamKind.SCORE, response))
                    response
                }.convert(ScoreSource.Images(2) { byteArrayOf(1) }, 96, "C", emptyList(),
                    onStage = { index, _, stage -> lastStage = index to stage })
            }
            assertEquals(2, calls, "Only one isolated read of the invalid batch entry")
            return issue to lastStage
        }
        val (syntax, parse) = failure("{")
        assertEquals(R.string.ai_issue_json, syntax.reason)
        assertEquals(2 to ScoreStage.PARSE, parse)
        val (field, validate) = failure("""{"kind":"tab","systems":[[[[0,2]]]]}""")
        assertEquals(listOf("systems[0][0][0]"), field.arguments.toList())
        assertEquals(2 to ScoreStage.VALIDATE, validate)
        val (position, _) = failure("""{"kind":"tab","systems":[[[],[[0,7,3]]]]}""")
        assertEquals(R.string.ai_issue_position, position.reason)
        assertEquals(listOf(2, 1, 7, 3), position.arguments.toList())
        val (conflict, _) = failure("""{"kind":"tab","systems":[[[[0,1,0],[0,1,2]]]]}""")
        assertEquals(R.string.ai_issue_collision, conflict.reason)
        val tempo = """{"kind":"tab","pageNumber":1,"meter":"3/4","systems":[[[[0,1,0]]]]}"""
        var calls = 0
        val tempoIssue = assertFailsWith<ScoreIssue> {
            ScoreConverter({ config }, pause = {}) { _, body, emit ->
                    calls++
                    val response = when (calls) {
                        1 -> buildJsonObject {
                            putJsonArray("pages") {
                                add(Json.parseToJsonElement(good))
                                add(Json.parseToJsonElement(tempo))
                            }
                        }.toString()
                        else -> if ("input image 1" in body) good else tempo
                    }
                emit(ScoreStreamDelta(ScoreStreamKind.SCORE, response))
                response
            }.convert(ScoreSource.Images(2) { byteArrayOf(1) }, 96, "C", emptyList())
        }
        assertEquals(R.string.ai_issue_meter_change, tempoIssue.reason)
        assertEquals(1, calls, "Merge conflicts are terminal and must not become a later page unreadable result")
        assertEquals(1, tempoIssue.diagnosticPage)
    }

    @Test fun endpointRequestsResponsesAndStreamsReasoningSeparatelyFromScore() {
        val responsesConfig = ScoreApiConfig("https://example.invalid/v1/responses", "test-only", "test-model", "low")
        val instructions = "Transcribe the score"
        val images = JsonArray(listOf(
            scoreImagePart(ScoreApiProtocol.RESPONSES, "data:image/jpeg;base64,AA=="),
            scoreImagePart(ScoreApiProtocol.RESPONSES, "data:image/jpeg;base64,AQ==")
        ))
        val body = ScoreConversation(responsesConfig, instructions, images).body(emptyList())
        assertEquals(true, body.getValue("stream").jsonPrimitive.boolean)
        assertFalse("messages" in body)
        assertEquals(instructions, body.getValue("instructions").jsonPrimitive.content)
        assertEquals("low", body.getValue("reasoning").jsonObject.getValue("effort").jsonPrimitive.content)
        assertEquals("auto", body.getValue("reasoning").jsonObject.getValue("summary").jsonPrimitive.content)
        val user = body.getValue("input").jsonArray.single().jsonObject
        assertEquals("user", user.getValue("role").jsonPrimitive.content)
        assertEquals(2, user.getValue("content").jsonArray.size)
        assertEquals("input_image", user.getValue("content").jsonArray.first().jsonObject.getValue("type").jsonPrimitive.content)

        val offResponses = ScoreConversation(
            ScoreApiConfig("https://example.invalid/v1/responses", "test-only", "test-model", "none"),
            instructions,
            images
        ).body(emptyList())
        assertEquals("none", offResponses.getValue("reasoning").jsonObject.getValue("effort").jsonPrimitive.content)

        val autoResponses = ScoreConversation(
            ScoreApiConfig("https://example.invalid/v1/responses", "test-only", "test-model"),
            instructions,
            images
        ).body(emptyList())
        assertFalse("effort" in autoResponses.getValue("reasoning").jsonObject)

        val offChat = ScoreConversation(
            ScoreApiConfig("https://example.invalid/v1/chat/completions", "test-only", "test-model", "none"),
            instructions,
            JsonPrimitive("score")
        ).body(emptyList())
        assertEquals("none", offChat.getValue("reasoning_effort").jsonPrimitive.content)
        val autoChat = ScoreConversation(
            ScoreApiConfig("https://example.invalid/v1/chat/completions", "test-only", "test-model"),
            instructions,
            JsonPrimitive("score")
        ).body(emptyList())
        assertFalse("reasoning_effort" in autoChat)

        val score = """{"kind":"chords","chords":["C"]}"""
        val events = mutableListOf<ScoreStreamDelta>()
        fun event(type: String, body: JsonObject) = listOf("event: $type", "data: $body", "").joinToString("\n") + "\n"
        val reasoningDelta = buildJsonObject {
            put("type", "response.reasoning_summary_text.delta")
            put("item_id", "r1")
            put("summary_index", 0)
            put("delta", "Checking the chord marks.")
        }
        val scoreDelta = buildJsonObject {
            put("type", "response.output_text.delta")
            put("delta", JsonPrimitive(score))
        }
        val complete = buildJsonObject {
            put("type", "response.completed")
            putJsonObject("response") {
                put("status", "completed")
                putJsonArray("output") {
                    addJsonObject {
                        put("type", "reasoning")
                        put("id", "r1")
                        putJsonArray("summary") {
                            addJsonObject { put("type", "summary_text"); put("text", "Checking the chord marks.") }
                        }
                    }
                    addJsonObject {
                        put("type", "message")
                        putJsonArray("content") { addJsonObject { put("type", "output_text"); put("text", score) } }
                    }
                }
            }
        }
        val sse = event("response.reasoning_summary_text.delta", reasoningDelta) +
            event("response.output_text.delta", scoreDelta) + event("response.completed", complete)
        assertEquals(score, readScoreReply(sse.reader().buffered(), "text/event-stream", events::add, ScoreApiProtocol.RESPONSES))
        assertEquals(listOf(ScoreStreamDelta(ScoreStreamKind.THOUGHT, "Checking the chord marks."),
            ScoreStreamDelta(ScoreStreamKind.SCORE, score)), events)
    }

    @Test fun completedBatchWithInvalidFirstPageStopsWithoutResendingAnyImage() = runBlocking {
        val bad = """{"kind":"chords","chords":["unknown"]}"""
        val batch = """{"pages":[$bad,$chordPage]}"""
        val requests = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val converter = ScoreConverter({ config }, pause = { delays += it }) { _, body, emit ->
            requests += body
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, batch))
            batch
        }
        val failure = assertFailsWith<ScoreIssue> {
            converter.read(ScoreSource.Images(2) { byteArrayOf(it.toByte()) })
        }
        assertEquals(1, requests.size)
        assertTrue(delays.isEmpty())
        assertEquals(1, failure.diagnosticPage)
        assertEquals(2, failure.diagnosticPageCount)
        assertEquals(R.string.ai_issue_chord, failure.reason)
    }

    @Test fun batchNetworkRetryIsNotLabeledAsFirstImage() = runBlocking {
        var calls = 0
        val retries = mutableListOf<Int>()
        val received = mutableListOf<Int>()
        val converter = ScoreConverter({ config }, pause = {}) { _, body, emit ->
            assertTrue("multiple images" in body)
            if (++calls == 1) throw SocketTimeoutException()
            val batch = """{"pages":[$chordPage,$chordPage]}"""
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, batch))
            batch
        }
        val result = converter.convert(ScoreSource.Images(2) { byteArrayOf(it.toByte()) }, 96, "C", emptyList(),
            onOutput = { page, _, _ -> received += page },
            onRetry = { page, _, _, _ -> retries += page }) as ConvertedScore.Chords
        assertEquals(2, calls)
        assertEquals(listOf(0), retries)
        assertEquals(listOf(0), received)
        assertEquals(listOf(3, 6), result.pageEnds)
    }

    @Test fun retryBackoffIsFiveThenTenTwentyFortyAndEightySeconds() = runBlocking {
        var calls = 0
        val delays = mutableListOf<Long>()
        val notices = mutableListOf<Pair<Int, Int>>()
        val converter = ScoreConverter({ config }, pause = { delays += it }) { _, body, emit ->
            val messages = Json.parseToJsonElement(body).jsonObject.getValue("messages").jsonArray
            assertEquals(source.text, messages.last().jsonObject.getValue("content").jsonPrimitive.content)
            if (++calls <= 5) throw IOException("temporary network failure")
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, chordPage))
            chordPage
        }
        val result = converter.convert(source, 100, "C MAJOR", emptyList(),
            onRetry = { _, _, attempt, seconds -> notices += attempt to seconds })
        assertTrue(result is ConvertedScore.Chords)
        assertEquals(6, calls)
        assertEquals(listOf(5_000L, 10_000L, 20_000L, 40_000L, 80_000L), delays)
        assertEquals(listOf(1 to 5, 2 to 10, 3 to 20, 4 to 40, 5 to 80), notices)
    }

    @Test fun explicitJsonNullFieldsDoNotCrashStreamOrCompleteReplies() {
        val chatWithNulls = listOf(
            """data: {"choices":null,"usage":{"total_tokens":1}}""",
            """data: {"choices":[{"delta":{"content":"{\"kind\":\"chords\",","refusal":null},"finish_reason":null}]}""",
            """data: {"choices":[{"delta":{"content":"\"chords\":[\"C\"]}"}}]}""",
            """data: {"choices":[{"delta":{},"finish_reason":"stop"}]}"""
        ).joinToString("\n\n") + "\n\n"
        assertEquals("""{"kind":"chords","chords":["C"]}""", readScoreReply(chatWithNulls.reader().buffered(), "text/event-stream", {}))

        val responsesSseWithNulls = listOf(
            "event: response.completed\n" +
                """data: {"type":"response.completed","response":{"status":"completed","output_text":null,"output":[{"type":"reasoning","id":"r1","summary":null},{"type":"message","content":[{"type":"output_text","text":"{\"kind\":\"chords\",\"chords\":[\"G\"]}"}]}]}}"""
        ).joinToString("\n\n") + "\n\n"
        assertEquals(
            """{"kind":"chords","chords":["G"]}""",
            readScoreReply(responsesSseWithNulls.reader().buffered(), "text/event-stream", {}, ScoreApiProtocol.RESPONSES)
        )

        val completeResponsesWithNullSummary = """{"status":"completed","output_text":"{\"kind\":\"chords\",\"chords\":[\"Am\"]}","output":[{"type":"reasoning","summary":null},{"type":"message","content":null}]}"""
        assertEquals(
            """{"kind":"chords","chords":["Am"]}""",
            readScoreReply(completeResponsesWithNullSummary.reader().buffered(), "application/json", {}, ScoreApiProtocol.RESPONSES)
        )
    }

    @Test fun emptyBatchDoesNotRestartAtPageOne() = runBlocking {
        val emptyPage1 = """{"kind":"tab","pageNumber":1,"systems":[[{"notes":[]}]]}"""
        val emptyPage2 = """{"kind":"tab","pageNumber":2,"systems":[[{"notes":[]}]]}"""
        var calls = 0
        val converter = ScoreConverter({ config }, pause = {}) { _, _, emit ->
            calls++
            val reply = """{"pages":[$emptyPage1,$emptyPage2]}"""
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, reply))
            reply
        }
        val issue = assertFailsWith<ScoreIssue> {
            converter.read(ScoreSource.Images(2) { byteArrayOf(it.toByte()) })
        }
        assertEquals(1, calls)
        assertEquals(R.string.ai_issue_no_notes, issue.reason)
    }
}
