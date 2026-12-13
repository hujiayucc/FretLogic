package com.hujiayucc.fretlogic.core.audio.playback;

import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset;

/** An instrument owns its string and effect history, even after it stops receiving attacks. */
final class ScoreInstrumentBus {
    final ScoreSynth synth;
    private final int rampFrames;
    private final int quietFrames;
    private final double ensembleTrim;
    private int remaining, quiet;
    private double gain, target, step;
    private boolean running;

    ScoreInstrumentBus(ScoreSynth synth, SoundBankPreset bank, int rate) {
        this.synth = synth;
        rampFrames = rate / 50;
        quietFrames = rate / 4;
        // The driven and bass presets sustain more energy at equal picking velocity.
        ensembleTrim = switch (bank) {
            case ELECTRIC_OVERDRIVE -> 0.70;
            case NYLON_CLASSICAL, FINGERSTYLE_BASS -> 0.88;
            case ACOUSTIC_STEEL, ELECTRIC_CLEAN -> 1.0;
        };
    }

    void attack(int layers) {
        double level = layers == 1 ? 1.0 : ensembleTrim / Math.sqrt(layers);
        if (!running) {
            gain = target = level;
            remaining = 0;
        } else if (target != level) {
            target = level;
            remaining = rampFrames;
            step = (target - gain) / remaining;
        }
        running = true;
        quiet = 0;
    }

    void addFrame(double[] mix) {
        if (!running) return;
        double[] frame = synth.renderFrame();
        if (remaining > 0) gain = --remaining == 0 ? target : gain + step;
        mix[0] += frame[0] * gain;
        mix[1] += frame[1] * gain;
        // A single zero crossing or a delayed strum must never suspend a bus.
        if (Math.max(Math.abs(frame[0]), Math.abs(frame[1])) < 1e-7) {
            if (++quiet >= quietFrames) {
                running = synth.hasVoices();
                quiet = 0;
            }
        } else {
            quiet = 0;
        }
    }
}
