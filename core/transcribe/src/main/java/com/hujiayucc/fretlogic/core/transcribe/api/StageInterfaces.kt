package com.hujiayucc.fretlogic.core.transcribe.api

import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore

interface AudioDecoder {
    suspend fun decodeToMono22050(
        uri: String,
        maxDurationSec: Double = 600.0,
        onProgress: (Float) -> Unit = {}
    ): FloatArray
}

interface StemSeparator {
    fun isModelAvailable(): Boolean
    suspend fun extractGuitarStem(
        pcm22050: FloatArray,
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
    fun estimateBpmAndOffset(notes: List<RawNoteEvent>): Pair<Float, Double>
    fun quantize(
        notes: List<RawNoteEvent>,
        bpm: Float,
        config: TranscriptionConfig
    ): QuantizedSequence
}

interface TabMapper {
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
