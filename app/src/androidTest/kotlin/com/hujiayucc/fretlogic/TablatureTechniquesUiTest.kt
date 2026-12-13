package com.hujiayucc.fretlogic

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId
import com.hujiayucc.fretlogic.core.theory.model.PerformanceMode
import com.hujiayucc.fretlogic.ui.components.*
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.ui.pages.TablatureCellEditorDialog
import com.hujiayucc.fretlogic.ui.pages.TablatureCellPosition
import com.hujiayucc.fretlogic.ui.pages.editTabCell
import com.hujiayucc.fretlogic.ui.theme.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class TablatureTechniquesUiTest {
    @get:Rule val compose = createScoresActivityComposeRule()

    private fun example(): TablatureScore {
        val events = buildList {
            fun at(bar: Int, tick: Int, vararg notes: TablatureNoteEvent) {
                add(TablatureScoreEvent(bar, tick, 4, "CHORD", notes.toList()))
            }
            at(1, 0, TablatureNoteEvent(1, 10), TablatureNoteEvent(3, 0, chordReference = true),
                TablatureNoteEvent(4, 0, "DEAD_NOTE"), TablatureNoteEvent(6, 10, "SLIDE_IN"))
            at(1, 4, TablatureNoteEvent(1, 12, "HAMMER"), TablatureNoteEvent(4, 12, "BEND_HALF_UP"))
            at(1, 8, TablatureNoteEvent(1, 10, "PULL"), TablatureNoteEvent(2, 10, "VIBRATO_WIDE"))
            at(1, 12, TablatureNoteEvent(1, 24, "LEGATO_SLIDE"), TablatureNoteEvent(3, 12), TablatureNoteEvent(5, 12))
            at(2, 0, TablatureNoteEvent(1, 24, "TIE"), TablatureNoteEvent(3, 10, "SLIDE_DOWN"), TablatureNoteEvent(5, 14, "HAMMER"))
            at(2, 4, TablatureNoteEvent(1, 12, "HARMONIC"))
            at(2, 8, TablatureNoteEvent(2, 5, "ARTIFICIAL_HARM", harmonicNodeFret = 17), TablatureNoteEvent(4, 7, "PINCH_HARM"))
            at(2, 12, TablatureNoteEvent(3, 12, "TAPPED_HARM"), TablatureNoteEvent(6, 10, "SLIDE_OUT"))
            at(3, 0, TablatureNoteEvent(1, 15, "BEND_UP_REL"), TablatureNoteEvent(5, 12, "VIBRATO"))
            at(3, 4, TablatureNoteEvent(4, 10, "PREBEND_REL"))
            at(3, 8, TablatureNoteEvent(1, 11, "BEND_HOLD_UP"), TablatureNoteEvent(6, 16, "TAP"))
            at(3, 12, TablatureNoteEvent(1, 14, "BEND_QUARTER"), TablatureNoteEvent(2, 15, "GHOST_NOTE"))
        }
        return TablatureScore(96, 4, 4, 4f, 4, 16, 3, events, listOf(1, 2, 3),
            listOf(TablatureChordMark(1, 0, "Cmaj7"), TablatureChordMark(1, 8, "Dm7"), TablatureChordMark(2, 0, "Em")),
            techniqueSpans = listOf(
                TablatureTechniqueSpan("PALM_MUTE", TablaturePosition(1, 0), TablaturePosition(2, 3)),
                TablatureTechniqueSpan("LET_RING", TablaturePosition(2, 4), TablaturePosition(3, 7))
            )).withEditedEvents(events).getOrThrow()
    }

    @Test fun tabTechniquesAppearInAllPalettesAndAtLargeFontScale() {
        val activity = compose.activity
        compose.waitUntil(10000) { (activity.application as FretLogicApplication).container.ready }
        val example = example().withMeasureInstruments(setOf(2), InstrumentId.entries)
            .withMeasureInstruments(setOf(3), listOf(InstrumentId.NYLON_CLASSICAL))
        var palette by mutableStateOf(AppThemeStyle.CLASSIC_STUDIO to DarkModePreference.LIGHT)
        var scale by mutableFloatStateOf(1f)
        var contrast = 0f
        var selectedContrast = 0f
        activity.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                FretLogicTheme(palette.first, palette.second, PerformanceMode.POWER_SAVER) { tokens ->
                    SideEffect {
                        contrast = tabContrast(tokens.boardText, tokens.fretboardBg)
                        selectedContrast = tabContrast(tabAccent(tokens.accentColor, tokens.boardText, tokens.fretboardBg), tokens.fretboardBg)
                    }
                    TablatureScoreCanvas(example, null, "technique sheet")
                }
            }
        }
        val sheet = compose.onNodeWithContentDescription("technique sheet")
        val first = compose.onNodeWithContentDescription(activity.getString(R.string.score_import_tab_measure, 1), useUnmergedTree = true)
        compose.onNodeWithContentDescription(activity.getString(R.string.sound_bass),
            substring = true, useUnmergedTree = true).assertExists()
        val initialHeight = first.fetchSemanticsNode().size.height
        for (style in AppThemeStyle.entries) for (mode in listOf(DarkModePreference.LIGHT, DarkModePreference.DARK)) {
            compose.runOnIdle { palette = style to mode }
            val bitmap = sheet.captureToImage().asAndroidBitmap()
            assertTrue("$palette text contrast $contrast", contrast >= 4.5f)
            assertTrue("$palette highlight contrast $selectedContrast", selectedContrast >= 4.5f)
            val file = File(activity.cacheDir, "tab-${style.debugId}-$mode.png")
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        compose.runOnIdle { scale = 1.5f }
        assertTrue(first.fetchSemanticsNode().size.height > initialHeight)
        val large = sheet.captureToImage().asAndroidBitmap()
        File(activity.cacheDir, "tab-large.png").outputStream().use { assertTrue(large.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Test fun techniqueMenuValidatesConnectionsAndOnlyCommitsOnSave() {
        val activity = compose.activity
        compose.waitUntil(10000) { (activity.application as FretLogicApplication).container.ready }
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val original = example()
        var score by mutableStateOf(original)
        var open by mutableStateOf(true)
        var saves = 0
        activity.setContent {
            FretLogicTheme(AppThemeStyle.CLASSIC_STUDIO, DarkModePreference.LIGHT, PerformanceMode.POWER_SAVER) {
                if (open) TablatureCellEditorDialog(
                    TablatureCellPosition(1, 4, 1), score, 24, tuning, 0, emptyMap(),
                    onAudition = { _, _, _, _ -> }, onInsertBeat = { _, _ -> }, onDeleteBeat = { _, _ -> },
                    onDeleteNote = {},
                    onSave = { cell, old, tick, string, fret, art, reference, duration, sync, edit ->
                        val note = TablatureNoteEvent(string, fret, art, chordReference = reference, durationTicks = duration)
                        score = score.editTabCell(cell, old, tick, note, sync, edit).getOrThrow()
                        saves++
                        open = false
                    },
                    onDismiss = { open = false }
                )
            }
        }
        fun button(id: Int) = compose.onNodeWithText(activity.getString(id))
        fun select(id: Int) {
            compose.onNodeWithContentDescription(activity.getString(R.string.tab_choose_technique)).performClick()
            button(id).performScrollTo().performClick()
        }
        select(R.string.tab_tie)
        button(R.string.score_cell_save_note).assertIsNotEnabled()
        button(R.string.tab_clear_technique).performClick()
        button(R.string.score_cell_save_note).assertIsEnabled()
        button(R.string.label_cancel).performClick()
        compose.runOnIdle {
            assertEquals(0, saves)
            assertSame(original, score)
            open = true
        }
        select(R.string.tab_legato)
        button(R.string.score_cell_save_note).performClick()
        compose.runOnIdle {
            assertEquals(1, saves)
            assertEquals("LEGATO_SLIDE", score.techniqueSpans.single { it.end.stringNumber == 1 }.art)
            open = true
        }
        button(R.string.tab_clear_technique).performClick()
        button(R.string.score_cell_save_note).performClick()
        compose.runOnIdle {
            assertEquals(2, saves)
            assertEquals(original.techniqueSpans, score.techniqueSpans)
            assertEquals("PICK", score.events.first { it.measure == 1 && it.startTick == 4 }.notes.first().art)
        }
    }

    @Test fun backAndCancelDiscardValidInlineTextAndExpandKeepsItUncommitted() {
        val activity = compose.activity
        compose.waitUntil(10000) { (activity.application as FretLogicApplication).container.ready }
        val score = TablatureScore(96, 4, 4, 4f, 4, 16, 1, emptyList())
        val committed = mutableListOf<String>()
        var expanded: String? = null
        activity.setContent {
            FretLogicTheme(AppThemeStyle.LIQUID_GLASS, DarkModePreference.DARK, PerformanceMode.POWER_SAVER) {
                TablatureScoreCanvas(score, null, "staff", onAddCell = { _, _, _, value -> committed += value },
                    onExpandCell = { _, _, _, draft -> expanded = draft })
            }
        }
        val row = compose.onNodeWithContentDescription(activity.getString(R.string.score_import_tab_measure, 1), useUnmergedTree = true)
        val field = compose.onNodeWithContentDescription(activity.getString(R.string.score_cell_input_fret))
        fun input() {
            row.performTouchInput { click(Offset(width * 0.4f, 32.dp.toPx())) }
            field.performTextInput("24")
        }
        input()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        field.assertDoesNotExist()
        input()
        compose.onNodeWithContentDescription(activity.getString(R.string.label_cancel)).performClick()
        field.assertDoesNotExist()
        input()
        compose.onNodeWithContentDescription(activity.getString(R.string.tab_choose_technique)).performClick()
        compose.runOnIdle {
            assertTrue(committed.isEmpty())
            assertEquals("24", expanded)
        }
    }
}
