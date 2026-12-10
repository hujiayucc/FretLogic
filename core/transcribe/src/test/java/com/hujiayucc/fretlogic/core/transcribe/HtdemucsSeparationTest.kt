package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.playback.ScorePcmRenderer
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.core.transcribe.api.StereoPcm
import com.hujiayucc.fretlogic.core.transcribe.inference.BasicPitchOnnxTranscriber
import com.hujiayucc.fretlogic.core.transcribe.separate.HtdemucsGuitarSeparator
import com.hujiayucc.fretlogic.core.transcribe.separate.SeparationMemoryRisk
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HtdemucsSeparationTest {

    @Test
    fun missingModelReportsUnavailableAndSafeMemoryRiskWithoutContext() {
        val missing = File("build/tmp/nonexistent_htdemucs.onnx")
        HtdemucsGuitarSeparator(context = null, modelFile = missing).use { sep ->
            assertFalse(sep.isModelAvailable())
            assertEquals(SeparationMemoryRisk.OK, sep.checkMemoryRisk())
        }
    }

    @Test
    fun realHtdemucsOnnxSeparatesGuitarAndHandles60SecWithoutOom() = runBlocking {
        val modelPath = System.getProperty("fretlogic.htdemucs.modelPath")?.takeIf(String::isNotBlank)
        assumeTrue("Set -Dfretlogic.htdemucs.modelPath to run the real model test", modelPath != null)
        val modelFile = File(requireNotNull(modelPath))
        assertTrue(modelFile.isFile, "Configured HTDemucs model is missing")

        val bpModelFile = System.getProperty("fretlogic.transcribe.assetsDir")
            ?.let { File(it, "models/basic_pitch_nmp.onnx") }
            ?.takeIf(File::isFile)
            ?: File("src/main/assets/models/basic_pitch_nmp.onnx")
        assertTrue(bpModelFile.isFile, "Missing basic_pitch_nmp.onnx at ${bpModelFile.absolutePath}")

        // 1. Render realistic Karplus-Strong ACOUSTIC_STEEL guitar arpeggio at 44.1 kHz
        val sr = HtdemucsGuitarSeparator.SAMPLE_RATE
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val arpeggioSpecs = listOf(
            // C major, G major, Am, F major (4 bars @ 120 BPM = 8.0s)
            1 to listOf(5 to 3, 4 to 2, 3 to 0, 2 to 1),
            2 to listOf(6 to 3, 4 to 0, 3 to 0, 2 to 0),
            3 to listOf(5 to 0, 4 to 2, 3 to 2, 2 to 1),
            4 to listOf(6 to 1, 4 to 3, 3 to 2, 2 to 1)
        )
        val events = arpeggioSpecs.flatMap { (measure, pairs) ->
            pairs.mapIndexed { idx, (str, fret) ->
                TablatureScoreEvent(
                    measure = measure,
                    startTick = idx * 4,
                    durationTicks = 4,
                    art = "PICK",
                    notes = listOf(TablatureNoteEvent(stringNumber = str, fret = fret))
                )
            }
        }
        val score = TablatureScore(
            bpm = 120,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 4,
            events = events
        )
        val renderer = ScorePcmRenderer.tablature(
            score = score,
            tuning = tuning,
            capo = 0,
            bpm = 120,
            bank = SoundBankPreset.ACOUSTIC_STEEL,
            brightness = SoundBankPreset.ACOUSTIC_STEEL.brightness,
            loop = false,
            countIn = false,
            metronome = false,
            sampleRate = sr
        )
        val totalSamples = HtdemucsGuitarSeparator.CHUNK_SAMPLES
        val guitarMono = FloatArray(totalSamples)
        val tmpBuf = ShortArray(4096)
        var written = 0
        while (!renderer.finished && written < totalSamples) {
            val n = renderer.render(tmpBuf) {}
            if (n <= 0) break
            val keep = minOf(n, totalSamples - written)
            for (i in 0 until keep) {
                guitarMono[written + i] = tmpBuf[i] / 32768f
            }
            written += keep
        }

        // Mix drums (kick + snare) + bass
        val drumsMono = FloatArray(totalSamples)
        val bassMono = FloatArray(totalSamples)
        val rng = Random(42L)
        val kickStep = sr / 2
        for (beat in 0 until 15) {
            val start = beat * kickStep
            val kLen = minOf((sr * 0.18).toInt(), totalSamples - start)
            for (i in 0 until kLen) {
                val t = i.toDouble() / sr
                val fKick = 120.0 * exp(-t * 18.0) + 48.0
                val env = exp(-t * 14.0)
                drumsMono[start + i] += (sin(2.0 * PI * fKick * t) * env * 0.35).toFloat()
            }
            if (beat % 2 == 1) {
                val sLen = minOf((sr * 0.14).toInt(), totalSamples - start)
                for (i in 0 until sLen) {
                    val env = exp(-i.toDouble() / (sr * 0.04))
                    drumsMono[start + i] += ((rng.nextDouble() * 2.0 - 1.0) * env * 0.25).toFloat()
                }
            }
        }
        val bassFreqs = doubleArrayOf(65.41, 98.0, 55.0, 87.31)
        val bassLen = totalSamples / bassFreqs.size
        for ((bIdx, bf) in bassFreqs.withIndex()) {
            val start = bIdx * bassLen
            val len = minOf(bassLen, totalSamples - start)
            for (i in 0 until len) {
                val t = i.toDouble() / sr
                val env = if (i < 400) i / 400.0 else exp(-(i - 400) / (sr * 0.9))
                bassMono[start + i] = (sin(2.0 * PI * bf * t) * env * 0.32).toFloat()
            }
        }

        val mixL = FloatArray(totalSamples) { i -> (guitarMono[i] + drumsMono[i] + bassMono[i]).coerceIn(-1f, 1f) }
        val mixR = FloatArray(totalSamples) { i -> (guitarMono[i] * 0.95f + drumsMono[i] + bassMono[i]).coerceIn(-1f, 1f) }
        val clean22k = FloatArray(totalSamples / 2) { i -> guitarMono[i * 2] }
        val rawMix22k = FloatArray(totalSamples / 2) { i -> (mixL[i * 2] + mixR[i * 2]) * 0.5f }

        HtdemucsGuitarSeparator(context = null, modelFile = modelFile).use { separator ->
            assertTrue(separator.isModelAvailable())
            val separated22k = separator.extractGuitarStem22050(StereoPcm(mixL, mixR, sr))
            assertTrue(separated22k.size > 150_000, "Separated 22.05kHz PCM too short: ${separated22k.size}")

            BasicPitchOnnxTranscriber(modelFile = bpModelFile).use { bp ->
                val refNotes = bp.transcribe(clean22k, 0.50f, 0.30f, 60)
                val unsepNotes = bp.transcribe(rawMix22k, 0.50f, 0.30f, 60)
                val sepNotes = bp.transcribe(separated22k, 0.50f, 0.30f, 60)

                val unsepReport = GoldenNoteF1Verifier.evaluate(refNotes, unsepNotes, onsetToleranceSec = 0.080)
                val sepReport = GoldenNoteF1Verifier.evaluate(refNotes, sepNotes, onsetToleranceSec = 0.080)
                println(
                    "HTDemucs Karplus-Strong Mix Test: ref=${refNotes.size} | " +
                        "Unseparated(pred=${unsepNotes.size}, P=${"%.3f".format(unsepReport.precision)}, R=${"%.3f".format(unsepReport.recall)}, F1=${"%.3f".format(unsepReport.f1)}) | " +
                        "Separated(pred=${sepNotes.size}, P=${"%.3f".format(sepReport.precision)}, R=${"%.3f".format(sepReport.recall)}, F1=${"%.3f".format(sepReport.f1)})"
                )
                assertTrue(sepNotes.isNotEmpty(), "Expected separated guitar track to yield notes")
            }

            // 2. 60-second continuous chunked separation memory & latency stress check
            val sixtySamples = sr * 60
            val longL = FloatArray(sixtySamples) { i -> mixL[i % totalSamples] }
            val longR = FloatArray(sixtySamples) { i -> mixR[i % totalSamples] }
            var progressUpdates = 0
            val rt = Runtime.getRuntime()
            System.gc()
            val heapBefore = rt.totalMemory() - rt.freeMemory()
            val t0 = System.nanoTime()
            val out60 = separator.extractGuitarStem22050(StereoPcm(longL, longR, sr)) { progressUpdates++ }
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
            val heapAfter = rt.totalMemory() - rt.freeMemory()
            val vmHwm = runCatching {
                File("/proc/self/status").readLines().firstOrNull { it.startsWith("VmHWM:") }?.trim()
            }.getOrNull() ?: "N/A"
            println(
                "HTDemucs 60s Chunk Benchmark: outSamples=${out60.size}, elapsedMs=$elapsedMs, " +
                    "progressCallbacks=$progressUpdates, heapDeltaMB=${"%.2f".format((heapAfter - heapBefore) / (1024.0 * 1024.0))}, $vmHwm"
            )
            assertTrue(out60.size > 1_250_000, "Expected ~1.32M samples for 60s @22.05kHz, got ${out60.size}")
            assertTrue(progressUpdates >= 8, "Expected multi-chunk progress updates for 60s audio, got $progressUpdates")
        }
    }
}
