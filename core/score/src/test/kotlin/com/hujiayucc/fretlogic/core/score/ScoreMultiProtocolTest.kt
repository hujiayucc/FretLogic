package com.hujiayucc.fretlogic.core.score

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.Test
import java.io.DataInputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import kotlin.test.*

class ScoreMultiProtocolTest {

    @Test
    fun endpointAndModelUrlResolutionAcrossProvidersAndRelays() {
        // Non-/v1 OpenAI-compatible domestic providers
        assertEquals(
            "https://open.bigmodel.cn/api/paas/v4/chat/completions",
            ScoreApiConfig("https://open.bigmodel.cn/api/paas/v4", "k", "glm-4.6v").endpoint().toString()
        )
        assertEquals(
            "https://open.bigmodel.cn/api/paas/v4/models",
            scoreModelsEndpoint("https://open.bigmodel.cn/api/paas/v4").toString()
        )
        assertEquals(
            "https://ark.cn-beijing.volces.com/api/v3/chat/completions",
            ScoreApiConfig("https://ark.cn-beijing.volces.com/api/v3", "k", "doubao").endpoint().toString()
        )
        assertEquals(
            "https://ark.cn-beijing.volces.com/api/v3/models",
            scoreModelsEndpoint("https://ark.cn-beijing.volces.com/api/v3").toString()
        )
        assertEquals(
            "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions",
            ScoreApiConfig("https://dashscope.aliyuncs.com/compatible-mode/v1", "k", "qwen-vl-max").endpoint().toString()
        )
        // Gemini's OpenAI-compatible path stays on CHAT_COMPLETIONS in Auto mode
        val geminiOpenAi = ScoreApiConfig("https://generativelanguage.googleapis.com/v1beta/openai", "k", "gemini-2.5-flash")
        assertEquals(ScoreApiProtocol.CHAT_COMPLETIONS, geminiOpenAi.resolvedProtocol())
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            geminiOpenAi.endpoint().toString()
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/models",
            scoreModelsEndpoint("https://generativelanguage.googleapis.com/v1beta/openai").toString()
        )

        // Anthropic official and relays
        val claudeOfficial = ScoreApiConfig("https://api.anthropic.com", "k", "claude-sonnet-4-5")
        assertEquals(ScoreApiProtocol.ANTHROPIC_MESSAGES, claudeOfficial.resolvedProtocol())
        assertEquals("https://api.anthropic.com/v1/messages", claudeOfficial.endpoint().toString())
        assertEquals("https://api.anthropic.com/v1/models", scoreModelsEndpoint("https://api.anthropic.com").toString())

        val claudeRelayAuto = ScoreApiConfig("https://relay.example.com/proxy/v1/messages", "k", "claude-sonnet-4-5")
        assertEquals(ScoreApiProtocol.ANTHROPIC_MESSAGES, claudeRelayAuto.resolvedProtocol())
        assertEquals("https://relay.example.com/proxy/v1/messages", claudeRelayAuto.endpoint().toString())
        assertEquals("https://relay.example.com/proxy/v1/models", scoreModelsEndpoint("https://relay.example.com/proxy/v1/messages").toString())

        val claudeRelayExplicit = ScoreApiConfig(
            "https://api.deepseek.com/anthropic",
            "k",
            "deepseek-chat",
            apiProtocol = ScoreApiConfig.PROTOCOL_ANTHROPIC
        )
        assertEquals("https://api.deepseek.com/anthropic/v1/messages", claudeRelayExplicit.endpoint().toString())
        assertEquals(
            "https://api.deepseek.com/anthropic/v1/models",
            scoreModelsEndpoint("https://api.deepseek.com/anthropic", ScoreApiConfig.PROTOCOL_ANTHROPIC).toString()
        )

        // Gemini native official and relays
        val geminiOfficial = ScoreApiConfig("https://generativelanguage.googleapis.com", "k", "gemini-2.5-flash")
        assertEquals(ScoreApiProtocol.GEMINI_NATIVE, geminiOfficial.resolvedProtocol())
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse",
            geminiOfficial.endpoint().toString()
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models",
            scoreModelsEndpoint("https://generativelanguage.googleapis.com").toString()
        )
        val geminiPrefixedModel = ScoreApiConfig("https://generativelanguage.googleapis.com/v1beta", "k", "models/gemini-2.5-pro")
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-pro:streamGenerateContent?alt=sse",
            geminiPrefixedModel.endpoint().toString()
        )
        val geminiRelay = ScoreApiConfig(
            "https://relay.example.com/gemini",
            "k",
            "gemini-2.5-flash",
            apiProtocol = ScoreApiConfig.PROTOCOL_GEMINI
        )
        assertEquals(
            "https://relay.example.com/gemini/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse",
            geminiRelay.endpoint().toString()
        )
        assertEquals(
            "https://relay.example.com/gemini/v1beta/models",
            scoreModelsEndpoint("https://relay.example.com/gemini", ScoreApiConfig.PROTOCOL_GEMINI).toString()
        )
        val geminiDirectGenerate = ScoreApiConfig(
            "https://relay.example.com/v1beta/models/gemini-2.5-flash:generateContent",
            "k",
            "gemini-2.5-flash"
        )
        assertEquals(ScoreApiProtocol.GEMINI_NATIVE, geminiDirectGenerate.resolvedProtocol())
        assertEquals(
            "https://relay.example.com/v1beta/models/gemini-2.5-flash:generateContent",
            geminiDirectGenerate.endpoint().toString()
        )

        // Explicit protocol override rewrites terminal OpenAI paths cleanly
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            ScoreApiConfig("https://api.openai.com/v1/responses", "k", "gpt-4o", apiProtocol = ScoreApiConfig.PROTOCOL_OPENAI_CHAT)
                .endpoint().toString()
        )
        assertEquals(
            "https://api.openai.com/v1/responses",
            ScoreApiConfig("https://api.openai.com/v1/chat/completions", "k", "gpt-4o", apiProtocol = ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES)
                .endpoint().toString()
        )

        // Gemini native rejects path traversal / query injection in model ID
        listOf("../secret", "a/b", "gemini?key=1", "gemini#frag").forEach { badModel ->
            assertFails {
                ScoreApiConfig("https://generativelanguage.googleapis.com", "k", badModel, apiProtocol = ScoreApiConfig.PROTOCOL_GEMINI).endpoint()
            }
        }

        // Every bundled preset produces valid endpoints and model-list URLs
        ScoreApiConfig.presets.forEach { preset ->
            val cfg = ScoreApiConfig(preset.baseUrl, "k", preset.suggestedModel, apiProtocol = preset.apiProtocol)
            assertTrue(cfg.endpoint().toString().startsWith("http"))
            assertTrue(scoreModelsEndpoint(preset.baseUrl, preset.apiProtocol).toString().startsWith("http"))
        }
    }

    @Test
    fun legacyConfigJsonDeserializesWithoutApiProtocolField() {
        val legacyJson = """{"baseUrl":"https://example.invalid/v1","apiKey":"secret","model":"gpt-4o","effort":"low"}"""
        val decoded = Json.decodeFromString<ScoreApiConfig>(legacyJson)
        assertEquals(ScoreApiConfig.PROTOCOL_AUTO, decoded.apiProtocol)
        assertEquals(ScoreApiProtocol.CHAT_COMPLETIONS, decoded.resolvedProtocol())

        val modern = ScoreApiConfig("https://relay.example.com", "secret", "claude-sonnet-4-5", "medium", ScoreApiConfig.PROTOCOL_ANTHROPIC)
        val roundTripped = Json.decodeFromString<ScoreApiConfig>(Json.encodeToString(modern))
        assertEquals(ScoreApiConfig.PROTOCOL_ANTHROPIC, roundTripped.apiProtocol)
        assertEquals(ScoreApiProtocol.ANTHROPIC_MESSAGES, roundTripped.resolvedProtocol())
    }

    @Test
    fun anthropicRequestsStreamsThoughtsAndHandlesContinuationAndErrors() = runBlocking {
        val score = """{"kind":"chords","chords":["C","G","Am"]}"""
        val claudeConfig = ScoreApiConfig(
            "https://api.anthropic.com",
            "anthropic-secret",
            "claude-sonnet-4-5",
            "medium",
            ScoreApiConfig.PROTOCOL_ANTHROPIC
        )
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            val received = async(Dispatchers.IO) {
                server.accept().use { socket ->
                    socket.soTimeout = 5_000
                    val input = DataInputStream(socket.getInputStream().buffered())
                    val requestLine = input.readAsciiLine()
                    val headers = generateSequence { input.readAsciiLine()?.takeIf(String::isNotEmpty) }
                        .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                    val bodyBytes = ByteArray(headers.getValue("content-length").toInt())
                    input.readFully(bodyBytes)
                    val sse = listOf(
                        """event: message_start\ndata: {"type":"message_start","message":{"id":"msg_1"}}""",
                        """event: content_block_delta\ndata: {"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"Reading chords."}}""",
                        """event: content_block_delta\ndata: {"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":${JsonPrimitive(score.take(15))}}}""",
                        """event: content_block_delta\ndata: {"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":${JsonPrimitive(score.drop(15))}}}""",
                        """event: message_delta\ndata: {"type":"message_delta","delta":{"stop_reason":"end_turn"}}""",
                        """event: message_stop\ndata: {"type":"message_stop"}"""
                    ).joinToString("\n\n") { it.replace("\\n", "\n") } + "\n\n"
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream; charset=utf-8\r\nConnection: close\r\n\r\n".encodeToByteArray())
                        write(sse.encodeToByteArray())
                        flush()
                    }
                    Triple(requestLine, headers, bodyBytes.decodeToString())
                }
            }
            val deltas = mutableListOf<ScoreStreamDelta>()
            val converter = ScoreConverter({ claudeConfig }, pause = {}) { settings, body, emit ->
                postScoreRequest(settings, body, emit) {
                    URL("http://127.0.0.1:${server.localPort}${settings.endpoint().rawPath}").openConnection() as HttpURLConnection
                }
            }
            val result = converter.convert(
                ScoreSource.Images(1) { byteArrayOf(1, 2, 3) },
                100,
                "C MAJOR",
                emptyList(),
                onOutput = { _, _, delta -> deltas += delta }
            ) as ConvertedScore.Chords

            assertEquals(listOf("C", "G", "Am"), result.symbols)
            assertEquals(
                listOf(
                    ScoreStreamDelta(ScoreStreamKind.THOUGHT, "Reading chords."),
                    ScoreStreamDelta(ScoreStreamKind.SCORE, score.take(15)),
                    ScoreStreamDelta(ScoreStreamKind.SCORE, score.drop(15))
                ),
                deltas
            )

            val (requestLine, headers, bodyText) = received.await()
            assertEquals("POST /v1/messages HTTP/1.1", requestLine)
            assertEquals("anthropic-secret", headers["x-api-key"])
            assertEquals(anthropicApiVersion, headers["anthropic-version"])
            assertNull(headers["authorization"])

            val body = Json.parseToJsonElement(bodyText).jsonObject
            assertEquals("claude-sonnet-4-5", body.getValue("model").jsonPrimitive.content)
            assertEquals(8192 + 4096, body.getValue("max_tokens").jsonPrimitive.int)
            assertEquals("enabled", body.getValue("thinking").jsonObject.getValue("type").jsonPrimitive.content)
            assertEquals(4096, body.getValue("thinking").jsonObject.getValue("budget_tokens").jsonPrimitive.int)
            assertTrue(body.getValue("system").jsonPrimitive.content.isNotBlank())
            val userBlocks = body.getValue("messages").jsonArray.single().jsonObject.getValue("content").jsonArray
            assertEquals(2, userBlocks.size)
            assertEquals("image", userBlocks[0].jsonObject.getValue("type").jsonPrimitive.content)
            assertEquals("base64", userBlocks[0].jsonObject.getValue("source").jsonObject.getValue("type").jsonPrimitive.content)
            assertEquals("image/jpeg", userBlocks[0].jsonObject.getValue("source").jsonObject.getValue("media_type").jsonPrimitive.content)
            assertEquals("text", userBlocks[1].jsonObject.getValue("type").jsonPrimitive.content)
        }

        // Consecutive user turns are merged into a single user message; assistant turns disable thinking
        val conv = ScoreConversation(claudeConfig, "sys", JsonPrimitive("draft"))
        val mergedUserBody = conv.body(listOf(scoreMessage("user", "Repair page 1")))
        val mergedMessages = mergedUserBody.getValue("messages").jsonArray
        assertEquals(1, mergedMessages.size)
        assertEquals("user", mergedMessages[0].jsonObject.getValue("role").jsonPrimitive.content)
        assertEquals(2, mergedMessages[0].jsonObject.getValue("content").jsonArray.size)
        assertTrue("thinking" in mergedUserBody)

        val continuationBody = conv.body(
            listOf(
                scoreMessage("assistant", "{\"kind\":\"chords\""),
                scoreMessage("user", "Continue")
            )
        )
        assertFalse("thinking" in continuationBody)
        assertEquals(8192, continuationBody.getValue("max_tokens").jsonPrimitive.int)
        assertEquals(
            listOf("user", "assistant", "user"),
            continuationBody.getValue("messages").jsonArray.map { it.jsonObject.getValue("role").jsonPrimitive.content }
        )

        // Truncated max_tokens, refusal, and non-streaming JSON fallback
        val maxTokensSse = """
            |event: content_block_delta
            |data: {"type":"content_block_delta","delta":{"type":"text_delta","text":"{\"kind\":\"tab\""}}
            |
            |event: message_delta
            |data: {"type":"message_delta","delta":{"stop_reason":"max_tokens"}}
            |
        """.trimMargin()
        val limit = assertFailsWith<ScoreOutputLimit> {
            readScoreReply(maxTokensSse.reader().buffered(), "text/event-stream", {}, ScoreApiProtocol.ANTHROPIC_MESSAGES)
        }
        assertEquals("""{"kind":"tab"""", limit.partial)

        val refusalSse = """
            |event: message_delta
            |data: {"type":"message_delta","delta":{"stop_reason":"refusal"}}
            |
        """.trimMargin()
        assertEquals(
            R.string.ai_issue_refusal,
            assertFailsWith<ScoreIssue> {
                readScoreReply(refusalSse.reader().buffered(), "text/event-stream", {}, ScoreApiProtocol.ANTHROPIC_MESSAGES)
            }.reason
        )

        val completeJson = """{"type":"message","stop_reason":"end_turn","content":[{"type":"thinking","thinking":"Plan"},{"type":"text","text":"{\"kind\":\"chords\",\"chords\":[\"D\"]}"}]}"""
        val jsonDeltas = mutableListOf<ScoreStreamDelta>()
        assertEquals(
            """{"kind":"chords","chords":["D"]}""",
            readScoreReply(completeJson.reader().buffered(), "application/json", jsonDeltas::add, ScoreApiProtocol.ANTHROPIC_MESSAGES)
        )
        assertEquals(ScoreStreamKind.THOUGHT, jsonDeltas.first().kind)
        assertEquals("Plan", jsonDeltas.first().text)
    }

    @Test
    fun geminiRequestsStreamsThoughtsAndHandlesInlineImagesAndErrors() = runBlocking {
        val score = """{"kind":"chords","chords":["Em","D","C"]}"""
        val geminiConfig = ScoreApiConfig(
            "https://generativelanguage.googleapis.com",
            "gemini-secret",
            "gemini-2.5-flash",
            "low",
            ScoreApiConfig.PROTOCOL_GEMINI
        )
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            val received = async(Dispatchers.IO) {
                server.accept().use { socket ->
                    socket.soTimeout = 5_000
                    val input = DataInputStream(socket.getInputStream().buffered())
                    val requestLine = input.readAsciiLine()
                    val headers = generateSequence { input.readAsciiLine()?.takeIf(String::isNotEmpty) }
                        .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                    val bodyBytes = ByteArray(headers.getValue("content-length").toInt())
                    input.readFully(bodyBytes)
                    val sse = listOf(
                        """data: {"candidates":[{"content":{"role":"model","parts":[{"text":"Checking key.","thought":true}]}}]}""",
                        """data: {"candidates":[{"content":{"role":"model","parts":[{"text":${JsonPrimitive(score.take(14))}}]}}]}""",
                        """data: {"candidates":[{"content":{"role":"model","parts":[{"text":${JsonPrimitive(score.drop(14))}}]},"finishReason":"STOP"}]}"""
                    ).joinToString("\n\n") + "\n\n"
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream; charset=utf-8\r\nConnection: close\r\n\r\n".encodeToByteArray())
                        write(sse.encodeToByteArray())
                        flush()
                    }
                    Triple(requestLine, headers, bodyBytes.decodeToString())
                }
            }
            val deltas = mutableListOf<ScoreStreamDelta>()
            val converter = ScoreConverter({ geminiConfig }, pause = {}) { settings, body, emit ->
                postScoreRequest(settings, body, emit) {
                    val uri = settings.endpoint()
                    val pathWithQuery = uri.rawPath + (uri.rawQuery?.let { "?$it" } ?: "")
                    URL("http://127.0.0.1:${server.localPort}$pathWithQuery").openConnection() as HttpURLConnection
                }
            }
            val result = converter.convert(
                ScoreSource.Images(1) { byteArrayOf(7, 8) },
                100,
                "C MAJOR",
                emptyList(),
                onOutput = { _, _, delta -> deltas += delta }
            ) as ConvertedScore.Chords

            assertEquals(listOf("Em", "D", "C"), result.symbols)
            assertEquals(
                listOf(
                    ScoreStreamDelta(ScoreStreamKind.THOUGHT, "Checking key."),
                    ScoreStreamDelta(ScoreStreamKind.SCORE, score.take(14)),
                    ScoreStreamDelta(ScoreStreamKind.SCORE, score.drop(14))
                ),
                deltas
            )

            val (requestLine, headers, bodyText) = received.await()
            assertEquals("POST /v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse HTTP/1.1", requestLine)
            assertEquals("gemini-secret", headers["x-goog-api-key"])
            assertNull(headers["authorization"])

            val body = Json.parseToJsonElement(bodyText).jsonObject
            assertTrue(body.getValue("systemInstruction").jsonObject.getValue("parts").jsonArray.single().jsonObject.getValue("text").jsonPrimitive.content.isNotBlank())
            val parts = body.getValue("contents").jsonArray.single().jsonObject.getValue("parts").jsonArray
            assertEquals(2, parts.size)
            assertEquals("image/jpeg", parts[0].jsonObject.getValue("inlineData").jsonObject.getValue("mimeType").jsonPrimitive.content)
            assertTrue("text" in parts[1].jsonObject)
            val thinking = body.getValue("generationConfig").jsonObject.getValue("thinkingConfig").jsonObject
            assertEquals(1024, thinking.getValue("thinkingBudget").jsonPrimitive.int)
            assertEquals(true, thinking.getValue("includeThoughts").jsonPrimitive.boolean)
        }

        // Effort modes: auto omits generationConfig; none sets thinkingBudget=0 without includeThoughts
        val autoGemini = ScoreConversation(
            ScoreApiConfig("https://generativelanguage.googleapis.com", "k", "gemini-2.5-flash", "", ScoreApiConfig.PROTOCOL_GEMINI),
            "sys",
            JsonPrimitive("text")
        ).body(listOf(scoreMessage("assistant", "prev"), scoreMessage("user", "next")))
        assertFalse("generationConfig" in autoGemini)
        assertEquals(
            listOf("user", "model", "user"),
            autoGemini.getValue("contents").jsonArray.map { it.jsonObject.getValue("role").jsonPrimitive.content }
        )

        val offGemini = ScoreConversation(
            ScoreApiConfig("https://generativelanguage.googleapis.com", "k", "gemini-2.5-flash", "none", ScoreApiConfig.PROTOCOL_GEMINI),
            "sys",
            JsonPrimitive("text")
        ).body(emptyList())
        val offThinking = offGemini.getValue("generationConfig").jsonObject.getValue("thinkingConfig").jsonObject
        assertEquals(0, offThinking.getValue("thinkingBudget").jsonPrimitive.int)
        assertFalse("includeThoughts" in offThinking)

        // MAX_TOKENS, SAFETY block, and complete JSON array fallback
        val maxTokensSse = """data: {"candidates":[{"content":{"parts":[{"text":"{\"kind\":\"tab\""}]},"finishReason":"MAX_TOKENS"}]}""" + "\n\n"
        val limit = assertFailsWith<ScoreOutputLimit> {
            readScoreReply(maxTokensSse.reader().buffered(), "text/event-stream", {}, ScoreApiProtocol.GEMINI_NATIVE)
        }
        assertEquals("""{"kind":"tab"""", limit.partial)

        val safetySse = """data: {"promptFeedback":{"blockReason":"SAFETY"}}""" + "\n\n"
        assertEquals(
            R.string.ai_issue_refusal,
            assertFailsWith<ScoreIssue> {
                readScoreReply(safetySse.reader().buffered(), "text/event-stream", {}, ScoreApiProtocol.GEMINI_NATIVE)
            }.reason
        )

        val jsonArrayReply = """[{"candidates":[{"content":{"parts":[{"text":"Step 1","thought":true}]}}]},{"candidates":[{"content":{"parts":[{"text":"{\"kind\":\"chords\",\"chords\":[\"G\"]}"}]},"finishReason":"STOP"}]}]"""
        val arrayDeltas = mutableListOf<ScoreStreamDelta>()
        assertEquals(
            """{"kind":"chords","chords":["G"]}""",
            readScoreReply(jsonArrayReply.reader().buffered(), "application/json", arrayDeltas::add, ScoreApiProtocol.GEMINI_NATIVE)
        )
        assertEquals(ScoreStreamKind.THOUGHT, arrayDeltas.first().kind)
        assertEquals("Step 1", arrayDeltas.first().text)
    }

    @Test
    fun modelListFetchingSupportsAnthropicAndGeminiHeadersAndSchemas() = runBlocking {
        // Anthropic model list
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            val captured = async(Dispatchers.IO) {
                server.accept().use { socket ->
                    val input = DataInputStream(socket.getInputStream().buffered())
                    val line = input.readAsciiLine()
                    val headers = generateSequence { input.readAsciiLine()?.takeIf(String::isNotEmpty) }
                        .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                    val body = """{"data":[{"id":"claude-sonnet-4-5"},{"id":"claude-3-7-sonnet"}]}"""
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.encodeToByteArray().size}\r\nConnection: close\r\n\r\n".encodeToByteArray())
                        write(body.encodeToByteArray())
                        flush()
                    }
                    line to headers
                }
            }
            val models = fetchScoreModels(
                "http://127.0.0.1:${server.localPort}",
                "claude-key",
                ScoreApiConfig.PROTOCOL_ANTHROPIC
            )
            assertEquals(listOf("claude-3-7-sonnet", "claude-sonnet-4-5"), models)
            val (line, headers) = captured.await()
            assertEquals("GET /v1/models HTTP/1.1", line)
            assertEquals("claude-key", headers["x-api-key"])
            assertEquals(anthropicApiVersion, headers["anthropic-version"])
            assertNull(headers["authorization"])
        }

        // Gemini native model list
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            val captured = async(Dispatchers.IO) {
                server.accept().use { socket ->
                    val input = DataInputStream(socket.getInputStream().buffered())
                    val line = input.readAsciiLine()
                    val headers = generateSequence { input.readAsciiLine()?.takeIf(String::isNotEmpty) }
                        .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                    val body = """{"models":[
                        {"name":"models/gemini-2.5-pro","supportedGenerationMethods":["generateContent"]},
                        {"name":"models/text-embedding-004","supportedGenerationMethods":["embedContent"]},
                        {"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent","countTokens"]}
                    ]}"""
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.encodeToByteArray().size}\r\nConnection: close\r\n\r\n".encodeToByteArray())
                        write(body.encodeToByteArray())
                        flush()
                    }
                    line to headers
                }
            }
            val models = fetchScoreModels(
                "http://127.0.0.1:${server.localPort}",
                "gem-key",
                ScoreApiConfig.PROTOCOL_GEMINI
            )
            assertEquals(listOf("gemini-2.5-flash", "gemini-2.5-pro"), models)
            val (line, headers) = captured.await()
            assertEquals("GET /v1beta/models HTTP/1.1", line)
            assertEquals("gem-key", headers["x-goog-api-key"])
            assertNull(headers["authorization"])
        }
    }
}
