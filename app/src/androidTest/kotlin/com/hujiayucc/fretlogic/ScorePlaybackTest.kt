package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.application.AppContainer
import android.graphics.BitmapFactory
import android.view.WindowManager
import androidx.test.platform.app.InstrumentationRegistry
import com.hujiayucc.fretlogic.ui.score.recognizeScoreBitmapResult
import com.hujiayucc.fretlogic.core.audio.model.AudioQualityMode
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.playback.ScorePcmRenderer
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId
import com.hujiayucc.fretlogic.core.theory.model.RhythmPatternId
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class ScorePlaybackTest {
    // Two bars at 120 BPM, with the same velocities, tuning and balanced mic as the reference WAV.
    private fun phrase(): TablatureScore {
        fun note(string: Int, fret: Int, art: String = "PICK") = TablatureNoteEvent(string, fret, art, 1f)
        fun event(bar: Int, tick: Int, vararg notes: TablatureNoteEvent) =
            TablatureScoreEvent(bar, tick, 1, if (notes.size > 1) "CHORD" else notes.first().art, notes.toList())
        val events = listOf(event(1, 0, note(5, 0), note(2, 1), note(1, 0)),
            event(1, 8, note(3, 2)), event(1, 12, note(3, 4, "HAMMER")), event(1, 16, note(3, 7, "SLIDE")),
            event(1, 24, note(2, 5, "VIBRATO")), event(2, 0, note(2, 7, "BEND_QUARTER")),
            event(2, 8, note(2, 5, "PULL")), event(2, 16, note(6, 0, "PALM_MUTE")), event(2, 24, note(1, 12, "HARMONIC")))
        return TablatureScore(120, 4, 4, 4f, 8, 32, 2, events).withEditedEvents(events).getOrThrow()
    }

    @Test fun strummedChordChangesReachTheFinalBarAndPlayOut() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val shapes = listOf("C", "Am", "F", "G").map {
            VoicingGenerator.generate(requireNotNull(ChordParser.parse(it)), tuning, 0, 1).single()
        }
        val pattern = PresetCatalog.getRhythmPattern(RhythmPatternId.FOLK_STRUM)
        val launch = launchScoresActivity(context, instrumentation)
        val audio = (context.applicationContext as FretLogicApplication).container.audio
        try {
            instrumentation.runOnMainSync {
                launch.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                audio.startScoreProgression(shapes, pattern, 160, false)
                assertTrue(audio.isPlaying.value)
            }
            runBlocking { withTimeout(15_000) {
                audio.playbackTicks.first { it.barIndex == 3 && it.stepIndex == 7 && it.activeStrings.isNotEmpty() }
                audio.isPlaying.first { !it }
            } }
        } finally {
            audio.stop()
            launch.close(instrumentation)
        }
    }

    @Test fun importedSoloPhotoPlaysWithoutUnderruns() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val launch = launchScoresActivity(context, instrumentation)
        val audio = (context.applicationContext as FretLogicApplication).container.audio
        try {
            instrumentation.runOnMainSync { launch.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            val image = instrumentation.context.assets.open("solo_fret_tab.jpg").use(BitmapFactory::decodeStream)
            val full = try {
                runBlocking { requireNotNull(recognizeScoreBitmapResult(context, image).tablature).score }
            } finally { image.recycle() }
            val score = full.copy(measureCount = 4, events = full.events.filter { it.measure <= 4 },
                systemEndMeasures = full.systemEndMeasures.filter { it <= 4 })
            assertEquals(20, full.measureCount)
            val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
            instrumentation.runOnMainSync {
                audio.startTablature(score, tuning, 0, score.bpm, false)
                assertTrue(audio.isPlaying.value)
            }
            runBlocking { withTimeout(35_000) {
                audio.playbackTicks.first { it.barIndex == 3 && it.stepIndex == score.measureTicks - 1 }
                audio.isPlaying.first { !it }
            } }
            android.util.Log.i("ScorePlaybackTest", "Imported TAB underruns = ${audio.lastScoreUnderruns}")
            assertEquals(0, audio.lastScoreUnderruns)
            if (InstrumentationRegistry.getArguments().getString("writePcm") == "true") {
                val bank = SoundBankPreset.ACOUSTIC_STEEL
                val renderer = ScorePcmRenderer.tablature(score, tuning, 0, score.bpm, bank, bank.brightness, false, false, false)
                val block = ShortArray(2048)
                val bytes = ByteBuffer.allocate(block.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                File(context.cacheDir, "imported-tone-test.pcm").outputStream().buffered().use { out ->
                    while (!renderer.finished) {
                        val count = renderer.render(block) {}
                        bytes.clear()
                        for (i in 0 until count * 2) bytes.putShort(block[i])
                        out.write(bytes.array(), 0, bytes.position())
                    }
                }
                File(context.cacheDir, "imported-tone-test.txt").printWriter().use { out ->
                    out.println("${score.bpm} ${score.timeSignatureNumerator} ${score.beatUnit} ${score.ticksPerBeat} ${score.measureTicks}")
                    score.events.forEach { e ->
                        out.println("${e.measure} ${e.startTick} ${e.durationTicks} " +
                            e.notes.joinToString(" ") { "${it.stringNumber}/${it.fret}/${it.art}/${it.velocity}" })
                    }
                }
            }
        } finally {
            audio.stop()
            launch.close(instrumentation)
        }
    }

    @Test fun denseExpressiveTabKeepsUpWithTheDeviceAudioClock() = playDenseScore(AudioQualityMode.AUTO)

    @Test fun ultraQualityPlaysDenseScoreThroughAudioTrack() = playDenseScore(AudioQualityMode.ULTRA_96K_12V)

    @Test fun fiveLayerChangesKeepUpWithTheAudioClock() {
        for (quality in listOf(AudioQualityMode.LOW_POWER_22K_6V, AudioQualityMode.AUTO, AudioQualityMode.ULTRA_96K_12V)) {
            playDenseScore(quality, ensemble = true)
        }
    }

    private fun playDenseScore(quality: AudioQualityMode, ensemble: Boolean = false) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val events = buildList {
            for (bar in 1..6) for (beat in 0..3) {
                val notes = (1..6).map { string ->
                    val art = listOf("SLIDE", "VIBRATO", "BEND_UP", "PICK")[(string + beat) % 4]
                    TablatureNoteEvent(string, 3 + (string + beat) % 6, art, 0.84f)
                }
                add(TablatureScoreEvent(bar, beat * 8, 8, "CHORD", notes))
            }
        }
        val plain = TablatureScore(144, 4, 4, 4f, 8, 32, 6, events)
        val score = if (ensemble) plain
            .withMeasureInstruments(setOf(1, 2, 4, 5), InstrumentId.entries)
            .withMeasureInstruments(setOf(3), listOf(InstrumentId.ELECTRIC_OVERDRIVE)) else plain
        val launch = launchScoresActivity(context, instrumentation)
        val container = (context.applicationContext as FretLogicApplication).container
        val audio = container.audio
        val original = container.preferences.audioQuality
        try {
            instrumentation.runOnMainSync {
                launch.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                container.applyPreviewPreferences { p -> p.copy(audioQuality = quality) }
                audio.qualityMode = quality
                audio.startTablature(score, tuning, 0, 144, false)
                assertTrue(audio.isPlaying.value)
            }
            runBlocking { withTimeout(35_000) {
                audio.playbackTicks.first { it.barIndex == 5 && it.stepIndex >= 24 }
                audio.isPlaying.first { !it }
            } }
            android.util.Log.i("ScorePlaybackTest", "Ensemble=$ensemble quality=$quality")
            android.util.Log.i("ScorePlaybackTest", "Dense TAB underruns = ${audio.lastScoreUnderruns}")
            assertEquals("AudioTrack ran out of rendered score samples", 0, audio.lastScoreUnderruns)
        } finally {
            audio.stop()
            instrumentation.runOnMainSync { container.applyPreviewPreferences { p -> p.copy(audioQuality = original) } }
            launch.close(instrumentation)
        }
    }

    @Test fun phonePcmHasBodyResonanceAndControlledTrebleAndPlaysThroughAudioTrack() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val score = phrase()
        val bank = SoundBankPreset.ACOUSTIC_STEEL
        val renderer = ScorePcmRenderer.tablature(score, tuning, 0, 120, bank, bank.brightness,
            loop = false, countIn = false, metronome = false)
        val pcm = ByteBuffer.allocate(240_000 * 4).order(ByteOrder.LITTLE_ENDIAN)
        val samples = ShortArray(2048)
        val ticks = mutableListOf<Int>()
        while (!renderer.finished) {
            val frames = renderer.render(samples) { ticks.add(it.barIndex * 32 + it.stepIndex) }
            for (i in 0 until frames * 2) pcm.putShort(samples[i])
        }
        assertEquals((0 until 64).toList(), ticks)
        assertEquals(pcm.capacity(), pcm.position())
        // Windowed spectral energy relative to total power so a master gain change cannot pass.
        val bands = acousticBands(pcm)
        assertTrue("150–500 Hz body band: ${bands.first} dB", bands.first in -3.0..-1.0)
        assertTrue("3–8 kHz presence band: ${bands.second} dB", bands.second in -38.0..-29.0)
        val peak = (0 until pcm.capacity() step 2).maxOf { abs(pcm.getShort(it).toInt()) }
        assertTrue("Rendered peak $peak", peak in 16000..31000)
        if (InstrumentationRegistry.getArguments().getString("writePcm") == "true") {
            File(context.cacheDir, "score-reference-test.pcm").writeBytes(pcm.array())
        }
        val launch = launchScoresActivity(context, instrumentation)
        val audio = (context.applicationContext as FretLogicApplication).container.audio
        try {
            instrumentation.runOnMainSync {
                launch.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                audio.startTablature(score, tuning, 0, 120, false)
                assertTrue(audio.isPlaying.value)
            }
            runBlocking { withTimeout(12_000) {
                audio.playbackTicks.first { it.barIndex == 1 && it.stepIndex >= 24 }
                audio.isPlaying.first { !it }
            } }
        } finally {
            audio.stop()
            launch.close(instrumentation)
        }
    }
    /** Sum power in the DFT bins of both channels using the Goertzel recurrence. */
    private fun acousticBands(pcm: ByteBuffer): Pair<Double, Double> {
        val size = 1024
        val window = DoubleArray(size) { 0.5 - 0.5 * cos(2 * PI * it / (size - 1)) }
        val signal = DoubleArray(size)
        var total = 0.0
        var body = 0.0
        var presence = 0.0
        for (frame in 0..(pcm.capacity() / 4 - size) step size) {
            for (channel in 0..1) {
                for (i in signal.indices) {
                    signal[i] = pcm.getShort((frame + i) * 4 + channel * 2) * window[i]
                    total += signal[i] * signal[i] * size / 2
                }
                for (bin in 1..(8000 * size / 48_000)) {
                    val hz = bin * 48_000 / size
                    if (hz !in 150..500 && hz !in 3000..8000) continue
                    val coef = 2.0 * cos(2 * PI * bin / size)
                    var a = 0.0
                    var b = 0.0
                    for (sample in signal) {
                        val c = sample + coef * a - b
                        b = a
                        a = c
                    }
                    val power = a * a + b * b - coef * a * b
                    if (hz < 500) body += power else presence += power
                }
            }
        }
        return 10 * log10(body / total) to 10 * log10(presence / total)
    }

}
