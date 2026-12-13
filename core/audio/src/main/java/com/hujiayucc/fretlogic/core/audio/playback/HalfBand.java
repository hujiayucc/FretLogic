package com.hujiayucc.fretlogic.core.audio.playback;

/** Two polyphase branches of a linear-phase, 33-tap half-band low-pass. */
final class HalfBand {
    static final int DELAY = 16;
    private static final double[] ODD = coefficients();
    private final double[] up = new double[DELAY], even = new double[DELAY], odd = new double[DELAY];
    private int index;

    private static double[] coefficients() {
        double[] taps = new double[DELAY];
        double sum = 0;
        for (int i = 0; i < DELAY; i++) {
            int x = 2 * i + 1 - DELAY;
            double phase = Math.PI * x / DELAY;
            double window = .42 + .50 * Math.cos(phase) + .08 * Math.cos(2 * phase);
            taps[i] = window * Math.sin(Math.PI * x / 2) / (Math.PI * x);
            sum += taps[i];
        }
        for (int i = 0; i < DELAY; i++) taps[i] /= sum;
        return taps;
    }

    private static double interpolate(double[] history, int pos) {
        double sum = 0;
        for (int i = 0; i < DELAY / 2; i++) {
            sum += ODD[i] * (history[(pos - i) & (DELAY - 1)] + history[(pos + i + 1) & (DELAY - 1)]);
        }
        return sum;
    }

    double process(double sample, HalfBand next) {
        up[index] = sample;
        double a = up[(index - DELAY / 2) & (DELAY - 1)];
        double b = interpolate(up, index);
        even[index] = next == null ? OverdriveAmp.saturate(a) : next.process(a, null);
        double result = (even[(index - DELAY / 2) & (DELAY - 1)] + interpolate(odd, index - 1)) * 0.5;
        odd[index] = next == null ? OverdriveAmp.saturate(b) : next.process(b, null);
        index = (index + 1) & (DELAY - 1);
        return result;
    }
}
