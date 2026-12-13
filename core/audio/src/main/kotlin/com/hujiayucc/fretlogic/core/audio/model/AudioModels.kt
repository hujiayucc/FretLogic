package com.hujiayucc.fretlogic.core.audio.model

import com.hujiayucc.fretlogic.core.audio.engine.AcousticStringSample.Bank
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog

enum class SoundBankPreset(
    val brightness: Float,
    val targetT60Sec: Float,
    val pickPositionRatio: Float,
    val saturationDrive: Float,
    val recordings: Bank? = null,
    val maxPlayableFret: Int = 20
) {
    ACOUSTIC_STEEL(
        brightness = 0.58f,
        targetT60Sec = 3.2f,
        pickPositionRatio = 0.16f,
        saturationDrive = 1.15f,
        recordings = Bank.STEEL
    ),
    NYLON_CLASSICAL(
        brightness = 0.28f,
        targetT60Sec = 2.8f,
        pickPositionRatio = 0.22f,
        saturationDrive = 1.05f,
        recordings = Bank.NYLON,
        maxPlayableFret = 19
    ),
    ELECTRIC_CLEAN(
        brightness = 0.48f,
        targetT60Sec = 10.5f,
        pickPositionRatio = 0.14f,
        saturationDrive = 1.10f,
        maxPlayableFret = 22
    ),
    ELECTRIC_OVERDRIVE(
        brightness = 0.48f,
        targetT60Sec = 13.5f,
        pickPositionRatio = 0.14f,
        saturationDrive = 1.10f,
        maxPlayableFret = 22
    ),
    FINGERSTYLE_BASS(
        brightness = 0.37f,
        targetT60Sec = 3.4f,
        pickPositionRatio = 0.24f,
        saturationDrive = 1f,
        recordings = Bank.BASS
    )
}

/** Only written guitar pitches are transposed. Explicit MIDI and custom tunings are already sounding pitches. */
internal fun SoundBankPreset.writtenOffset(tuning: Tuning?): Int {
    if (this != SoundBankPreset.FINGERSTYLE_BASS) return 0
    val preset = tuning?.presetId ?: return 0
    return if (TuningCatalog.get(preset).openMidiNotes == tuning.openMidiNotes) -12 else 0
}

enum class AudioQualityMode(val config: ResolvedAudioConfig?) {
    AUTO(null),
    ULTRA_96K_12V(ResolvedAudioConfig.ULTRA_96K_12V),
    HIGH_44K_12V(ResolvedAudioConfig.HIGH_44K_12V),
    LOW_POWER_22K_6V(ResolvedAudioConfig.LOW_POWER_22K_6V)
}

data class ResolvedAudioConfig(
    val sampleRateHz: Int,
    val maxVoices: Int,
    val isLowPower: Boolean
) {
    companion object {
        val ULTRA_96K_12V = ResolvedAudioConfig(sampleRateHz = 96000, maxVoices = 12, isLowPower = false)
        val HIGH_44K_12V = ResolvedAudioConfig(sampleRateHz = 44100, maxVoices = 12, isLowPower = false)
        val LOW_POWER_22K_6V = ResolvedAudioConfig(sampleRateHz = 22050, maxVoices = 6, isLowPower = true)
    }
}

enum class StrumMode {
    DOWN,
    UP,
    ARPEGGIO
}
