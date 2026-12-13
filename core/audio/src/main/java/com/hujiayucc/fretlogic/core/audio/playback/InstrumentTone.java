package com.hujiayucc.fretlogic.core.audio.playback;

import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset;

/** Stream-local filters shared by the mono preview and the stereo score's centre signal. */
public final class InstrumentTone {
    private final Biquad[] filters;
    private final OverdriveAmp amp;

    public InstrumentTone(SoundBankPreset preset, int rate) {
        boolean driven = preset == SoundBankPreset.ELECTRIC_OVERDRIVE;
        amp = driven ? new OverdriveAmp(rate) : null;
        int count = switch (preset) {
            case ACOUSTIC_STEEL -> 5;
            case ELECTRIC_CLEAN -> 7;
            case ELECTRIC_OVERDRIVE -> 0;
            case NYLON_CLASSICAL, FINGERSTYLE_BASS -> 4;
        };
        filters = new Biquad[count];
        for (int i = 0; i < filters.length; i++) filters[i] = new Biquad(rate);
        switch (preset) {
            case ACOUSTIC_STEEL:
                // Broad reinforcement only. The recorded bridge already contains the main modes.
                filters[0].setHighPass(46, 0.707);
                filters[1].setPeaking(101, 1.3, 1.6);
                filters[2].setPeaking(193, 0.9, 4.1);
                filters[3].setPeaking(3600, .85, -5.6);
                filters[4].setLowPass(2250, .707);
                break;
            case NYLON_CLASSICAL:
                filters[0].setHighPass(48, 0.707);
                filters[1].setPeaking(216, 0.9, 3.2);
                filters[2].setPeaking(3200, 0.85, -4);
                filters[3].setLowPass(1850, 0.68);
                break;
            case FINGERSTYLE_BASS:
                filters[0].setHighPass(25, 0.70);
                filters[1].setPeaking(64, 0.86, 3.1);
                filters[2].setPeaking(125, 1.2, -1.5);
                filters[3].setLowPass(2800, 0.68);
                break;
            case ELECTRIC_CLEAN:
                filters[0].setHighPass(60, 0.707);
                filters[1].setPeaking(140, 1.8, 2.5);
                filters[2].setPeaking(480, 2.2, -1.8);
                filters[3].setPeaking(1250, 2.0, 1.5);
                filters[4].setPeaking(2850, 2.2, 4.2);
                filters[5].setPeaking(4600, 2.0, 1.8);
                filters[6].setLowPass(7200, 0.78);
                break;
            case ELECTRIC_OVERDRIVE:
                break;
        }
    }

    public double process(double sample) {
        if (amp != null) return amp.process(sample);
        for (Biquad filter : filters) sample = filter.process(sample);
        return sample;
    }

    int latency() { return amp == null ? 0 : amp.latency(); }

    /** Displacement at a finite-width pickup, in fractions of the vibrating string length. */
    public static double pickup(double partial, double lengthRatio) {
        double position = Math.min(0.44, 0.118 * lengthRatio);
        double width = Math.PI * partial * 0.012 * lengthRatio;
        return Math.sin(Math.PI * partial * position) / Math.sin(Math.PI * position)
                * Math.sin(width) / width;
    }
}
