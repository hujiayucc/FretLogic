package com.hujiayucc.fretlogic.core.audio.playback;

/** Asymmetric amp saturation followed by a 4x12 speaker response. State belongs to one audio stream. */
public final class OverdriveAmp {
    private final HalfBand first, second;
    private final Biquad preCut, lowCut, bass, lowMid, mid, presence, treble, highCut;

    public OverdriveAmp(int sampleRate) {
        first = sampleRate < 88200 ? new HalfBand() : null;
        second = sampleRate < 44100 ? new HalfBand() : null;
        preCut = new Biquad(sampleRate);
        preCut.setHighPass(55, 0.707);
        lowCut = new Biquad(sampleRate);
        lowCut.setHighPass(85.0, 0.707);
        bass = new Biquad(sampleRate);
        bass.setPeaking(150.0, 2.0, 3.2);   // 4x12 cab thump
        lowMid = new Biquad(sampleRate);
        lowMid.setPeaking(720.0, 2.2, 3.4);   // Singing lead mids
        mid = new Biquad(sampleRate);
        mid.setPeaking(1650.0, 2.5, 2.6);
        presence = new Biquad(sampleRate);
        presence.setPeaking(3200.0, 2.0, 1.8);
        treble = new Biquad(sampleRate);
        treble.setPeaking(4800.0, 2.5, -3.0); // Tame fizz
        highCut = new Biquad(sampleRate);
        highCut.setLowPass(5400.0, 0.90);      // 4x12 speaker cabinet cutoff
    }

    int latency() {
        return first == null ? 0 : HalfBand.DELAY + (second == null ? 0 : HalfBand.DELAY / 2);
    }

    static double saturate(double sample) {
        double input = sample * 5.2;
        return input >= 0 ? Math.tanh(input) : Math.tanh(input * 0.82) * 1.08;
    }

    public double process(double sample) {
        double input = preCut.process(sample);
        double saturated = first == null ? saturate(input) : first.process(input, second);
        double lows = bass.process(lowCut.process(saturated * 0.42));
        double mids = mid.process(lowMid.process(lows));
        return highCut.process(treble.process(presence.process(mids)));
    }
}
