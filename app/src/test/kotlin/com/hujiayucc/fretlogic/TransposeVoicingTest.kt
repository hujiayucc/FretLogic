package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.core.theory.codec.RomanOrChordTextProgressionCodec
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.ProgressionPresetId
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.core.theory.util.PitchSpelling
import com.hujiayucc.fretlogic.ui.pages.miniChordDiagramMarkerY
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TransposeVoicingTest {
    @Test
    fun cMajorFirstDegreeUsesTheOpenCShapeOnAllSixStrings() {
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val cRoot = ChordParser.parse("C")!!.root
        val progression = RomanOrChordTextProgressionCodec(cRoot, ScaleMode.MAJOR)
            .decode("I").getOrThrow()
        val voicing = assertNotNull(
            VoicingGenerator.generate(progression.bars.single().chord, tuning, capo = 0, limit = 1).firstOrNull()
        )

        assertEquals("C", voicing.chord.displayName())
        assertEquals(listOf(null, 3, 2, 0, 1, 0), voicing.strings.map { it.displayFret(voicing.capo) })
        assertEquals((0..5).toList(), voicing.strings.map { it.stringIndex })
    }

    @Test
    fun builtInTransposedChordsHaveSixStringsAndAllMarkersInsideTheDiagram() {
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val top = 6f
        val bottom = 39f
        val markerRadius = 2.5f
        val openIndicatorHeight = 9f

        for ((preset, romanChords) in PresetCatalog.progressionRomanFormulas) {
            val mode = if (preset in setOf(
                    ProgressionPresetId.MINOR_II_V_I,
                    ProgressionPresetId.ANDALUSIAN
                )) ScaleMode.NATURAL_MINOR else ScaleMode.MAJOR
            for (root in PitchSpelling.CIRCLE_OF_FIFTHS.map { it.majorPrimary }) {
                val progression = RomanOrChordTextProgressionCodec(root, mode)
                    .decode(romanChords.joinToString(" - ")).getOrThrow()
                assertEquals(romanChords.size, progression.bars.size)

                for (bar in progression.bars) {
                    val voicing = assertNotNull(
                        VoicingGenerator.generate(bar.chord, tuning, capo = 0, limit = 1).firstOrNull(),
                        "No voicing for ${bar.chord.displayName()} in ${root.displayName()}"
                    )
                    assertEquals(6, voicing.strings.size, bar.chord.displayName())
                    assertEquals((0..5).toList(), voicing.strings.map { it.stringIndex }, bar.chord.displayName())

                    voicing.strings.mapNotNull { it.displayFret(voicing.capo) }.forEach { fret ->
                        val markerY = miniChordDiagramMarkerY(
                            fret,
                            voicing.baseDisplayFret,
                            voicing.fretRowCount,
                            top,
                            bottom,
                            markerRadius,
                            openIndicatorHeight
                        )
                        assertTrue(markerY - markerRadius >= top, "Marker for fret $fret is above the diagram")
                        assertTrue(markerY + markerRadius <= bottom, "Marker for fret $fret is below the diagram")
                    }
                }
            }
        }
    }

    @Test
    fun openStringsAreVisuallySeparatedFromFirstFretMarkers() {
        val top = 6f
        val bottom = 39f
        val radius = 2.5f
        val openBand = 9f
        val openY = miniChordDiagramMarkerY(0, 1, 4, top, bottom, radius, openBand)
        val firstFretY = miniChordDiagramMarkerY(1, 1, 4, top, bottom, radius, openBand)

        assertTrue(firstFretY - openY > radius * 2, "Open-string and first-fret markers overlap")
    }
}
