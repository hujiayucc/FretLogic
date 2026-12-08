package com.hujiayucc.fretlogic.core.transcribe.api

import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import kotlinx.serialization.Serializable

@Serializable
enum class GridSubdivision(val stepsPerQuarter: Int) {
    EIGHTH(2),
    TRIPLET_EIGHTH(3),
    SIXTEENTH(4)
}

@Serializable
data class TranscriptionConfig(
    val tuningMidi: List<Int> = listOf(40, 45, 50, 55, 59, 64),
    val capoFret: Int = 0,
    val maxFret: Int = 22,
    val enableStemSeparation: Boolean = false,
    val onsetThreshold: Float = 0.50f,
    val frameThreshold: Float = 0.30f,
    val minNoteDurationMs: Int = 60,
    val manualBpm: Float? = null,
    val gridOffsetSec: Double = 0.0,
    val timeSignatureNum: Int = 4,
    val timeSignatureDen: Int = 4,
    val subdivision: GridSubdivision = GridSubdivision.SIXTEENTH,
    val detectChords: Boolean = false
) {
    init {
        require(tuningMidi.isNotEmpty()) { "tuningMidi must not be empty" }
        require(capoFret in 0..11) { "capoFret must be in 0..11" }
        require(maxFret in 12..24) { "maxFret must be in 12..24" }
        require(timeSignatureNum in 1..16) { "timeSignatureNum must be in 1..16" }
        require(timeSignatureDen in setOf(2, 4, 8, 16)) { "Unsupported beatUnit: $timeSignatureDen" }
    }
}

@Serializable
data class RawNoteEvent(
    val midiPitch: Int,
    val startTimeSec: Double,
    val endTimeSec: Double,
    val confidence: Float,
    val pitchBendCents: List<Float> = emptyList()
)

@Serializable
data class RawTranscription(
    val cacheId: String,
    val sourceUri: String,
    val durationSec: Double,
    val estimatedBpm: Float,
    val suggestedOffsetSec: Double,
    val notes: List<RawNoteEvent>
)

data class QuantizedNote(
    val midiPitch: Int,
    val measure: Int,
    val startTick: Int,
    val durationTicks: Int,
    val velocity: Float,
    val isTiedContinuation: Boolean = false
)

data class QuantizedSequence(
    val bpm: Int,
    val timeSignatureNum: Int,
    val beatUnit: Int,
    val ticksPerBeat: Int,
    val measureTicks: Int,
    val measureCount: Int,
    val notes: List<QuantizedNote>
)

data class DraftTranscriptionResult(
    val raw: RawTranscription,
    val score: TablatureScore,
    val isAiDraft: Boolean = true
)

sealed interface TranscriptionStage {
    data class Decoding(val progress: Float) : TranscriptionStage
    data class Separating(val progress: Float) : TranscriptionStage
    data class Transcribing(val progress: Float) : TranscriptionStage
    data object QuantizingAndMapping : TranscriptionStage
    data class Completed(val result: DraftTranscriptionResult) : TranscriptionStage
    data class Failed(val error: Throwable) : TranscriptionStage
}
