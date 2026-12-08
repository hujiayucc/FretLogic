package com.hujiayucc.fretlogic.core.transcribe.separate

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.app.ActivityManager
import android.content.Context
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

enum class SeparationMemoryRisk {
    OK,
    LOW_MEMORY_WARN
}

class HtdemucsGuitarSeparator(
    private val context: Context,
    private val modelFile: File
) : Closeable {

    companion object {
        const val SAMPLE_RATE = 44100
        const val CHUNK_SAMPLES = 343_980
        const val OVERLAP_SAMPLES = 44_100
        const val HOP_SAMPLES = CHUNK_SAMPLES - OVERLAP_SAMPLES
        const val GUITAR_STEM_INDEX = 4
        private const val MIN_SAFE_AVAIL_BYTES = 1_200L * 1024 * 1024
    }

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private var session: OrtSession? = null

    fun isModelAvailable(): Boolean = modelFile.isFile && modelFile.length() > 0L

    fun checkMemoryRisk(): SeparationMemoryRisk {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return if (info.lowMemory || info.availMem < MIN_SAFE_AVAIL_BYTES) {
            SeparationMemoryRisk.LOW_MEMORY_WARN
        } else {
            SeparationMemoryRisk.OK
        }
    }

    @Synchronized
    private fun getOrCreateSession(): OrtSession {
        session?.let { return it }
        check(isModelAvailable()) { "HTDemucs model not installed: ${modelFile.absolutePath}" }
        val options = OrtSession.SessionOptions().apply {
            val threads = min(4, max(1, Runtime.getRuntime().availableProcessors() / 2))
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        return env.createSession(modelFile.absolutePath, options).also { session = it }
    }

    suspend fun extractGuitarMono44100(
        left44100: FloatArray,
        right44100: FloatArray,
        onProgress: (Float) -> Unit = {}
    ): FloatArray {
        require(left44100.size == right44100.size) { "Stereo channels must have equal length" }
        val totalSamples = left44100.size
        if (totalSamples == 0) return FloatArray(0)

        val ortSession = getOrCreateSession()
        val inputName = ortSession.inputNames.first()
        val outputName = ortSession.outputNames.first()

        val outMono = FloatArray(totalSamples)
        val weightSum = FloatArray(totalSamples)
        val chunkInput = FloatArray(2 * CHUNK_SAMPLES)
        val inputShape = longArrayOf(1L, 2L, CHUNK_SAMPLES.toLong())

        val totalChunks = if (totalSamples <= CHUNK_SAMPLES) {
            1
        } else {
            1 + ((totalSamples - CHUNK_SAMPLES) + HOP_SAMPLES - 1) / HOP_SAMPLES
        }

        val fadeWindow = FloatArray(CHUNK_SAMPLES) { idx ->
            when {
                idx < OVERLAP_SAMPLES -> (idx + 1).toFloat() / OVERLAP_SAMPLES
                idx >= CHUNK_SAMPLES - OVERLAP_SAMPLES ->
                    (CHUNK_SAMPLES - idx).toFloat() / OVERLAP_SAMPLES
                else -> 1f
            }
        }

        for (c in 0 until totalChunks) {
            currentCoroutineContext().ensureActive()
            val start = c * HOP_SAMPLES
            val copyLen = min(CHUNK_SAMPLES, totalSamples - start)

            chunkInput.fill(0f)
            System.arraycopy(left44100, start, chunkInput, 0, copyLen)
            System.arraycopy(right44100, start, chunkInput, CHUNK_SAMPLES, copyLen)

            OnnxTensor.createTensor(env, FloatBuffer.wrap(chunkInput), inputShape).use { tensor ->
                ortSession.run(mapOf(inputName to tensor)).use { outputs ->
                    @Suppress("UNCHECKED_CAST")
                    val stems = outputs.get(outputName).get().value as Array<Array<Array<FloatArray>>>
                    val guitarL = stems[0][GUITAR_STEM_INDEX][0]
                    val guitarR = stems[0][GUITAR_STEM_INDEX][1]

                    for (i in 0 until copyLen) {
                        val w = if (totalChunks == 1) 1f else fadeWindow[i]
                        outMono[start + i] += ((guitarL[i] + guitarR[i]) * 0.5f) * w
                        weightSum[start + i] += w
                    }
                }
            }
            onProgress((c + 1).toFloat() / totalChunks.toFloat())
        }

        for (i in 0 until totalSamples) {
            val w = weightSum[i]
            if (w > 1e-6f) outMono[i] /= w
        }
        return outMono
    }

    @Synchronized
    override fun close() {
        session?.close()
        session = null
    }
}
