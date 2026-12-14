package com.hujiayucc.fretlogic.core.audio.playback;

/** Open-string node or offset above a stopped fret. Ratios retain their just intonation. */
public final class StringPitch {
    private StringPitch() {}

    public static double harmonic(int node) {
        return com.hujiayucc.fretlogic.core.theory.model.HarmonicPitch.semitones(node);
    }
}
