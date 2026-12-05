package com.hujiayucc.fretlogic.core.audio.engine;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** A single, unlooped string recording, with its own read head and pick envelope per voice. */
public final class AcousticStringSample {
    private static final class Zone {
        final int sourceRate;
        final int root;
        final int tuningCents;
        final short[] pcm;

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

        public void preload(int rate) { zones(rate); }
    }

    private short[] pcm;
    private double position, step, rootMidi, sourcePerFrame;
    private double gain, envelope, decay, filtered, filterWeight;
    private double attack, attackStep;
    private boolean cubic;

    public boolean isActive() { return pcm != null; }

    public void start(Bank bank, double midi, int rate, double velocity, double brightnessOffset,
                      double pickOffset, boolean legato, boolean muted) {
        Zone[] zones = bank.zones(rate);
        Zone best = zones[0];
        for (Zone z : zones) {
            if (Math.abs(z.root - midi) < Math.abs(best.root - midi)) best = z;
        }
        pcm = best.pcm;
        rootMidi = best.root - best.tuningCents / 100.0;
        sourcePerFrame = (double) best.sourceRate / rate;
        cubic = rate >= 96000;
        setPitch(midi);
        position = legato ? best.sourceRate * 0.030 : 0.0;
        filtered = 0.0;
        attack = 0.0;
        attackStep = 1.0 / (rate * (legato ? 0.008 : 0.001));
        gain = velocity * (legato ? 0.78 : 1.0) / 32768.0;
        envelope = 1.0;
        decay = muted ? Math.exp(-1.0 / (rate * 0.050)) : 1.0;
        // The recording already contains the bridge and body response. Softer contact rolls
        // off the pick transient; moving towards the bridge restores upper harmonics.
        double cutoff = (muted ? 1800 : 4300 + 3300 * velocity) *
                        Math.pow(2.0, 1.7 * brightnessOffset - 8.0 * pickOffset);
        filterWeight = 1.0 - Math.exp(-2.0 * Math.PI * Math.max(600.0, Math.min(rate * 0.43, cutoff)) / rate);
    }

    public void setPitch(double midi) {
        step = sourcePerFrame * Math.pow(2.0, (midi - rootMidi) / 12.0);
    }

    public double next(double damping) {
        if (pcm == null) return 0.0;
        int i = (int) position;
        if (i >= pcm.length - 1 || envelope < 0.00003) {
            pcm = null;
            return 0.0;
        }
        double t = position - i;
        double a = pcm[i], b = pcm[i + 1];
        double value = a + (b - a) * t;
        if (cubic) {
            // Cubic Hermite interpolation preserves more of the recorded attack when repitched.
            double m0 = 0.5 * (b - pcm[Math.max(0, i - 1)]);
            double m1 = 0.5 * (pcm[Math.min(pcm.length - 1, i + 2)] - a);
            double delta = b - a;
            value = a + t * (m0 + t * (3.0 * delta - 2.0 * m0 - m1 + t * (m0 + m1 - 2.0 * delta)));
        }
        position += step;
        filtered += (value - filtered) * filterWeight;
        double out = filtered * gain * envelope * attack;
        envelope *= decay * damping;
        attack = Math.min(1.0, attack + attackStep);
        return out;
    }
}
