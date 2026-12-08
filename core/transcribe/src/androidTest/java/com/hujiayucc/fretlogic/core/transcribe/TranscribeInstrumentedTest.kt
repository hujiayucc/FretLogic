package com.hujiayucc.fretlogic.core.transcribe

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Debug
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hujiayucc.fretlogic.core.transcribe.api.GridSubdivision
import com.hujiayucc.fretlogic.core.transcribe.api.RawTranscription
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionPipeline
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionStage
import com.hujiayucc.fretlogic.core.transcribe.decode.AudioTooLongException
import com.hujiayucc.fretlogic.core.transcribe.decode.MediaCodecAudioDecoder
import com.hujiayucc.fretlogic.core.transcribe.decode.SpeexResampler
import com.hujiayucc.fretlogic.core.transcribe.inference.BasicPitchOnnxTranscriber
import com.hujiayucc.fretlogic.core.transcribe.mapping.ViterbiTabMapper
import com.hujiayucc.fretlogic.core.transcribe.postprocess.DefaultGuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.rhythm.DefaultRhythmQuantizer
import com.hujiayucc.fretlogic.core.transcribe.separate.HtdemucsGuitarSeparator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class TranscribeInstrumentedTest {

    companion object {
        private const val TAG = "FretLogicDeviceTest"
    }

    private fun deviceFixtureDir(context: Context): File {
        val internal = File(context.cacheDir, "device_test")
        if (internal.isDirectory) return internal
        return File(context.externalCacheDir ?: context.cacheDir, "device_test")
    }

    @Test
    fun speexResamplerAndMediaCodecDecodeAndBasicPitchRunOnAndroid() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        // 1. Verify native SpeexDSP JNI resampler on Android
        val input44k = FloatArray(44100) { i ->
            (0.4 * sin(2.0 * PI * 440.0 * i / 44100.0)).toFloat()
        }
        val resampled = SpeexResampler(44100, 22050, quality = 5).use { r ->
            r.process(input44k, input44k.size)
        }
        assertTrue("Expected ~22050 resampled samples, got ${resampled.size}", resampled.size in 21000..23000)

        // 2. Write synthetic 2-second 44.1kHz stereo WAV and decode via MediaCodecAudioDecoder
        val wavFile = File(context.cacheDir, "transcribe_instrumented_test.wav")
        val decoder = MediaCodecAudioDecoder(context)
        try {
            writeStereoTestWav(wavFile, sampleRate = 44100, durationSec = 2.0, freqHz = 220.0)
            val uri = Uri.fromFile(wavFile).toString()

            val mono22k = decoder.decodeToMono22050(uri)
            assertTrue("Decoded mono22k too short: ${mono22k.size}", mono22k.size > 35_000)

            val clipped = decoder.decodeToMono22050(uri, clipStartSec = 0.5, clipEndSec = 1.5)
            assertTrue("Clipped mono22k out of range: ${clipped.size}", clipped.size in 18_000..26_000)

            val stereo44k = decoder.decodeToStereo44100(uri, clipStartSec = 0.0, clipEndSec = 1.0)
            assertTrue("Decoded stereo44k too short: ${stereo44k.left.size}", stereo44k.left.size > 35_000)

            // 3. Verify BasicPitch ONNX loads from APK assets and detects notes
            BasicPitchOnnxTranscriber(context).use { transcriber ->
                val notes = transcriber.transcribe(
                    pcm22050 = mono22k,
                    onsetThreshold = 0.50f,
                    frameThreshold = 0.30f,
                    minNoteDurationMs = 60
                )
                assertTrue("Expected BasicPitch to detect >= 1 note on A3 tone", notes.isNotEmpty())
                Log.i(TAG, "BasicPitch smoke: notes=${notes.size}, bendsPresent=${notes.any { it.pitchBendCents.isNotEmpty() }}")
            }
        } finally {
            wavFile.delete()
        }

        // 4. Multi-format MediaCodec hardware decode check (WAV/MP3/M4A/FLAC/OGG) + >10min guard
        val fixtures = deviceFixtureDir(context)
        val formats = listOf("test_sample.wav", "test_sample.mp3", "test_sample.m4a", "test_sample.flac", "test_sample.ogg")
        for (name in formats) {
            val f = File(fixtures, name)
            if (!f.isFile) {
                Log.i(TAG, "MultiFormat skip missing fixture: ${f.absolutePath}")
                continue
            }
            val t0 = System.nanoTime()
            val pcm = decoder.decodeToMono22050(Uri.fromFile(f).toString())
            val ms = (System.nanoTime() - t0) / 1_000_000L
            Log.i(TAG, "MultiFormat [$name]: samples=${pcm.size}, elapsedMs=$ms")
            assertTrue("Decoded PCM too short for $name: ${pcm.size}", pcm.size > 100_000)
        }

        val overLimit = File(fixtures, "over_10min.flac")
        if (overLimit.isFile) {
            var threwTooLong = false
            try {
                decoder.decodeToMono22050(Uri.fromFile(overLimit).toString())
            } catch (e: AudioTooLongException) {
                threwTooLong = true
                Log.i(TAG, "Over10Min guard triggered as expected: ${e.message}")
            }
            assertTrue("Expected AudioTooLongException for 610s FLAC", threwTooLong)
        }
    }

    @Test
    fun threeMinuteSoloBenchmarkMemoryAndCancellationOnDevice() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val soloFile = File(deviceFixtureDir(context), "solo_3min.wav")
        if (!soloFile.isFile) {
            Log.i(TAG, "Skipping 3-min solo benchmark: missing ${soloFile.absolutePath}")
            return@runBlocking
        }

        val rt = Runtime.getRuntime()
        System.gc()
        Thread.sleep(100)
        val javaHeapBefore = rt.totalMemory() - rt.freeMemory()
        val nativeBefore = Debug.getNativeHeapAllocatedSize()
        val pssBeforeKb = Debug.getPss()

        val config = TranscriptionConfig(
            tuningMidi = listOf(40, 45, 50, 55, 59, 64),
            capoFret = 0,
            subdivision = GridSubdivision.SIXTEENTH,
            detectChords = true
        )

        var completedRaw: RawTranscription? = null
        var elapsedMs = 0L
        var peakJavaDeltaMb = 0.0
        var peakNativeDeltaMb = 0.0
        var peakPssDeltaMb = 0.0

        BasicPitchOnnxTranscriber(context).use { transcriber ->
            val pipeline = TranscriptionPipeline(
                decoder = MediaCodecAudioDecoder(context),
                transcriber = transcriber,
                cleaner = DefaultGuitarNoteCleaner(),
                quantizer = DefaultRhythmQuantizer(),
                tabMapper = ViterbiTabMapper()
            )
            val t0 = System.nanoTime()
            pipeline.transcribe(Uri.fromFile(soloFile).toString(), config).collect { stage ->
                val jDelta = (rt.totalMemory() - rt.freeMemory() - javaHeapBefore) / (1024.0 * 1024.0)
                val nDelta = (Debug.getNativeHeapAllocatedSize() - nativeBefore) / (1024.0 * 1024.0)
                val pDelta = (Debug.getPss() - pssBeforeKb) / 1024.0
                if (jDelta > peakJavaDeltaMb) peakJavaDeltaMb = jDelta
                if (nDelta > peakNativeDeltaMb) peakNativeDeltaMb = nDelta
                if (pDelta > peakPssDeltaMb) peakPssDeltaMb = pDelta

                when (stage) {
                    is TranscriptionStage.Completed -> {
                        completedRaw = stage.result.raw
                        assertTrue("Expected non-empty score events", stage.result.score.events.isNotEmpty())
                    }
                    is TranscriptionStage.Failed -> fail("3-min pipeline failed: ${stage.error}")
                    else -> Unit
                }
            }
            elapsedMs = (System.nanoTime() - t0) / 1_000_000L

            val raw = requireNotNull(completedRaw) { "3-min pipeline did not emit Completed" }
            Log.i(
                TAG,
                "Device 3-min Solo: elapsedMs=$elapsedMs, notes=${raw.notes.size}, " +
                    "estBpm=${raw.estimatedBpm}, peakJavaDeltaMB=${"%.2f".format(peakJavaDeltaMb)}, " +
                    "peakNativeDeltaMB=${"%.2f".format(peakNativeDeltaMb)}, peakPssDeltaMB=${"%.2f".format(peakPssDeltaMb)}"
            )
            assertTrue("Device 3-min solo exceeded 15s budget: ${elapsedMs}ms", elapsedMs < 15_000L)

            // Recompute latency on real device (< 100ms)
            for ((label, cfg) in listOf(
                "bpm" to config.copy(manualBpm = 132f),
                "offset" to config.copy(gridOffsetSec = 0.12),
                "dadgad_capo4" to config.copy(tuningMidi = listOf(38, 45, 50, 55, 57, 62), capoFret = 4)
            )) {
                val r0 = System.nanoTime()
                val res = pipeline.recomputeFromRaw(raw, cfg)
                val rMs = (System.nanoTime() - r0) / 1_000_000.0
                Log.i(TAG, "Device Recompute [$label]: ${"%.2f".format(rMs)} ms, events=${res.score.events.size}")
                assertTrue("Device recompute [$label] exceeded 100ms: ${rMs}ms", rMs < 100.0)
            }

            // Mid-run cancellation check
            var cancelledCleanly = false
            val cancelT0 = System.nanoTime()
            val cancelJob = launch {
                try {
                    pipeline.transcribe(Uri.fromFile(soloFile).toString(), config).collect { st ->
                        if (st is TranscriptionStage.Transcribing && st.progress >= 0.25f) {
                            cancel("User cancelled mid-inference")
                        }
                    }
                } catch (_: CancellationException) {
                    cancelledCleanly = true
                }
            }
            cancelJob.join()
            val cancelMs = (System.nanoTime() - cancelT0) / 1_000_000L
            Log.i(TAG, "Device Mid-run Cancel: cancelled=$cancelledCleanly, elapsedMs=$cancelMs")
            assertTrue("Expected clean mid-run cancellation", cancelledCleanly)
        }
    }

    @Test
    fun tenMinuteFlacDecodeMemoryStressOnDevice() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val longFlac = File(deviceFixtureDir(context), "long_10min.flac")
        if (!longFlac.isFile) {
            Log.i(TAG, "Skipping 10-min FLAC test: missing ${longFlac.absolutePath}")
            return@runBlocking
        }
        val pssBefore = Debug.getPss()
        val t0 = System.nanoTime()
        val pcm = MediaCodecAudioDecoder(context).decodeToMono22050(Uri.fromFile(longFlac).toString())
        val ms = (System.nanoTime() - t0) / 1_000_000L
        val pssDeltaMb = (Debug.getPss() - pssBefore) / 1024.0
        Log.i(TAG, "Device 10-min FLAC: samples=${pcm.size}, elapsedMs=$ms, pssDeltaMB=${"%.2f".format(pssDeltaMb)}")
        assertTrue("Expected ~13M samples for 595s FLAC, got ${pcm.size}", pcm.size > 12_500_000)
    }

    @Test
    fun htdemucs60SecSeparationStressOnDevice() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = deviceFixtureDir(context)
        val modelFile = File(dir, "htdemucs_6s_qint8.onnx")
        val mixFile = File(dir, "mix_guitar_drums_60s.wav")
        if (!modelFile.isFile || !mixFile.isFile) {
            Log.i(TAG, "Skipping device HTDemucs 60s test: missing model or mix WAV")
            return@runBlocking
        }

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memBefore = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val pssBeforeKb = Debug.getPss()

        val stereo = MediaCodecAudioDecoder(context).decodeToStereo44100(Uri.fromFile(mixFile).toString())
        var progressCount = 0
        HtdemucsGuitarSeparator(context = context, modelFile = modelFile).use { sep ->
            val t0 = System.nanoTime()
            val out22k = sep.extractGuitarStem22050(stereo) { progressCount++ }
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
            val pssAfterKb = Debug.getPss()
            val memAfter = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            Log.i(
                TAG,
                "Device HTDemucs 60s: outSamples=${out22k.size}, elapsedMs=$elapsedMs, " +
                    "progressCallbacks=$progressCount, pssBeforeMB=${"%.1f".format(pssBeforeKb / 1024.0)}, " +
                    "pssAfterMB=${"%.1f".format(pssAfterKb / 1024.0)}, " +
                    "availMemBeforeMB=${memBefore.availMem / (1024 * 1024)}, availMemAfterMB=${memAfter.availMem / (1024 * 1024)}"
            )
            assertTrue("Expected ~1.32M samples for 60s stem output, got ${out22k.size}", out22k.size > 1_250_000)
            assertTrue("Expected >= 8 progress updates, got $progressCount", progressCount >= 8)
        }
    }

    private fun writeStereoTestWav(file: File, sampleRate: Int, durationSec: Double, freqHz: Double) {
        val frames = (sampleRate * durationSec).roundToInt()
        val channels = 2
        val dataBytes = frames * channels * 2
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataBytes)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(1)
        buf.putShort(channels.toShort())
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * channels * 2)
        buf.putShort((channels * 2).toShort())
        buf.putShort(16)
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataBytes)
        for (i in 0 until frames) {
            val t = i.toDouble() / sampleRate
            val s = (0.45 * sin(2.0 * PI * freqHz * t) + 0.2 * sin(2.0 * PI * 2.0 * freqHz * t))
            val pcm16 = (s.coerceIn(-1.0, 1.0) * 32767.0).roundToInt().toShort()
            buf.putShort(pcm16)
            buf.putShort(pcm16)
        }
        file.writeBytes(buf.array())
    }
}
