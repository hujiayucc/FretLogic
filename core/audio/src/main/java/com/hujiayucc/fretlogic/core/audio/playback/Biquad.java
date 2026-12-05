package com.hujiayucc.fretlogic.core.audio.playback;

final class Biquad {
    private final int sampleRate;
    private double b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0;
    private double z1 = 0, z2 = 0;

    Biquad(int sampleRate) {
        this.sampleRate = sampleRate;
    }

    void setPeaking(double freq, double Q, double gainDB) {
        double A = Math.pow(10.0, gainDB / 40.0);
        double w0 = 2.0 * Math.PI * Math.min(freq, sampleRate * 0.45) / sampleRate;
        double alpha = Math.sin(w0) / (2.0 * Q);
        double cosw = Math.cos(w0);
        double a0 = 1.0 + alpha / A;
        b0 = (1.0 + alpha * A) / a0;
        b1 = (-2.0 * cosw) / a0;
        b2 = (1.0 - alpha * A) / a0;
        a1 = (-2.0 * cosw) / a0;
        a2 = (1.0 - alpha / A) / a0;
    }

    void setLowPass(double freq, double Q) {
        double w0 = 2.0 * Math.PI * Math.min(freq, sampleRate * 0.45) / sampleRate;
        double alpha = Math.sin(w0) / (2.0 * Q);
        double cosw = Math.cos(w0);
        double a0 = 1.0 + alpha;
        b0 = ((1.0 - cosw) * 0.5) / a0;
        b1 = (1.0 - cosw) / a0;
        b2 = ((1.0 - cosw) * 0.5) / a0;
        a1 = (-2.0 * cosw) / a0;
        a2 = (1.0 - alpha) / a0;
    }

    void setHighPass(double freq, double Q) {
        double w0 = 2.0 * Math.PI * Math.min(freq, sampleRate * 0.45) / sampleRate;
        double alpha = Math.sin(w0) / (2.0 * Q);
        double cosw = Math.cos(w0);
        double a0 = 1.0 + alpha;
        b0 = ((1.0 + cosw) * 0.5) / a0;
        b1 = -(1.0 + cosw) / a0;
        b2 = ((1.0 + cosw) * 0.5) / a0;
        a1 = (-2.0 * cosw) / a0;
        a2 = (1.0 - alpha) / a0;
    }

    double process(double x) {
        double y = b0 * x + z1;
        z1 = b1 * x - a1 * y + z2;
        z2 = b2 * x - a2 * y;
        return y;
    }
}
