package com.hujiayucc.fretlogic.transcribe

import android.content.Context
import com.hujiayucc.fretlogic.core.transcribe.api.AudioDecoder
import com.hujiayucc.fretlogic.core.transcribe.api.NoteTranscriber
import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionPipeline
import com.hujiayucc.fretlogic.core.transcribe.cache.FileRawTranscriptionCache
import com.hujiayucc.fretlogic.core.transcribe.cache.TranscriptionEditHistoryStore
import com.hujiayucc.fretlogic.core.transcribe.decode.MediaCodecAudioDecoder
import com.hujiayucc.fretlogic.core.transcribe.inference.BasicPitchOnnxTranscriber
import com.hujiayucc.fretlogic.core.transcribe.mapping.ViterbiTabMapper
import com.hujiayucc.fretlogic.core.transcribe.postprocess.DefaultGuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.rhythm.DefaultRhythmQuantizer
import com.hujiayucc.fretlogic.core.transcribe.separate.HtdemucsGuitarSeparator
import com.hujiayucc.fretlogic.core.transcribe.separate.StemModelManager
import java.io.File

internal object TranscribePipelineFactory {

    fun rawCacheDir(context: Context): File = File(context.cacheDir, "transcribe_raw")

    fun draftsDir(context: Context): File = File(context.cacheDir, "transcribe_drafts")

    fun recordingsDir(context: Context): File = File(context.cacheDir, "transcribe_recordings")

    fun modelsDir(context: Context): File = File(context.filesDir, "transcribe_models")

    fun createRawCache(context: Context): FileRawTranscriptionCache =
        FileRawTranscriptionCache(rawCacheDir(context))

    fun createEditHistoryStore(context: Context): TranscriptionEditHistoryStore =
        TranscriptionEditHistoryStore(File(context.cacheDir, "transcribe_edit_history"))

    fun createStemModelManager(context: Context): StemModelManager =
        StemModelManager(modelsDir(context))

    fun createSeparator(context: Context): HtdemucsGuitarSeparator =
        HtdemucsGuitarSeparator(context, createStemModelManager(context).defaultModelFile())

    fun createLightRecomputePipeline(context: Context): TranscriptionPipeline {
        val noOpDecoder = object : AudioDecoder {
            override suspend fun decodeToMono22050(
                uri: String,
                maxDurationSec: Double,
                clipStartSec: Double?,
                clipEndSec: Double?,
                onProgress: (Float) -> Unit
            ): FloatArray = FloatArray(0)
        }
        val noOpTranscriber = object : NoteTranscriber {
            override suspend fun transcribe(
                pcm22050: FloatArray,
                onsetThreshold: Float,
                frameThreshold: Float,
                minNoteDurationMs: Int,
                onProgress: (Float) -> Unit
            ): List<RawNoteEvent> = emptyList()
        }
        return TranscriptionPipeline(
            decoder = noOpDecoder,
            transcriber = noOpTranscriber,
            cleaner = DefaultGuitarNoteCleaner(),
            quantizer = DefaultRhythmQuantizer(),
            tabMapper = ViterbiTabMapper(),
            cache = createRawCache(context),
            separator = null
        )
    }

    fun createFullWorkerPipeline(
        context: Context,
        transcriber: BasicPitchOnnxTranscriber,
        separator: HtdemucsGuitarSeparator
    ): TranscriptionPipeline = TranscriptionPipeline(
        decoder = MediaCodecAudioDecoder(context),
        transcriber = transcriber,
        cleaner = DefaultGuitarNoteCleaner(),
        quantizer = DefaultRhythmQuantizer(),
        tabMapper = ViterbiTabMapper(),
        cache = createRawCache(context),
        separator = separator
    )
}
