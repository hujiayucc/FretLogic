package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.transcribe.api.*
import com.hujiayucc.fretlogic.core.transcribe.inference.BasicPitchOnnxTranscriber
import com.hujiayucc.fretlogic.core.transcribe.mapping.ViterbiTabMapper
import com.hujiayucc.fretlogic.core.transcribe.mapping.TranscriptionReviewAnalyzer
import com.hujiayucc.fretlogic.core.transcribe.postprocess.DefaultGuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.rhythm.DefaultRhythmQuantizer
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.*
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*

class GuitarSetBenchmarkTest {
    private data class Note(val start: Double, var end: Double, val pitch: Int, val string: Int, val fret: Int)
    private val tuning = TranscriptionConfig().tuningMidi
    private val columns = "track f1 offsetF1 stringFret pitchEquivalent rhythm chord beatError"

    private fun notes(score: TablatureScore, offset: Double, length: Double): List<Note> {
        val step = 60.0 / (score.bpm * score.ticksPerBeat)
        val notes = mutableListOf<Note>()
        for (event in score.events) {
            val start = offset + ((event.measure - 1) * score.measureTicks + event.startTick) * step
            assertEquals(event.notes.size, event.notes.distinctBy { it.stringNumber }.size)
            for (note in event.notes) {
                assertTrue(note.stringNumber in 1..6 && note.fret in 0..22)
                val pitch = tuning[6 - note.stringNumber] + note.fret
                val end = minOf(length, start + (note.durationTicks ?: event.durationTicks) * step)
                val tied = if (note.art == "TIE") notes.lastOrNull {
                    it.pitch == pitch && abs(it.end - start) < 0.0001
                } else null
                if (tied != null) tied.end = end
                else notes += Note(start, end, pitch, note.stringNumber, note.fret)
            }
        }
        return notes
    }

    private val reviewReport = mutableListOf("track,bars,flagged,checkedBars,errorsChronological,errorsPriority,cleanPriorityBars,errorsFlaggedInOrder")
    private fun evaluate(row: JsonObject, score: TablatureScore, offset: Double, priority: List<Int>): List<Double> {
        val length = row.getValue("seconds").jsonPrimitive.double
        val bpm = row.getValue("bpm").jsonPrimitive.int
        val reference = row.getValue("notes").jsonArray.map { element ->
            val n = element.jsonArray.map { it.jsonPrimitive.double }
            Note(n[0], n[1], n[2].toInt(), n[3].toInt(), n[4].toInt())
        }
        val generated = notes(score, offset, length)
        val rest = generated.toMutableList()
        var exact = 0
        var duration = 0
        var timed = 0
        val beat = 60.0 / bpm
        for (expected in reference) {
            val found = rest.asSequence().filter { it.pitch == expected.pitch && abs(it.start - expected.start) <= 0.05 }
                .minByOrNull { abs(it.start - expected.start) } ?: continue
            rest.remove(found)
            if (expected.string == found.string && expected.fret == found.fret) exact++
            if (abs(expected.end - found.end) <= maxOf(0.05, (expected.end - expected.start) * 0.2)) duration++
            if ((expected.start * 4 / beat).roundToInt() == (found.start * 4 / beat).roundToInt() &&
                ((expected.end - expected.start) * 4 / beat).roundToInt() ==
                ((found.end - found.start) * 4 / beat).roundToInt()) timed++
        }
        // Equal listening time: compare the first quarter of the bars under both orderings.
        val barLength = score.measureTicks * 60.0 / score.bpm / score.ticksPerBeat
        val misses = rest.groupingBy { 1 + kotlin.math.floor((it.start - offset) / barLength + 1e-7).toInt() }.eachCount()
        val chronological = (1..score.measureCount).toList()
        val budget = maxOf(1, score.measureCount / 4)
        val ranked = (priority + chronological).distinct().take(budget)
        fun errors(bars: List<Int>) = bars.sumOf { misses[it] ?: 0 }
        reviewReport += listOf(row.getValue("track").jsonPrimitive.content, score.measureCount, priority.size, budget,
            errors(chronological.take(budget)), errors(ranked), ranked.count { it !in misses },
            errors((priority.sorted() + chronological).distinct().take(budget))).joinToString(",")
        val chords = row.getValue("chords").jsonArray.map {
            it.jsonArray[0].jsonPrimitive.double to it.jsonArray[1].jsonPrimitive.content
        }
        val marks = score.chordMarks.map {
            offset + ((it.measure - 1) * score.measureTicks + it.startTick) * 60.0 /
                (score.bpm * score.ticksPerBeat) to it.chordSymbol
        }
        val chordCorrect = (0 until (length * 10).toInt()).count { index ->
            val time = (index + 0.5) / 10.0
            val expected = chords.lastOrNull { it.first <= time }?.second ?: return@count false
            val actual = marks.lastOrNull { it.first <= time }?.second ?: return@count false
            val parsed = ChordParser.parse(actual) ?: return@count false
            val root = ChordParser.parseNote(expected.substringBefore(':'))?.first ?: return@count false
            val quality = when (expected.substringAfter(':')) {
                "maj" -> ""
                "min" -> "m"
                "hdim7" -> "m7b5"
                else -> expected.substringAfter(':')
            }
            parsed.root.pitchClass == root.pitchClass && parsed.quality.suffix == quality
        }
        val total = (reference.size + generated.size).coerceAtLeast(1)
        val matched = generated.size - rest.size
        return listOf(2.0 * matched / total, 2.0 * duration / total, exact.toDouble() / matched.coerceAtLeast(1),
            matched.toDouble() / reference.size.coerceAtLeast(1), 2.0 * timed / total,
            chordCorrect / (length * 10), abs(score.bpm - bpm).toDouble())
    }

    @Test fun realRecordingsToFinalTab() = runBlocking {
        val source = System.getProperty("fretlogic.guitarset.dir")
        val directory = File(source ?: "src/test/resources/guitarset")
        val rows = Json.parseToJsonElement(directory.resolve("manifest.json").readText()).jsonArray
        if (source == null) assertEquals(12, rows.size)
        val measurements = linkedMapOf<String, List<Double>>()
        val model = File(System.getProperty("fretlogic.transcribe.assetsDir"), "models/basic_pitch_nmp.onnx")
        BasicPitchOnnxTranscriber(modelFile = model).use { transcriber ->
            for (element in rows) {
                val row = element.jsonObject
                val track = row.getValue("track").jsonPrimitive.content
                val wav = directory.resolve("$track.wav")
                val digest = MessageDigest.getInstance("SHA-256").digest(wav.readBytes())
                assertEquals(row.getValue("sha256").jsonPrimitive.content, java.util.HexFormat.of().formatHex(digest))
                val decoder = object : AudioDecoder {
                    override suspend fun decodeToMono22050(uri: String, maxDurationSec: Double, clipStartSec: Double?,
                        clipEndSec: Double?, onProgress: (Float) -> Unit) = GoldenSampleFixtures.readMonoWavFloat(wav)
                }
                val pipeline = TranscriptionPipeline(decoder, transcriber, DefaultGuitarNoteCleaner(),
                    DefaultRhythmQuantizer(), ViterbiTabMapper())
                val last = pipeline.transcribe(wav.toURI().toString(), TranscriptionConfig(detectChords = true)).last()
                if (last is TranscriptionStage.Failed) throw last.error
                val result = assertIs<TranscriptionStage.Completed>(last).result
                val history = TranscriptionEditHistory(config = TranscriptionConfig(), score = result.score, origins = result.origins)
                val priority = TranscriptionReviewAnalyzer.analyze(result.raw, history, result.score).map { it.measure }
                measurements[track] = evaluate(row, result.score, result.raw.suggestedOffsetSec, priority)
            }
        }
        val values = measurements.values.toList()
        measurements["MEAN"] = values.first().indices.map { i -> values.map { it[i] }.average() }
        val report = File("build/reports/guitarset/metrics.txt")
        requireNotNull(report.parentFile).mkdirs()
        File(report.parentFile, "review.csv").writeText(reviewReport.joinToString("\n"))
        report.printWriter().use { writer ->
            writer.println(columns)
            measurements.forEach { (track, metrics) -> writer.println("$track " + metrics.joinToString(" ")) }
        }
        if (source == null) {
            val baseline = directory.resolve("baseline.txt").readLines()
            assertEquals(columns, baseline.first())
            assertEquals(measurements.size, baseline.size - 1)
            baseline.drop(1).forEach { line ->
                val parts = line.split(' ')
                val track = parts.first()
                val actual = measurements.getValue(track)
                val limit = if (track == "MEAN") 0.01 else 0.05
                assertTrue(actual[0] >= parts[1].toDouble() - limit, "$track note F1 decreased: $actual")
                if (track == "MEAN") assertTrue(actual[2] >= parts[3].toDouble() - limit, "String/fret accuracy decreased")
            }
        }
    }
}
