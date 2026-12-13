package com.hujiayucc.fretlogic.core.audio.engine;

/** Windowed sinc kernels shared by all voices. Select a lower cutoff when pitching samples up. */
final class SampleInterpolator {
    private static final int TAPS = 24;
    private static final int PHASES = 128;
    private static final int BANDS = 32;
    private static final float[][] TABLE = buildTable();

    private SampleInterpolator() {}

    private static float[][] buildTable() {
        float[][] table = new float[BANDS][PHASES * TAPS];
        for (int band = 0; band < BANDS; band++) {
            double cutoff = 0.94 * (band + 1) / BANDS;
            for (int phase = 0; phase < PHASES; phase++) {
                double sum = 0;
                int offset = phase * TAPS;
                for (int k = 0; k < TAPS; k++) {
                    double x = k - (TAPS / 2 - 1) - phase / (double) PHASES;
                    double sinc = x == 0 ? cutoff : Math.sin(Math.PI * x * cutoff) / (Math.PI * x);
                    double window = 0.5 + 0.5 * Math.cos(2 * Math.PI * x / TAPS);
                    table[band][offset + k] = (float) (sinc * window);
                    sum += sinc * window;
                }
                for (int k = 0; k < TAPS; k++) table[band][offset + k] /= (float) sum;
            }
        }
        return table;
    }

    static float[] kernel(double step) {
        return TABLE[Math.max(0, (int) (BANDS / Math.max(1.0, step)) - 1)];
    }

    static double read(short[] pcm, double position, float[] coefficients) {
        int center = (int) position;
        int phase = (int) ((position - center) * PHASES) * TAPS;
        int start = center - (TAPS / 2 - 1);
        double result = 0;
        for (int i = Math.max(-start, 0); i < Math.min(TAPS, pcm.length - start); i++) {
            result += pcm[start + i] * coefficients[phase + i];
        }
        return result;
    }
}
