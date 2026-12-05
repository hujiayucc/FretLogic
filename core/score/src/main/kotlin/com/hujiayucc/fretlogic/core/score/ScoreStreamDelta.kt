package com.hujiayucc.fretlogic.core.score

enum class ScoreStreamKind { THOUGHT, SCORE }

data class ScoreStreamDelta(val kind: ScoreStreamKind, val text: String)
