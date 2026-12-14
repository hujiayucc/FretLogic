package com.hujiayucc.fretlogic.core.score

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** JSON settings used only for AI replies. Score files and backups keep their strict codec. */
internal val scoreAiJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

/** Extracts a complete JSON object from common model commentary and Markdown wrappers. */
internal object ScoreAiJsonExtractor {
    private val fence = Regex(
        "(?im)^[ \\t]*```(?:json)?[ \\t]*\\r?\\n(.*?)^[ \\t]*```[ \\t]*$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val scoreKeys = setOf("kind", "pages", "repairs", "format", "systems", "chords")
    private val reasoningTags = listOf("<think>", "</think>", "<analysis>", "</analysis>")

    fun extractObject(raw: String): JsonObject {
        val content = stripReasoningBlocks(raw.removePrefix("\uFEFF"))
        val fences = fence.findAll(content).toList()
        for (match in fences.asReversed()) {
            parseObjectCandidate(match.groupValues[1])?.let { return it }
        }

        var selected: JsonObject? = null
        var index = 0
        var quoted = false
        var escaped = false
        while (index < content.length) {
            val char = content[index]
            if (quoted) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> quoted = false
                }
                index++
                continue
            }
            if (char == '"') {
                quoted = true
                index++
                continue
            }
            if (char != '{') {
                index++
                continue
            }
            val end = balancedObjectEnd(content, index)
            if (end == null) {
                index++
                continue
            }
            val parsed = parseObjectCandidate(content.substring(index, end))
            if (parsed != null) {
                selected = parsed
                index = end
            } else index++
        }
        return selected ?: throw ScoreIssue(com.hujiayucc.fretlogic.core.score.R.string.ai_issue_json)
    }

    // An interrupted outer object can already contain complete events or pages.
    // Never accept one of those nested objects as the entire response.
    fun checkpointObject(text: String): JsonObject? {
        val start = text.indexOf('{')
        if (start < 0 || text.indexOf('[') in 0 until start) return null
        val end = balancedObjectEnd(text, start) ?: return null
        val result = parseObjectCandidate(text.substring(start, end)) ?: return null
        val tail = text.substring(end).trim()
        if (tail.isNotEmpty() && tail != "```") {
            // A prose footer does not require another model call. Reject nested fragments
            // and multiple documents rather than accepting a truncated batch as a page.
            if (tail.any { it in "{}[]" } || result.keys.none { it in scoreKeys }) return null
        }
        return result
    }

    private fun parseObjectCandidate(candidate: String): JsonObject? {
        val normalized = removeTrailingCommas(candidate.trim().removePrefix("\uFEFF").trim())
        return try {
            scoreAiJson.parseToJsonElement(normalized).jsonObject
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun balancedObjectEnd(text: String, start: Int): Int? {
        val stack = ArrayDeque<Char>()
        var inString = false
        var escaped = false
        for (index in start until text.length) {
            val char = text[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                continue
            }
            when (char) {
                '"' -> inString = true
                '{', '[' -> stack.addLast(if (char == '{') '}' else ']')
                '}', ']' -> {
                    if (stack.removeLastOrNull() != char) return null
                    if (stack.isEmpty()) return index + 1
                }
            }
        }
        return null
    }

    private fun removeTrailingCommas(text: String): String {
        val result = StringBuilder(text.length)
        var quoted = false
        var escaped = false
        var index = 0
        while (index < text.length) {
            val char = text[index]
            if (quoted) {
                result.append(char)
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> quoted = false
                }
            } else if (char == '"') {
                quoted = true
                result.append(char)
            } else if (char == ',') {
                var next = index + 1
                while (next < text.length && text[next].isWhitespace()) next++
                if (next >= text.length || text[next] !in "]}") result.append(char)
            } else {
                result.append(char)
            }
            index++
        }
        return result.toString()
    }

    private fun stripReasoningBlocks(text: String): String {
        val result = StringBuilder(text.length)
        var insideReasoning = false
        var reasoningDepth = 0
        var jsonDepth = 0
        var quoted = false
        var escaped = false
        var index = 0
        while (index < text.length) {
            val token = reasoningTags.firstOrNull { text.startsWith(it, index, ignoreCase = true) }
            if (token != null && (jsonDepth == 0 || !quoted || insideReasoning)) {
                val opening = !token.startsWith("</")
                if (opening) {
                    if (!insideReasoning) {
                        insideReasoning = true
                        reasoningDepth = 1
                    } else reasoningDepth++
                } else if (insideReasoning) {
                    reasoningDepth--
                    if (reasoningDepth <= 0) insideReasoning = false
                }
                index += token.length
                continue
            }
            val char = text[index]
            if (!insideReasoning) {
                result.append(char)
                if (jsonDepth > 0 && quoted) {
                    when {
                        escaped -> escaped = false
                        char == '\\' -> escaped = true
                        char == '"' -> quoted = false
                    }
                } else {
                    when (char) {
                        '"' -> if (jsonDepth > 0) quoted = true
                        '{', '[' -> jsonDepth++
                        '}', ']' -> jsonDepth = (jsonDepth - 1).coerceAtLeast(0)
                    }
                }
            }
            index++
        }
        return result.toString().replace("\uFEFF", "").trim()
    }
}
