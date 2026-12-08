package com.hujiayucc.fretlogic.core.transcribe.mapping

import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent

object SamePitchStringSwitcher {

    fun nextAlternativePosition(
        event: TablatureScoreEvent,
        targetNote: TablatureNoteEvent,
        tuningMidi: List<Int>,
        capoFret: Int = 0,
        maxFret: Int = 22
    ): TablatureNoteEvent? {
        val stringCount = tuningMidi.size
        val curStringIdx = stringCount - targetNote.stringNumber
        if (curStringIdx !in tuningMidi.indices) return null

        val soundingMidi = tuningMidi[curStringIdx] + capoFret + targetNote.fret
        val maxWrittenFret = (maxFret - capoFret).coerceAtLeast(12)
        val occupiedStrings = event.notes
            .filterNot { it === targetNote || (it.stringNumber == targetNote.stringNumber && it.fret == targetNote.fret) }
            .mapTo(hashSetOf()) { it.stringNumber }

        val candidates = tuningMidi.indices.mapNotNull { s ->
            val stringNumber = stringCount - s
            if (stringNumber in occupiedStrings) return@mapNotNull null
            val fret = soundingMidi - (tuningMidi[s] + capoFret)
            if (fret in 0..maxWrittenFret) stringNumber to fret else null
        }.sortedBy { it.first }

        if (candidates.size <= 1) return null
        val curPos = candidates.indexOfFirst { it.first == targetNote.stringNumber && it.second == targetNote.fret }
        val next = candidates[(curPos + 1) % candidates.size]
        return targetNote.copy(stringNumber = next.first, fret = next.second)
    }
}
