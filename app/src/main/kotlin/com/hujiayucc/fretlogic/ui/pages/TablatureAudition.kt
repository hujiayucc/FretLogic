package com.hujiayucc.fretlogic.ui.pages

import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique.*
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId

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

/** A one-measure preview must not modify the editor, its clipboard, or the global bank. */
internal fun TablatureScore.auditionMeasure(measure: Int, ids: List<InstrumentId>): TablatureScore {
    val clip = copyMeasures(setOf(measure)).getOrThrow()
    val phrase = if (clip.slices.single().events.isEmpty()) {
        techniquePhrase(TablatureNoteEvent(3, 5), bpm)
    } else {
        TablatureScore(bpm, timeSignatureNumerator, beatUnit, beatsPerBar, ticksPerBeat, measureTicks, 1, emptyList())
            .withReplacedMeasuresFrom(1, clip).getOrThrow()
    }
    return phrase.withMeasureInstruments(setOf(1), ids)
}
