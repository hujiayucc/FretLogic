package com.hujiayucc.fretlogic

import android.net.Uri
import android.os.*
import android.view.FrameMetrics
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.hujiayucc.fretlogic.core.audio.playback.WavExporter
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.core.transcribe.api.*
import com.hujiayucc.fretlogic.transcribe.DualTrackSyncController
import com.hujiayucc.fretlogic.ui.pages.ScoresPage
import com.hujiayucc.fretlogic.workbench.*
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import org.junit.*

class PracticePerformanceTest {
    @get:Rule val host = ScoresActivityHostRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun onMain(action: () -> Unit) = instrumentation.runOnMainSync(action)
    private fun awaitState(ms: Long, ready: () -> Boolean) {
        val start = SystemClock.elapsedRealtime()
        while (true) {
            var done = false
            onMain { done = ready() }
            if (done) return
            check(SystemClock.elapsedRealtime() - start < ms) { "Activity or audio unavailable" }
            Thread.sleep(100)
        }
    }

    @Test fun benchmark() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("profile") == "true")
        val activity = requireNotNull(host.launch).activity
        val container = (activity.application as FretLogicApplication).container
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val audio = container.audio
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val session = container.session
        awaitState(10000) { container.ready && container.autosave.status.value != SaveStatus.LOADING }
        check(container.autosave.status.value == SaveStatus.EMPTY)
        val output = File(activity.cacheDir, "practice.csv")
        val samples = CopyOnWriteArrayList<Long>()
        val counts = AtomicInteger()
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            samples.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION))
        }
        val handler = HandlerThread("frames").apply { start() }
        val wav = File(activity.cacheDir, "practice-test.wav")
        val hz = activity.window.decorView.display.refreshRate
        output.writeText("seconds,mode,run,hz,frames,drawsPerSec,p95Ms,slowPercent,pageCommits,heapMiB,driftP95Ms,gc\n")
        val review = androidx.compose.runtime.mutableStateOf(false)
        var sync: DualTrackSyncController? = null
        fun gc() = Debug.getRuntimeStat("art.gc.gc-count")?.toIntOrNull() ?: 0
        try {
            onMain {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                activity.setShowWhenLocked(true)
                activity.setTurnScreenOn(true)
                activity.window.addOnFrameMetricsAvailableListener(listener, Handler(handler.looper))
                activity.setContent { DefaultTestTheme {
                    Column { ScoresPage(container, tuning, null, expandReviews = review.value, onSyncFrame = { sync = it; counts.incrementAndGet() }) }
                } }
            }
            awaitState(12000) { activity.hasWindowFocus() }
            for (duration in listOf(180, 600)) {
                WavExporter.writeMono16BitWav(wav, FloatArray(8000 * duration), 8000)
                val bars = duration / 2
                val notes = List(bars * 8) { i -> TablatureScoreEvent(i / 8 + 1, i % 8 * 2, 2, "PICK",
                    listOf(TablatureNoteEvent(i % 6 + 1, i % 5, velocity = 0.1f))) }
                val score = TablatureScore(120, 4, 4, 4f, 4, 16, bars, notes)
                val raw = RawTranscription(UUID.randomUUID().toString(), Uri.fromFile(wav).toString(),
                    duration.toDouble(), 120f, 0.0, notes.indices.map { RawNoteEvent(50, it * .25, it * .25 + .2, .35f) })
                val history = TranscriptionEditHistory(config = TranscriptionConfig(), score = score,
                    origins = notes.mapIndexed { i, e -> NoteOrigin(e.measure, e.startTick, e.notes.first().stringNumber, listOf(i)) })
                onMain {
                    session.scores.replace(ScoreDocument(ScoreContent.Tab(score), tuning, 0,
                        draft = AudioDraft(raw, history.config, history)))
                    session.playbackPage = WorkbenchPage.SCORES
                }
                awaitState(15000) { sync?.state?.value?.attachedCacheId == raw.cacheId }
                val controller = requireNotNull(sync)
                for (mode in listOf("solo", "dual", "scroll", "seek", "loop", "speed", "review")) {
                    onMain {
                        review.value = mode == "review"
                        controller.stopPlayback()
                        audio.stop()
                        controller.setSpeed(1f)
                        controller.setAbLoop(0L, if (mode == "loop") 1200L else null)
                        controller.seekToAudioMs(0)
                        if (mode == "solo") audio.startTablature(score, tuning, 0, countIn = false)
                        else controller.togglePlayPause()
                    }
                    Thread.sleep(1100)
                    repeat(3) { run ->
                        samples.clear()
                        counts.set(0)
                        val startGc = gc()
                        val start = SystemClock.elapsedRealtime()
                        val drift = mutableListOf<Double>()
                        repeat(15) { index ->
                            if (mode == "scroll" && index % 7 == 0 && device.currentPackageName == activity.packageName) {
                                val y = device.displayHeight / 2
                                val delta = if (index == 7) 300 else -300
                                device.swipe(350, y, 350, y + delta, 10)
                            }
                            onMain {
                                if (index % 5 == 0) when (mode) {
                                    "seek" -> controller.seekToAudioMs((2 + index * 3) * 1000L)
                                    "speed" -> controller.setSpeed(.5f + index / 20f)
                                }
                                if (mode != "solo") audio.currentScoreTimeSec()?.let {
                                    drift += abs(controller.currentAudioPositionMs() - it * 1000)
                                }
                            }
                            Thread.sleep(100)
                        }
                        val elapsed = SystemClock.elapsedRealtime() - start
                        val frames = samples.sorted()
                        check(frames.isNotEmpty()) { "No rendered frames: $duration $mode" }
                        val p95 = frames.getOrNull(frames.size * 95 / 100)?.div(1e6)
                        val memory = Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) shr 20 }
                        val deviation = drift.sorted().getOrNull(drift.size * 95 / 100)
                        val slow = 100.0 * frames.count { it > 1e9 / hz } / maxOf(1, frames.size)
                        output.appendText(listOf(duration, mode, run, hz, frames.size, frames.size * 1000.0 / elapsed,
                            p95, slow, counts.get(), memory, deviation, gc() - startGc).joinToString(",") + "\n")
                    }
                }
                onMain { controller.stopPlayback(); controller.detachDraft(); audio.stop() }
            }
        } finally {
            onMain {
                activity.window.removeOnFrameMetricsAvailableListener(listener)
                sync?.stopPlayback()
                audio.stop()
                session.scores.replace()
            }
            handler.quitSafely()
            wav.delete()
        }
    }
}
