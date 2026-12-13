package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId
import com.hujiayucc.fretlogic.core.theory.model.orderedInstruments

val InstrumentId.soundBank: SoundBankPreset
    get() = when (this) {
        InstrumentId.ACOUSTIC_STEEL -> SoundBankPreset.ACOUSTIC_STEEL
        InstrumentId.NYLON_CLASSICAL -> SoundBankPreset.NYLON_CLASSICAL
        InstrumentId.ELECTRIC_CLEAN -> SoundBankPreset.ELECTRIC_CLEAN
        InstrumentId.ELECTRIC_OVERDRIVE -> SoundBankPreset.ELECTRIC_OVERDRIVE
        InstrumentId.FINGERSTYLE_BASS -> SoundBankPreset.FINGERSTYLE_BASS
    }

/** Zero-based score clock. Resolve only explicit assignments ahead of playback. */
internal class ScoreInstrumentPlan private constructor(private val bars: Array<List<SoundBankPreset>>) {
    private val defaults = SoundBankPreset.entries.map { listOf(it) }
    val explicit = bars.flatMap { it }.distinct()
    val followsDefault = bars.any { it.isEmpty() }

    fun at(bar: Int, global: SoundBankPreset) = bars[bar].ifEmpty { defaults[global.ordinal] }

    companion object {
        fun tablature(tab: TablatureScore): ScoreInstrumentPlan {
            val bars = Array(tab.measureCount) { emptyList<SoundBankPreset>() }
            for (entry in tab.measureInstruments) {
                bars[entry.measure - 1] = entry.instruments.orderedInstruments().map { it.soundBank }
            }
            return ScoreInstrumentPlan(bars)
        }

        fun chords(count: Int, instruments: List<List<InstrumentId>>): ScoreInstrumentPlan {
            require(instruments.isEmpty() || instruments.size == count)
            return ScoreInstrumentPlan(Array(count) { index ->
                instruments.getOrNull(index).orEmpty().orderedInstruments().map { it.soundBank }
            })
        }
    }
}
