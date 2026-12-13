package com.hujiayucc.fretlogic.core.transcribe.api

import com.hujiayucc.fretlogic.core.transcribe.decode.AudioSignalConditioner
import com.hujiayucc.fretlogic.core.transcribe.rhythm.AcousticOnsetAnalyzer
import com.hujiayucc.fretlogic.core.transcribe.rhythm.WaveformEnvelopeExtractor
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn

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
    ): Flow<TranscriptionStage> = channelFlow {
        try {
            val useSeparation = config.enableStemSeparation && separator?.isModelAvailable() == true
            var lastDecodeProgress = -1f
            send(TranscriptionStage.Decoding(0f))

            val pcmForModel = if (useSeparation) {
                val stereo44100 = decoder.decodeToStereo44100(
                    uri = sourceUri,
                    clipStartSec = config.clipStartSec,
                    clipEndSec = config.clipEndSec
                ) { p ->
                    val clamped = p.coerceIn(0f, 1f)
                    if (abs(clamped - lastDecodeProgress) >= 0.02f || clamped >= 1f) {
                        lastDecodeProgress = clamped
                        trySend(TranscriptionStage.Decoding(clamped))
                    }
                }
                currentCoroutineContext().ensureActive()
                send(TranscriptionStage.Decoding(1f))

                var lastSepProgress = -1f
                send(TranscriptionStage.Separating(0f))
                val stem = separator.extractGuitarStem22050(stereo44100) { p ->
                    val clamped = p.coerceIn(0f, 1f)
                    if (abs(clamped - lastSepProgress) >= 0.02f || clamped >= 1f) {
                        lastSepProgress = clamped
                        trySend(TranscriptionStage.Separating(clamped))
                    }
                }
                currentCoroutineContext().ensureActive()
                send(TranscriptionStage.Separating(1f))
                stem
            } else {
                val mono22050 = decoder.decodeToMono22050(
                    uri = sourceUri,
                    clipStartSec = config.clipStartSec,
                    clipEndSec = config.clipEndSec
                ) { p ->
                    val clamped = p.coerceIn(0f, 1f)
                    if (abs(clamped - lastDecodeProgress) >= 0.02f || clamped >= 1f) {
                        lastDecodeProgress = clamped
                        trySend(TranscriptionStage.Decoding(clamped))
                    }
                }
                currentCoroutineContext().ensureActive()
                send(TranscriptionStage.Decoding(1f))
                mono22050
            }

            val minPlayableMidi = config.tuningMidi.min() + config.capoFret
            val conditionedPcm = AudioSignalConditioner.condition(
                pcm = pcmForModel,
                sampleRate = 22050,
                minPlayableMidi = minPlayableMidi
            )

            var lastInferProgress = -1f
            send(TranscriptionStage.Transcribing(0f))
            val rawNotes = transcriber.transcribe(
                pcm22050 = conditionedPcm,
                onsetThreshold = config.onsetThreshold,
                frameThreshold = config.frameThreshold,
                minNoteDurationMs = config.minNoteDurationMs
            ) { p ->
                val clamped = p.coerceIn(0f, 1f)
                if (abs(clamped - lastInferProgress) >= 0.02f || clamped >= 1f) {
                    lastInferProgress = clamped
                    trySend(TranscriptionStage.Transcribing(clamped))
                }
            }
            currentCoroutineContext().ensureActive()
            send(TranscriptionStage.Transcribing(1f))

            val audioOnsetFlux = AcousticOnsetAnalyzer.extractOnsetFlux(conditionedPcm)
            val cleanedForTempo = cleaner.clean(rawNotes, config)
            val (estimatedBpm, suggestedOffset) = quantizer.estimateBpmAndOffset(
                notes = cleanedForTempo.ifEmpty { rawNotes },
                audioOnsetFlux = audioOnsetFlux,
                fluxHopSec = 0.010
            )
            val raw = RawTranscription(
                cacheId = UUID.randomUUID().toString(),
                sourceUri = sourceUri,
                durationSec = pcmForModel.size / 22050.0,
                estimatedBpm = estimatedBpm,
                suggestedOffsetSec = suggestedOffset,
                notes = rawNotes,
                clipStartSec = config.clipStartSec ?: 0.0,
                clipEndSec = config.clipEndSec,
                introWaveformPeaks = WaveformEnvelopeExtractor.extractIntroPeaks(conditionedPcm),
                introWaveformBinSec = 0.01
            )
            cache?.save(raw)

            send(TranscriptionStage.QuantizingAndMapping)
            val effectiveConfig = if (config.gridOffsetSec == 0.0) {
                config.copy(gridOffsetSec = suggestedOffset)
            } else {
                config
            }
            val result = recomputeFromRaw(raw, effectiveConfig)
            send(TranscriptionStage.Completed(result))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            send(TranscriptionStage.Failed(t))
        }
    }.flowOn(Dispatchers.Default)

    fun recomputeFromRaw(
        raw: RawTranscription,
        config: TranscriptionConfig
    ): DraftTranscriptionResult {
        // The index in the immutable raw cache survives grid, tempo and fingering changes.
        val indexed = raw.notes.mapIndexed { id, note -> note.copy(sourceIds = listOf(id)) }
        val cleaned = cleaner.clean(indexed, config)
        val effectiveBpm = (config.manualBpm ?: raw.estimatedBpm).coerceIn(40f, 240f)
        val quantized = quantizer.quantize(cleaned, effectiveBpm, config)
        val origins = mutableListOf<NoteOrigin>()
        val score = tabMapper.mapWithOrigins(quantized, config) { origins.add(it) }
        return DraftTranscriptionResult(raw = raw, score = score, origins = origins)
    }
}
