package com.hujiayucc.fretlogic.core.transcribe.inference

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import com.hujiayucc.fretlogic.core.transcribe.api.NoteTranscriber
import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.Closeable
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

data class BasicPitchTensorNames(
    val inputName: String? = null,
    val noteOutputName: String = "StatefulPartitionedCall:1",
    val onsetOutputName: String = "StatefulPartitionedCall:2",
    val contourOutputName: String = "StatefulPartitionedCall:0"
)

class BasicPitchOnnxTranscriber(
    private val context: Context? = null,
    private val assetModelPath: String = "models/basic_pitch_nmp.onnx",
    private val modelFile: java.io.File? = null,
    private val tensorNames: BasicPitchTensorNames = BasicPitchTensorNames(),
    private val energyToleranceFrames: Int = 11,
    private val guitarMode: Boolean = true
) : NoteTranscriber, Closeable {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private var session: OrtSession? = null

    @Synchronized
    private fun getOrCreateSession(): OrtSession {
        session?.let { return it }
        val options = OrtSession.SessionOptions().apply {
            val threads = min(4, max(1, Runtime.getRuntime().availableProcessors() / 2))
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val created = if (modelFile != null && modelFile.isFile) {
            env.createSession(modelFile.absolutePath, options)
        } else {
            val ctx = requireNotNull(context) {
                "Either context or modelFile must be provided to BasicPitchOnnxTranscriber"
            }
            val modelBytes = ctx.assets.open(assetModelPath).use { it.readBytes() }
            env.createSession(modelBytes, options)
        }
        return created.also { session = it }
    }

    override suspend fun transcribe(
        pcm22050: FloatArray,
        onsetThreshold: Float,
        frameThreshold: Float,
        minNoteDurationMs: Int,
        onProgress: (Float) -> Unit
    ): List<RawNoteEvent> {
        if (pcm22050.isEmpty()) return emptyList()

        val ortSession = getOrCreateSession()
        val inputName = tensorNames.inputName ?: ortSession.inputNames.first()
        val (noteOutName, onsetOutName) = resolveOutputNames(ortSession)
        val contourOutName = resolveContourOutputName(ortSession)

        val padded = BasicPitchPostProcessor.buildPaddedAudio(pcm22050)
        val totalWindows = BasicPitchPostProcessor.windowCountForPadded(padded.size)
        val windowBuffer = FloatArray(BasicPitchConstants.AUDIO_N_SAMPLES)
        val inputShape = longArrayOf(1L, BasicPitchConstants.AUDIO_N_SAMPLES.toLong(), 1L)

        val noteWindows = ArrayList<Array<FloatArray>>(totalWindows)
        val onsetWindows = ArrayList<Array<FloatArray>>(totalWindows)
        val contourWindows = if (contourOutName != null) ArrayList<Array<FloatArray>>(totalWindows) else null

        for (w in 0 until totalWindows) {
            currentCoroutineContext().ensureActive()
            val offset = w * BasicPitchConstants.HOP_SIZE
            System.arraycopy(padded, offset, windowBuffer, 0, BasicPitchConstants.AUDIO_N_SAMPLES)

            OnnxTensor.createTensor(env, FloatBuffer.wrap(windowBuffer), inputShape).use { inputTensor ->
                ortSession.run(mapOf(inputName to inputTensor)).use { outputs ->
                    @Suppress("UNCHECKED_CAST")
                    val noteRaw = outputs.get(noteOutName).get().value as Array<Array<FloatArray>>
                    @Suppress("UNCHECKED_CAST")
                    val onsetRaw = outputs.get(onsetOutName).get().value as Array<Array<FloatArray>>
                    noteWindows += noteRaw[0]
                    onsetWindows += onsetRaw[0]
                    if (contourOutName != null && contourWindows != null) {
                        outputs.get(contourOutName).orElse(null)?.value?.let { rawContour ->
                            @Suppress("UNCHECKED_CAST")
                            val contourArr = rawContour as? Array<Array<FloatArray>>
                            if (contourArr != null && contourArr.isNotEmpty()) {
                                contourWindows += contourArr[0]
                            }
                        }
                    }
                }
            }
            onProgress((w + 1).toFloat() / totalWindows.toFloat())
        }

        val frameDurationSec = if (guitarMode) {
            BasicPitchConstants.FRAME_DURATION_SEC
        } else {
            BasicPitchConstants.UNWRAPPED_FRAME_DURATION_SEC
        }
        val fullNotes = if (guitarMode) {
            BasicPitchPostProcessor.unwrapOutputCrossfaded(noteWindows, pcm22050.size)
        } else {
            BasicPitchPostProcessor.unwrapOutput(noteWindows, pcm22050.size)
        }
        val fullOnsets = if (guitarMode) {
            BasicPitchPostProcessor.unwrapOutputCrossfaded(onsetWindows, pcm22050.size)
        } else {
            BasicPitchPostProcessor.unwrapOutput(onsetWindows, pcm22050.size)
        }
        val fullContours = if (!contourWindows.isNullOrEmpty()) {
            if (guitarMode) {
                BasicPitchPostProcessor.unwrapOutputCrossfaded(
                    windows = contourWindows,
                    originalSampleCount = pcm22050.size,
                    nBins = BasicPitchConstants.N_FREQ_BINS_CONTOURS
                )
            } else {
                BasicPitchPostProcessor.unwrapOutput(
                    windows = contourWindows,
                    originalSampleCount = pcm22050.size,
                    nBins = BasicPitchConstants.N_FREQ_BINS_CONTOURS
                )
            }
        } else {
            null
        }
        val decoded = BasicPitchPostProcessor.decodeNotes(
            frames = fullNotes,
            onsets = fullOnsets,
            onsetThreshold = onsetThreshold,
            frameThreshold = frameThreshold,
            minNoteDurationMs = minNoteDurationMs,
            energyToleranceFrames = energyToleranceFrames,
            melodiaTrick = true,
            guitarMode = guitarMode,
            frameDurationSec = frameDurationSec,
            contours = if (guitarMode) fullContours else null
        )
        return if (fullContours != null) {
            BasicPitchPostProcessor.attachPitchBends(decoded, fullContours, frameDurationSec)
        } else {
            decoded
        }
    }

    private fun resolveOutputNames(ortSession: OrtSession): Pair<String, String> {
        val names = ortSession.outputNames
        if (tensorNames.noteOutputName in names && tensorNames.onsetOutputName in names) {
            return tensorNames.noteOutputName to tensorNames.onsetOutputName
        }
        val noteByKeyword = names.firstOrNull { it.contains("note", ignoreCase = true) }
        val onsetByKeyword = names.firstOrNull { it.contains("onset", ignoreCase = true) }
        require(noteByKeyword != null && onsetByKeyword != null) {
            "Cannot resolve Basic Pitch note/onset outputs from: $names"
        }
        return noteByKeyword to onsetByKeyword
    }

    private fun resolveContourOutputName(ortSession: OrtSession): String? {
        val names = ortSession.outputNames
        if (tensorNames.contourOutputName in names) return tensorNames.contourOutputName
        return names.firstOrNull { it.contains("contour", ignoreCase = true) }
    }

    @Synchronized
    override fun close() {
        session?.close()
        session = null
    }
}
