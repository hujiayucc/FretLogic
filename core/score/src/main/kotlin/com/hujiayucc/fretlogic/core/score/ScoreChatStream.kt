package com.hujiayucc.fretlogic.core.score

import com.hujiayucc.fretlogic.core.score.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.*
import java.io.BufferedReader
import java.net.HttpURLConnection

internal const val maxScoreReplyChars = 2_000_000

private fun checkFinish(reason: String?, text: CharSequence) {
    when (reason) {
        null, "stop" -> Unit
        "length", "max_tokens" -> throw ScoreOutputLimit(text.toString())
        else -> throw ScoreIssue(R.string.ai_issue_finish, reason.take(32))
    }
}

private fun checkAnthropicStop(reason: String?, text: CharSequence) {
    when (reason) {
        null, "end_turn", "stop_sequence" -> Unit
        "max_tokens" -> throw ScoreOutputLimit(text.toString())
        "refusal" -> throw ScoreIssue(R.string.ai_issue_refusal)
        else -> throw ScoreIssue(R.string.ai_issue_finish, reason.take(32))
    }
}

private fun checkGeminiFinish(reason: String?, text: CharSequence) {
    when (reason) {
        null, "STOP", "FINISH_REASON_UNSPECIFIED" -> Unit
        "MAX_TOKENS" -> throw ScoreOutputLimit(text.toString())
        "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII", "IMAGE_SAFETY" ->
            throw ScoreIssue(R.string.ai_issue_refusal)
        else -> throw ScoreIssue(R.string.ai_issue_finish, reason.take(32))
    }
}

private fun checkSize(size: Int) {
    if (size > maxScoreReplyChars) throw ScoreIssue(R.string.ai_issue_size)
}

// A late summary must not reopen the thinking panel. Continue processing terminal
// events (including refusals) and checkpoint cursors even after receiving the score.
private fun scoreReplySplitter(output: StringBuilder, emit: (ScoreStreamDelta) -> Unit): StreamingThoughtSplitter {
    var total = 0
    var checkedLength = 0
    var scoreComplete = false
    return StreamingThoughtSplitter { delta ->
        total += delta.text.length
        checkSize(total)
        if (delta.kind == ScoreStreamKind.SCORE) output.append(delta.text)
        if (delta.kind == ScoreStreamKind.THOUGHT) {
            if (output.length != checkedLength) {
                checkedLength = output.length
                scoreComplete = ScoreAiJsonExtractor.checkpointObject(output.toString()) != null
            }
            if (scoreComplete) return@StreamingThoughtSplitter
        }
        emit(delta)
    }
}

/** Parse OpenAI Chat Completions, OpenAI Responses, Anthropic Messages, or Gemini streaming and JSON envelopes. */
internal fun readScoreReply(
    reader: BufferedReader,
    contentType: String?,
    onDelta: (ScoreStreamDelta) -> Unit,
    protocol: ScoreApiProtocol = ScoreApiProtocol.CHAT_COMPLETIONS,
    options: ScoreRequestOptions = ScoreRequestOptions(),
    onCheckpoint: (ScoreStreamDelta) -> Unit = {}
): String {
    if (contentType?.substringBefore(';')?.trim().equals("application/json", ignoreCase = true)) {
        if (options.requireCompletedEvent) throw ScoreIssue(R.string.ai_issue_protocol)
        val raw = StringBuilder()
        val buffer = CharArray(8192)
        while (true) {
            val n = reader.read(buffer)
            if (n < 0) break
            checkSize(raw.length + n)
            raw.append(buffer, 0, n)
        }
        return parseCompleteJson(raw.toString(), onDelta, protocol, options)
    }

    val output = StringBuilder()
    val responsesRawOutput = StringBuilder()
    val event = StringBuilder()
    var eventName = ""
    val splitter = scoreReplySplitter(output, onDelta)
    val summaryParts = mutableSetOf<Pair<String?, Int>>()
    fun summary(item: JsonElement?) {
        val fields = item as? JsonObject ?: return
        fields.arr("summary")?.forEachIndexed { index, part ->
            val text = part.asObjectOrNull()?.string("text") ?: return@forEachIndexed
            if (summaryParts.add(fields.string("id") to index)) splitter.thought(text)
        }
    }
    fun finish(): Boolean {
        splitter.finish()
        if (output.isBlank() && options.resumeAfter == null) throw ScoreIssue(R.string.ai_issue_empty)
        return true
    }
    fun responseStatus(response: JsonObject) {
        if (output.isEmpty() && options.resumeAfter == null) responseText(response)?.let { text ->
            responsesRawOutput.append(text)
            splitter.score(text)
        }
        splitter.finish()
        checkResponseStatus(response, responsesRawOutput)
        response.arr("output")?.forEach(::summary)
    }

    fun dispatch(): Boolean {
        if (event.isEmpty()) return false
        val data = event.toString()
        event.setLength(0)
        val name = eventName
        eventName = ""
        if (data.trim() == "[DONE]") {
            if (options.requireCompletedEvent) throw ScoreIssue(R.string.ai_issue_disconnect)
            return finish()
        }
        val chunk = try {
            Json.parseToJsonElement(data).asObjectOrNull()
        } catch (_: SerializationException) {
            null
        } ?: throw ScoreIssue(R.string.ai_issue_protocol)
        if (options.requireCompletedEvent) {
            val problem = chunk.obj("error") ?: chunk.obj("response")?.obj("error") ?: chunk
            if (problem.string("code") in setOf("subscription_sharing_usage_limit_exceeded", "subscription_sharing_usage_unavailable"))
                throw ScoreIssue(R.string.ai_issue_plan_limit)
        }
        if (chunk["error"] != null && chunk["error"] != JsonNull) throw ScoreIssue(R.string.ai_issue_service)

        when (protocol) {
            ScoreApiProtocol.RESPONSES -> {
                val type = chunk.string("type") ?: name
                val response = chunk.obj("response")
                val responseId = response?.string("id") ?: chunk.string("response_id")
                val sequenceNumber = (chunk["sequence_number"] as? JsonPrimitive)?.longOrNull
                val eventStart = output.length
                try {
                    when (type) {
                        "response.output_text.delta" -> {
                            val rawScoreText = chunk.string("delta").orEmpty()
                            responsesRawOutput.append(rawScoreText)
                            splitter.score(rawScoreText)
                        }
                        "response.reasoning_summary_text.delta", "response.reasoning_text.delta", "response.reasoning.delta" -> {
                            summaryParts.add(chunk.string("item_id") to ((chunk["summary_index"] as? JsonPrimitive)?.intOrNull ?: 0))
                            splitter.thought(chunk.string("delta").orEmpty())
                        }
                        "response.output_item.done" -> summary(chunk["item"])
                        "response.completed" -> {
                            responseStatus(response ?: throw ScoreIssue(R.string.ai_issue_protocol))
                            return finish()
                        }
                        "response.incomplete" -> {
                            val incomplete = response ?: throw ScoreIssue(R.string.ai_issue_protocol)
                            responseStatus(incomplete)
                            throw ScoreIssue(R.string.ai_issue_finish,
                                (incomplete.obj("incomplete_details")?.string("reason") ?: "incomplete").take(32))
                        }
                        "response.failed", "error" -> throw ScoreIssue(R.string.ai_issue_service)
                        "response.refusal.delta" -> throw ScoreIssue(R.string.ai_issue_refusal)
                    }
                } finally {
                    val visibleText = if (output.length > eventStart) output.substring(eventStart) else null
                    if (responseId != null || sequenceNumber != null || visibleText != null) {
                        onCheckpoint(ScoreStreamDelta(
                            ScoreStreamKind.METADATA,
                            "",
                            responseId = responseId,
                            sequenceNumber = sequenceNumber,
                            rawScoreText = visibleText
                        ))
                    }
                }
                return false
            }
            ScoreApiProtocol.ANTHROPIC_MESSAGES -> {
                val type = chunk.string("type") ?: name
                when (type) {
                    "content_block_start" -> {
                        val block = chunk.obj("content_block")
                        when (block?.string("type")) {
                            "thinking" -> block.string("thinking")?.takeIf(String::isNotEmpty)?.let(splitter::thought)
                            "text" -> block.string("text")?.takeIf(String::isNotEmpty)?.let(splitter::score)
                        }
                    }
                    "content_block_delta" -> {
                        val delta = chunk.obj("delta")
                        when (delta?.string("type")) {
                            "thinking_delta" -> delta.string("thinking")?.let(splitter::thought)
                            "text_delta" -> delta.string("text")?.let(splitter::score)
                        }
                    }
                    "message_delta" -> {
                        val stopReason = chunk.obj("delta")?.string("stop_reason")
                        if (stopReason != null) {
                            splitter.finish()
                            checkAnthropicStop(stopReason, output)
                            return finish()
                        }
                    }
                    "message_stop" -> return finish()
                    "error" -> throw ScoreIssue(R.string.ai_issue_service)
                }
                return false
            }
            ScoreApiProtocol.GEMINI_NATIVE -> {
                if (!chunk.obj("promptFeedback")?.string("blockReason").isNullOrBlank()) {
                    throw ScoreIssue(R.string.ai_issue_refusal)
                }
                val rawCandidates = chunk["candidates"] ?: return false
                if (rawCandidates == JsonNull) return false
                val candidates = rawCandidates.asArrayOrNull() ?: throw ScoreIssue(R.string.ai_issue_protocol)
                if (candidates.isEmpty()) return false
                val candidate = candidates.first().asObjectOrNull() ?: throw ScoreIssue(R.string.ai_issue_protocol)
                emitGeminiCandidateParts(candidate, splitter)
                val finishReason = candidate.string("finishReason")
                if (!finishReason.isNullOrBlank() && finishReason != "FINISH_REASON_UNSPECIFIED") {
                    splitter.finish()
                    checkGeminiFinish(finishReason, output)
                    return finish()
                }
                return false
            }
            ScoreApiProtocol.CHAT_COMPLETIONS -> {
                val rawChoices = chunk["choices"] ?: throw ScoreIssue(R.string.ai_issue_protocol)
                if (rawChoices == JsonNull) return false
                val choices = rawChoices.asArrayOrNull() ?: throw ScoreIssue(R.string.ai_issue_protocol)
                if (choices.isEmpty()) return false
                val choice = choices.first().asObjectOrNull() ?: throw ScoreIssue(R.string.ai_issue_protocol)
                val fields = choice.obj("delta")
                if (!fields?.string("refusal").isNullOrBlank()) throw ScoreIssue(R.string.ai_issue_refusal)
                fields?.reasoning()?.let(splitter::thought)
                fields?.string("content")?.let(splitter::score)
                choice.string("finish_reason")?.let {
                    splitter.finish()
                    checkFinish(it, output)
                    return finish()
                }
                return false
            }
        }
    }

    while (true) {
        val line = reader.readLine()
        if (line == null) {
            if (!dispatch()) throw ScoreIssue(R.string.ai_issue_disconnect)
            break
        }
        if (line.isEmpty()) {
            if (dispatch()) break
        } else if (line.startsWith("event:")) {
            eventName = line.substringAfter(':').trim()
        } else if (line.startsWith("data:")) {
            val value = line.substring(5).removePrefix(" ")
            checkSize(event.length + value.length + 1)
            if (event.isNotEmpty()) event.append('\n')
            event.append(value)
        }
    }
    return if (protocol == ScoreApiProtocol.RESPONSES) responsesRawOutput.toString() else output.toString()
}

private fun JsonElement?.asObjectOrNull(): JsonObject? = this as? JsonObject

private fun JsonElement?.asArrayOrNull(): JsonArray? = this as? JsonArray

private fun JsonObject.obj(field: String): JsonObject? = get(field).asObjectOrNull()

private fun JsonObject.arr(field: String): JsonArray? = get(field).asArrayOrNull()

private fun JsonObject.string(field: String) = (get(field) as? JsonPrimitive)?.contentOrNull

private fun JsonObject.reasoning() = listOf("reasoning_content", "reasoning", "analysis").firstNotNullOfOrNull { string(it) }

private fun checkResponseStatus(response: JsonObject, output: CharSequence) {
    when (response.string("status")) {
        null, "completed" -> Unit
        "incomplete" -> {
            val reason = (response["incomplete_details"] as? JsonObject)?.string("reason")
            if (reason == "max_output_tokens") throw ScoreOutputLimit(output.toString())
            throw ScoreIssue(R.string.ai_issue_finish, reason ?: "incomplete")
        }
        else -> throw ScoreIssue(R.string.ai_issue_service)
    }
}

private fun responseText(response: JsonObject): String? {
    val direct = response.string("output_text")
    if (!direct.isNullOrEmpty()) return direct
    val chunks = response.arr("output").orEmpty().flatMap { item ->
        val message = item.asObjectOrNull() ?: return@flatMap emptyList()
        if (message.string("type") != "message") return@flatMap emptyList()
        message.arr("content").orEmpty().mapNotNull { part ->
            val partObject = part.asObjectOrNull() ?: return@mapNotNull null
            when (partObject.string("type")) {
                "refusal" -> throw ScoreIssue(R.string.ai_issue_refusal)
                "output_text" -> partObject.string("text")
                else -> null
            }
        }
    }
    return chunks.joinToString("").takeIf(String::isNotEmpty)
}

private fun emitGeminiCandidateParts(candidate: JsonObject, splitter: StreamingThoughtSplitter) {
    candidate.obj("content")?.arr("parts")?.forEach { element ->
        val part = element.asObjectOrNull() ?: return@forEach
        val text = part.string("text") ?: return@forEach
        val isThought = (part["thought"] as? JsonPrimitive)?.booleanOrNull == true
        if (isThought) splitter.thought(text) else splitter.score(text)
    }
}

private fun parseCompleteJson(
    raw: String,
    emit: (ScoreStreamDelta) -> Unit,
    protocol: ScoreApiProtocol,
    options: ScoreRequestOptions = ScoreRequestOptions()
): String {
    val parsed = try {
        Json.parseToJsonElement(raw)
    } catch (_: SerializationException) {
        null
    } ?: throw ScoreIssue(R.string.ai_issue_protocol)
    val output = StringBuilder()
    val splitter = scoreReplySplitter(output, emit)
    if (protocol == ScoreApiProtocol.GEMINI_NATIVE) {
        val chunks = when (parsed) {
            is JsonObject -> listOf(parsed)
            is JsonArray -> parsed.map { it.asObjectOrNull() ?: throw ScoreIssue(R.string.ai_issue_protocol) }
            else -> throw ScoreIssue(R.string.ai_issue_protocol)
        }
        if (chunks.isEmpty()) throw ScoreIssue(R.string.ai_issue_empty)
        var lastFinishReason: String? = null
        for (chunk in chunks) {
            if (chunk["error"] != null && chunk["error"] != JsonNull) throw ScoreIssue(R.string.ai_issue_service)
            if (!chunk.obj("promptFeedback")?.string("blockReason").isNullOrBlank()) {
                throw ScoreIssue(R.string.ai_issue_refusal)
            }
            val candidate = chunk.arr("candidates")?.firstOrNull().asObjectOrNull() ?: continue
            emitGeminiCandidateParts(candidate, splitter)
            val reason = candidate.string("finishReason")
            if (!reason.isNullOrBlank() && reason != "FINISH_REASON_UNSPECIFIED") lastFinishReason = reason
        }
        splitter.finish()
        if (lastFinishReason != null) checkGeminiFinish(lastFinishReason, output)
        if (output.isBlank()) throw ScoreIssue(R.string.ai_issue_empty)
        return output.toString()
    }
    val envelope = parsed.asObjectOrNull() ?: throw ScoreIssue(R.string.ai_issue_protocol)
    if (envelope["error"] != null && envelope["error"] != JsonNull) throw ScoreIssue(R.string.ai_issue_service)
    when (protocol) {
        ScoreApiProtocol.CHAT_COMPLETIONS -> {
            val choice = envelope.arr("choices")?.firstOrNull().asObjectOrNull()
                ?: throw ScoreIssue(R.string.ai_issue_protocol)
            val message = choice.obj("message") ?: throw ScoreIssue(R.string.ai_issue_protocol)
            if (!message.string("refusal").isNullOrBlank()) throw ScoreIssue(R.string.ai_issue_refusal)
            message.reasoning()?.let(splitter::thought)
            splitter.score(message.string("content").orEmpty())
            splitter.finish()
            checkFinish(choice.string("finish_reason"), output)
        }
        ScoreApiProtocol.RESPONSES -> {
            var responseRaw = ""
            envelope.arr("output")?.forEach { item ->
                item.asObjectOrNull()?.arr("summary")?.forEach { part ->
                    part.asObjectOrNull()?.string("text")?.let(splitter::thought)
                }
            }
            responseRaw = responseText(envelope).orEmpty()
            splitter.score(responseRaw)
            splitter.finish()
            checkResponseStatus(envelope, responseRaw)
            if (options.resumeAfter == null) return responseRaw
            return responseRaw
        }
        ScoreApiProtocol.ANTHROPIC_MESSAGES -> {
            if (envelope.string("type") == "error") throw ScoreIssue(R.string.ai_issue_service)
            val blocks = envelope.arr("content") ?: throw ScoreIssue(R.string.ai_issue_protocol)
            for (item in blocks) {
                val block = item.asObjectOrNull() ?: continue
                when (block.string("type")) {
                    "thinking" -> block.string("thinking")?.let(splitter::thought)
                    "text" -> block.string("text")?.let(splitter::score)
                }
            }
            splitter.finish()
            checkAnthropicStop(envelope.string("stop_reason"), output)
        }
        ScoreApiProtocol.GEMINI_NATIVE -> error("Unreachable")
    }
    if (output.isBlank()) throw ScoreIssue(R.string.ai_issue_empty)
    return output.toString()
}

internal suspend fun postScoreRequest(
    config: ScoreApiConfig,
    body: String,
    onDelta: (ScoreStreamDelta) -> Unit,
    options: ScoreRequestOptions = ScoreRequestOptions(),
    onCheckpoint: (ScoreStreamDelta) -> Unit = {},
    openResume: (java.net.URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection },
    open: () -> HttpURLConnection = { config.endpoint().toURL().openConnection() as HttpURLConnection },
): String = withContext(Dispatchers.IO) {
    val resume = options.resumeAfter
    val credential = if (config.subscription) {
        config.endpoint()
        require(resume == null)
        config.subscriptionToken?.invoke() ?: throw MissingScoreApiConfig()
    } else config.apiKey
    val connection = if (resume == null) open() else {
        openResume(scoreResponsesResumeUri(config, resume))
    }
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation {
            Dispatchers.IO.dispatch(continuation.context) { connection.disconnect() }
        }
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = if (resume == null) "POST" else "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 180_000
            applyScoreAuthHeaders(connection, config.protocol(), credential)
            connection.setRequestProperty("Accept", "text/event-stream, application/json")
            if (resume == null) {
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.doOutput = true
                val bytes = body.encodeToByteArray()
                connection.setFixedLengthStreamingMode(bytes.size)
            }
            if (continuation.isActive) {
                if (resume == null) connection.outputStream.use { it.write(body.encodeToByteArray()) }
                if (connection.responseCode !in 200..299) throw ScoreHttpException(connection.responseCode)
                val result = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    readScoreReply(reader, connection.contentType, onDelta, config.protocol(),
                        options.copy(requireCompletedEvent = config.subscription), onCheckpoint)
                }
                continuation.resumeWith(Result.success(result))
            }
        } catch (failure: Exception) {
            continuation.resumeWith(Result.failure(failure))
        } finally {
            connection.disconnect()
        }
    }
}

internal fun scoreResponsesResumeUri(config: ScoreApiConfig, cursor: ScoreResponseCursor): java.net.URI {
    require(config.usesBackgroundMode()) { "Responses resume requires official OpenAI Background mode" }
    val endpoint = config.endpoint()
    val path = endpoint.rawPath.orEmpty().trimEnd('/')
    require(path.endsWith("/responses"))
    return java.net.URI(
        endpoint.scheme,
        endpoint.rawAuthority,
        "$path/${cursor.responseId}",
        "stream=true&starting_after=${cursor.sequenceNumber}",
        null
    )
}
