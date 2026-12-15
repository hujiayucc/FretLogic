package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.ui.pages.duplicateBar
import com.hujiayucc.fretlogic.ui.pages.moveBar
import com.hujiayucc.fretlogic.workbench.WorkbenchSession
import com.hujiayucc.fretlogic.workbench.restoreTransposition
import com.hujiayucc.fretlogic.workbench.transposeSnapshot
import kotlin.test.*

class WorkbenchEditingTest {
    @Test fun movingAndCopyingPreserveBarDataAndOriginalIds() {
        val initial = WorkbenchSession().progression
        val moved = initial.moveBar(0, 2)
        assertEquals(listOf(1, 2, 0, 3).map(initial.bars::get), moved.bars)
        assertEquals(initial, moved.moveBar(2, 0))
        assertSame(initial, initial.moveBar(-1, 0))
        assertSame(initial, initial.moveBar(0, initial.bars.size))
        val duplicate = moved.duplicateBar(2)
        assertEquals(moved.bars[2], duplicate.bars[3].copy(id = moved.bars[2].id))
        assertEquals(duplicate.bars.size, duplicate.bars.distinctBy { it.id }.size)
        assertEquals(moved.bars, duplicate.bars.filterIndexed { i, _ -> i != 3 })
    }

    @Test fun transpositionUndoRestoresExactStateAndRejectsNewerEdits() {
        val session = WorkbenchSession()
        session.selectedBar = 2
        session.selectedVoicingFrets = listOf(null, 3, 2, 0, 1, 0)
        val before = session.transposeSnapshot(0)
        session.keyRoot = requireNotNull(ChordParser.parse("G")).root
        session.mode = ScaleMode.DORIAN
        session.replaceProgression(session.progression.moveBar(1, 3))
        session.showSoundingChord(session.progression.bars.first().chord, 2)
        val applied = session.transposeSnapshot(2)
        assertFalse(session.restoreTransposition(before, applied, 3))
        session.selectedBar = 0
        assertFalse(session.restoreTransposition(before, applied, 2))
        session.selectedBar = 2
        assertTrue(session.restoreTransposition(before, applied, 2))
        assertEquals(before, session.transposeSnapshot(0))
    }

    @Test fun recentChordsAreBoundedAndKeepTheLatestOccurrence() {
        val session = WorkbenchSession()
        val values = listOf("C", "G", "F", "Em", "Am", "D", "E", "F7", "C7", "Dm", "G").map {
            requireNotNull(ChordParser.parse(it))
        }
        values.forEach(session::rememberSoundingChord)
        assertEquals(values.reversed().distinct().take(9), session.recentChords)
    }
}
