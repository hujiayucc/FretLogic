package com.hujiayucc.fretlogic

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import com.hujiayucc.fretlogic.core.audio.engine.AndroidGuitarAudioEngine
import com.hujiayucc.fretlogic.core.audio.model.AudioBitDepth
import com.hujiayucc.fretlogic.core.audio.model.AudioProblem
import kotlinx.coroutines.flow.first
import com.hujiayucc.fretlogic.core.audio.model.AudioQualityMode
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.data.WorkbenchPreferences
import com.hujiayucc.fretlogic.ui.pages.*
import com.hujiayucc.fretlogic.workbench.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class HiFiExportTest {
    @Test fun shortScoreAt192k24BitPlaysOrExplicitlyReportsUnsupported() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val host = launchScoresActivity(context, instrumentation)
        val engine = AndroidGuitarAudioEngine(context)
        try {
            val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
            val tab = TablatureScore(120, 1, 4, 1f, 4, 4, 2, listOf(
                TablatureScoreEvent(1, 0, 2, "PICK", listOf(TablatureNoteEvent(2, 3))),
                TablatureScoreEvent(2, 0, 2, "PICK", listOf(TablatureNoteEvent(3, 5)))))
            engine.qualityMode = AudioQualityMode.HD_192K
            engine.bitDepth = AudioBitDepth.PCM24
            engine.startTablature(tab, tuning, 0, 120, false)
            runBlocking { withTimeout(8000) { engine.isPlaying.first { !it } } }
            val status = engine.hiFi.status.value
            android.util.Log.i("HiFiCheck", "192k score ${status.negotiated} error=${status.problem} underruns=${status.underruns}")
            if (status.problem == AudioProblem.UNSUPPORTED) {
                assertNull(status.negotiated)
                return
            }
            assertNull(status.problem)
            assertEquals("192000 Hz / 24 bit", status.negotiated)
            assertEquals(1, engine.playbackPosition.value?.barIndex)
            assertEquals(0, engine.lastScoreUnderruns)
        } finally {
            engine.release()
            host.close(instrumentation)
        }
    }

    @Test fun wavOptionsUseFrozenSettingsAndCopyTheSelectedFormat() =
        verifyExport(AudioQualityMode.ULTRA_384K, 384000)

    @Test fun export768kStereoWav() = verifyExport(AudioQualityMode.ULTRA_768K, 768000)

    private fun verifyExport(quality: AudioQualityMode, rate: Int) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tuning = TuningCatalog.get(TuningPresetId.STANDARD)
        val tab = TablatureScore(240, 1, 4, 1f, 4, 4, 1,
            listOf(TablatureScoreEvent(1, 0, 2, "PICK", listOf(TablatureNoteEvent(2, 3)))))
        val input = ExportInput(ScoreDocument(ScoreContent.Tab(tab)), tuning, 0, 240,
            WorkbenchPreferences(), emptyList(), emptyList(), 1)
        val file = File.createTempFile("hifi-test-", ".wav", context.cacheDir)
        try {
            runBlocking {
                withContext(Dispatchers.Main) {
                    val model = ScoreExportViewModel(SavedStateHandle())
                    model.start(input, ExportKind.WAV)
                    assertEquals(ExportPhase.WAV_OPTIONS, model.phase)
                    assertNull(model.beginPicker())
                    model.confirmWav(quality, AudioBitDepth.PCM32)
                    assertEquals("audio/wav", model.beginPicker()?.type)
                    assertEquals(AudioQualityMode.AUTO, input.preferences.audioQuality)
                    model.destination(context, Uri.fromFile(file))
                    withTimeout(20000) { while (model.busy) delay(25) }
                    assertEquals(R.string.score_exported, model.message)
                }
            }
            val header = ByteBuffer.wrap(file.inputStream().use { ByteArray(44).also { bytes -> java.io.DataInputStream(it).readFully(bytes) } }).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(rate, header.getInt(24))
            assertEquals(rate * 8, header.getInt(28))
            assertEquals(32, header.getShort(34).toInt())
            assertEquals(44L + rate * 5L / 4 * 8, file.length())
        } finally { file.delete() }
    }
}
