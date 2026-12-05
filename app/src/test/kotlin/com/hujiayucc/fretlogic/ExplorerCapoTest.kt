package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.workbench.WorkbenchSession
import com.hujiayucc.fretlogic.workbench.relativeFrets
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.ui.workbench.shouldRetainInactiveWorkbenchPages
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ExplorerCapoTest {
    private val session = WorkbenchSession()
    private val tuning = TuningCatalog.get(TuningPresetId.STANDARD)

    private fun voicings(capo: Int) =
        VoicingGenerator.generateForShape(session.soundingChord(capo), tuning, capo)

    @Test
    fun movingCapoTwoFretsKeepsCShapeAndRaisesItsNotes() {
        val original = assertNotNull(session.selectedVoicing(voicings(0)))
        val moved = assertNotNull(session.selectedVoicing(voicings(2)))

        assertEquals("C", session.capoShape(2).displayName())
        assertEquals("D", moved.chord.displayName())
        assertEquals(listOf(null, 3, 2, 0, 1, 0), moved.relativeFrets())
        assertEquals(listOf(null, 5, 4, 2, 3, 2), moved.strings.map { it.absoluteFret })
        assertEquals(original.strings.map { it.midiNote?.plus(2) }, moved.strings.map { it.midiNote })
        assertEquals(original.strings.map { it.finger }, moved.strings.map { it.finger })
    }

    @Test
    fun aSelectedBarreVoicingMovesWithTheCapo() {
        session.showChord(ChordParser.parse("F")!!)
        val alternative = voicings(0).drop(1).first {
            it.barres.isNotEmpty() && it.strings.all { string -> (string.absoluteFret ?: 0) <= 13 }
        }
        session.selectVoicing(alternative)
        val moved = assertNotNull(session.selectedVoicing(voicings(2)))

        assertEquals(alternative.relativeFrets(), moved.relativeFrets())
        assertEquals(alternative.barres.map { it.copy(absoluteFret = it.absoluteFret + 2) }, moved.barres)
        val highCapo = voicings(11)
        assertTrue(highCapo.isNotEmpty())
        assertTrue(highCapo.all { voicing ->
            voicing.strings.mapNotNull { it.absoluteFret }.all { it in 11..15 }
        })
    }

    @Test
    fun switchingModeKeepsCurrentSoundAndThenLetsTheCapoChangeTheShape() {
        session.changeCapoMode(keepShape = false, capo = 2)
        assertEquals("C", session.capoShape(2).displayName())
        assertEquals("D", session.soundingChord(2).displayName())
        assertEquals("D", session.capoShape(0).displayName())
        assertEquals("D", session.soundingChord(0).displayName())

        session.showChord(ChordParser.parse("C")!!)
        assertEquals("Bb", session.capoShape(2).displayName())
        assertEquals("C", voicings(2).first().chord.displayName())
        session.changeCapoMode(keepShape = true, capo = 2)
        assertEquals("Bb", session.capoShape(2).displayName())
        assertEquals("C", session.soundingChord(2).displayName())
    }

    @Test
    fun aSoundingSlashChordFromAnotherPageKeepsItsBass() {
        session.showSoundingChord(ChordParser.parse("D/A")!!, capo = 2)
        assertEquals("C/G", session.capoShape(2).displayName())
        val voicing = voicings(2).first()
        assertEquals("D/A", voicing.chord.displayName())
        assertEquals(9, voicing.strings.mapNotNull { it.midiNote }.min() % 12)
        assertEquals("E/B", session.soundingChord(4).displayName())
    }

    @Test
    fun inactivePagesStayWarmOnlyOnLargeNonLowRamDevices() {
        val eightGiB = 8L * 1024 * 1024 * 1024

        assertTrue(shouldRetainInactiveWorkbenchPages(isLowRamDevice = false, totalMemoryBytes = eightGiB))
        assertEquals(false, shouldRetainInactiveWorkbenchPages(isLowRamDevice = true, totalMemoryBytes = 16 * eightGiB))
        assertEquals(false, shouldRetainInactiveWorkbenchPages(isLowRamDevice = false, totalMemoryBytes = eightGiB - 1))
    }

}
