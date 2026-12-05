package com.hujiayucc.fretlogic

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.hujiayucc.fretlogic.ui.score.recognizeScoreImages
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeNotNull
import org.junit.Test

/** Optional review of the private sample collection staged in app cache, outside either APK. */
class SampleScoreAuditTest {
    @Test fun compareUnorderedPagesWithPrintedNotes() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = InstrumentationRegistry.getArguments().getString("sampleDir")
        assumeNotNull(name)
        require(name!!.matches(Regex("fret-score-audit-[a-zA-Z0-9_-]+")))
        val dir = File(context.cacheDir, name)
        val counts = listOf(43, 37, 62, 96)
        val discrepancies = mutableListOf<String>()
        counts.forEachIndexed { index, count ->
            val song = File(dir, "s$index")
            val files = song.listFiles().orEmpty().filter { it.extension == "jpg" }.sortedDescending()
            val recognition = recognizeScoreImages(context, files.map(Uri::fromFile))
            assertEquals((1..files.size).toList(), recognition.pageNumbers)
            val preview = requireNotNull(recognition.tablature)
            assertEquals(count, preview.score.measureCount)
            if (index == 3) {
                check(96 in preview.confirmedRestMeasures)
                check(preview.score.events.none { it.measure == 96 && it.notes.isNotEmpty() })
            }
            if (index == 0) return@forEachIndexed
            val measures = File(song, "reference.txt").readLines().filterNot { it.isBlank() || it.startsWith("#") }
            assertEquals(count, measures.size)
            val events = preview.score.events.filter { it.notes.isNotEmpty() }.groupBy { it.measure }
            measures.forEachIndexed { barIndex, line ->
                val measure = barIndex + 1
                val words = line.split(" ")
                assertEquals(measure, words.first().toInt())
                val reference = words.drop(1).filter { it != "-" }.map { column ->
                    column.split("+").sortedBy { it.substringBefore(':').toInt() }
                }
                val actual = events[measure].orEmpty().sortedBy { it.startTick }.map { event ->
                    event.notes.sortedBy { it.stringNumber }.map { note ->
                        val fret = if (note.art == "DEAD_NOTE") "x" else note.fret.toString()
                        "${note.stringNumber}:$fret/${note.art}"
                    }
                }
                val positions = actual.map { column -> column.map { it.substringBefore('/') } }
                val expected = reference.map { column -> column.map { it.substringBefore('/') } }
                val techniquesAgree = positions == expected && reference.indices.all { onset ->
                    reference[onset].indices.all { string ->
                        val art = actual[onset][string].substringAfter('/')
                        when (reference[onset][string].substringAfter('/', "")) {
                            "H" -> art == "HAMMER"
                            "P" -> art == "PULL"
                            "slide" -> art == "SLIDE"
                            "tie" -> art == "LET_RING"
                            "arpeggio" -> art.startsWith("ARP")
                            "grace" -> art == "GRACE_NOTE"
                            else -> art == "PICK" || art == "DEAD_NOTE"
                        }
                    }
                }
                if (!techniquesAgree) discrepancies +=
                    "s$index M$measure\n  print  ${reference.joinToString(" ") { it.joinToString("+") }}\n" +
                    "  import ${actual.joinToString(" ") { it.joinToString("+") }}"
            }
        }
        File(dir, "differences.txt").writeText(discrepancies.joinToString("\n"))
        assertEquals("See the score audit report for each printed and recognized column", 0, discrepancies.size)
    }
}
