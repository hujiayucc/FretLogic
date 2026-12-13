package com.hujiayucc.fretlogic.core.audio.playback;

/** One channel of the master bus, after the click and all instrument effects. */
public final class OutputStage {
    private static final double KNEE = 0.70;
    private static final double HEADROOM = 0.885 - KNEE;
    private double follow, bias;
    private double peak;
    private int nonFinite;

    public OutputStage(int rate) {
        setRate(rate);
    }

    public void setRate(int rate) {
        follow = 1.0 - Math.exp(-2.0 * Math.PI * 6.0 / rate);
    }

    public void reset() {
        bias = peak = 0.0;
        nonFinite = 0;
    }

    public double process(double input) {
        if (!Double.isFinite(input)) {
            nonFinite++;
            return 0.0;
        }
        double value = input - bias;
        if (Math.abs(value) > KNEE) {
            value = Math.copySign(KNEE + HEADROOM * Math.tanh((Math.abs(value) - KNEE) / HEADROOM), value);
        }
        // Feed back the actual output. A blocker before a nonlinear stage can leave a DC component.
        bias += follow * value;
        peak = Math.max(peak, Math.abs(value));
        return value;
    }

    double peak() { return peak; }
    public int nonFinite() { return nonFinite; }
}
