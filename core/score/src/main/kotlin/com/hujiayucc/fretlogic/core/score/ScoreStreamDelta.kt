package com.hujiayucc.fretlogic.core.score

enum class ScoreStreamKind { THOUGHT, SCORE, METADATA }

data class ScoreStreamDelta(
    val kind: ScoreStreamKind,
    val text: String,
    val responseId: String? = null,
    val sequenceNumber: Long? = null,
    /** Visible Responses score text for the complete SSE event, used to commit its cursor atomically. */
    val rawScoreText: String? = null,
    /** Replaces the visible page at a request boundary, never sent to the provider. */
    val replacePage: Boolean = false
)

data class ScoreResponseCursor(val responseId: String, val sequenceNumber: Long) {
    init {
        require(responseId.matches(Regex("[A-Za-z0-9_-]{1,128}")))
        require(sequenceNumber >= 0L)
    }
}

data class ScoreRequestOptions(
    val resumeAfter: ScoreResponseCursor? = null,
    val requireCompletedEvent: Boolean = false
)
