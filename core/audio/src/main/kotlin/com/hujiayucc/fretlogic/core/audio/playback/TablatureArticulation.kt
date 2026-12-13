package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique.*

/** Brush timing and dynamics are applied by the sequencer before the string is triggered. */
internal fun TablatureTechnique.synthArt(): ScoreSynth.Art = when (this) {
    PICK, STRUM_DOWN, STRUM_UP, ARP_ROLL, ARP_DOWN, GHOST_NOTE, ACCENT -> ScoreSynth.Art.PICK
    HAMMER -> ScoreSynth.Art.HAMMER
    PULL -> ScoreSynth.Art.PULL
    TIE -> ScoreSynth.Art.TIE
    SLIDE, LEGATO_SLIDE -> ScoreSynth.Art.SLIDE
    SLIDE_UP, SLIDE_DOWN -> ScoreSynth.Art.SHIFT_SLIDE
    SLIDE_IN -> ScoreSynth.Art.SLIDE_IN
    SLIDE_OUT -> ScoreSynth.Art.SLIDE_OUT
    BEND_UP -> ScoreSynth.Art.BEND_UP
    BEND_QUARTER -> ScoreSynth.Art.BEND_QUARTER
    BEND_HALF_UP -> ScoreSynth.Art.BEND_HALF_UP
    BEND_UP_REL -> ScoreSynth.Art.BEND_UP_REL
    BEND_HOLD_UP -> ScoreSynth.Art.BEND_HOLD_UP
    PREBEND -> ScoreSynth.Art.PREBEND
    PREBEND_REL -> ScoreSynth.Art.PREBEND_REL
    VIB_BEND_TAIL -> ScoreSynth.Art.VIB_BEND_TAIL
    VIBRATO -> ScoreSynth.Art.VIBRATO
    VIBRATO_WIDE -> ScoreSynth.Art.VIBRATO_WIDE
    TAP -> ScoreSynth.Art.TAP
    TRILL -> ScoreSynth.Art.TRILL
    TREMOLO -> ScoreSynth.Art.TREMOLO
    GRACE_NOTE -> ScoreSynth.Art.GRACE_NOTE
    HARMONIC -> ScoreSynth.Art.HARMONIC
    ARTIFICIAL_HARM -> ScoreSynth.Art.ARTIFICIAL_HARM
    PINCH_HARM -> ScoreSynth.Art.PINCH_HARM
    TAPPED_HARM -> ScoreSynth.Art.TAPPED_HARM
    SLAP_HARMONIC -> ScoreSynth.Art.SLAP_HARMONIC
    PALM_MUTE -> ScoreSynth.Art.PALM_MUTE
    LET_RING -> ScoreSynth.Art.LET_RING
    DEAD_NOTE -> ScoreSynth.Art.DEAD_NOTE
    STACCATO -> ScoreSynth.Art.STACCATO
    PERC_SLAP -> ScoreSynth.Art.PERC_SLAP
    PERC_TAP -> ScoreSynth.Art.PERC_TAP
    SLAP_STRUM -> ScoreSynth.Art.SLAP_STRUM
}

internal fun TablatureTechnique.dynamics(velocity: Float): Float = when (this) {
    ACCENT -> (velocity * 1.3f).coerceAtMost(1.25f)
    GHOST_NOTE -> velocity * 0.36f
    else -> velocity
}
