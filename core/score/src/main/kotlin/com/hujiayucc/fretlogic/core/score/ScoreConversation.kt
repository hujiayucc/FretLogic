package com.hujiayucc.fretlogic.core.score

import kotlinx.serialization.json.*

internal class ScoreProgress(val count: Int, val stage: (Int, Int, ScoreStage) -> Unit,
    val output: (Int, Int, ScoreStreamDelta) -> Unit, val retry: (Int, Int, Int, Int) -> Unit)

internal fun scoreMessage(role: String, text: String) = buildJsonObject {
    put("role", role)
    put("content", text)
}

private const val imageTurnFallbackPrompt = "Transcribe the supplied guitar score and return only JSON."
private const val anthropicBaseOutputTokens = 8192

private fun parseDataUrl(url: String): Pair<String, String> {
    val header = url.substringAfter("data:", "").substringBefore(";base64,", "")
    val mimeType = header.ifBlank { "image/jpeg" }
    val data = url.substringAfter(";base64,", url)
    return mimeType to data
}

private fun anthropicThinkingBudget(effort: String): Int? = when (effort) {
    "minimal" -> 1024
    "low" -> 2048
    "medium" -> 4096
    "high" -> 8192
    "xhigh" -> 16384
    else -> null
}

private fun geminiThinkingBudget(effort: String): Int? = when (effort) {
    "none" -> 0
    "minimal" -> 512
    "low" -> 1024
    "medium" -> 4096
    "high" -> 8192
    "xhigh" -> 16384
    else -> null
}

internal fun scoreImagePart(protocol: ScoreApiProtocol, url: String) = buildJsonObject {
    when (protocol) {
        ScoreApiProtocol.RESPONSES -> {
            put("type", "input_image")
            put("image_url", url)
            put("detail", "high")
        }
        ScoreApiProtocol.CHAT_COMPLETIONS -> {
            put("type", "image_url")
            putJsonObject("image_url") { put("url", url); put("detail", "high") }
        }
        ScoreApiProtocol.ANTHROPIC_MESSAGES -> {
            val (mediaType, data) = parseDataUrl(url)
            put("type", "image")
            putJsonObject("source") {
                put("type", "base64")
                put("media_type", mediaType)
                put("data", data)
            }
        }
        ScoreApiProtocol.GEMINI_NATIVE -> {
            val (mimeType, data) = parseDataUrl(url)
            putJsonObject("inlineData") {
                put("mimeType", mimeType)
                put("data", data)
            }
        }
    }
}

internal class ScoreConversation(val config: ScoreApiConfig, private val instructions: String, private val input: JsonElement) {
    fun body(turns: List<JsonObject>): JsonObject = when (config.protocol()) {
        ScoreApiProtocol.CHAT_COMPLETIONS -> buildOpenAiChatBody(turns)
        ScoreApiProtocol.RESPONSES -> buildOpenAiResponsesBody(turns)
        ScoreApiProtocol.ANTHROPIC_MESSAGES -> buildAnthropicBody(turns)
        ScoreApiProtocol.GEMINI_NATIVE -> buildGeminiBody(turns)
    }

    private fun buildOpenAiChatBody(turns: List<JsonObject>) = buildJsonObject {
        put("model", config.model.trim())
        put("stream", true)
        if (config.effort.isNotEmpty()) put("reasoning_effort", config.effort)
        putJsonArray("messages") {
            add(scoreMessage("system", instructions))
            addJsonObject {
                put("role", "user")
                put("content", input)
            }
            turns.forEach(::add)
        }
    }

    private fun buildOpenAiResponsesBody(turns: List<JsonObject>) = buildJsonObject {
        put("model", config.model.trim())
        put("stream", true)
        if (config.subscription) put("store", false)
        else if (config.usesBackgroundMode()) put("background", true)
        put("instructions", instructions)
        putJsonObject("reasoning") {
            if (config.effort.isNotEmpty()) put("effort", config.effort)
            put("summary", "auto")
        }
        putJsonArray("input") {
            addJsonObject {
                put("role", "user")
                put("content", if (input is JsonPrimitive) buildJsonArray {
                    addJsonObject { put("type", "input_text"); put("text", input.content) }
                } else input)
            }
            turns.forEach(::add)
        }
    }

    private fun buildAnthropicBody(turns: List<JsonObject>) = buildJsonObject {
        put("model", config.model.trim())
        put("stream", true)
        put("system", instructions)
        val hasAssistantTurn = turns.any { (it["role"] as? JsonPrimitive)?.contentOrNull == "assistant" }
        val thinkingBudget = if (hasAssistantTurn) null else anthropicThinkingBudget(config.effort)
        put("max_tokens", anthropicBaseOutputTokens + (thinkingBudget ?: 0))
        if (thinkingBudget != null) {
            putJsonObject("thinking") {
                put("type", "enabled")
                put("budget_tokens", thinkingBudget)
            }
        }
        val grouped = mutableListOf<Pair<String, MutableList<JsonObject>>>()
        val initialBlocks = when (input) {
            is JsonPrimitive -> mutableListOf(buildJsonObject {
                put("type", "text")
                put("text", input.content)
            })
            is JsonArray -> input.mapNotNull { it as? JsonObject }.toMutableList()
            else -> mutableListOf()
        }
        grouped += "user" to initialBlocks
        for (turn in turns) {
            val role = (turn["role"] as? JsonPrimitive)?.contentOrNull ?: "user"
            val text = (turn["content"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val block = buildJsonObject {
                put("type", "text")
                put("text", text)
            }
            if (grouped.last().first == role) {
                grouped.last().second += block
            } else {
                grouped += role to mutableListOf(block)
            }
        }
        val firstBlocks = grouped.first().second
        if (firstBlocks.none { (it["type"] as? JsonPrimitive)?.contentOrNull == "text" }) {
            firstBlocks += buildJsonObject {
                put("type", "text")
                put("text", imageTurnFallbackPrompt)
            }
        }
        putJsonArray("messages") {
            for ((role, blocks) in grouped) {
                addJsonObject {
                    put("role", role)
                    if (blocks.size == 1 && (blocks[0]["type"] as? JsonPrimitive)?.contentOrNull == "text") {
                        put("content", (blocks[0]["text"] as? JsonPrimitive)?.contentOrNull.orEmpty())
                    } else {
                        put("content", JsonArray(blocks))
                    }
                }
            }
        }
    }

    private fun buildGeminiBody(turns: List<JsonObject>) = buildJsonObject {
        putJsonObject("systemInstruction") {
            putJsonArray("parts") {
                addJsonObject { put("text", instructions) }
            }
        }
        val grouped = mutableListOf<Pair<String, MutableList<JsonObject>>>()
        val initialParts = when (input) {
            is JsonPrimitive -> mutableListOf(buildJsonObject { put("text", input.content) })
            is JsonArray -> input.mapNotNull { it as? JsonObject }.toMutableList()
            else -> mutableListOf()
        }
        grouped += "user" to initialParts
        for (turn in turns) {
            val rawRole = (turn["role"] as? JsonPrimitive)?.contentOrNull ?: "user"
            val role = if (rawRole == "assistant") "model" else "user"
            val text = (turn["content"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val part = buildJsonObject { put("text", text) }
            if (grouped.last().first == role) {
                grouped.last().second += part
            } else {
                grouped += role to mutableListOf(part)
            }
        }
        val firstParts = grouped.first().second
        if (firstParts.none { "text" in it }) {
            firstParts += buildJsonObject { put("text", imageTurnFallbackPrompt) }
        }
        putJsonArray("contents") {
            for ((role, parts) in grouped) {
                addJsonObject {
                    put("role", role)
                    put("parts", JsonArray(parts))
                }
            }
        }
        val thinkingBudget = geminiThinkingBudget(config.effort)
        if (thinkingBudget != null) {
            putJsonObject("generationConfig") {
                putJsonObject("thinkingConfig") {
                    put("thinkingBudget", thinkingBudget)
                    if (thinkingBudget > 0) put("includeThoughts", true)
                }
            }
        }
    }
}
