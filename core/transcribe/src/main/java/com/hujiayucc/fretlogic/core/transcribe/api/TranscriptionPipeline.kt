package com.hujiayucc.fretlogic.core.transcribe.api

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.util.UUID

class TranscriptionPipeline(
    private val decoder: AudioDecoder,
    private val transcriber: NoteTranscriber,
    private val cleaner: GuitarNoteCleaner,
    private val quantizer: RhythmQuantizer,
    private val tabMapper: TabMapper,
    private val cache: RawTranscriptionCache? = null,
    private val separator: StemSeparator? = null
) {
    fun transcribe(
        sourceUri: String,
        config: TranscriptionConfig
    ): Flow<TranscriptionStage> = flow {
        try {
            emit(TranscriptionStage.Decoding(0f))
            val decoded = decoder.decodeToMono22050(sourceUri) {}
            currentCoroutineContext().ensureActive()
            emit(TranscriptionStage.Decoding(1f))

            val pcmForModel = if (config.enableStemSeparation && separator?.isModelAvailable() == true) {
                emit(TranscriptionStage.Separating(0f))
                val stem = separator.extractGuitarStem(decoded) {}
                currentCoroutineContext().ensureActive()
                emit(TranscriptionStage.Separating(1f))
                stem
            } else {
                decoded
            }

            emit(TranscriptionStage.Transcribing(0f))
            val rawNotes = transcriber.transcribe(
                pcm22050 = pcmForModel,
                onsetThreshold = config.onsetThreshold,
                frameThreshold = config.frameThreshold,
                minNoteDurationMs = config.minNoteDurationMs
            ) {}
            currentCoroutineContext().ensureActive()
            emit(TranscriptionStage.Transcribing(1f))

            val (estimatedBpm, suggestedOffset) = quantizer.estimateBpmAndOffset(rawNotes)
            val raw = RawTranscription(
                cacheId = UUID.randomUUID().toString(),
                sourceUri = sourceUri,
                durationSec = pcmForModel.size / 22050.0,
                estimatedBpm = estimatedBpm,
                suggestedOffsetSec = suggestedOffset,
                notes = rawNotes
            )
            cache?.save(raw)

            emit(TranscriptionStage.QuantizingAndMapping)
            val result = recomputeFromRaw(raw, config)
            emit(TranscriptionStage.Completed(result))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            emit(TranscriptionStage.Failed(t))
        }
    }.flowOn(Dispatchers.Default)

    fun recomputeFromRaw(
        raw: RawTranscription,
        config: TranscriptionConfig
    ): DraftTranscriptionResult {
        val cleaned = cleaner.clean(raw.notes, config)
        val effectiveBpm = (config.manualBpm ?: raw.estimatedBpm).coerceIn(40f, 240f)
        val quantized = quantizer.quantize(cleaned, effectiveBpm, config)
        val score = tabMapper.mapToTablatureScore(quantized, config)
        return DraftTranscriptionResult(raw = raw, score = score, isAiDraft = true)
    }
}
