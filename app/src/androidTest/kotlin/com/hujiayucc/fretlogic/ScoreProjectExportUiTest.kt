package com.hujiayucc.fretlogic

import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.lifecycle.ViewModelProvider
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.ui.pages.*
import com.hujiayucc.fretlogic.ui.shared.LocalWorkbenchPageActive
import com.hujiayucc.fretlogic.workbench.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ScoreProjectExportUiTest {
    @get:Rule val compose = createScoresActivityComposeRule()

    private fun showEditor(): ScoreEditorViewModel {
        val activity = compose.activity
        val container = (activity.application as FretLogicApplication).container
        compose.waitUntil(10000) { container.ready }
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        // Use a private editor so the test cannot replace the user's autosave.
        val editor = ScoreEditorViewModel(ScoreEditorStore(), { _, _ -> error("Unexpected transcription") })
        compose.runOnUiThread {
            activity.setContent {
                DefaultTestTheme {
                    // Suppress the device's recovery prompt and supply picker results directly.
                    CompositionLocalProvider(LocalWorkbenchPageActive provides false) {
                        Column { ScoresPage(container, tuning, null, editor = editor) }
                    }
                }
            }
        }
        return editor
    }

    @Test fun exportDialogShowsTheCurrentStepAndOnlyOffersSafeCancellation() {
        val activity = compose.activity
        val step = mutableStateOf(ExportPhase.PREPARING to ExportKind.MIDI)
        var cancellations = 0
        compose.runOnUiThread {
            activity.setContent {
                DefaultTestTheme {
                    ExportProgressDialog(step.value.first, step.value.second) { cancellations++ }
                }
            }
        }
        val cancel = compose.onNodeWithText(activity.getString(R.string.label_cancel))
        compose.onNodeWithText(activity.getString(R.string.export_preparing)).assertIsDisplayed()
        cancel.assertIsEnabled()
        for (kind in ExportKind.entries) {
            compose.runOnIdle { step.value = ExportPhase.RENDERING to kind }
            val title = if (kind == ExportKind.PROJECT) activity.getString(R.string.export_packaging)
                else activity.getString(R.string.export_format_progress, if (kind == ExportKind.XML) "MusicXML" else kind.name)
            compose.onNodeWithText(title).assertIsDisplayed()
        }
        cancel.performClick()
        compose.runOnIdle {
            assertEquals(1, cancellations)
            step.value = ExportPhase.COPYING to ExportKind.XML
        }
        compose.onNodeWithText(activity.getString(R.string.export_saving)).assertIsDisplayed()
        cancel.assertDoesNotExist()
    }

    @Test fun mp3BetweenWavAndJsonExportsPlayableStereoAudio() {
        val editor = showEditor()
        val activity = compose.activity
        val model = compose.runOnIdle { ViewModelProvider(activity)[ScoreExportViewModel::class.java] }
        val tab = TablatureScore(120, 4, 4, 4f, 4, 16, 1, emptyList(), listOf(1))
            .withNoteAt(1, 0, 2, TablatureNoteEvent(2, 5)).getOrThrow()
        compose.runOnIdle { editor.replace(ScoreDocument(ScoreContent.Tab(tab))) }
        compose.onNodeWithContentDescription(activity.getString(R.string.score_export_menu)).performClick()
        fun item(id: Int) = compose.onNodeWithText(activity.getString(id))
        fun top(id: Int) = item(id).fetchSemanticsNode().positionInRoot.y
        assertTrue(top(R.string.score_export_wav) < top(R.string.score_export_mp3))
        assertTrue(top(R.string.score_export_mp3) < top(R.string.score_export_json))
        item(R.string.score_export_mp3).assertIsEnabled().performClick()
        val file = File.createTempFile("score-", ".mp3", activity.cacheDir)
        val extractor = MediaExtractor()
        try {
            compose.runOnIdle {
                val picker = requireNotNull(model.beginPicker())
                assertEquals("audio/mpeg", picker.type)
                assertEquals("FretLogic-score.mp3", picker.getStringExtra(Intent.EXTRA_TITLE))
                model.destination(activity.applicationContext, Uri.fromFile(file))
            }
            compose.waitUntil(15000) { !model.busy }
            assertEquals(R.string.score_exported, model.message)
            extractor.setDataSource(file.path)
            val format = extractor.getTrackFormat(0)
            assertEquals("audio/mpeg", format.getString(MediaFormat.KEY_MIME))
            assertEquals(2, format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
            assertEquals(48000, format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
            extractor.selectTrack(0)
            assertTrue(extractor.advance())
        } finally {
            extractor.release()
            file.delete()
        }
    }

    @Test fun projectMenuExportsLatestJsonImportAndFreezesItAtClick() {
        val editor = showEditor()
        val activity = compose.activity
        val container = (activity.application as FretLogicApplication).container
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val model = compose.runOnIdle { ViewModelProvider(activity)[ScoreExportViewModel::class.java] }
        val file = File.createTempFile("project-import-", ".fretlogic", activity.cacheDir)
        try {
            val menu = compose.onNodeWithContentDescription(activity.getString(R.string.score_export_menu))
            menu.assertIsNotEnabled()
            for (fret in listOf(3, 7)) {
                val tab = TablatureScore(90 + fret, 4, 4, 4f, 4, 16, 2, emptyList(), listOf(2))
                    .withNoteAt(1, 4, 1, TablatureNoteEvent(1, fret)).getOrThrow()
                val json = ScoreDocumentCodec.encodeTablature(tab, tuning.id, tuning.openMidiNotes, 2, tab.bpm)
                val imported = ScoreDocumentCodec.decode(json).getOrThrow() as ImportedScoreDocument.Tablature
                compose.runOnIdle { editor.importDocument(imported, container) }
                menu.assertIsEnabled().performClick()
                compose.onNodeWithText(activity.getString(R.string.project_save)).performClick()
                compose.runOnIdle {
                    assertEquals(ExportKind.PROJECT, model.kind)
                    assertEquals(imported.score, model.request?.doc?.tab)
                    assertEquals(editor.state.value.revision, model.request?.revision)
                    assertNotNull(model.beginPicker())
                    editor.replace()
                    model.destination(activity.applicationContext, Uri.fromFile(file))
                }
                compose.waitUntil(5000) { !model.busy }
                assertEquals(R.string.score_exported, model.message)
                assertTrue(file.length() > 0)
                val restored = file.inputStream().use { ScoreProject.read(activity, it, emptyList()) }
                assertEquals(imported.score, restored.tab)
                assertEquals(2, restored.capo)
                assertEquals(tab.bpm, restored.tempo)
            }
        } finally {
            file.delete()
        }
    }
}
