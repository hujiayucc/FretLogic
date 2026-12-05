package com.hujiayucc.fretlogic.core.score

/** Parse inline reasoning tags across chunks, preserving tag-like text inside JSON strings. */
internal class StreamingThoughtSplitter(private val emit: (ScoreStreamDelta) -> Unit) {
    private val tags = listOf("<think>", "</think>", "<analysis>", "</analysis>")
    private var kind = ScoreStreamKind.SCORE
    private var tail = ""
    private var quoted = false
    private var escaped = false

    fun thought(text: String) {
        if (text.isNotEmpty()) emit(ScoreStreamDelta(ScoreStreamKind.THOUGHT, text))
    }

    fun score(chunk: String) {
        val text = if (tail.isEmpty()) chunk else tail + chunk
        tail = ""
        var start = 0
        var i = 0
        fun flush(end: Int) {
            if (start < end) emit(ScoreStreamDelta(kind, text.substring(start, end)))
        }
        while (i < text.length) {
            val c = text[i]
            if (kind == ScoreStreamKind.SCORE && quoted) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') quoted = false
            } else if (kind == ScoreStreamKind.SCORE && c == '"') {
                quoted = true
            } else if (c == '<') {
                val match = tags.firstOrNull { text.startsWith(it, i, ignoreCase = true) }
                if (match != null) {
                    flush(i)
                    kind = if (match[1] == '/') ScoreStreamKind.SCORE else ScoreStreamKind.THOUGHT
                    i += match.length
                    start = i
                    continue
                }
                val remaining = text.length - i
                if (tags.any { remaining < it.length && text.regionMatches(i, it, 0, remaining, ignoreCase = true) }) {
                    flush(i)
                    tail = text.substring(i)
                    return
                }
            }
            i++
        }
        flush(text.length)
    }

    fun finish() {
        if (tail.isNotEmpty()) emit(ScoreStreamDelta(kind, tail))
        tail = ""
    }
}
