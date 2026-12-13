package com.hujiayucc.fretlogic.core.transcribe.api

import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore

interface AudioDecoder {
    suspend fun decodeToMono22050(
        uri: String,
        maxDurationSec: Double = 600.0,
        clipStartSec: Double? = null,
        clipEndSec: Double? = null,
        onProgress: (Float) -> Unit = {}
    ): FloatArray

    suspend fun decodeToStereo44100(
        uri: String,
        maxDurationSec: Double = 600.0,
        clipStartSec: Double? = null,
        clipEndSec: Double? = null,
        onProgress: (Float) -> Unit = {}
    ): StereoPcm {
        val mono22050 = decodeToMono22050(uri, maxDurationSec, clipStartSec, clipEndSec, onProgress)
        val upsampled = FloatArray(mono22050.size * 2) { i -> mono22050[i / 2] }
        return StereoPcm(upsampled, upsampled.copyOf(), 44100)
    }
}

interface StemSeparator {
    fun isModelAvailable(): Boolean
    suspend fun extractGuitarStem22050(
        stereo44100: StereoPcm,
        onProgress: (Float) -> Unit = {}
    ): FloatArray
}

interface NoteTranscriber {
    suspend fun transcribe(
        pcm22050: FloatArray,
        onsetThreshold: Float,
        frameThreshold: Float,
        minNoteDurationMs: Int,
        onProgress: (Float) -> Unit = {}
    ): List<RawNoteEvent>
}

interface GuitarNoteCleaner {
    fun clean(
        notes: List<RawNoteEvent>,
        config: TranscriptionConfig
    ): List<RawNoteEvent>
}

interface RhythmQuantizer {
    fun estimateBpmAndOffset(
        notes: List<RawNoteEvent>,
        audioOnsetFlux: FloatArray = FloatArray(0),
        fluxHopSec: Double = 0.010
    ): Pair<Float, Double>

    fun quantize(
        notes: List<RawNoteEvent>,
        bpm: Float,
        config: TranscriptionConfig
    ): QuantizedSequence
}

interface TabMapper {
    fun mapWithOrigins(
        sequence: QuantizedSequence,
        config: TranscriptionConfig,
        record: (NoteOrigin) -> Unit
    ): TablatureScore = mapToTablatureScore(sequence, config)

    fun mapToTablatureScore(
        sequence: QuantizedSequence,
        config: TranscriptionConfig
    ): TablatureScore
}

interface RawTranscriptionCache {
    suspend fun save(raw: RawTranscription)
    suspend fun load(cacheId: String): RawTranscription?
    suspend fun delete(cacheId: String)
}
