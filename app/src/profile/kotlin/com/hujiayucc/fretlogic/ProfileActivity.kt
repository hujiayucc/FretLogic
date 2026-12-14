package com.hujiayucc.fretlogic
import android.net.Uri
import android.os.*
import android.view.FrameMetrics
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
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
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import android.view.MotionEvent
import com.hujiayucc.fretlogic.ui.theme.FretLogicTheme
import com.hujiayucc.fretlogic.core.audio.playback.PracticeConfig
import kotlinx.coroutines.*
/** Isolated profile APK only. Uses synthetic data and dispatches gestures to its own window. */
class ProfileActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        lifecycleScope.launch {
            try {
                benchmark()
                android.util.Log.i(TAG, "done")
            } catch (e: Exception) {
                android.util.Log.e(TAG, "failed", e)
                if (e is CancellationException) throw e
            } finally { finish() }
        }
    }
    private suspend fun swipe(direction: Int) {
        val view = window.decorView
        val down = SystemClock.uptimeMillis()
        for (i in 0..12) {
            val action = when (i) {
                0 -> MotionEvent.ACTION_DOWN
                12 -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                view.width * .35f, view.height * (.5f + direction * i / 60f), 0)
            dispatchTouchEvent(event)
            event.recycle()
            delay(12)
        }
    }
    private suspend fun benchmark() {
        val activity = this
        val container = (application as FretLogicApplication).container
        val soak = intent.getBooleanExtra("soak", false)
        val seconds = intent.getIntExtra("seconds", 30).coerceIn(2, 60)
        val repeats = intent.getIntExtra("repeats", 3).coerceIn(1, 3)
        val audio = container.audio
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val session = container.session
        withTimeout(15000) {
            while (!container.ready || container.autosave.status.value == SaveStatus.LOADING) delay(50)
        }
        // The profile applicationId is private to this synthetic fixture.
        container.autosave.discard()
        val prefs = container.preferences
        val samples = java.util.concurrent.ConcurrentLinkedQueue<Long>()
        val counts = AtomicInteger()
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            samples.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION))
        }
        val handler = HandlerThread("frames").apply { start() }
        val wav = File(activity.cacheDir, "practice-test.wav")
        val hz = activity.window.decorView.display.refreshRate
        fun record(row: String) = android.util.Log.i(TAG, row)
        record("seconds,mode,run,hz,frames,drawsPerSec,p95Ms,slowPercent,pageCommits,heapMiB,driftP95Ms,gc,startNs,endNs")
        val review = androidx.compose.runtime.mutableStateOf(false)
        var sync: DualTrackSyncController? = null
        fun gc() = Debug.getRuntimeStat("art.gc.gc-count")?.toIntOrNull() ?: 0
        try {
            run {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                activity.window.addOnFrameMetricsAvailableListener(listener, Handler(handler.looper))
                activity.setContent { FretLogicTheme(prefs.theme, prefs.darkMode, prefs.performance, prefs.glassMotion) {
                    Column { ScoresPage(container, tuning, null, expandReviews = review.value, onSyncFrame = { sync = it; counts.incrementAndGet() }) }
                } }
            }
            withTimeout(15000) { while (!hasWindowFocus()) delay(50) }
            for (duration in if (soak) listOf(600) else listOf(180, 600)) {
                WavExporter.writeMono16BitWav(wav, FloatArray(8000 * duration), 8000)
                val bars = duration / 2
                val notes = List(bars * 8) { i -> TablatureScoreEvent(i / 8 + 1, i % 8 * 2, 2, "PICK",
                    listOf(TablatureNoteEvent(i % 6 + 1, i % 5, velocity = 0.1f))) }
                val score = TablatureScore(120, 4, 4, 4f, 4, 16, bars, notes)
                val raw = RawTranscription(UUID.randomUUID().toString(), Uri.fromFile(wav).toString(),
                    duration.toDouble(), 120f, 0.0, notes.indices.map { RawNoteEvent(50, it * .25, it * .25 + .2, .35f) })
                val history = TranscriptionEditHistory(config = TranscriptionConfig(), score = score,
                    origins = notes.mapIndexed { i, e -> NoteOrigin(e.measure, e.startTick, e.notes.first().stringNumber, listOf(i)) })
                run {
                    session.scores.replace(ScoreDocument(ScoreContent.Tab(score), tuning, 0,
                        draft = AudioDraft(raw, history.config, history)))
                    session.playbackPage = WorkbenchPage.SCORES
                }
                withTimeout(15000) { while (sync?.state?.value?.attachedCacheId != raw.cacheId) delay(50) }
                val controller = requireNotNull(sync)
                for (mode in if (soak) listOf("soak") else listOf("solo", "dual", "scroll", "seek", "loop", "speed", "review")) {
                    run {
                        review.value = mode == "review"
                        controller.stopPlayback()
                        audio.stop()
                        controller.endPractice()
                        controller.setSpeed(1f)
                        controller.setAbLoop(0L, if (mode == "loop") 1200L else null)
                        controller.seekToAudioMs(0)
                        if (mode == "solo") audio.startTablature(score, tuning, 0, countIn = false)
                        else if (mode == "loop") controller.beginPractice(PracticeConfig(0, 0, 84, 120, 3, 5), 0, 2000, 120)
                        else {
                            if (soak) controller.setAbLoop(0, 590000)
                            controller.togglePlayPause()
                        }
                    }
                    delay(3000)
                    repeat(if (soak) 20 else repeats) { run ->
                        samples.clear()
                        counts.set(0)
                        val startGc = gc()
                        val startNs = SystemClock.elapsedRealtimeNanos()
                        val start = SystemClock.elapsedRealtime()
                        val drift = mutableListOf<Double>()
                        var index = 0
                        var action = 0
                        while (SystemClock.elapsedRealtime() - start < seconds * 1000L) {
                            check(hasWindowFocus()) { "Lost foreground" }
                            if (index++ % 10 == 0) {
                                when (mode) {
                                    "scroll" -> swipe(if (action % 2 == 0) -1 else 1)
                                    "seek" -> controller.seekToAudioMs((action * 7L % 120) * 1000)
                                    "speed" -> controller.setSpeed(listOf(.5f, .7f, .75f, 1f)[action % 4])
                                    "review" -> {
                                        val draft = requireNotNull(session.scores.value.document.draft)
                                        val mark = setOf(action % 8)
                                        session.scores.update { it.copy(document = it.document.copy(
                                            draft = draft.copy(reviewed = if (draft.reviewed.containsAll(mark)) draft.reviewed - mark else draft.reviewed + mark))) }
                                        if (action % 5 == 0) controller.seekToAudioMs(action * 2000L)
                                    }
                                }
                                action++
                            }
                            if (mode != "solo") audio.currentScoreTimeSec()?.let {
                                drift += abs(controller.currentAudioPositionMs() - it * 1000)
                            }
                            delay(100)
                        }
                        val endNs = SystemClock.elapsedRealtimeNanos()
                        val elapsed = SystemClock.elapsedRealtime() - start
                        val frames = samples.sorted()
                        check(frames.isNotEmpty()) { "No rendered frames: $duration $mode" }
                        val p95 = frames.getOrNull(frames.size * 95 / 100)?.div(1e6)
                        val memory = Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) shr 20 }
                        val deviation = drift.sorted().getOrNull(drift.size * 95 / 100)
                        val slow = 100.0 * frames.count { it > 1e9 / hz } / maxOf(1, frames.size)
                        record(listOf(duration, mode, run, hz, frames.size, frames.size * 1000.0 / elapsed,
                            p95, slow, counts.get(), memory, deviation, gc() - startGc, startNs, endNs).joinToString(","))
                    }
                }
                run { controller.stopPlayback(); controller.detachDraft(); audio.stop() }
            }
        } finally {
            run {
                activity.window.removeOnFrameMetricsAvailableListener(listener)
                sync?.stopPlayback()
                audio.stop()
                session.scores.replace()
            }
            handler.quitSafely()
            wav.delete()
        }
    }
    companion object { private const val TAG = "FretProfile" }
}
