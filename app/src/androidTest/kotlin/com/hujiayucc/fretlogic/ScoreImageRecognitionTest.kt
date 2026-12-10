package com.hujiayucc.fretlogic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick
import androidx.test.platform.app.InstrumentationRegistry
import com.hujiayucc.fretlogic.core.theory.codec.ChordSheetTextImporter
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.model.PerformanceMode
import com.hujiayucc.fretlogic.ui.components.TablatureScoreCanvas
import com.hujiayucc.fretlogic.ui.score.recognizeScoreBitmap
import com.hujiayucc.fretlogic.ui.score.recognizeScoreBitmapsResult
import com.hujiayucc.fretlogic.ui.score.recognizeScoreImage
import com.hujiayucc.fretlogic.ui.score.recognition.TablatureStaffDetector
import com.hujiayucc.fretlogic.ui.theme.AppThemeStyle
import com.hujiayucc.fretlogic.ui.theme.DarkModePreference
import com.hujiayucc.fretlogic.ui.theme.FretLogicTheme
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreImageRecognitionTest {
    @Test
    fun bundledOnDeviceRecognizerReadsChordSheetLocally() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = Bitmap.createBitmap(1400, 260, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            drawText(
                "C     G7     Am     F",
                48f,
                168f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    textSize = 96f
                    typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                }
            )
        }

        try {
            val recognized = recognizeScoreBitmap(context, bitmap)
            val imported = ChordSheetTextImporter.parse(recognized).getOrThrow()
            assertEquals(listOf("C", "G7", "Am", "F"), imported.progression.bars.map { it.chord.displayName() })
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun providedSoloFretTabStaffLinesAndBarsAreDetected() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bitmap = instrumentation.context.assets.open("solo_fret_tab.jpg").use {
            BitmapFactory.decodeStream(it)
        }
        try {
            val systems = TablatureStaffDetector.detect(bitmap)
            assertEquals(listOf(2, 2, 2, 2, 2, 2, 2, 3, 3), systems.map {
                it.measureBoundariesX.size - 1
            })
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun longTabScoreCanvasRendersNinetySixMeasures() {
        val notes = (1..95).map { measure ->
            TablatureScoreEvent(
                measure = measure,
                startTick = 0,
                durationTicks = 32,
                art = "PICK",
                notes = listOf(TablatureNoteEvent(stringNumber = 6, fret = 3))
            )
        }
        val score = TablatureScore(
            bpm = 126,
            timeSignatureNumerator = 4,
            beatUnit = 4,
            beatsPerBar = 4f,
            ticksPerBeat = 8,
            measureTicks = 32,
            measureCount = 96,
            events = notes,
            systemEndMeasures = (4..96 step 4).toList()
        ).let { it.withEditedEvents(it.events).getOrThrow() }
        val playback = mutableStateOf<PlaybackTick?>(null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        var firstRow = ""
        var secondRow = ""
        var lastRow = ""
        val launch = launchScoresActivity(context, instrumentation)

        try {
            instrumentation.runOnMainSync {
                val activity = launch.activity
                activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                firstRow = activity.getString(R.string.score_measure_range, 1, 4)
                secondRow = activity.getString(R.string.score_measure_range, 5, 8)
                lastRow = activity.getString(R.string.score_measure_range, 93, 96)
                activity.setContent {
                    FretLogicTheme(
                        style = AppThemeStyle.CLASSIC_STUDIO,
                        darkMode = DarkModePreference.LIGHT,
                        performanceMode = PerformanceMode.HIGH_QUALITY
                    ) {
                        TablatureScoreCanvas(
                            score,
                            tick = playback.value,
                            description = "96-measure test",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            fun bounds(label: String) = requireNotNull(device.wait(Until.findObject(By.desc(label)), 7_000)) {
                "No visible staff row $label"
            }.visibleBounds
            val first = bounds(firstRow)
            val second = bounds(secondRow)
            assertTrue("Consecutive systems should stack vertically", second.top >= first.bottom)
            assertEquals(first.left, second.left)
            assertEquals(first.right, second.right)
            instrumentation.runOnMainSync { playback.value = PlaybackTick(95, 0, emptySet()) }
            requireNotNull(device.wait(Until.findObject(By.desc(lastRow)), 5_000)) { "Last row was not brought into view" }
            instrumentation.runOnMainSync { playback.value = PlaybackTick(0, 0, setOf(0)) }
            requireNotNull(device.wait(Until.findObject(By.desc(firstRow)), 5_000)) { "First row was not brought back into view" }
        } finally {
            launch.close(instrumentation)
        }
    }

    @Test
    fun providedSoloFretTabProducesEditablePlayableEvents() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val file = File.createTempFile("solo-tab", ".jpg", context.cacheDir)
        try {
            instrumentation.context.assets.open("solo_fret_tab.jpg").use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
            val recognition = recognizeScoreImage(context, Uri.fromFile(file), preferredBpm = 95)
            val preview = recognition.tablature
            assertNotNull(preview)
            requireNotNull(preview)
            assertTrue(
                "Edited events should remain valid: ${preview.score.events.size}",
                preview.score.withEditedEvents(preview.score.events).isSuccess
            )
            assertEquals(72, preview.score.bpm)
            assertEquals(32, preview.score.measureTicks)
            assertEquals(20, preview.score.measureCount)
            assertEquals(listOf(2, 4, 6, 8, 10, 12, 14, 17, 20), preview.score.systemEndMeasures)
            assertTrue(preview.score.events.all { it.durationTicks > 0 && it.startTick in 0 until preview.score.measureTicks })

            val byMeasureEvents = preview.score.events.filter { it.notes.isNotEmpty() }.groupBy { it.measure }
            val byMeasure = preview.score.events.groupBy { it.measure }
                .mapValues { (_, events) -> events.flatMap { it.notes } }
            val emptyMeasures = byMeasure.filterValues { it.isEmpty() }.keys
            assertTrue("Unexpected empty measures: $emptyMeasures", emptyMeasures.isEmpty())

            fun describeMeasure(m: Int): String = byMeasureEvents[m].orEmpty().joinToString(" | ") { e ->
                "@${e.startTick}(d=${e.durationTicks}) " + e.notes.joinToString(",") { n ->
                    "s${n.stringNumber}:${n.fret}:${n.art}"
                }
            }

            val notes = preview.score.events.flatMap { it.notes }
            assertTrue(
                "Expected >= 180 notes across 20 measures, got ${notes.size}; ignored=${preview.ignoredNumbers}",
                notes.size >= 180
            )
            assertTrue(notes.all { it.stringNumber in 1..6 && it.fret in 0..24 })

            fun assertNote(measure: Int, string: Int, fret: Int, technique: String? = null) {
                val found = byMeasure.getValue(measure).any { note ->
                    note.stringNumber == string && note.fret == fret && (technique == null || note.art == technique)
                }
                assertTrue(
                    "M$measure missing s$string:$fret (${technique ?: "any"}); actual=[${describeMeasure(measure)}]",
                    found
                )
            }

            // M1
            assertEquals("M1 note count; [${describeMeasure(1)}]", 15, byMeasure.getValue(1).size)
            assertNote(1, 5, 0, "PULL")
            assertNote(1, 5, 4, "SLIDE_IN")
            assertNote(1, 3, 6)

            // M2
            assertNote(2, 3, 11, "SLIDE_IN")
            assertNote(2, 2, 12)
            assertNote(2, 3, 11, "HAMMER")

            // M3: exact 9-note regression including opening rest, slide, chord, circled half-note double stop
            assertEquals("M3 note count; [${describeMeasure(3)}]", 9, byMeasure.getValue(3).size)
            assertNote(3, 5, 9, "SLIDE_IN")
            assertNote(3, 4, 7, "PICK")
            assertNote(3, 4, 9, "PICK")
            assertNote(3, 4, 11, "SLIDE")
            assertNote(3, 3, 9, "PICK")
            assertNote(3, 2, 10, "PICK")
            assertNote(3, 3, 11, "PICK")
            val m3HalfChord = byMeasureEvents.getValue(3).lastOrNull()
            assertNotNull(m3HalfChord)
            requireNotNull(m3HalfChord)
            assertEquals("M3 half chord startTick; [${describeMeasure(3)}]", 16, m3HalfChord.startTick)
            assertEquals("M3 half chord durationTicks; [${describeMeasure(3)}]", 16, m3HalfChord.durationTicks)
            assertEquals(listOf(2 to 9, 3 to 9), m3HalfChord.notes.map { it.stringNumber to it.fret }.sortedBy { it.first })

            // M4 & dense measures
            assertNote(4, 1, 9, "PULL")
            assertNote(4, 3, 11, "SLIDE")
            assertTrue("M5 dense notes expected 15; [${describeMeasure(5)}]", byMeasure.getValue(5).size == 15)
            assertNote(5, 1, 12)
            assertNote(5, 4, 12)
            assertNote(5, 3, 9)

            // M8 whole-note vibrato
            assertNote(8, 3, 6, "VIBRATO")
            val vibrato = preview.score.events.single { it.measure == 8 && it.notes.isNotEmpty() }
            assertEquals(0, vibrato.startTick)
            assertEquals(preview.score.measureTicks, vibrato.durationTicks)

            // M11..M20
            assertTrue("M11 dense notes expected >= 13; [${describeMeasure(11)}]", byMeasure.getValue(11).size >= 13)
            assertNote(13, 1, 12)
            assertNote(13, 1, 9)
            assertNote(13, 1, 14)
            assertNote(14, 1, 14)
            assertNote(14, 1, 12)
            assertNote(14, 2, 10)
            assertNote(14, 2, 12)
            assertTrue("M14 expected bend on s1:14; [${describeMeasure(14)}]",
                byMeasure.getValue(14).any { it.stringNumber == 1 && it.fret == 14 && it.art.startsWith("BEND") })
            assertNote(15, 2, 9, "SLIDE")
            assertNote(16, 2, 9, "PICK")
            assertNote(16, 2, 10, "HAMMER")
            assertTrue("M19 notes expected 8 on string 2; [${describeMeasure(19)}]",
                byMeasure.getValue(19).size == 8 && byMeasure.getValue(19).all { it.stringNumber == 2 })
            assertTrue("M19 expected bend on fret 7; [${describeMeasure(19)}]",
                byMeasure.getValue(19).any { it.fret == 7 && it.art.startsWith("BEND") })
            assertTrue("M20 notes expected 2 notes on string 2; [${describeMeasure(20)}]",
                byMeasure.getValue(20).size == 2 && byMeasure.getValue(20).all { it.stringNumber == 2 })
            assertNote(20, 2, 5, "PICK")
            assertNote(20, 2, 7, "HAMMER")

            // Verify end-to-end audio synthesis on recognized TAB score
            val sampleRate = 22050
            val synth = com.hujiayucc.fretlogic.core.audio.engine.KarplusStrongSynth(sampleRate)
            val timeline = com.hujiayucc.fretlogic.core.audio.playback.RhythmSequencer.TablatureTimeline(
                score = preview.score,
                tuning = com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog.get(
                    com.hujiayucc.fretlogic.core.theory.model.TuningPresetId.STANDARD
                ),
                capo = 0,
                bpm = preview.score.bpm,
                loop = false,
                sampleRate = sampleRate,
                countInEnabled = false,
                metronomeEnabled = false
            )
            val pcm = FloatArray(sampleRate * 2)
            timeline.renderFrames(synth, pcm, 0, pcm.size) {}
            assertTrue("Expected finite synthesized audio from recognized TAB", pcm.all { it.isFinite() })
            assertTrue("Expected audible synthesized audio from recognized TAB", pcm.any { kotlin.math.abs(it) > 0.005f })
        } finally {
            file.delete()
        }
    }

    @Test
    fun multiPageOutOfOrderScoreBitmapsAreSortedAndMergedByPageNumber() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        fun renderPage(pageLabel: String, fretDigit: String, headerTempo: String?): Bitmap {
            val bmp = Bitmap.createBitmap(1000, 800, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)

            val staffPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(130, 130, 130)
                strokeWidth = 2f
            }
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                strokeWidth = 3f
            }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 24f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            val haloPaint = Paint().apply {
                color = Color.WHITE
                style = Paint.Style.FILL
            }

            // 6 string lines y = 300..420 (spacing = 24), measure x = 120..880
            val linesY = (0..5).map { 300f + it * 24f }
            linesY.forEach { y -> canvas.drawLine(120f, y, 880f, y, staffPaint) }
            canvas.drawLine(120f, linesY.first(), 120f, linesY.last(), barPaint)
            canvas.drawLine(880f, linesY.first(), 880f, linesY.last(), barPaint)

            if (headerTempo != null) {
                textPaint.textSize = 32f
                canvas.drawText(headerTempo, 120f, 160f, textPaint)
            }

            // Crisp digit on string 3 (y=348) with white gap from gray string line
            canvas.drawRect(310f, 336f, 344f, 360f, haloPaint)
            textPaint.textSize = 26f
            canvas.drawText(fretDigit, 318f, 357f, textPaint)

            // Footer page number bottom-right (e.g. "1/2" vs "2/2")
            textPaint.textSize = 28f
            canvas.drawText(pageLabel, 820f, 740f, textPaint)
            return bmp
        }

        val page1 = renderPage("1/2", "5", "= 84")
        val page2 = renderPage("2/2", "7", null)
        try {
            // Pass pages in reverse order [page2, page1] and verify automatic page sorting + tempo propagation
            val res = recognizeScoreBitmapsResult(context, listOf(page2, page1), preferredBpm = 96)
            val preview = res.tablature
            assertNotNull("Expected merged multi-page TAB preview", preview)
            requireNotNull(preview)
            assertEquals(2, res.pageCount)
            assertEquals(listOf(1, 2), res.pageNumbers)
            assertEquals(listOf(1, 2), preview.score.systemEndMeasures)
            assertEquals(84, preview.score.bpm)
            assertEquals(2, preview.score.measureCount)
            val notesByMeasure = preview.score.events.filter { it.notes.isNotEmpty() }.associate { it.measure to it.notes.single() }
            assertEquals(5, notesByMeasure.getValue(1).fret)
            assertEquals(7, notesByMeasure.getValue(2).fret)
        } finally {
            page1.recycle()
            page2.recycle()
        }
    }
}
