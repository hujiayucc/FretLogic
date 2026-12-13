package com.hujiayucc.fretlogic.ui.shared

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import com.hujiayucc.fretlogic.R
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.playback.soundBank
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.model.InstrumentId

@get:StringRes
internal val SoundBankPreset.instrumentName: Int
    get() = when (this) {
        SoundBankPreset.ACOUSTIC_STEEL -> R.string.sound_steel
        SoundBankPreset.NYLON_CLASSICAL -> R.string.sound_nylon
        SoundBankPreset.ELECTRIC_CLEAN -> R.string.sound_electric
        SoundBankPreset.ELECTRIC_OVERDRIVE -> R.string.sound_distorted_electric
        SoundBankPreset.FINGERSTYLE_BASS -> R.string.sound_bass
    }

@get:StringRes
internal val InstrumentId.shortName: Int
    get() = when (this) {
        InstrumentId.ACOUSTIC_STEEL -> R.string.score_steel_short
        InstrumentId.NYLON_CLASSICAL -> R.string.score_nylon_short
        InstrumentId.ELECTRIC_CLEAN -> R.string.score_clean_short
        InstrumentId.ELECTRIC_OVERDRIVE -> R.string.score_overdrive_short
        InstrumentId.FINGERSTYLE_BASS -> R.string.score_bass_short
    }

internal fun TablatureScore.instrumentFretLimits(capo: Int): Map<Int, Int> = buildMap {
    for (assignment in measureInstruments) {
        val maximum = assignment.instruments.minOfOrNull { it.soundBank.maxPlayableFret } ?: continue
        put(assignment.measure, (maximum - capo).coerceAtLeast(0))
    }
}

internal fun Resources.instrumentBadgeLabel(ids: List<InstrumentId>): String? {
    val first = getString(ids.firstOrNull()?.shortName ?: return null)
    return if (ids.size == 1) first else getString(R.string.score_instruments_more, first, ids.size - 1)
}

@Composable
internal fun instrumentBadge(ids: List<InstrumentId>) = LocalResources.current.instrumentBadgeLabel(ids)
