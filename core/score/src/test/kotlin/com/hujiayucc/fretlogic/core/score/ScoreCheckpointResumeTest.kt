package com.hujiayucc.fretlogic.core.score

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ScoreCheckpointResumeTest {
    @Test fun personalPlansKeepPartialJsonAcrossRestartsAndIsolateCredentials() = runBlocking {
        for (provider in ScorePlan.entries) {
            val key = "tester." + "a".repeat(32)
            val config = provider.config(key, "vision")
            val path = if (provider.protocol == ScoreApiConfig.PROTOCOL_ANTHROPIC) "/messages" else "/chat/completions"
            assertEquals(provider.base + path, config.endpoint().toString())
            assertEquals(provider.modelsBase + "/models", scoreModelsEndpoint(provider.modelsBase, config.apiProtocol).toString())
            assertFalse(config.backgroundModeAvailable())
            assertFailsWith<IllegalArgumentException> { provider.config("", "m").endpoint() }
            assertFailsWith<IllegalArgumentException> {
                ScoreApiConfig("https://other.example", "first", "m",
                    apiProtocol = config.apiProtocol, plan = provider).endpoint()
            }
            val prefix = """{"kind":"chords","chords":["C","""
            val store = MemoryScoreCheckpointStore()
            var calls = 0
            fun converter(current: ScoreApiConfig) = ScoreConverter({ current },
                pause = { throw kotlinx.coroutines.CancellationException() }, checkpointStore = store,
                request = { sent, body, emit ->
                    assertEquals(provider, sent.plan)
                    assertFalse("background" in Json.parseToJsonElement(body).jsonObject)
                    val fragment = if (++calls == 1) prefix else {
                        assertTrue("Continue the truncated JSON" in body)
                        """"G"]}"""
                    }
                    emit(ScoreStreamDelta(ScoreStreamKind.SCORE, fragment))
                    throw IOException()
                })
            assertFailsWith<kotlinx.coroutines.CancellationException> {
                converter(config).convert(ScoreSource.Text("test"), 96, "C", emptyList())
            }
            val draft = store.list().single()
            assertEquals(prefix, draft.partialResponse)
            assertFalse(converter(provider.config(key + "b", "vision")).canResume(draft))
            assertFalse(converter(ScoreApiConfig(provider.base, key, "vision", apiProtocol = config.apiProtocol)).canResume(draft))
            val result = converter(config).resumeConversion(draft.id) as ConvertedScore.Chords
            assertEquals(listOf("C", "G"), result.symbols)
            assertEquals(2, calls)
            assertTrue(store.list().isEmpty())
        }
    }

    @Test fun routerCallbackRequiresUniqueCodeAndCorrectPath() {
        assertEquals("a+b", openRouterCallback("/openrouter/nonce?code=a%2Bb", "nonce"))
        assertEquals(null, openRouterCallback("/openrouter/other?code=secret", "nonce"))
        assertFailsWith<IllegalArgumentException> { openRouterCallback("/openrouter/n?code=a&code=b", "n") }
        assertFailsWith<IllegalArgumentException> { openRouterCallback("/openrouter/n?error=denied", "n") }
    }

    @Test
    fun localRecoveryReplacesPreviewAndHandlesExactReplayForEveryProtocol() = runBlocking {
        val prefix = """{"kind":"chords","chords":["C","""
        val full = prefix + """"G7"]}"""
        for (protocol in listOf(ScoreApiConfig.PROTOCOL_OPENAI_CHAT, ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES,
            ScoreApiConfig.PROTOCOL_ANTHROPIC, ScoreApiConfig.PROTOCOL_GEMINI)) {
            val config = ScoreApiConfig("https://relay.example/v1", "k", "m", apiProtocol = protocol,
                backgroundModeEnabled = true)
            val store = MemoryScoreCheckpointStore()
            var calls = 0
            var preview = ""
            val converter = ScoreConverter({ config }, pause = {}, checkpointStore = store, request = { _, body, emit ->
                assertFalse("background" in Json.parseToJsonElement(body).jsonObject)
                if (++calls == 1) {
                    emit(ScoreStreamDelta(ScoreStreamKind.THOUGHT, "private"))
                    emit(ScoreStreamDelta(ScoreStreamKind.SCORE, prefix))
                    throw SocketTimeoutException()
                }
                assertTrue("Continue the truncated JSON" in body)
                assertEquals(prefix, store.list().single().partialResponse)
                emit(ScoreStreamDelta(ScoreStreamKind.SCORE, full))
                full
            })
            val result = converter.convert(ScoreSource.Text("input"), 96, "C", emptyList(), onOutput = { _, _, delta ->
                if (delta.replacePage) preview = ""
                if (delta.kind == ScoreStreamKind.SCORE) preview += delta.text
            }) as ConvertedScore.Chords
            assertEquals(listOf("C", "G7"), result.symbols)
            assertEquals(full, preview)
            assertEquals(2, calls)
            assertTrue(store.list().isEmpty())
        }
    }

    @Test
    fun repeatedDisconnectsRetainLatestPrefixAndCompleteReplyNeedsNoExtraRequest() = runBlocking {
        val config = ScoreApiConfig("https://api.openai.com/v1/responses", "k", "m")
        val store = MemoryScoreCheckpointStore()
        val fragments = listOf("""{"kind":"chords",""", """"chords":["C",""", """"G7"]}""")
        var calls = 0
        val converter = ScoreConverter({ config }, pause = {}, checkpointStore = store, request = { _, body, emit ->
            assertFalse("background" in Json.parseToJsonElement(body).jsonObject)
            assertEquals(fragments.take(calls).joinToString(""), store.list().single().partialResponse)
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, fragments[calls++]))
            throw SocketTimeoutException()
        })
        val result = converter.convert(ScoreSource.Text("input"), 96, "C", emptyList()) as ConvertedScore.Chords
        assertEquals(listOf("C", "G7"), result.symbols)
        assertEquals(3, calls)
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun interruptedBatchKeepsOuterObjectAndRollsBackInvalidSuffix() = runBlocking {
        val config = ScoreApiConfig("https://relay.example/v1", "k", "m")
        val store = MemoryScoreCheckpointStore()
        val prefix = """{"pages":[{"kind":"tab","pageNumber":1,"systems":[[[[0,1,3]]]]},"""
        val suffix = """{"kind":"tab","pageNumber":2,"systems":[[[[0,1,5]]]]}]}"""
        var calls = 0
        var valid = false
        val converter = ScoreConverter({ config }, pause = {}, checkpointStore = store, request = { _, body, emit ->
            assertTrue("multiple images" in body)
            if (++calls == 1) {
                emit(ScoreStreamDelta(ScoreStreamKind.SCORE, prefix))
                throw ScoreIssue(R.string.ai_issue_disconnect)
            }
            assertTrue("Continue the truncated JSON" in body)
            val text = if (valid) suffix else "not-json"
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, text))
            text
        })
        val images = ScoreSource.Images.prepared(2) { PreparedScoreImage(byteArrayOf(1, 2, 3)) }
        assertFailsWith<ScoreIssue> { converter.convert(images, 96, "C", emptyList()) }
        assertEquals(2, calls, "Invalid suffix must not trigger another paid request")
        val saved = store.list().single()
        assertEquals("transcribe:batch", saved.activeRequestKey)
        assertEquals(prefix, saved.partialResponse)
        valid = true
        assertTrue(converter.resumeConversion(saved.id) is ConvertedScore.Tab)
        assertEquals(3, calls)
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun expiredOfficialCursorFallsBackToSavedTextWithoutRetryingAuthFailures() = runBlocking {
        val config = ScoreApiConfig("https://api.openai.com/v1/responses", "k", "m", backgroundModeEnabled = true)
        val store = MemoryScoreCheckpointStore()
        val prefix = """{"kind":"chords","chords":["C","""
        var calls = 0
        val converter = ScoreConverter({ config }, pause = {}, checkpointStore = store,
            resumableRequest = { _, body, options, _, save ->
                when (++calls) {
                    1 -> {
                        save(ScoreStreamDelta(ScoreStreamKind.METADATA, "", "resp_1", 2L, prefix))
                        throw SocketTimeoutException()
                    }
                    2, 3 -> {
                        assertEquals(ScoreResponseCursor("resp_1", 2L), options.resumeAfter)
                        throw ScoreHttpException(if (calls == 2) 401 else 410)
                    }
                    else -> {
                        assertEquals(null, options.resumeAfter)
                        assertTrue("Continue the truncated JSON" in body)
                        """"G7"]}"""
                    }
                }
            })
        assertEquals(401, assertFailsWith<ScoreHttpException> {
            converter.convert(ScoreSource.Text("input"), 96, "C", emptyList())
        }.status)
        assertEquals(2, calls)
        val result = converter.resumeConversion(store.list().single().id) as ConvertedScore.Chords
        assertEquals(listOf("C", "G7"), result.symbols)
        assertEquals(4, calls)
    }

    @Test
    fun interruptedTwoPageTranscriptionResumesOnlyTheIncompletePageAfterRestartAndKeyRotation() = runBlocking {
        val store = MemoryScoreCheckpointStore()
        val oldConfig = ScoreApiConfig("https://example.invalid/v1", "old-test-key", "vision", apiProtocol = ScoreApiConfig.PROTOCOL_OPENAI_CHAT)
        val newConfig = oldConfig.copyForTestKey("rotated-test-key")
        val firstJpeg = byteArrayOf(1, 2, 3, 4)
        val secondJpeg = byteArrayOf(5, 6, 7, 8)
        val pageOne = """{"kind":"tab","pageNumber":1,"systems":[[[[0,1,3]]]]}"""
        val unreadablePageTwo = """{"kind":"unreadable","reason":"temporary batch misread"}"""
        val batch = """{"pages":[$pageOne,$unreadablePageTwo]}"""
        val suffix = "5]]]]}"
        val prefix = """{"kind":"tab","pageNumber":2,"systems":[[[[0,1,"""
        var batchRequests = 0
        var pageTwoRequests = 0
        var allowRecovery = false
        var continuationPromptObserved = false
        var pageTwoImageObserved = false

        val firstConverter = ScoreConverter(
            configuration = { oldConfig },
            pause = {},
            request = { _, body, emit ->
                val request = Json.parseToJsonElement(body).jsonObject
                val messages = request.getValue("messages").jsonArray
                val instructions = messages.first().jsonObject.getValue("content").jsonPrimitive.content
                if ("multiple images" in instructions) {
                    batchRequests++
                    val content = messages.first { message ->
                        message.jsonObject["role"]?.jsonPrimitive?.content == "user" &&
                            message.jsonObject["content"] is kotlinx.serialization.json.JsonArray
                    }.jsonObject.getValue("content").jsonArray
                    assertEquals(2, content.size)
                    assertEquals(firstJpeg.toList(), Base64.getDecoder().decode(
                        content[0].jsonObject.getValue("image_url").jsonObject
                            .getValue("url").jsonPrimitive.content.substringAfter(",")
                    ).toList())
                    batch
                } else {
                    pageTwoRequests++
                    val image = messages.first { message ->
                        message.jsonObject["role"]?.jsonPrimitive?.content == "user" &&
                            message.jsonObject["content"] is kotlinx.serialization.json.JsonArray
                    }.jsonObject.getValue("content").jsonArray.single().jsonObject
                        .getValue("image_url").jsonObject.getValue("url").jsonPrimitive.content
                    pageTwoImageObserved = Base64.getDecoder().decode(image.substringAfter(",")).contentEquals(secondJpeg)
                    if (!allowRecovery) {
                        if (pageTwoRequests == 1) emit(ScoreStreamDelta(ScoreStreamKind.SCORE, prefix))
                        throw SocketTimeoutException("simulated disconnect during page 2")
                    }
                    val messages = request.getValue("messages").jsonArray
                    continuationPromptObserved = messages.any { message ->
                        val turn = message.jsonObject
                        turn["role"]?.jsonPrimitive?.content == "assistant" &&
                            turn["content"]?.jsonPrimitive?.content == prefix
                    }
                    suffix
                }
            },
            checkpointStore = store
        )
        val source = ScoreSource.Images.prepared(2) { index ->
            PreparedScoreImage(if (index == 0) firstJpeg else secondJpeg)
        }

        assertFailsWith<SocketTimeoutException> {
            firstConverter.convert(source, 96, "C", emptyList())
        }
        assertEquals(1, batchRequests)
        val saved = store.list().single()
        assertEquals(ScoreCheckpointOperation.TRANSCRIBE, saved.operation)
        assertTrue(saved.completedPageJson[0].isNotBlank(), "The first page must be committed before page 2 disconnects")
        assertEquals("transcribe:page:2", saved.activeRequestKey)
        assertEquals(prefix, saved.partialResponse)
        assertEquals(listOf(firstJpeg, secondJpeg).map { it.toList() },
            store.loadImageAssets(saved.id, 2)!!.map { it.toList() })
        assertFalse(saved.toString().contains("old-test-key"))

        // A new converter represents a fresh app process. The only changed setting is the key.
        allowRecovery = true
        val restartedConverter = ScoreConverter(
            configuration = { newConfig },
            pause = {},
            request = { _, body, _ ->
                val request = Json.parseToJsonElement(body).jsonObject
                val messages = request.getValue("messages").jsonArray
                val instructions = messages.first().jsonObject.getValue("content").jsonPrimitive.content
                assertFalse("multiple images" in instructions,
                    "Resume must not resend the batch request")
                continuationPromptObserved = messages.any { message ->
                    val turn = message.jsonObject
                    turn["role"]?.jsonPrimitive?.content == "assistant" &&
                        turn["content"]?.jsonPrimitive?.content == prefix
                }
                val imageMessage = messages.first { message ->
                    message.jsonObject["role"]?.jsonPrimitive?.content == "user" &&
                        message.jsonObject["content"] is kotlinx.serialization.json.JsonArray
                }.jsonObject
                val content = imageMessage.getValue("content").jsonArray
                pageTwoImageObserved = Base64.getDecoder().decode(
                    content.single().jsonObject.getValue("image_url").jsonObject.getValue("url")
                        .jsonPrimitive.content.substringAfter(",")
                ).contentEquals(secondJpeg)
                suffix
            },
            checkpointStore = store
        )
        val result = restartedConverter.resumeConversion(saved.id) as ConvertedScore.Tab

        assertEquals(1, batchRequests)
        assertTrue(continuationPromptObserved, "The saved prefix must be included as the assistant turn")
        assertTrue(pageTwoImageObserved, "The restored request must use the encrypted page-2 JPEG snapshot")
        assertEquals(listOf(3, 5), result.preview.score.events.flatMap { it.notes }.map { it.fret })
        assertTrue(store.list().isEmpty(), "Successful import clears its checkpoint and image assets")
    }

    @Test
    fun responsesStreamExposesSequenceCursorWithoutPollutingVisibleDeltas() {
        val full = """{"kind":"chords","chords":["C"]}"""
        val frames = listOf(
            "data: {\"type\":\"response.created\",\"sequence_number\":4,\"response\":{\"id\":\"resp_demo\",\"status\":\"in_progress\"}}\n\n",
            "data: {\"type\":\"response.output_text.delta\",\"sequence_number\":5,\"response_id\":\"resp_demo\",\"delta\":${kotlinx.serialization.json.JsonPrimitive(full)}}\n\n",
            "data: {\"type\":\"response.completed\",\"sequence_number\":6,\"response\":{\"id\":\"resp_demo\",\"status\":\"completed\"}}\n\n"
        ).joinToString("")
        val visible = mutableListOf<ScoreStreamDelta>()
        val committed = mutableListOf<ScoreStreamDelta>()
        val parsed = readScoreReply(
            frames.reader().buffered(),
            "text/event-stream",
            visible::add,
            ScoreApiProtocol.RESPONSES,
            onCheckpoint = committed::add
        )
        assertEquals(full, parsed)
        assertTrue(visible.all { it.kind != ScoreStreamKind.METADATA })
        val textEvent = committed.single { it.rawScoreText == full }
        assertEquals("resp_demo", textEvent.responseId)
        assertEquals(5L, textEvent.sequenceNumber)
        assertEquals(6L, committed.last().sequenceNumber)
    }

    @Test
    fun backgroundModeAddsTheFlagOnlyForOfficialResponsesAndResumeUsesStartingAfter() = runBlocking {
        val enabled = ScoreApiConfig(
            "https://api.openai.com/v1/responses", "test-key", "model",
            apiProtocol = ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES,
            backgroundModeEnabled = true
        )
        assertTrue(enabled.backgroundModeAvailable())
        assertTrue(ScoreConversation(enabled, "instructions", kotlinx.serialization.json.JsonPrimitive("prompt"))
            .body(emptyList()).getValue("background").jsonPrimitive.boolean)

        val relay = ScoreApiConfig(
            "https://relay.example/v1/responses", "test-key", "model",
            apiProtocol = ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES,
            backgroundModeEnabled = true
        )
        assertFalse(relay.backgroundModeAvailable())
        assertFalse("background" in ScoreConversation(relay, "instructions", kotlinx.serialization.json.JsonPrimitive("prompt"))
            .body(emptyList()))

        val cursor = ScoreResponseCursor("resp_demo", 7)
        val uri = scoreResponsesResumeUri(enabled, cursor)
        assertEquals("api.openai.com", uri.host)
        assertEquals("/v1/responses/resp_demo", uri.path)
        assertEquals("stream=true&starting_after=7", uri.rawQuery)

        val response = "data: {\"type\":\"response.output_text.delta\",\"sequence_number\":8,\"response_id\":\"resp_demo\",\"delta\":\"suffix\"}\n\n" +
            "data: {\"type\":\"response.completed\",\"sequence_number\":9,\"response\":{\"id\":\"resp_demo\",\"status\":\"completed\"}}\n\n"
        var actualUrl: URL? = null
        lateinit var connection: FakeScoreHttpConnection
        val suffix = postScoreRequest(
            enabled,
            "ignored-body-on-resume",
            {},
            ScoreRequestOptions(resumeAfter = cursor),
            openResume = { resumeUri ->
                actualUrl = resumeUri.toURL()
                FakeScoreHttpConnection(actualUrl!!, response)
                    .also { connection = it }
            },
            open = { error("Resume must use its response URL") }
        )
        assertEquals("suffix", suffix)
        assertEquals("GET", connection.requestMethod)
        assertEquals("/v1/responses/resp_demo?stream=true&starting_after=7", actualUrl!!.file)
    }

    private fun ScoreApiConfig.copyForTestKey(key: String) = ScoreApiConfig(
        baseUrl, key, model, effort, apiProtocol, backgroundModeEnabled
    )

    private class MemoryScoreCheckpointStore : ScoreCheckpointStore {
        private val checkpoints = linkedMapOf<String, ScoreCheckpoint>()
        private val assets = mutableMapOf<String, List<ByteArray>>()

        override fun list(nowEpochMs: Long): List<ScoreCheckpoint> {
            val expired = checkpoints.values.filter { isScoreCheckpointExpired(it, nowEpochMs) }
            expired.forEach { delete(it.id) }
            return checkpoints.values.sortedByDescending { it.updatedAtEpochMs }
        }

        override fun load(id: String, nowEpochMs: Long): ScoreCheckpoint? {
            val checkpoint = checkpoints[id] ?: return null
            if (isScoreCheckpointExpired(checkpoint, nowEpochMs)) {
                delete(id)
                return null
            }
            return checkpoint
        }

        override fun save(checkpoint: ScoreCheckpoint) {
            checkpoints[checkpoint.id] = checkpoint
        }

        override fun saveImageAssets(id: String, images: List<ByteArray>) {
            assets[id] = images.map(ByteArray::copyOf)
        }

        override fun loadImageAssets(id: String, expectedCount: Int): List<ByteArray>? =
            assets[id]?.takeIf { it.size == expectedCount }?.map(ByteArray::copyOf)

        override fun delete(id: String) {
            checkpoints.remove(id)
            assets.remove(id)
        }

        override fun clear() {
            checkpoints.clear()
            assets.clear()
        }
    }

    private class FakeScoreHttpConnection(url: URL, private val response: String) : HttpURLConnection(url) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode() = 200
        override fun getContentType() = "text/event-stream"
        override fun getInputStream() = ByteArrayInputStream(response.encodeToByteArray())
    }

    @Test fun repairResumesWithOnlyTheRemainingReferenceImage() = runBlocking {
        val store = MemoryScoreCheckpointStore()
        val config = ScoreApiConfig("https://relay.example/v1", "k", "m")
        var calls = 0
        val converter = ScoreConverter({ config }, pause = {}, checkpointStore = store, request = { _, body, _ ->
            calls++
            assertEquals(calls == 1, "AQID" in body)
            assertEquals(calls > 1, "BAUG" in body)
            if (calls == 2) """{"repairs":[{"index":1,"chords":["Am"]}]}""" else """{"repairs":[]}"""
        })
        val draft = ConvertedScore.Chords(listOf("C","G"), listOf(1,2))
        assertFailsWith<ScoreIssue> {
            converter.repair(draft, emptyList(), referenceImages = ScoreSource.Images(2) {
                if (it == 0) byteArrayOf(1,2,3) else byteArrayOf(4,5,6)
            })
        }
        assertEquals(2, calls)
        val saved = store.list().single()
        assertEquals(2, saved.imageAssetCount)
        converter.resumeRepair(saved.id)
        assertEquals(3, calls)
        assertTrue(store.list().isEmpty())
    }

    @Test fun segmentedBatchRestoresTheBoundaryAndNeverSendsEarlierImages() = runBlocking {
        val store = MemoryScoreCheckpointStore()
        val config = ScoreApiConfig("https://relay.example/v1", "k", "m")
        val first = """{"kind":"tablature","measureCount":1,"events":[{"measure":1,"startTick":0,"notes":[{"stringNumber":1,"fret":1}]}]}"""
        val second = first.replace("Count\":1", "Count\":2")
        val prefix = """{"pages":[$first,${second.dropLast(2)},{"measure":"""
        var calls = 0
        fun converter() = ScoreConverter({ config }, pause = {}, checkpointStore = store, request = { _, body, emit ->
            when (++calls) {
                1 -> {
                    emit(ScoreStreamDelta(ScoreStreamKind.SCORE, prefix))
                    throw ScoreOutputLimit(prefix)
                }
                2 -> {
                    assertTrue("BAUG" in body && "AQID" !in body && "BwgJ" !in body)
                    throw kotlinx.coroutines.CancellationException()
                }
                3 -> {
                    assertTrue("BAUG" in body && "AQID" !in body && "BwgJ" !in body)
                    assertTrue("from local measure 1 through 2" in body)
                    second.replace("measure\":1", "measure\":2")
                }
                4 -> {
                    assertTrue("BwgJ" in body && "AQID" !in body && "BAUG" !in body)
                    first
                }
                else -> error("unexpected repeated image")
            }
        })
        val images = ScoreSource.Images(3) { index -> ByteArray(3) { (index * 3 + it + 1).toByte() } }
        assertFailsWith<kotlinx.coroutines.CancellationException> { converter().convert(images, 96, "C", emptyList()) }
        val saved = store.list().single()
        assertEquals(1, saved.segmentPages.size)
        assertEquals(2, saved.activePage)
        assertNotNull(saved.segmentPage)
        assertTrue(saved.partialResponse.isEmpty())
        val result = converter().resumeConversion(saved.id) as ConvertedScore.Tab
        assertEquals(listOf(1, 3, 4), result.preview.pageEndMeasures)
        assertEquals(listOf(1, 2, 3, 4), result.preview.score.events.map { it.measure })
        assertTrue(store.list().isEmpty())
    }

    @Test fun subscriptionDoesNotUseBackgroundOrResumeUnderAnotherAccount() = runBlocking {
        fun plan(id: String?) = ScoreApiConfig(ScoreApiConfig.CHATGPT_BASE, "", "m",
            apiProtocol = ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES, backgroundModeEnabled = id != null,
            chatGptClientId = id)
        var active = plan("one")
        assertFalse(active.backgroundModeAvailable())
        val store = MemoryScoreCheckpointStore()
        var calls = 0
        val converter = ScoreConverter({ active }, pause = { throw kotlinx.coroutines.CancellationException() },
            checkpointStore = store, request = { _, body, emit ->
                val json = Json.parseToJsonElement(body).jsonObject
                assertFalse("background" in json || "previous_response_id" in json)
                assertTrue(json.getValue("stream").jsonPrimitive.boolean)
                assertFalse(json.getValue("store").jsonPrimitive.boolean)
                if (++calls == 1) {
                    emit(ScoreStreamDelta(ScoreStreamKind.SCORE, """{"kind":"chords","chords":["C","""))
                    throw IOException()
                }
                assertTrue("Continue the truncated JSON" in body)
                """"G"]}"""
            })
        assertFailsWith<kotlinx.coroutines.CancellationException> {
            converter.convert(ScoreSource.Text("test"), 96, "C", emptyList())
        }
        val saved = store.list().single()
        for (id in listOf("two", null)) {
            active = plan(id)
            assertFalse(converter.canResume(saved))
            assertFailsWith<ScoreCheckpointConfigurationChanged> { converter.resumeConversion(saved.id) }
        }
        active = plan("one")
        assertEquals(listOf("C", "G"), (converter.resumeConversion(saved.id) as ConvertedScore.Chords).symbols)
        assertEquals(2, calls)
    }

    @Test fun subscriptionDisconnectAfterJsonKeepsLocalDraftWithoutBillingAgain() = runBlocking {
        val config = ScoreApiConfig(ScoreApiConfig.CHATGPT_BASE, "", "m",
            apiProtocol = ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES, chatGptClientId = "one")
        val store = MemoryScoreCheckpointStore()
        var calls = 0
        val draft = """{"kind":"chords","chords":["C"]}"""
        val converter = ScoreConverter({ config }, pause = { error("must not retry") },
            checkpointStore = store, request = { _, _, emit ->
                calls++
                emit(ScoreStreamDelta(ScoreStreamKind.SCORE, draft))
                throw IOException()
            })
        assertEquals(R.string.ai_issue_plan_unconfirmed, assertFailsWith<ScoreIssue> {
            converter.convert(ScoreSource.Text("test"), 96, "C", emptyList())
        }.reason)
        val saved = store.list().single()
        assertEquals(draft, saved.partialResponse)
        assertEquals(listOf("C"), (converter.resumeConversion(saved.id) as ConvertedScore.Chords).symbols)
        assertEquals(1, calls)
    }
}
