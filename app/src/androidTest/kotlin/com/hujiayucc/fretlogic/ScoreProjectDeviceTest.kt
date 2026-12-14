package com.hujiayucc.fretlogic

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.hujiayucc.fretlogic.ui.pages.*
import androidx.test.platform.app.InstrumentationRegistry
import com.hujiayucc.fretlogic.core.audio.playback.WavExporter
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.core.transcribe.api.*
import com.hujiayucc.fretlogic.data.WorkbenchPreferences
import com.hujiayucc.fretlogic.workbench.*
import java.io.*
import java.nio.file.Files
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class ScoreProjectDeviceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
    private val score = TablatureScore(120, 4, 4, 4f, 4, 16, 2, emptyList(), listOf(2))
        .withNoteAt(1, 4, 1, TablatureNoteEvent(1, 3)).getOrThrow()
    private val doc = ScoreDocument(ScoreContent.Tab(score), tuning, 0, 120).select(2)

    @Test fun exportSurvivesRecreationAndWritesOnlyFrozenInput() {
        val file = File.createTempFile("rotated", ".json", context.cacheDir)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val host = launchScoresActivity(context, instrumentation)
        var recreated: MainActivity? = null
        try {
            runBlocking {
                lateinit var old: ScoreExportViewModel
                val input = ExportInput(doc, tuning, 0, 120, WorkbenchPreferences(), emptyList(), emptyList(), 1)
                withContext(Dispatchers.Main) {
                    old = ViewModelProvider(host.activity)[ScoreExportViewModel::class.java]
                    old.start(input, ExportKind.PROJECT, true)
                    old.confirm(true)
                    assertNotNull(old.beginPicker())
                    host.activity.recreate()
                }
                withTimeout(10000) {
                    while (recreated == null) {
                        delay(50)
                        recreated = withContext(Dispatchers.Main) {
                            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                                .filterIsInstance<MainActivity>().firstOrNull { it !== host.activity }
                        }
                    }
                }
                withContext(Dispatchers.Main) {
                    val model = ViewModelProvider(requireNotNull(recreated))[ScoreExportViewModel::class.java]
                    assertSame(old, model)
                    assertSame(input, model.request)
                    assertTrue(model.clip)
                    assertEquals(ExportPhase.WAITING, model.phase)
                    assertNull(model.beginPicker())
                    model.destination(context, null)
                    assertFalse(model.busy)
                    model.start(input, ExportKind.JSON)
                    assertNotNull(model.beginPicker())
                    model.destination(context, Uri.fromFile(file))
                    model.destination(context, Uri.fromFile(file))
                }
                withTimeout(5000) { while (old.busy) delay(50) }
                assertEquals(120, ScoreDocumentCodec.decode(file.readText()).getOrThrow().bpm)
            }
        } finally {
            instrumentation.runOnMainSync { recreated?.finish() }
            host.close(instrumentation)
            file.delete()
        }
    }

    @Test fun stalePickerAfterProcessDeathCannotWrite() {
        val state = SavedStateHandle(mapOf("exportActive" to true))
        val model = ScoreExportViewModel(state)
        val file = File.createTempFile("untouched", ".json", context.cacheDir)
        try {
            file.writeText("original")
            model.destination(context, Uri.fromFile(file))
            assertEquals("original", file.readText())
            assertEquals(R.string.export_interrupted, model.message)
            assertFalse(model.busy)
        } finally { file.delete() }
    }

    @Test fun unavailableSourceSurvivesAutosaveAndCanBeRetried() = runBlocking<Unit> {
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "missing-audio").toFile()
        val owner = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val file = File(dir, "test.wav")
        val raw = RawTranscription(UUID.randomUUID().toString(), Uri.fromFile(file).toString(), 2.0, 120f, .1, emptyList())
        try {
            withTimeout(10000) {
                val store = ScoreEditorStore()
                val saved = ScoreAutosaveStore(context, store, owner, dir) { WorkbenchPreferences() }
                saved.status.first { it == SaveStatus.EMPTY }
                withContext(Dispatchers.Main) {
                    store.replace(doc.copy(draft = AudioDraft(raw, TranscriptionConfig(), null)))
                    store.update { it.copy(sourceCheck = SourceCheck(raw, false)) }
                    saved.flush()
                }
                saved.status.first { it == SaveStatus.SAVED }
                val next = ScoreEditorStore()
                val restored = ScoreAutosaveStore(context, next, owner, dir) { WorkbenchPreferences() }
                restored.status.first { it == SaveStatus.RESTORE }
                withContext(Dispatchers.Main) { restored.restore() }
                val retained = requireNotNull(next.value.document.draft).raw
                assertEquals(raw.sourceUri, retained.sourceUri)
                assertFalse(canReadSource(context, retained))
                WavExporter.writeMono16BitWav(file, FloatArray(16000), 8000)
                assertTrue(canReadSource(context, retained))
            }
        } finally {
            owner.coroutineContext.job.cancelAndJoin()
            dir.deleteRecursively()
        }
    }

    @Test fun saveRestoreAndCorruption() = runBlocking<Unit> {
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "autosave-test").toFile()
        val owners = mutableListOf<CoroutineScope>()
        fun open(editor: ScoreEditorStore): ScoreAutosaveStore {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            owners += scope
            return ScoreAutosaveStore(context, editor, scope, dir) { WorkbenchPreferences() }
        }
        try {
            withTimeout(15000) {
                val editor = ScoreEditorStore()
                val store = open(editor)
                store.status.first { it == SaveStatus.EMPTY }
                withContext(Dispatchers.Main) {
                    editor.replace(doc)
                    editor.commit(doc.withTab(score.copy(bpm = 130)))
                    editor.undo()
                    editor.redo()
                    store.flush()
                }
                store.status.first { it == SaveStatus.SAVED }
                owners.last().cancel()
                val newEditor = ScoreEditorStore()
                val second = open(newEditor)
                second.status.first { it == SaveStatus.RESTORE }
                withContext(Dispatchers.Main) { second.restore() }
                assertEquals(130, newEditor.value.document.tab?.bpm)
                assertEquals(2, newEditor.value.document.selectedMeasure)
                assertTrue(newEditor.value.undo.isEmpty())
                owners.last().coroutineContext.job.cancelAndJoin()
                val file = File(dir, "current.json")
                file.writeText("{")
                val broken = open(ScoreEditorStore())
                broken.status.first { it == SaveStatus.DAMAGED }
                assertEquals("{", file.readText())
                withContext(Dispatchers.Main) { broken.discard() }
                broken.status.first { it == SaveStatus.EMPTY }
                assertFalse(file.exists())
            }
        } finally {
            owners.forEach { it.cancel() }
            dir.deleteRecursively()
        }
    }

    @Test fun reviewOnlyChangesNeverSeekOrRestartPlayback() = runBlocking<Unit> {
        val file = File.createTempFile("review", ".wav", context.cacheDir)
        WavExporter.writeMono16BitWav(file, FloatArray(22050 * 4), 22050)
        val owner = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val raw = RawTranscription(UUID.randomUUID().toString(), Uri.fromFile(file).toString(), 4.0, 120f, 0.0, emptyList())
        val config = TranscriptionConfig()
        var starts = 0
        val controller = withContext(Dispatchers.Main) {
            com.hujiayucc.fretlogic.transcribe.DualTrackSyncController(context, owner, {},
                { _, playing, _ -> if (playing) starts++ }).apply {
                attachDraft(raw, config, score)
                togglePlayPause()
            }
        }
        try {
            withTimeout(8000) { controller.state.first { it.isPlaying && it.currentAudioMs > 100 } }
            withContext(Dispatchers.Main) {
                val before = starts
                assertTrue(before > 0)
                val original = AudioDraft(raw, config, null)
                repeat(8) { index ->
                    val marked = original.copy(reviewed = setOf(index))
                    controller.updateScore(score, marked.config)
                }
                assertEquals(before, starts)
                assertTrue(controller.state.value.isPlaying)
                controller.updateScore(score.copy(bpm = 130), config.copy(manualBpm = 130f))
                assertTrue(starts > before)
            }
        } finally {
            withContext(Dispatchers.Main) { controller.release() }
            owner.cancel()
            file.delete()
        }
    }

    @Test fun dualPracticeCountsFullLoopsAndRestoresSpeed() = runBlocking<Unit> {
        val file = File.createTempFile("practice", ".wav", context.cacheDir)
        WavExporter.writeMono16BitWav(file, FloatArray(22050 * 3), 22050)
        val owner = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val raw = RawTranscription(UUID.randomUUID().toString(), Uri.fromFile(file).toString(), 3.0, 120f, 0.0, emptyList())
        val controller = withContext(Dispatchers.Main) {
            com.hujiayucc.fretlogic.transcribe.DualTrackSyncController(context, owner, {}, { _, _, _ -> }).apply {
                attachDraft(raw, TranscriptionConfig(), score)
                setSpeed(.75f)
                beginPractice(com.hujiayucc.fretlogic.core.audio.playback.PracticeConfig(0, 0, 90, 120, 1, 15),
                    500L, 1100L, 120)
            }
        }
        try {
            withTimeout(8000) {
                controller.state.first { it.currentAudioMs in 600L..850L }
                withContext(Dispatchers.Main) { controller.seekToAudioMs(1000L) }
                controller.state.first { it.currentAudioMs in 500L..750L && it.practiceRound == 1 }
                controller.state.first { it.practiceRound == 2 && it.speed == .875f }
                controller.state.first { it.practiceRound == 3 && it.speed == 1f }
            }
            withContext(Dispatchers.Main) {
                controller.stopPlayback()
                controller.endPractice()
                assertEquals(.75f, controller.state.value.speed, .0001f)
                assertNull(controller.state.value.loopStartMs)
            }
        } finally {
            withContext(Dispatchers.Main) { controller.release() }
            owner.cancel()
            file.delete()
        }
    }

    @Test fun onlySelectedFramesTravel() = runBlocking<Unit> {
        val source = File.createTempFile("source", ".wav", context.cacheDir)
        var imported: File? = null
        try {
            // The selected second is silent. Both adjacent seconds contain sound.
            WavExporter.writeMono16BitWav(source, FloatArray(3 * 22050) {
                if (it in 22050 until 44100) 0f else 0.75f
            }, 22050)
            val raw = RawTranscription(UUID.randomUUID().toString(), Uri.fromFile(source).toString(),
                1.0, 120f, 0.0, emptyList(), 1.0, 2.0)
            val cfg = TranscriptionConfig(clipStartSec = 1.0, clipEndSec = 2.0)
            val draft = AudioDraft(raw, cfg, TranscriptionEditHistory(config = cfg, score = score))
            val json = ScoreDocumentCodec.encodeTablature(score, tuning.id, tuning.openMidiNotes, 0, score.bpm)
            for (audio in listOf(false, true)) {
                val output = ByteArrayOutputStream()
                ScoreProject.write(context, doc.copy(draft = draft), json, audio, output)
                val bytes = output.toByteArray()
                ZipInputStream(bytes.inputStream()).use { zip ->
                    while (true) {
                        val name = zip.nextEntry?.name ?: break
                        if (name.endsWith(".json")) {
                            val data = zip.readBytes().decodeToString()
                            assertFalse(data.contains(raw.cacheId) || data.contains(source.path))
                        }
                    }
                }
                val restored = requireNotNull(ScoreProject.read(context, bytes.inputStream(), emptyList()).draft)
                assertEquals(draft.history, restored.history)
                assertEquals(1.0, restored.originalStart, 0.0)
                assertEquals(0.0, restored.raw.clipStartSec, 0.0)
                assertEquals(audio, restored.raw.sourceUri.isNotEmpty())
                if (audio) {
                    val file = File(requireNotNull(Uri.parse(restored.raw.sourceUri).path))
                    imported = file
                    val data = file.readBytes()
                    assertTrue(kotlin.math.abs(data.size - (44 + 22050 * 4)) <= 4)
                    assertTrue(data.drop(44).all { it.toInt() == 0 })
                }
            }
        } finally {
            source.delete()
            imported?.delete()
        }
    }
}
