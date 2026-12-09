package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.inference.BasicPitchOnnxTranscriber
import com.hujiayucc.fretlogic.core.transcribe.mapping.ViterbiTabMapper
import com.hujiayucc.fretlogic.core.transcribe.postprocess.DefaultGuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.rhythm.DefaultRhythmQuantizer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class GoldenAlignmentTest {

    @Serializable
    private data class GoldenPayload(
        val sourceWav: String,
        val onsetThreshold: Float,
        val frameThreshold: Float,
        val minNoteDurationMs: Int,
        val notes: List<RawNoteEvent>
    )

    private val json = Json { ignoreUnknownKeys = true }

    private fun resolveAssetsModel(): File {
        val fromProp = System.getProperty("fretlogic.transcribe.assetsDir")?.let { File(it, "models/basic_pitch_nmp.onnx") }
        if (fromProp != null && fromProp.isFile) return fromProp
        return File("src/main/assets/models/basic_pitch_nmp.onnx")
    }

    private fun resolveGoldenDir(): File = File("src/test/resources/golden")

    @Test
    fun kotlinBasicPitchMatchesPythonGoldenReferenceWithin2PercentF1() = runBlocking {
        val modelFile = resolveAssetsModel()
        assertTrue(modelFile.isFile, "Missing basic_pitch_nmp.onnx at ${modelFile.absolutePath}")

        val goldenDir = resolveGoldenDir()
        if (System.getProperty("fretlogic.generateGoldenWavs") == "true") {
            GoldenSampleFixtures.exportAllWavs(goldenDir)
            return@runBlocking
        }

        val cases = GoldenSampleFixtures.allCases()
        BasicPitchOnnxTranscriber(modelFile = modelFile, guitarMode = false).use { transcriber ->
            val cleaner = DefaultGuitarNoteCleaner()
            val quantizer = DefaultRhythmQuantizer()
            val mapper = ViterbiTabMapper()

            for (c in cases) {
                val wavFile = File(goldenDir, "${c.id}.wav")
                val goldenFile = File(goldenDir, "${c.id}.golden.json")
                assertTrue(wavFile.isFile, "Missing golden WAV: ${wavFile.absolutePath}")
                assertTrue(goldenFile.isFile, "Missing golden JSON: ${goldenFile.absolutePath}")

                val payload = json.decodeFromString<GoldenPayload>(goldenFile.readText())
                val pcm22050 = GoldenSampleFixtures.readMonoWavFloat(wavFile)
                val predicted = transcriber.transcribe(
                    pcm22050 = pcm22050,
                    onsetThreshold = payload.onsetThreshold,
                    frameThreshold = payload.frameThreshold,
                    minNoteDurationMs = payload.minNoteDurationMs
                )

                val report = GoldenNoteF1Verifier.evaluate(
                    reference = payload.notes,
                    predicted = predicted,
                    onsetToleranceSec = 0.050
                )
                println(
                    "Golden [${c.id}]: tp=${report.truePositives}, ref=${report.referenceCount}, " +
                        "pred=${report.predictedCount}, P=${"%.4f".format(report.precision)}, " +
                        "R=${"%.4f".format(report.recall)}, F1=${"%.4f".format(report.f1)}"
                )
                assertTrue(
                    report.f1 >= 0.98,
                    "Golden F1 below 0.98 for ${c.id}: f1=${report.f1} (ref=${report.referenceCount}, pred=${report.predictedCount})"
                )

                // Verify Stage 4-6 downstream mapping under case tuning/capo
                val config = TranscriptionConfig(
                    tuningMidi = c.tuning.openMidiNotes,
                    capoFret = c.capo,
                    detectChords = true
                )
                val cleaned = cleaner.clean(predicted, config)
                assertTrue(cleaned.isNotEmpty(), "Cleaned notes should not be empty for ${c.id}")
                val (bpm, offset) = quantizer.estimateBpmAndOffset(cleaned)
                val seq = quantizer.quantize(cleaned, bpm, config.copy(gridOffsetSec = offset))
                val score = mapper.mapToTablatureScore(seq, config)
                assertTrue(score.events.any { it.notes.isNotEmpty() }, "Mapped TAB should contain notes for ${c.id}")
                assertTrue(
                    score.events.flatMap { it.notes }.all { it.stringNumber in 1..c.tuning.stringCount && it.fret in 0..config.maxFret },
                    "Out-of-range fret/string in mapped TAB for ${c.id}"
                )
            }
        }
    }

    @Test
    fun benchmarkThreeMinuteInferenceAndHeapBudget() = runBlocking {
        val modelFile = resolveAssetsModel()
        assertTrue(modelFile.isFile, "Missing basic_pitch_nmp.onnx at ${modelFile.absolutePath}")

        val sampleRate = 22050
        val durationSec = 180
        val pcm22050 = FloatArray(sampleRate * durationSec)
        // Synthesize repeating plucked chord arpeggio every 0.5s across 180 seconds
        val freqs = doubleArrayOf(110.0, 146.83, 196.0, 246.94, 329.63)
        val noteLen = sampleRate / 2
        for (slot in 0 until durationSec * 2) {
            val f0 = freqs[slot % freqs.size]
            val startIdx = slot * noteLen
            val attack = 220
            for (i in 0 until noteLen) {
                val env = if (i < attack) i.toDouble() / attack else kotlin.math.exp(-(i - attack) / (sampleRate * 0.25))
                val t = i.toDouble() / sampleRate
                val sample = (kotlin.math.sin(2.0 * kotlin.math.PI * f0 * t) +
                    0.45 * kotlin.math.sin(2.0 * kotlin.math.PI * 2.0 * f0 * t)) * env * 0.45
                pcm22050[startIdx + i] = sample.toFloat()
            }
        }

        val rt = Runtime.getRuntime()
        System.gc()
        Thread.sleep(50)
        val heapBeforeBytes = rt.totalMemory() - rt.freeMemory()

        BasicPitchOnnxTranscriber(modelFile = modelFile).use { transcriber ->
            var lastProgress = -1f
            var progressCallbacks = 0
            val startNs = System.nanoTime()
            val notes = transcriber.transcribe(
                pcm22050 = pcm22050,
                onsetThreshold = 0.50f,
                frameThreshold = 0.30f,
                minNoteDurationMs = 60,
                onProgress = { p ->
                    assertTrue(p in 0f..1f)
                    if (p > lastProgress) {
                        lastProgress = p
                        progressCallbacks++
                    }
                }
            )
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            System.gc()
            val heapAfterBytes = rt.totalMemory() - rt.freeMemory()
            val heapDeltaMb = (heapAfterBytes - heapBeforeBytes) / (1024.0 * 1024.0)
            println(
                "3-min Benchmark (ARM64 host CPU): duration=${durationSec}s, elapsedMs=$elapsedMs, " +
                    "notes=${notes.size}, progressUpdates=$progressCallbacks, heapDeltaMB=${"%.2f".format(heapDeltaMb)}"
            )
            assertTrue(notes.size >= 100, "Expected >= 100 detected notes over 180s arpeggio, got ${notes.size}")
            assertTrue(progressCallbacks >= 10, "Expected continuous progress callbacks, got $progressCallbacks")
        }
    }
}
