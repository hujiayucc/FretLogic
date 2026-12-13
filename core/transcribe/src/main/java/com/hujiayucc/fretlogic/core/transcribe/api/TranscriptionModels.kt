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
enum class PlayingStyle {
    AUTO,
    FINGERSTYLE,
    STRUMMING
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
    val detectChords: Boolean = false,
    val clipStartSec: Double? = null,
    val clipEndSec: Double? = null,
    val cleanerMinConfidence: Float = 0f,
    val playingStyle: PlayingStyle = PlayingStyle.AUTO
) {
    init {
        require(tuningMidi.isNotEmpty()) { "tuningMidi must not be empty" }
        require(capoFret in 0..11) { "capoFret must be in 0..11" }
        require(maxFret in 12..24) { "maxFret must be in 12..24" }
        require(timeSignatureNum in 1..16) { "timeSignatureNum must not be empty and must be in 1..16" }
        require(timeSignatureDen in setOf(2, 4, 8, 16)) { "Unsupported beatUnit: $timeSignatureDen" }
        require(clipStartSec == null || clipStartSec >= 0.0) { "clipStartSec must be >= 0" }
        require(clipEndSec == null || clipEndSec > (clipStartSec ?: 0.0)) {
            "clipEndSec must be > clipStartSec"
        }
    }
}

class StereoPcm(
    val left: FloatArray,
    val right: FloatArray,
    val sampleRate: Int
) {
    init {
        require(left.size == right.size) { "Stereo channels must match in length" }
        require(sampleRate > 0) { "sampleRate must be positive" }
    }
}

@Serializable
data class RawNoteEvent(
    val midiPitch: Int,
    val startTimeSec: Double,
    val endTimeSec: Double,
    val confidence: Float,
    val pitchBendCents: List<Float> = emptyList(),
    val onsetStrength: Float = 0f,
    val isOnsetAnchored: Boolean = true,
    @kotlinx.serialization.Transient val sourceIds: List<Int> = emptyList()
)

@Serializable
data class RawTranscription(
    val cacheId: String,
    val sourceUri: String,
    val durationSec: Double,
    val estimatedBpm: Float,
    val suggestedOffsetSec: Double,
    val notes: List<RawNoteEvent>,
    val clipStartSec: Double = 0.0,
    val clipEndSec: Double? = null,
    val introWaveformPeaks: List<Float> = emptyList(),
    val introWaveformBinSec: Double = 0.01
)

data class QuantizedNote(
    val midiPitch: Int,
    val measure: Int,
    val startTick: Int,
    val durationTicks: Int,
    val velocity: Float,
    val isTiedContinuation: Boolean = false,
    val sourceIds: List<Int> = emptyList()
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
    val isAiDraft: Boolean = true,
    val origins: List<NoteOrigin> = emptyList()
)

sealed interface TranscriptionStage {
    data class Decoding(val progress: Float) : TranscriptionStage
    data class Separating(val progress: Float) : TranscriptionStage
    data class Transcribing(val progress: Float) : TranscriptionStage
    data object QuantizingAndMapping : TranscriptionStage
    data class Completed(val result: DraftTranscriptionResult) : TranscriptionStage
    data class Failed(val error: Throwable) : TranscriptionStage
}
