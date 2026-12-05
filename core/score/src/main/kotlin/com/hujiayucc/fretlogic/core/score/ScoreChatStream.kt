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

/** Parse OpenAI Chat Completions, OpenAI Responses, Anthropic Messages, or Gemini streaming and JSON envelopes. */
internal fun readScoreReply(
    reader: BufferedReader,
    contentType: String?,
    onDelta: (ScoreStreamDelta) -> Unit,
    protocol: ScoreApiProtocol = ScoreApiProtocol.CHAT_COMPLETIONS
): String {
    if (contentType?.substringBefore(';')?.trim().equals("application/json", ignoreCase = true)) {
        val raw = StringBuilder()
        val buffer = CharArray(8192)
        while (true) {
            val n = reader.read(buffer)
            if (n < 0) break
            checkSize(raw.length + n)
            raw.append(buffer, 0, n)
        }
        return parseCompleteJson(raw.toString(), onDelta, protocol)
    }

    val output = StringBuilder()
    val event = StringBuilder()
    var eventName = ""
    var total = 0
    val splitter = StreamingThoughtSplitter { delta ->
        total += delta.text.length
        checkSize(total)
        if (delta.kind == ScoreStreamKind.SCORE) output.append(delta.text)
        onDelta(delta)
    }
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
        if (output.isBlank()) throw ScoreIssue(R.string.ai_issue_empty)
        return true
    }
    fun responseStatus(response: JsonObject) {
        if (output.isEmpty()) responseText(response)?.let(splitter::score)
        splitter.finish()
        checkResponseStatus(response, output)
        response.arr("output")?.forEach(::summary)
    }

    fun dispatch(): Boolean {
        if (event.isEmpty()) return false
        val data = event.toString()
        event.setLength(0)
        val name = eventName
        eventName = ""
        if (data.trim() == "[DONE]") return finish()
        val chunk = try {
            Json.parseToJsonElement(data).asObjectOrNull()
        } catch (_: SerializationException) {
            null
        } ?: throw ScoreIssue(R.string.ai_issue_protocol)
        if (chunk["error"] != null && chunk["error"] != JsonNull) throw ScoreIssue(R.string.ai_issue_service)

        when (protocol) {
            ScoreApiProtocol.RESPONSES -> {
                val type = chunk.string("type") ?: name
                when (type) {
                    "response.output_text.delta" -> splitter.score(chunk.string("delta").orEmpty())
                    "response.reasoning_summary_text.delta", "response.reasoning_text.delta", "response.reasoning.delta" -> {
                        summaryParts.add(chunk.string("item_id") to ((chunk["summary_index"] as? JsonPrimitive)?.intOrNull ?: 0))
                        splitter.thought(chunk.string("delta").orEmpty())
                    }
                    "response.output_item.done" -> summary(chunk["item"])
                    "response.completed" -> {
                        responseStatus(chunk.obj("response") ?: throw ScoreIssue(R.string.ai_issue_protocol))
                        return finish()
                    }
                    "response.incomplete" -> {
                        val response = chunk.obj("response") ?: throw ScoreIssue(R.string.ai_issue_protocol)
                        responseStatus(response)
                        throw ScoreIssue(R.string.ai_issue_finish, "incomplete")
                    }
                    "response.failed", "error" -> throw ScoreIssue(R.string.ai_issue_service)
                    "response.refusal.delta" -> throw ScoreIssue(R.string.ai_issue_refusal)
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
    return output.toString()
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

private fun parseCompleteJson(raw: String, emit: (ScoreStreamDelta) -> Unit, protocol: ScoreApiProtocol): String {
    val parsed = try {
        Json.parseToJsonElement(raw)
    } catch (_: SerializationException) {
        null
    } ?: throw ScoreIssue(R.string.ai_issue_protocol)
    val output = StringBuilder()
    val splitter = StreamingThoughtSplitter { delta ->
        if (delta.kind == ScoreStreamKind.SCORE) output.append(delta.text)
        emit(delta)
    }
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
            envelope.arr("output")?.forEach { item ->
                item.asObjectOrNull()?.arr("summary")?.forEach { part ->
                    part.asObjectOrNull()?.string("text")?.let(splitter::thought)
                }
            }
            splitter.score(responseText(envelope).orEmpty())
            splitter.finish()
            checkResponseStatus(envelope, output)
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
    open: () -> HttpURLConnection = { config.endpoint().toURL().openConnection() as HttpURLConnection }
): String = withContext(Dispatchers.IO) {
    val connection = open()
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation {
            Dispatchers.IO.dispatch(continuation.context) { connection.disconnect() }
        }
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 180_000
            applyScoreAuthHeaders(connection, config.protocol(), config.apiKey)
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", "text/event-stream, application/json")
            connection.doOutput = true
            val bytes = body.encodeToByteArray()
            connection.setFixedLengthStreamingMode(bytes.size)
            if (continuation.isActive) {
                connection.outputStream.use { it.write(bytes) }
                if (connection.responseCode !in 200..299) throw ScoreHttpException(connection.responseCode)
                val result = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    readScoreReply(reader, connection.contentType, onDelta, config.protocol())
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
