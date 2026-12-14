package com.hujiayucc.fretlogic.core.audio.playback;

import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset;

/** Shared score output clock. Add the click, remove DC and quantize once after summing all buses. */
final class ScoreMixer {
    private final int sampleRate;
    private final ScoreInstrumentBus[] buses = new ScoreInstrumentBus[SoundBankPreset.values().length];
    private final OutputStage left, right;
    private final double[] stereo = new double[2];

    ScoreMixer(int sampleRate) {
        this.sampleRate = sampleRate;
        left = new OutputStage(sampleRate);
        right = new OutputStage(sampleRate);
    }

    void prepare(SoundBankPreset bank, ScoreSynth synth) {
        buses[bank.ordinal()] = new ScoreInstrumentBus(synth, bank, sampleRate);
    }

    ScoreSynth attack(SoundBankPreset bank, int layers) {
        ScoreInstrumentBus bus = buses[bank.ordinal()];
        bus.attack(layers);
        return bus.synth;
    }

    ScoreSynth instrument(SoundBankPreset bank) {
        ScoreInstrumentBus bus = buses[bank.ordinal()];
        return bus == null ? null : bus.synth;
    }

    double peakBeforePcm() { return Math.max(left.peak(), right.peak()); }
    int nonFiniteSamples() { return left.nonFinite() + right.nonFinite(); }

    void render(short[] pcm, int offset, int frames, int tailFrame, boolean metronome, int clickAge, boolean accent) {
        render(pcm, null, offset, frames, tailFrame, metronome, clickAge, accent);
    }

    void render(short[] pcm, double[] mix, int offset, int frames, int tailFrame, boolean metronome, int clickAge, boolean accent) {
        for (int i = 0; i < frames; i++) {
            stereo[0] = stereo[1] = 0;
            for (ScoreInstrumentBus bus : buses) if (bus != null) bus.addFrame(stereo);
            double gain = 0.88;
            if (tailFrame >= 0) gain *= (sampleRate - 1.0 - tailFrame - i) / sampleRate;
            double click = 0;
            if (metronome && clickAge + i < sampleRate / 25) {
                double t = (clickAge + i) / (double) sampleRate;
                click = 0.23 * Math.sin(2 * Math.PI * (accent ? 1000 : 700) * t) * Math.exp(-145 * t);
            }
            double l = left.process(stereo[0] * 1.19 * gain + click);
            double r = right.process(stereo[1] * 1.19 * gain + click);
            if (tailFrame >= 0) {
                double fade = Math.min(1.0, (sampleRate - 1 - tailFrame - i) / (double) (sampleRate / 250));
                l *= fade;
                r *= fade;
            }
            int pos = 2 * (offset + i);
            if (mix != null) {
                mix[pos] = l;
                mix[pos + 1] = r;
            } else {
                pcm[pos] = (short) Math.round(l * 32767.0);
                pcm[pos + 1] = (short) Math.round(r * 32767.0);
            }
        }
    }
}
