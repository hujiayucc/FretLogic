package com.hujiayucc.fretlogic.ui.pages

import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique.*

/** Audition a written note through the score renderer, including its lead-in when appropriate. */
internal fun techniquePhrase(note: TablatureNoteEvent, bpm: Int, sourceFret: Int? = null): TablatureScore {
    val source = if (!note.technique.isConnection) null else sourceFret ?: when (note.technique) {
        PULL, SLIDE_DOWN -> note.fret + 2
        TIE -> note.fret
        else -> note.fret - 2
    }
    val target = note.copy(chordReference = false, durationTicks = null)
    val events = buildList {
        if (source != null) {
            add(TablatureScoreEvent(1, 0, 2, "PICK", listOf(TablatureNoteEvent(note.stringNumber, source.coerceIn(0, 24)))))
        }
        val tick = if (source == null) 0 else 2
        add(TablatureScoreEvent(1, tick, 8 - tick, note.art, listOf(target)))
    }
    return TablatureScore(bpm, 2, 4, 2f, 4, 8, 1, events)
}
