package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.transcribe.api.AudioDecoder
import com.hujiayucc.fretlogic.core.transcribe.api.QuantizedNote
import com.hujiayucc.fretlogic.core.transcribe.api.QuantizedSequence
import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionPipeline
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionStage
import com.hujiayucc.fretlogic.core.transcribe.inference.BasicPitchOnnxTranscriber
import com.hujiayucc.fretlogic.core.transcribe.mapping.ChromaChordDetector
import com.hujiayucc.fretlogic.core.transcribe.mapping.ViterbiTabMapper
import com.hujiayucc.fretlogic.core.transcribe.postprocess.DefaultGuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.rhythm.DefaultRhythmQuantizer
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking

class GroundTruthAccuracyBenchmarkTest {

    private fun resolveAssetsModel(): File {
        val fromProp = System.getProperty("fretlogic.transcribe.assetsDir")?.let { File(it, "models/basic_pitch_nmp.onnx") }
        if (fromProp != null && fromProp.isFile) return fromProp
        return File("src/main/assets/models/basic_pitch_nmp.onnx")
    }

    private fun resolveGoldenDir(): File = File("src/test/resources/golden")

    @Test
    fun endToEndPipelineMeetsGroundTruthF1BpmAndOffsetTargets() = runBlocking {
        val modelFile = resolveAssetsModel()
        assertTrue(modelFile.isFile, "Missing basic_pitch_nmp.onnx at ${modelFile.absolutePath}")
        val goldenDir = resolveGoldenDir()

        val cleaner = DefaultGuitarNoteCleaner()
        val quantizer = DefaultRhythmQuantizer()
        val mapper = ViterbiTabMapper()
        val f1Scores = mutableListOf<Double>()

        BasicPitchOnnxTranscriber(modelFile = modelFile).use { transcriber ->
            for (c in GoldenSampleFixtures.allCases()) {
                val wavFile = File(goldenDir, "${c.id}.wav")
                assertTrue(wavFile.isFile, "Missing golden WAV: ${wavFile.absolutePath}")
                val pcm22050 = GoldenSampleFixtures.readMonoWavFloat(wavFile)

                val decoder = object : AudioDecoder {
                    override suspend fun decodeToMono22050(
                        uri: String,
                        maxDurationSec: Double,
                        clipStartSec: Double?,
                        clipEndSec: Double?,
                        onProgress: (Float) -> Unit
                    ): FloatArray = pcm22050
                }
                val pipeline = TranscriptionPipeline(
                    decoder = decoder,
                    transcriber = transcriber,
                    cleaner = cleaner,
                    quantizer = quantizer,
                    tabMapper = mapper
                )
                val config = TranscriptionConfig(
                    tuningMidi = c.tuning.openMidiNotes,
                    capoFret = c.capo,
                    detectChords = true
                )
                val stages = pipeline.transcribe("file://${wavFile.name}", config).toList()
                val completed = stages.last() as TranscriptionStage.Completed
                val raw = completed.result.raw
                val estBpm = raw.estimatedBpm.toDouble()
                val estOffset = raw.suggestedOffsetSec
                val bpmErr = abs(estBpm - c.trueBpm)

                val gtScore = c.groundTruthScore
                if (gtScore != null) {
                    val stringCount = c.tuning.openMidiNotes.size
                    val tickSec = 60.0 / (gtScore.bpm.toDouble() * gtScore.ticksPerBeat.toDouble())
                    val gtNotes = gtScore.events.flatMap { ev ->
                        val startSec = ((ev.measure - 1) * gtScore.measureTicks + ev.startTick) * tickSec
                        ev.notes.map { n ->
                            val sIdx = stringCount - n.stringNumber
                            val midi = c.tuning.openMidiNotes[sIdx] + c.capo + n.fret
                            val durSec = (n.durationTicks ?: ev.durationTicks) * tickSec
                            RawNoteEvent(
                                midiPitch = midi,
                                startTimeSec = startSec,
                                endTimeSec = startSec + durSec,
                                confidence = 1f
                            )
                        }
                    }
                    val cleanedPred = cleaner.clean(raw.notes, config)
                    val report = GoldenNoteF1Verifier.evaluate(
                        reference = gtNotes,
                        predicted = cleanedPred,
                        onsetToleranceSec = 0.050
                    )
                    f1Scores += report.f1
                    println(
                        "GT[${c.id}]: trueBPM=${c.trueBpm} estBPM=$estBpm (err=${"%.1f".format(estBpm - c.trueBpm)}), " +
                            "offset=${"%.3f".format(estOffset)}s, tp=${report.truePositives}/${report.referenceCount}, " +
                            "pred=${report.predictedCount}, P=${"%.3f".format(report.precision)}, " +
                            "R=${"%.3f".format(report.recall)}, F1=${"%.3f".format(report.f1)}"
                    )
                    assertTrue(
                        report.f1 >= 0.80,
                        "GT[${c.id}] F1=${"%.3f".format(report.f1)} < 0.80 (tp=${report.truePositives}, ref=${report.referenceCount}, pred=${report.predictedCount})"
                    )
                } else {
                    assertTrue(c.plucks.isNotEmpty())
                    val report = GoldenNoteF1Verifier.evaluate(c.plucks, cleaner.clean(raw.notes, config))
                    assertTrue(report.f1 >= 0.75, "Scheduled pluck F1 below 0.75 for ${c.id}")
                    println("Plucks [${c.id}] F1=${report.f1} reference=${c.plucks.size}")
                    println(
                        "GT[${c.id}]: trueBPM=${c.trueBpm} estBPM=$estBpm (err=${"%.1f".format(estBpm - c.trueBpm)}), " +
                            "offset=${"%.3f".format(estOffset)}s, raw=${raw.notes.size}, cleaned=${cleaner.clean(raw.notes, config).size}"
                    )
                }

                assertTrue(
                    bpmErr <= 2.0,
                    "GT[${c.id}] BPM error $bpmErr > 2.0 (true=${c.trueBpm}, est=$estBpm)"
                )
                assertTrue(
                    abs(estOffset) <= 0.035,
                    "GT[${c.id}] offset ${"%.4f".format(estOffset)}s > 0.035s"
                )
            }
        }

        val meanF1 = f1Scores.average()
        println("GT[MEAN_F1]=${"%.4f".format(meanF1)}")
        assertTrue(meanF1 >= 0.85, "Mean ground-truth F1 ${"%.4f".format(meanF1)} < 0.85")
    }

    @Test
    fun viterbiPreservesHighPositionAnchorAcrossOpenString() {
        val cfg = TranscriptionConfig(
            tuningMidi = listOf(40, 45, 50, 55, 59, 64),
            capoFret = 0,
            manualBpm = 120f
        )
        // High-position melody around 7th fret (A4=69, B4=71) with open B string (B3=59) in between
        val raw = listOf(
            RawNoteEvent(midiPitch = 69, startTimeSec = 0.00, endTimeSec = 0.22, confidence = 0.92f, onsetStrength = 0.9f),
            RawNoteEvent(midiPitch = 71, startTimeSec = 0.25, endTimeSec = 0.47, confidence = 0.92f, onsetStrength = 0.9f),
            RawNoteEvent(midiPitch = 59, startTimeSec = 0.50, endTimeSec = 0.72, confidence = 0.92f, onsetStrength = 0.9f),
            RawNoteEvent(midiPitch = 69, startTimeSec = 0.75, endTimeSec = 0.97, confidence = 0.92f, onsetStrength = 0.9f)
        )
        val quantizer = DefaultRhythmQuantizer()
        val mapper = ViterbiTabMapper()
        val seq = quantizer.quantize(raw, 120f, cfg)
        val score = mapper.mapToTablatureScore(seq, cfg)

        val notes = score.events.sortedBy { it.startTick }.map { it.notes.single() }
        assertEquals(4, notes.size)
        val beforeFret = notes[0].fret
        val afterFret = notes[3].fret
        assertTrue(
            abs(afterFret - beforeFret) <= 2,
            "Expected fretted anchor before ($beforeFret) and after ($afterFret) open string to stay within ±2 frets (all=${notes.map { "${it.stringNumber}:${it.fret}" }})"
        )
    }

    @Test
    fun chromaChordDetectorSplitsHalfMeasureChordsInFourFour() {
        // Measure 1: C major on ticks 0..7, G major on ticks 8..15
        val notes = listOf(
            QuantizedNote(48, 1, 0, 8, 0.9f),
            QuantizedNote(52, 1, 0, 8, 0.9f),
            QuantizedNote(55, 1, 0, 8, 0.9f),
            QuantizedNote(43, 1, 8, 8, 0.9f),
            QuantizedNote(47, 1, 8, 8, 0.9f),
            QuantizedNote(50, 1, 8, 8, 0.9f)
        )
        val seq = QuantizedSequence(
            bpm = 100,
            timeSignatureNum = 4,
            beatUnit = 4,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 1,
            notes = notes
        )
        val marks = ChromaChordDetector.detectMeasureChords(seq)
        assertEquals(listOf("C", "G"), marks.map { it.chordSymbol })
        assertEquals(listOf(0, 8), marks.map { it.startTick })
    }
}
