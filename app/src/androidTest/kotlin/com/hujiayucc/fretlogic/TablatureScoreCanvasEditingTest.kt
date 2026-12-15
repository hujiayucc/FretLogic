package com.hujiayucc.fretlogic

import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.foundation.layout.Box
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.core.theory.codec.TablatureChordMark
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.ui.components.TablatureScoreCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TablatureScoreCanvasEditingTest {
    @get:Rule val compose = createScoresActivityComposeRule()

    @Test
    fun performanceModeSelectsTheBarAndNeverEntersEditing() {
        val activity = compose.activity
        val score = TablatureScore(96, 4, 4, 4f, 4, 16, 1, emptyList(), listOf(1))
        val selections = mutableListOf<Int>()
        activity.setContent {
            DefaultTestTheme {
                TablatureScoreCanvas(
                    score, null, "staff", performanceMode = true,
                    onSelectBar = { selections += it },
                    onEditCell = { _, _, _ -> error("Performance mode opened a note") },
                    onEditChord = { _, _ -> error("Performance mode opened a chord") },
                    onLongPressMeasure = { error("Performance mode entered multi-select") },
                    onAddCell = { _, _, _, _ -> error("Performance mode added a note") }
                )
            }
        }
        val row = compose.onNodeWithContentDescription(activity.getString(R.string.score_import_tab_measure, 1))
        row.performTouchInput { click(Offset(width * 0.4f, 32.dp.toPx())) }
        row.performTouchInput { longClick(Offset(width * 0.4f, 12.dp.toPx())) }
        compose.onNodeWithContentDescription(activity.getString(R.string.score_cell_input_fret)).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(0, 0), selections) }
    }

    @Test
    fun quickEntryCommitsThenAdvancesOneDurationWithoutLosingFocus() {
        val activity = compose.activity
        var score by mutableStateOf(TablatureScore(96, 4, 4, 4f, 4, 16, 1, emptyList(), listOf(1)))
        val notes = mutableListOf<Pair<Int, Int>>()
        activity.setContent {
            DefaultTestTheme {
                TablatureScoreCanvas(
                    score, null, "staff",
                    onAddTimedCell = { bar, tick, string, value, duration ->
                        val note = TablatureNoteEvent(string, value.toInt(), durationTicks = duration)
                        notes += tick to note.fret
                        score.withNoteAt(bar, tick, string, note).getOrThrow().also { score = it }
                    }
                )
            }
        }
        val row = compose.onNodeWithContentDescription(activity.getString(R.string.score_import_tab_measure, 1))
        row.performTouchInput { click(Offset(width * 0.25f, 32.dp.toPx())) }
        val input = compose.onNodeWithContentDescription(activity.getString(R.string.score_cell_input_fret))
        input.performTextInput("12")
        compose.onNodeWithContentDescription(activity.getString(R.string.ui_next_step)).assertIsEnabled().performClick()
        input.performTextInput("7")
        input.performImeAction()
        input.assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(12, 7), notes.map { it.second })
            assertEquals(4, notes.last().first - notes.first().first)
            assertEquals(2, score.events.sumOf { it.notes.size })
        }
    }

    @Test
    fun enteringFretAtAnEmptyCellKeepsNotesThatFollowIt() {
        val activity = compose.activity
        val score = TablatureScore(
            bpm = 96,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 1,
            events = listOf(
                TablatureScoreEvent(
                    measure = 1,
                    startTick = 12,
                    durationTicks = 4,
                    art = "PICK",
                    notes = listOf(TablatureNoteEvent(stringNumber = 1, fret = 3))
                )
            )
        )
        var editedScore by mutableStateOf(score)
        var addedCell by mutableStateOf<Triple<Int, Int, Int>?>(null)
        compose.activity.setContent {
            DefaultTestTheme {
                Box(Modifier) {
                    TablatureScoreCanvas(
                        score = editedScore,
                        tick = null,
                        description = activity.getString(R.string.view_tab),
                        onEditCell = { _, _, _ -> error("The tapped cell is empty") },
                        onAddCell = { measure, tick, stringNumber, fret ->
                            addedCell = Triple(measure, tick, stringNumber)
                            editedScore = editedScore.withNoteAt(
                                measure,
                                tick,
                                stringNumber,
                                TablatureNoteEvent(stringNumber, fret.toInt())
                            ).getOrThrow()
                        }
                    )
                }
            }
        }

        val measure = compose.onNodeWithContentDescription(
            activity.getString(R.string.score_import_tab_measure, 1)
        )
        val measureWidth = measure.fetchSemanticsNode().size.width.toFloat()
        measure.performTouchInput {
            click(Offset(measureWidth * 0.2f, with(compose.density) { 27.dp.toPx() }))
        }

        val fretInput = compose.onNodeWithContentDescription(activity.getString(R.string.score_cell_input_fret))
        fretInput.fetchSemanticsNode()
        fretInput.performTextInput("12")
        fretInput.performImeAction()

        compose.runOnIdle {
            val inserted = requireNotNull(addedCell)
            assertEquals(1, inserted.first)
            assertTrue(inserted.second < 12)
            assertEquals(1, inserted.third)
            assertTrue(editedScore.events.any { event ->
                event.measure == 1 && event.startTick == inserted.second &&
                    event.notes.any { note -> note.stringNumber == 1 && note.fret == 12 }
            })
            assertTrue(editedScore.events.any { event ->
                event.measure == 1 && event.startTick == 12 &&
                    event.notes.any { note -> note.stringNumber == 1 && note.fret == 3 }
            })
        }
    }

    @Test
    fun tappingChordHeaderSupportsAddingAndSelectingMultipleChordsInOneMeasure() {
        val activity = compose.activity
        var score by mutableStateOf(
            TablatureScore(
                bpm = 96,
                timeSignatureNumerator = 4,
                beatUnit = 4,
                beatsPerBar = 4f,
                ticksPerBeat = 4,
                measureTicks = 16,
                measureCount = 1,
                events = listOf(
                    TablatureScoreEvent(1, 0, 8, "PICK", listOf(TablatureNoteEvent(1, 0))),
                    TablatureScoreEvent(1, 8, 8, "PICK", listOf(TablatureNoteEvent(2, 1)))
                )
            )
        )
        var requestedChord by mutableStateOf<Pair<Int, Int>?>(null)
        compose.activity.setContent {
            DefaultTestTheme {
                Box(Modifier) {
                    TablatureScoreCanvas(
                        score = score,
                        tick = null,
                        description = activity.getString(R.string.view_tab),
                        onSelectBar = {},
                        onEditChord = { measure, tick -> requestedChord = measure to tick }
                    )
                }
            }
        }

        val measure = compose.onNodeWithContentDescription(
            activity.getString(R.string.score_import_tab_measure, 1)
        )
        val headerY = with(compose.density) { 12.dp.toPx() }
        val leftWidth = measure.fetchSemanticsNode().size.width.toFloat()
        measure.performTouchInput { click(Offset(leftWidth * 0.15f, headerY)) }
        compose.runOnIdle {
            assertEquals(1 to 0, requestedChord)
            score = score.withChordMark(TablatureChordMark(1, 0, "C")).getOrThrow()
        }

        compose.waitForIdle()
        val updatedWidth = measure.fetchSemanticsNode().size.width.toFloat()
        measure.performTouchInput { click(Offset(updatedWidth * 0.85f, headerY)) }
        compose.runOnIdle {
            val second = requireNotNull(requestedChord)
            assertEquals(1, second.first)
            assertTrue("Expected an unoccupied later beat in measure 1, got $second", second.second > 0)
        }
    }

    @Test
    fun multiSelectTappingTogglesMeasuresWithoutOpeningCellEditor() {
        val activity = compose.activity
        val score = TablatureScore(
            bpm = 96,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 2,
            events = emptyList(),
            systemEndMeasures = listOf(2),
            chordMarks = listOf(TablatureChordMark(1, 0, "C"))
        )
        val toggled = mutableListOf<Int>()
        var openedCell = false
        var openedChord = false
        compose.activity.setContent {
            DefaultTestTheme {
                Box(Modifier) {
                    TablatureScoreCanvas(
                        score = score,
                        tick = null,
                        description = activity.getString(R.string.view_tab),
                        multiSelectEnabled = true,
                        selectedMeasureNumbers = setOf(1),
                        onSelectBar = {},
                        onToggleMeasureSelection = { toggled += it },
                        onEditChord = { _, _ -> openedChord = true },
                        onAddCell = { _, _, _, _ -> openedCell = true }
                    )
                }
            }
        }

        val row = compose.onNodeWithContentDescription(
            activity.getString(R.string.score_measure_range, 1, 2)
        )
        val rowWidth = row.fetchSemanticsNode().size.width.toFloat()
        val stringY = with(compose.density) { 32.dp.toPx() }
        row.performTouchInput { click(Offset(rowWidth * 0.2f, stringY)) }
        row.performTouchInput { click(Offset(rowWidth * 0.8f, stringY)) }

        compose.runOnIdle {
            assertEquals(listOf(1, 2), toggled)
            assertTrue(!openedCell && !openedChord)
        }
    }

    @Test
    fun tappingMeasureNumberSelectsBarWithoutOpeningChordEditor() {
        val activity = compose.activity
        val score = TablatureScore(
            bpm = 96,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 2,
            events = emptyList(),
            systemEndMeasures = listOf(2),
            chordMarks = listOf(TablatureChordMark(1, 0, "C"))
        )
        var selectedBar by mutableStateOf<Int?>(null)
        var openedChord by mutableStateOf<Pair<Int, Int>?>(null)
        compose.activity.setContent {
            DefaultTestTheme {
                Box(Modifier) {
                    TablatureScoreCanvas(
                        score = score,
                        tick = null,
                        description = activity.getString(R.string.view_tab),
                        onSelectBar = { selectedBar = it },
                        onEditChord = { measure, tick -> openedChord = measure to tick }
                    )
                }
            }
        }

        val row = compose.onNodeWithContentDescription(
            activity.getString(R.string.score_measure_range, 1, 2)
        )
        val numberX = with(compose.density) { 24.dp.toPx() }
        val numberY = with(compose.density) { 10.dp.toPx() }
        row.performTouchInput { click(Offset(numberX, numberY)) }

        compose.runOnIdle {
            assertEquals(0, selectedBar)
            assertEquals(null, openedChord)
        }
    }
}
