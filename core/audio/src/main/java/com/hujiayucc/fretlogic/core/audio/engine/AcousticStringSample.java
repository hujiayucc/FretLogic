package com.hujiayucc.fretlogic.core.audio.engine;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** A string recording with a phase-aligned, decaying sustain region and a per-voice read head. */
public final class AcousticStringSample {
    private static final class Zone {
        final int sourceRate;
        final int root;
        final int tuningCents;
        final short[] pcm;
        final double period, mean;

        Zone(DataInputStream in, int sourceRate) throws IOException {
            this.sourceRate = sourceRate;
            root = in.readUnsignedByte();
            tuningCents = in.readByte();
            int length = in.readInt();
            if (length < 2 || length > 10 * sourceRate) throw new IOException("Invalid guitar sample length");
            byte[] bytes = new byte[2 * length];
            in.readFully(bytes);
            pcm = new short[length];
            ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).asShortBuffer().get(pcm);
            period = sourceRate / (440 * Math.pow(2, (root - tuningCents / 100.0 - 69) / 12.0));
            stabilizeFundamental();
            int end = (int) (length * 0.61);
            int first = Math.max(0, end - (int) Math.round(8 * period));
            double sum = 0;
            for (int i = first; i < end; i++) sum += pcm[i];
            mean = sum / Math.max(1, end - first);
        }

        // Some wound-string samples have two competing low modes. If the fundamental collapses
        // and reverses phase, reinforce the original mode without retuning its upper partials.
        private void stabilizeFundamental() {
            if (root > 50 || pcm.length < sourceRate) return;
            double w = 2 * Math.PI / period;
            int count = (int) Math.round(10 * period);
            if (count < 2 || count / 2 > (int) (.15 * sourceRate)) return;
            double initial = 0, phase = 0;
            for (int pass = 0; pass < 2; pass++) {
                int center = (int) (sourceRate * (pass == 0 ? .15 : .50));
                double re = 0, im = 0;
                for (int i = 0; i < count; i++) {
                    int index = center - count / 2 + i;
                    double x = pcm[index] * (1 - Math.cos(2 * Math.PI * i / count));
                    re += x * Math.cos(w * index);
                    im -= x * Math.sin(w * index);
                }
                double amplitude = 2 * Math.hypot(re, im) / count;
                if (pass == 0) {
                    initial = amplitude;
                    phase = Math.atan2(im, re);
                } else if (amplitude >= .3 * initial || Math.cos(Math.atan2(im, re) - phase) > 0.25) {
                    return;
                }
            }
            double decay = Math.exp(-1.0 / (sourceRate * 1.2));
            double gain = initial * 0.92;
            for (int i = 0; i < pcm.length; i++) {
                double rise = Math.min(1, i / (.18 * sourceRate));
                double added = gain * Math.cos(w * i + phase) * rise * rise * (3 - 2 * rise);
                pcm[i] = (short) Math.round((pcm[i] + added) / (1.0 + initial / 32768));
                gain *= decay;
            }
        }
    }

    private static Zone[] load(String name, int sourceRate) {
        String path = "/fretlogic/instruments/" + name + ".pcm";
        InputStream stream = AcousticStringSample.class.getResourceAsStream(path);
        if (stream == null) throw new IllegalStateException("Missing guitar recordings: " + name);
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(stream))) {
            int count = in.readInt();
            if (count != 9) throw new IOException("Invalid guitar sample bank");
            Zone[] bank = new Zone[count];
            for (int i = 0; i < count; i++) bank[i] = new Zone(in, sourceRate);
            return bank;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read guitar recordings: " + name, e);
        }
    }

    public enum Bank {
        STEEL("steel"), NYLON("nylon"), BASS("bass");

        private final String file;
        private Zone[] standard, original;

        Bank(String file) { this.file = file; }

        private synchronized Zone[] zones(int rate) {
            if (rate >= 96000 && this != BASS) {
                if (original == null) original = load(file + "-44100", 44100);
                return original;
            }
            if (standard == null) standard = load(file, 22050);
            return standard;
        }

        public void preload(int rate) {
            zones(rate);
            SampleInterpolator.kernel(1.0);
        }
    }

    private Zone zone;
    private double position, step, rootMidi, sourcePerFrame, pitch;
    private double gain, envelope, decay, filtered, finger, filterWeight, cutoff;
    private boolean softContact;
    private double attack, attackStep, attackSeconds;
    private double loopEnd, loopLength, overlap, tailDecay, tailSeconds;
    private boolean looping, muted;
    private float[] kernel;

    public boolean isActive() { return zone != null; }

    public void start(Bank bank, double midi, int rate, double velocity, double brightnessOffset,
                      double pickOffset, boolean legato, boolean muted) {
        Zone[] zones = bank.zones(rate);
        zone = zones[0];
        for (Zone z : zones) {
            if (Math.abs(z.root - midi) < Math.abs(zone.root - midi)) zone = z;
        }
        // Fine tuning of the lowest wound strings, in cents relative to the bank metadata.
        double correction = bank == Bank.STEEL && zone.root == 40 ? 2.0 :
                bank == Bank.BASS && zone.root == 39 ? 2.5 : 0.0;
        rootMidi = zone.root - (zone.tuningCents + correction) / 100.0;
        pitch = midi;
        this.muted = muted;
        position = legato ? zone.sourceRate * 0.030 : 0.0;
        looping = false;
        loopEnd = zone.pcm.length * 0.61;
        loopLength = 8 * zone.period;
        overlap = 3 * zone.period;
        // The read head continues to follow bends in the tail. Its decay runs on the output clock.
        tailSeconds = (bank == Bank.NYLON ? 0.39 : bank == Bank.BASS ? 0.65 : 0.53)
                * Math.pow(2, (60 - midi) / 56);
        filtered = finger = 0;
        softContact = bank == Bank.NYLON && zone.root >= 69;
        attack = 0;
        attackSeconds = legato ? .008 : bank == Bank.NYLON ? .004 : bank == Bank.BASS ? .0045 : .0015;
        gain = velocity * (legato ? 0.78 : 1.0) / 32768.0;
        envelope = 1.0;
        double contact = softContact ? 1100 : bank == Bank.NYLON ? 2800 : bank == Bank.BASS ? 3450 : 7600;
        cutoff = (muted ? 1450 : contact * (0.58 + 0.48 * velocity))
                * Math.pow(2.0, 1.7 * brightnessOffset - 8.0 * pickOffset);
        changeRate(rate);
    }

    public void changeRate(int rate) {
        if (zone == null) return;
        sourcePerFrame = (double) zone.sourceRate / rate;
        setPitch(pitch);
        attackStep = 1.0 / (rate * attackSeconds);
        decay = muted ? Math.exp(-1.0 / (rate * 0.050)) : 1;
        tailDecay = Math.exp(-1.0 / (rate * tailSeconds));
        filterWeight = 1.0 - Math.exp(-2 * Math.PI * Math.max(600, Math.min(rate * .43, cutoff)) / rate);
    }

    public void setPitch(double midi) {
        pitch = midi;
        step = sourcePerFrame * Math.pow(2.0, (midi - rootMidi) / 12.0);
        kernel = SampleInterpolator.kernel(step);
    }

    public double next(double damping) {
        if (zone == null) return 0;
        if (envelope < 0.00003 || position >= zone.pcm.length - 1) {
            zone = null;
            return 0;
        }
        double value = SampleInterpolator.read(zone.pcm, position, kernel);
        if (!muted && loopEnd > loopLength + overlap && position >= loopEnd - overlap) {
            double f = (position - loopEnd + overlap) / overlap;
            double mix = f * f * (3 - 2 * f);
            double next = SampleInterpolator.read(zone.pcm, position - loopLength, kernel);
            value += mix * (next - value);
        }
        position += step;
        if (!muted && loopEnd > loopLength + overlap && position >= loopEnd) {
            position -= loopLength;
            looping = true;
        }
        filtered += (value - zone.mean - filtered) * filterWeight;
        if (softContact) finger += (filtered - finger) * filterWeight;
        double out = (softContact ? finger : filtered) * gain * envelope * attack;
        envelope *= (looping ? tailDecay : decay) * damping;
        attack = Math.min(1.0, attack + attackStep);
        return out;
    }
}
