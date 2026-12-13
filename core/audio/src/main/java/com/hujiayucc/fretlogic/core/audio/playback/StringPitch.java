package com.hujiayucc.fretlogic.core.audio.playback;

/** Open-string node or offset above a stopped fret. Ratios retain their just intonation. */
public final class StringPitch {
    private StringPitch() {}

    public static double harmonic(int node) {
        switch (node) {
            case 4: case 9: return 12.0 * Math.log(5) / Math.log(2);
            case 5: case 24: return 24.0;
            case 7: case 19: return 12.0 * Math.log(3) / Math.log(2);
            default: return 12.0;
        }
    }
}
