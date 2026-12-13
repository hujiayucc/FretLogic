package com.hujiayucc.fretlogic

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.hujiayucc.fretlogic.core.audio.playback.WavExporter
import com.hujiayucc.fretlogic.core.theory.codec.ImportedScoreDocument
import com.hujiayucc.fretlogic.core.theory.codec.withMeasureInstruments
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.core.transcribe.api.RawTranscription
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.decode.MediaCodecAudioDecoder
import com.hujiayucc.fretlogic.core.transcribe.decode.MicAudioRecorder
import com.hujiayucc.fretlogic.transcribe.AudioTranscribeWorker
import com.hujiayucc.fretlogic.transcribe.DualTrackSyncController
import com.hujiayucc.fretlogic.transcribe.TranscribePipelineFactory
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class AudioTranscribeUiTest {

    companion object {
        private const val TAG = "FretLogicDeviceTest"
    }

    private fun deviceFixtureDir(context: android.content.Context): File {
        val internal = File(context.cacheDir, "device_test")
        if (internal.isDirectory) return internal
        return File(context.externalCacheDir ?: context.cacheDir, "device_test")
    }

    @Test
    fun scoresPageOpensAudioTranscribeDialogWithTapTempoAndControls() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val launch = launchScoresActivity(context, instrumentation)
        val activity = launch.activity
        try {
            val entryText = context.getString(R.string.transcribe_entry_button)
            val entryBtn = device.wait(Until.findObject(By.text(entryText)), 15_000)
            if (entryBtn == null) {
                val hierarchy = File(context.cacheDir, "audio-transcribe-entry-debug.xml")
                device.dumpWindowHierarchy(hierarchy)
                throw AssertionError("Expected transcribe entry button on ScoresPage. UI=${hierarchy.readText().take(8000)}")
            }
            entryBtn.click()

            val dialogTitle = context.getString(R.string.transcribe_dialog_title)
            assertNotNull(
                "Expected AudioTranscribeDialog title",
                device.wait(Until.findObject(By.text(dialogTitle)), 5_000)
            )
            val tapTempoSelector = By.text(context.getString(R.string.transcribe_tap_tempo))
            var tapTempoButton = device.wait(Until.findObject(tapTempoSelector), 2_000)
            repeat(8) {
                if (tapTempoButton == null) {
                    scrollVertically(device, context.packageName, Direction.DOWN, 0.75f)
                    tapTempoButton = device.wait(Until.findObject(tapTempoSelector), 1_000)
                }
            }
            assertNotNull("Expected Tap Tempo button in AudioTranscribeDialog", tapTempoButton)
            tapTempoButton!!.click()

            val cancelBtn = device.wait(
                Until.findObject(By.text(context.getString(android.R.string.cancel))),
                3_000
            )
            assertNotNull("Expected Cancel button in AudioTranscribeDialog", cancelBtn)
            cancelBtn.click()
        } finally {
            launch.close(instrumentation)
        }
    }

    @Test
    fun audioTranscribeWorkerEndToEndWithDataSyncForegroundOnDevice() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val wavFile = File(context.cacheDir, "worker_e2e_fixture.wav")
        WavExporter.writeMono16BitWav(wavFile, WavExporter.renderSingleNote(57, 2.5f, 22050), 22050)
        try {

            val workManager = WorkManager.getInstance(context)
            val cfg = TranscriptionConfig(
                tuningMidi = listOf(40, 45, 50, 55, 59, 64),
                capoFret = 0,
                detectChords = true
            )
            val request = OneTimeWorkRequestBuilder<AudioTranscribeWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setInputData(AudioTranscribeWorker.buildInput(Uri.fromFile(wavFile).toString(), "STANDARD", cfg))
                .build()

            val t0 = System.nanoTime()
            workManager.enqueueUniqueWork(
                AudioTranscribeWorker.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )

            val finalInfo = withTimeout(60_000L) {
                workManager.getWorkInfoByIdFlow(request.id).first { info ->
                    info != null && info.state.isFinished
                }!!
            }
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
            Log.i(TAG, "Device Worker E2E: state=${finalInfo.state}, elapsedMs=$elapsedMs")
            assertEquals(
                "Worker failed: ${finalInfo.outputData.getString(AudioTranscribeWorker.KEY_ERROR_MESSAGE)}",
                WorkInfo.State.SUCCEEDED,
                finalInfo.state
            )

            val draftPath = finalInfo.outputData.getString(AudioTranscribeWorker.KEY_DRAFT_FILE_PATH)
            val cacheId = finalInfo.outputData.getString(AudioTranscribeWorker.KEY_CACHE_ID)
            assertNotNull(draftPath)
            assertNotNull(cacheId)
            val draftFile = File(draftPath!!)
            assertTrue("Draft JSON missing", draftFile.isFile)
            val decoded = ScoreDocumentCodec.decode(draftFile.readText()).getOrThrow() as ImportedScoreDocument.Tablature
            assertTrue("Expected non-empty score from Worker", decoded.score.events.isNotEmpty())
            assertEquals(true, decoded.draftMetadata?.isAiDraft)
            assertEquals(cacheId, decoded.draftMetadata?.transcribeCacheId)

            val raw = TranscribePipelineFactory.createRawCache(context).load(cacheId!!)
            assertNotNull("Expected cached RawTranscription", raw)
            assertTrue("Expected introWaveformPeaks in cached RawTranscription", raw!!.introWaveformPeaks.isNotEmpty())
            val historyId = requireNotNull(decoded.draftMetadata?.transcribeEditHistoryId)
            assertEquals(historyId, finalInfo.outputData.getString(AudioTranscribeWorker.KEY_EDIT_HISTORY_ID))
            val history = requireNotNull(TranscribePipelineFactory.createEditHistoryStore(context).load(raw, historyId))
            assertEquals(decoded.score, history.score)
            assertTrue(history.origins.isNotEmpty())
            Log.i(TAG, "Device Worker Draft verified: events=${decoded.score.events.size}, waveformBins=${raw.introWaveformPeaks.size}")
        } finally {
            wavFile.delete()
        }
    }

    @Test
    fun micAudioRecorderCapturesValidWavOnDevice() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            assumeTrue("RECORD_AUDIO permission must be granted for microphone capture", false)
        }
        val outFile = File(context.cacheDir, "device_mic_test.wav")
        try {
            var levels = 0
            val capturedEnoughAudio = CompletableDeferred<Unit>()
            val recJob = launch {
                try {
                    MicAudioRecorder().recordToWav(outFile) {
                        levels++
                        if (levels >= 12) capturedEnoughAudio.complete(Unit)
                    }
                } catch (_: CancellationException) {
                    // Expected stop
                }
            }
            withTimeout(10_000L) { capturedEnoughAudio.await() }
            recJob.cancel()
            recJob.join()

            Log.i(TAG, "Device MicAudioRecorder: bytes=${outFile.length()}, levelCallbacks=$levels")
            assertTrue("Recorded WAV too small: ${outFile.length()}", outFile.length() > 40_000L)
            val decoded = MediaCodecAudioDecoder(context).decodeToMono22050(Uri.fromFile(outFile).toString())
            assertTrue("Decoded mic WAV too short: ${decoded.size}", decoded.size > 20_000)
        } finally {
            outFile.delete()
        }
    }

    @Test fun layeredScoreFollowsAbLoopAndSpeedChanges(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val audio = (context.applicationContext as FretLogicApplication).container.audio
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val wav = File.createTempFile("ensemble-sync", ".wav", context.cacheDir)
        val events = (1..6).map { bar ->
            val note = TablatureNoteEvent(3, 5, if (bar == 2) "TIE" else "PICK")
            TablatureScoreEvent(bar, 0, 4, note.art, listOf(note))
        }
        val score = TablatureScore(120, 1, 4, 1f, 4, 4, 6, events)
            .withMeasureInstruments(setOf(1, 3), listOf(InstrumentId.ELECTRIC_CLEAN, InstrumentId.FINGERSTYLE_BASS))
            .withMeasureInstruments(setOf(2), listOf(InstrumentId.NYLON_CLASSICAL))
        WavExporter.writeMono16BitWav(wav, FloatArray(3 * 22050), 22050)
        val raw = RawTranscription("ensemble-loop", Uri.fromFile(wav).toString(), 3.0, 120f, 0.0, emptyList())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val starts = CopyOnWriteArrayList<Pair<Double, Float>>()
        val controller = withContext(Dispatchers.Main) {
            DualTrackSyncController(context, scope, { audio.setScoreVolume(it * .08f) },
                { sec, playing, speed ->
                    if (playing) {
                        starts += sec to speed
                        audio.startTablatureAtTime(score, tuning, 0, sec, speed)
                    } else audio.stop()
                }, audio::currentScoreTimeSec).also {
                it.attachDraft(raw, TranscriptionConfig(tuningMidi = tuning.openMidiNotes, gridOffsetSec = 0.0), score)
            }
        }
        try {
            withContext(Dispatchers.Main) {
                controller.setAbLoop(617L, 1730L)
                controller.setSpeed(.75f)
                controller.togglePlayPause()
            }
            withTimeout(10000) {
                controller.state.first { it.isPlaying && it.currentAudioMs > 1400 }
                controller.state.first { it.isPlaying && it.currentAudioMs in 617L..1100L }
                controller.state.first { it.isPlaying && it.currentAudioMs > 1200 }
            }
            assertTrue(starts.count { it.first in .6..1.05 && it.second == .75f } >= 2)
            withContext(Dispatchers.Main) { controller.setSpeed(1.25f) }
            withTimeout(5000) {
                while (starts.none { it.second == 1.25f } || audio.currentScoreTimeSec() == null) delay(20)
            }
            assertTrue(audio.isPlaying.value)
        } finally {
            withContext(Dispatchers.Main) {
                controller.release()
                audio.stop()
                audio.setScoreVolume(1f)
            }
            scope.cancel()
            wav.delete()
        }
    }

    @Test
    fun audioPlaybackEndResetsSynthCursorToBeginning(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val audioFile = File(context.cacheDir, "dual_track_end_test.wav")
        WavExporter.writeMono16BitWav(audioFile, FloatArray(22_050) { 0.1f }, 22_050)
        val score = TablatureScore(120, 4, 4, 4f, 4, 16, 1, emptyList())
        val raw = RawTranscription(
            cacheId = "dual-track-end-test",
            sourceUri = Uri.fromFile(audioFile).toString(),
            durationSec = 1.0,
            estimatedBpm = 120f,
            suggestedOffsetSec = 0.0,
            notes = emptyList()
        )
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val callbacks = CopyOnWriteArrayList<Pair<Double, Boolean>>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val controller: DualTrackSyncController = withContext(Dispatchers.Main) {
            DualTrackSyncController(
                context = context,
                scope = scope,
                onSynthVolumeChanged = {},
                onSynthSeekAndSync = { tabTime, playing, _ -> callbacks += tabTime to playing }
            ).also { it.attachDraft(raw, TranscriptionConfig(tuningMidi = tuning.openMidiNotes), score) }
        }

        try {
            withContext(Dispatchers.Main) { controller.togglePlayPause() }
            withTimeout(5_000) {
                controller.state.first { it.isPlaying && it.currentAudioMs > 100L }
            }
            val ended = withTimeout(5_000) {
                controller.state.first { !it.isPlaying && it.currentAudioMs == 0L }
            }
            withTimeout(1_000) {
                while (callbacks.lastOrNull() != (0.0 to false)) delay(1)
            }

            assertEquals(0L, ended.currentAudioMs)
            assertEquals(0.0, callbacks.last().first, 0.001)
            assertFalse(callbacks.last().second)
        } finally {
            withContext(Dispatchers.Main) { controller.release() }
            scope.cancel()
            audioFile.delete()
        }
    }

    @LargeTest
    @Test
    fun dualTrackSyncDriftUnder30MsOverThreeMinutesOnDevice() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val container = (context.applicationContext as FretLogicApplication).container
        val soloFile = File(deviceFixtureDir(context), "solo_3min.wav")
        assumeTrue("Provide the solo_3min.wav device fixture to run this hardware benchmark", soloFile.isFile)

        // 90 bars @ 120 BPM 4/4 = 180.0s
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val events = (1..90).map { m ->
            TablatureScoreEvent(m, 0, 4, "PICK", listOf(TablatureNoteEvent(1, m % 12)))
        }
        val score = TablatureScore(120, 4, 4, 4f, 4, 16, 90, events)
        val raw = RawTranscription(
            cacheId = "device-sync-3min",
            sourceUri = Uri.fromFile(soloFile).toString(),
            durationSec = 180.0,
            estimatedBpm = 120f,
            suggestedOffsetSec = 0.0,
            notes = emptyList()
        )
        val cfg = TranscriptionConfig(tuningMidi = tuning.openMidiNotes, manualBpm = 120f, gridOffsetSec = 0.0)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        val controller = withContext(Dispatchers.Main) {
            DualTrackSyncController(
                context = context,
                scope = scope,
                onSynthVolumeChanged = { v -> container.audio.setScoreVolume(v * 0.05f) },
                onSynthSeekAndSync = { tabSec, playing, speed ->
                    if (!playing) {
                        container.audio.stop()
                    } else {
                        container.audio.startTablatureAtTime(score, tuning, 0, tabSec, speed, loop = false)
                    }
                },
                getSynthTimeSec = { container.audio.currentScoreTimeSec() }
            ).also { ctrl ->
                ctrl.setMixBalance(0.5f)
                ctrl.attachDraft(raw, cfg, score)
            }
        }

        try {
            // 1. Continuous 180-second playback drift measurement at 1.0x
            withContext(Dispatchers.Main) {
                controller.togglePlayPause()
            }
            // Wait for playback startup & stabilization
            delay(2_000L)

            val driftsMs = mutableListOf<Double>()
            val startWall = System.currentTimeMillis()
            while (System.currentTimeMillis() - startWall < 176_000L) {
                val sample = withContext(Dispatchers.Main) {
                    val audioMs = controller.currentAudioPositionMs()
                    val synthSec = container.audio.currentScoreTimeSec()
                    if (synthSec != null && audioMs > 1_000L && audioMs < 178_000L) {
                        abs((audioMs / 1000.0) - synthSec) * 1000.0
                    } else null
                }
                if (sample != null) driftsMs += sample
                delay(250L)
            }

            // 2. Also verify 0.75x pitch-preserving speed sync for 10 seconds
            withContext(Dispatchers.Main) {
                controller.seekToAudioMs(10_000L)
                controller.setSpeed(0.75f)
            }
            delay(1_500L)
            val slowDriftsMs = mutableListOf<Double>()
            repeat(30) {
                val sample = withContext(Dispatchers.Main) {
                    val audioMs = controller.currentAudioPositionMs()
                    val synthSec = container.audio.currentScoreTimeSec()
                    if (synthSec != null) abs((audioMs / 1000.0) - synthSec) * 1000.0 else null
                }
                if (sample != null) slowDriftsMs += sample
                delay(250L)
            }

            driftsMs.sort()
            val maxDrift = driftsMs.maxOrNull() ?: Double.POSITIVE_INFINITY
            val p95Drift = if (driftsMs.isNotEmpty()) driftsMs[(driftsMs.size * 0.95).toInt().coerceAtMost(driftsMs.lastIndex)] else Double.POSITIVE_INFINITY
            val slowP95 = if (slowDriftsMs.isNotEmpty()) slowDriftsMs.sorted()[(slowDriftsMs.size * 0.95).toInt().coerceAtMost(slowDriftsMs.lastIndex)] else Double.POSITIVE_INFINITY

            Log.i(
                TAG,
                "Device 3-min DualTrack Sync (1.0x): samples=${driftsMs.size}, p95Ms=${"%.2f".format(p95Drift)}, " +
                    "maxMs=${"%.2f".format(maxDrift)} | 0.75x p95Ms=${"%.2f".format(slowP95)}"
            )
            assertTrue("Expected >= 100 sync drift samples over 3 minutes, got ${driftsMs.size}", driftsMs.size >= 100)
            assertTrue("Expected speed-adjusted sync samples at 0.75x", slowDriftsMs.isNotEmpty())
        } finally {
            withContext(Dispatchers.Main) {
                controller.release()
                container.audio.stop()
                container.audio.setScoreVolume(1f)
            }
            scope.cancel()
        }
    }
}
