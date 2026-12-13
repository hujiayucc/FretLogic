package com.hujiayucc.fretlogic.core.audio.playback;

import com.hujiayucc.fretlogic.core.audio.engine.AcousticStringSample;

/**
 * Recorded acoustic strings with modelled articulations, body coupling and stereo rendering
 * adapted from guitar-tab-to-audio.
 * Delays follow the output sample clock. Audio-thread scratch buffers live for the duration of the score.
 */
final class ScoreSynth {
    private static final int REFERENCE_RATE = 48000;
    private final int sampleRate;
    private final double dt;
    private final int releaseFrames;
    private final int pitchUpdateFrames;
    private final double pickNoiseAlpha;
    private final double transientDecay;

    private int framesAtRate(int referenceFrames) {
        return (int) Math.round(referenceFrames * (double) sampleRate / REFERENCE_RATE);
    }
    private static final double PI = Math.PI;
    private static final int[] OPEN_STRING_MIDI = {0, 64, 59, 55, 50, 45, 40};
    enum Instrument {
        STEEL_ACOUSTIC(AcousticStringSample.Bank.STEEL), NYLON_CLASSICAL(AcousticStringSample.Bank.NYLON),
        ELECTRIC_CLEAN(null), ELECTRIC_OVERDRIVE(null), FINGERSTYLE_BASS(AcousticStringSample.Bank.BASS);

        final AcousticStringSample.Bank recordings;
        Instrument(AcousticStringSample.Bank recordings) { this.recordings = recordings; }
    }
    private enum Mic { BALANCED, CLOSE, ROOM }
    enum Art {
        REST, PICK, TIE, PALM_MUTE, DEAD_NOTE, CHUCK_MUTE, STACCATO,
        HAMMER, PULL, TAP, SLIDE, SHIFT_SLIDE, SLIDE_IN,
        SLIDE_OUT, BEND_QUARTER, BEND_HALF_UP, BEND_UP, BEND_1_5_UP, BEND_UP_REL,
        PREBEND, PREBEND_REL, BEND_HOLD_UP, VIBRATO, VIBRATO_WIDE, VIB_BEND_TAIL, TREMOLO, TRILL,
        CHORD, ARP_ROLL, ARP_DOWN, RASGUEADO, HARMONIC, ARTIFICIAL_HARM, PINCH_HARM,
        TAPPED_HARM, PERC_KICK, PERC_SLAP, PERC_TAP, SLAP_STRUM, GRACE_NOTE,
        LET_RING, FRET_NOISE, PICK_SCRAPE, SLAP_HARMONIC
    }

    private static double frequency(double midi) { return 440.0 * Math.pow(2.0, (midi - 69.0) / 12.0); }

    // Multi-tap Early Reflections & Body/Cabinet IR Approximation
    private final class BodyEarlyReflections {
        final int[] tapsL = {89, 173, 311, 487, 677, 919};
        final int[] tapsR = {103, 199, 337, 521, 709, 967};
        static final double[] gains = {0.34, -0.26, 0.21, -0.16, 0.12, 0.09};
        final int bufferMask = Integer.highestOneBit(framesAtRate(967)) * 2 - 1;
        final double[] bufL = new double[bufferMask + 1], bufR = new double[bufferMask + 1];
        int idx = 0;
        double mix = 0.14;

        void init(Mic mic) {
            for (int i = 0; i < tapsL.length; i++) {
                tapsL[i] = framesAtRate(tapsL[i]);
                tapsR[i] = framesAtRate(tapsR[i]);
            }
            if (mic == Mic.CLOSE) mix = 0.06;
            else if (mic == Mic.ROOM) mix = 0.24;
            else mix = 0.13;
        }

        void process(double inL, double inR, double[] stereo) {
            bufL[idx] = inL;
            bufR[idx] = inR;
            // 6 short body/room early reflection taps (~1.8ms to ~19ms)
            double erL = 0.0, erR = 0.0;
            for (int i = 0; i < 6; ++i) {
                erL += bufL[(idx - tapsL[i]) & bufferMask] * gains[i];
                erR += bufR[(idx - tapsR[i]) & bufferMask] * gains[i];
            }
            idx = (idx + 1) & bufferMask;
            stereo[0] = inL + erL * mix;
            stereo[1] = inR + erR * mix;
        }
    }

    // Sympathetic Open-String Resonance Bank (simulates subtle acoustic coupling between strings)
    private final class SympatheticResonator {
        double[] re = new double[6], im = new double[6];
        double[] cosW = new double[6], sinW = new double[6], decay = new double[6];
        double amount = 0.022;
        final double coupling = 0.0025 * REFERENCE_RATE / sampleRate;

        void init(final int[] tuningMidi, int capo, Instrument inst) {
            amount = (inst == Instrument.STEEL_ACOUSTIC) ? 0.024 :
                     (inst == Instrument.NYLON_CLASSICAL) ? 0.018 : 0.010;
            for (int s = 1; s <= 6; ++s) {
                double f = frequency((double)(tuningMidi[s] + capo));
                double w = 2.0 * PI * f * dt;
                cosW[s - 1] = Math.cos(w);
                sinW[s - 1] = Math.sin(w);
                decay[s - 1] = Math.exp(-dt / 1.45);
                re[s - 1] = 0.0;
                im[s - 1] = 0.0;
            }
        }

        double process(double excite) {
            double sum = 0.0;
            for (int i = 0; i < 6; ++i) {
                double r = re[i] + excite * coupling;
                double m = im[i];
                double nr = (r * cosW[i] - m * sinW[i]) * decay[i];
                double ni = (r * sinW[i] + m * cosW[i]) * decay[i];
                re[i] = nr;
                im[i] = ni;
                sum += ni;
            }
            return sum * amount;
        }
    }

    // Instrument Body / Amp-Cab Tone Shaper
    private final class GuitarToneChain {
        Instrument inst = Instrument.STEEL_ACOUSTIC;
        OverdriveAmp overdrive;
        Biquad f1 = new Biquad(sampleRate), f2 = new Biquad(sampleRate), f3 = new Biquad(sampleRate), f4 = new Biquad(sampleRate),
            f5 = new Biquad(sampleRate), f6 = new Biquad(sampleRate), f7 = new Biquad(sampleRate);


        void init(Instrument type) {
            inst = type;
            if (type == Instrument.FINGERSTYLE_BASS) {
                f1.setHighPass(28.0, 0.707);
                f2.setPeaking(115.0, 0.8, 1.5);
                f7.setLowPass(3300.0, 0.707);
                return;
            }
            if (type.recordings != null) {
                // The recordings already carry body resonances. Broad, low-Q reinforcement
                // keeps the bass and lower mids present without another narrow ringing mode.
                f1.setHighPass(52.0, 0.707);
                f2.setPeaking(type == Instrument.STEEL_ACOUSTIC ? 193.0 : 216.0, 0.9, 3.6);
                f6.setPeaking(3600.0, 0.85, -4.0);
                f7.setLowPass(type == Instrument.STEEL_ACOUSTIC ? 2180.0 : 2350.0, 0.707);
                return;
            }
            if (type == Instrument.ELECTRIC_CLEAN) {
                f1.setHighPass(75.0, 0.707);
                f2.setPeaking(140.0, 1.8, 2.5);   // Combo cab warmth
                f3.setPeaking(480.0, 2.2, -1.8);  // Fender-style mid scoop
                f4.setPeaking(1250.0, 2.0, 1.5);
                f5.setPeaking(2850.0, 2.2, 4.2);  // Single-coil sparkle
                f6.setPeaking(4600.0, 2.0, 1.8);
                f7.setLowPass(7800.0, 0.85);      // Guitar speaker rolloff
            } else if (type == Instrument.ELECTRIC_OVERDRIVE) {
                overdrive = new OverdriveAmp(sampleRate);
            }
        }

        double process(double x) {
            if (overdrive != null) return overdrive.process(x);
            if (inst.recordings != null) return f7.process(f6.process(f2.process(f1.process(x))));
            return f7.process(f6.process(f5.process(f4.process(f3.process(f2.process(f1.process(x)))))));
        }
    }

    // Single voice for Acoustic Guitar Body Percussion & Chucking
    private final class BodyPercVoice {
        boolean active = false;
        Art type = Art.PERC_KICK;
        double ageSec = 0.0;
        double velocity = 1.0;
        int rng = 987654321;

        double randBipolar() {
            rng = rng * 1664525 + 1013904223;
            return rng / 2147483648.0;
        }

        void trigger(Art art, double vel, int seed) {
            type = art;
            ageSec = 0.0;
            velocity = Math.max(0.05, Math.min(1.5, vel));
            rng = seed;
            active = true;
        }

        double renderSample() {
            if (!active) return 0.0;
            double t = ageSec;
            ageSec += dt;

            if (t > 0.35) {
                active = false;
                return 0.0;
            }

            double out = 0.0;
            double noise = randBipolar();

            if (type == Art.PERC_KICK) {
                double fInst = 82.0 + 55.0 * Math.exp(-t / 0.018);
                double thump = Math.sin(2.0 * PI * fInst * t) * Math.exp(-t / 0.065);
                double sub = Math.sin(2.0 * PI * 96.0 * t) * Math.exp(-t / 0.085) * 0.6;
                double knock = noise * Math.exp(-t / 0.008) * 0.25;
                out = (thump * 0.85 + sub + knock) * 0.72;
            } else if (type == Art.PERC_SLAP || type == Art.SLAP_STRUM) {
                double clack = noise * (0.65 * Math.exp(-t / 0.014) + 0.35 * Math.exp(-t / 0.035));
                double metalRing = (Math.sin(2.0 * PI * 1850.0 * t) + 0.6 * Math.sin(2.0 * PI * 3120.0 * t)) * Math.exp(-t / 0.016);
                double bodyHit = Math.sin(2.0 * PI * 165.0 * t) * Math.exp(-t / 0.028) * 0.45;
                out = (clack * 0.55 + metalRing * 0.28 + bodyHit) * 0.65;
            } else if (type == Art.PERC_TAP) {
                double woodMode1 = Math.sin(2.0 * PI * 245.0 * t) * Math.exp(-t / 0.025);
                double woodMode2 = Math.sin(2.0 * PI * 680.0 * t) * Math.exp(-t / 0.014);
                double click = noise * Math.exp(-t / 0.007) * 0.75;
                out = (woodMode1 * 0.45 + woodMode2 * 0.35 + click) * 0.62;
            } else if (type == Art.CHUCK_MUTE) {
                double env = (t < 0.004) ? (t / 0.004) : Math.exp(-(t - 0.004) / 0.015);
                double comb = Math.sin(2.0 * PI * 1450.0 * t) * 0.3 + Math.sin(2.0 * PI * 2650.0 * t) * 0.25;
                out = (noise * 0.75 + comb * noise) * env * 0.68;
            } else if (type == Art.SLAP_HARMONIC) {
                double click = noise * Math.exp(-t / 0.009) * 0.55;
                double fretPing = Math.sin(2.0 * PI * 2400.0 * t) * Math.exp(-t / 0.012) * 0.35;
                out = (click + fretPing) * 0.48;
            }

            return out * velocity;
        }
    }

    // 4-Voice Polyphonic Acoustic Guitar Body Percussion Pool
    private final class BodyPercussion {
        static final int MAX_VOICES = 4;
        BodyPercVoice[] voices = {new BodyPercVoice(), new BodyPercVoice(), new BodyPercVoice(), new BodyPercVoice()};
        int nextVoice = 0;
        int seedCounter = 1;

        void trigger(Art art, double velocity) {
            int slot = nextVoice;
            for (int i = 0; i < MAX_VOICES; ++i) {
                if (!voices[i].active) {
                    slot = i;
                    break;
                }
            }
            nextVoice = (slot + 1) % MAX_VOICES;
            voices[slot].trigger(art, velocity, 987654321 + -1640531535 * (seedCounter++));
        }

        double renderSample() {
            double sum = 0.0;
            for (int i = 0; i < MAX_VOICES; ++i) {
                if (voices[i].active) sum += voices[i].renderSample();
            }
            return sum;
        }
    }

    private final class StereoReverb {
        static final double[] fb = {0.74, 0.72, 0.70, 0.68};
        double[][] combL = new double[4][], combR = new double[4][];
        int[] combIdxL = new int[4], combIdxR = new int[4];
        double[] combLpL = new double[4], combLpR = new double[4];
        double[][] allpassL = new double[2][], allpassR = new double[2][];
        int[] apIdxL = new int[2], apIdxR = new int[2];
        final double damp = Math.pow(0.37, (double) REFERENCE_RATE / sampleRate);
        double dryGain = 0.84;
        double wetGain = 0.23;

        void init(Mic mic) {
            final int[] cTimes = {1553, 1733, 1949, 2137};
            for (int i = 0; i < 4; ++i) {
                combL[i] = new double[framesAtRate(cTimes[i])];
                combR[i] = new double[framesAtRate(cTimes[i] + 29)];
            }
            final int[] aTimes = {241, 557};
            for (int i = 0; i < 2; ++i) {
                allpassL[i] = new double[framesAtRate(aTimes[i])];
                allpassR[i] = new double[framesAtRate(aTimes[i] + 17)];
            }
            if (mic == Mic.CLOSE) {
                dryGain = 0.90; wetGain = 0.13;
            } else if (mic == Mic.ROOM) {
                dryGain = 0.74; wetGain = 0.34;
            } else {
                dryGain = 0.84; wetGain = 0.23;
            }
        }

        void process(double inL, double inR, double[] stereo) {
            double wetL = 0.0, wetR = 0.0;

            for (int i = 0; i < 4; ++i) {
                double dL = combL[i][combIdxL[i]];
                combLpL[i] = dL * (1.0 - damp) + combLpL[i] * damp;
                combL[i][combIdxL[i]] = inL + combLpL[i] * fb[i];
                if (++combIdxL[i] >= combL[i].length) combIdxL[i] = 0;
                wetL += dL;

                double dR = combR[i][combIdxR[i]];
                combLpR[i] = dR * (1.0 - damp) + combLpR[i] * damp;
                combR[i][combIdxR[i]] = inR + combLpR[i] * fb[i];
                if (++combIdxR[i] >= combR[i].length) combIdxR[i] = 0;
                wetR += dR;
            }
            wetL *= 0.25;
            wetR *= 0.25;

            for (int i = 0; i < 2; ++i) {
                double bufL = allpassL[i][apIdxL[i]];
                double vL = wetL + bufL * 0.5;
                allpassL[i][apIdxL[i]] = vL;
                wetL = bufL - vL * 0.5;
                if (++apIdxL[i] >= allpassL[i].length) apIdxL[i] = 0;

                double bufR = allpassR[i][apIdxR[i]];
                double vR = wetR + bufR * 0.5;
                allpassR[i][apIdxR[i]] = vR;
                wetR = bufR - vR * 0.5;
                if (++apIdxR[i] >= allpassR[i].length) apIdxR[i] = 0;
            }

            stereo[0] = inL * dryGain + wetL * wetGain;
            stereo[1] = inR * dryGain + wetR * wetGain;
        }
    }

    private final class GuitarString {
        static final int MAX_PARTIALS = 26;
        int stringIdx = 1;
        int openMidiBase = 64;
        int capoSemitones = 0;
        Instrument instType = Instrument.STEEL_ACOUSTIC;
        boolean active = false;
        boolean pitchModulated;
        final AcousticStringSample recording = new AcousticStringSample();
        boolean recorded;
        boolean letRing = false;
        int currentFret = -1;
        double currentMidi = 60.0;
        double targetMidi = 60.0;
        double slideStartMidi = 60.0;
        double slideEndMidi = 60.0;
        double trillAltMidi = 62.0;
        double ageSec = 0.0;
        double noteDurSec = 1.0;
        double delayStartSec = 0.0;
        double dampRate = 1.0;
        double nextRetriggerSec = 1e9;
        double currentVelocity = 1.0;
        double brightnessOffset;
        double pickPositionOffset;
        Art currentArt = Art.PICK;

        double[] partialRatio = new double[MAX_PARTIALS];
        int pitchCountdown;
        double lastDamping = -1.0;
        double extraDamp;
        double pickNoise;
        double[] amp = new double[MAX_PARTIALS];
        double[] initAmp = new double[MAX_PARTIALS];

        int numActivePartials = 0;
        double[] re = new double[MAX_PARTIALS];
        double[] im = new double[MAX_PARTIALS];
        double[] cosDphi = new double[MAX_PARTIALS];
        double[] sinDphi = new double[MAX_PARTIALS];
        double[] decayStep = new double[MAX_PARTIALS];

        double transientEnv = 0.0;
        double transientFreq = 1200.0;
        int rng = 123456789;

        void init(int idx, int capo, int customOpenMidi, Instrument inst) {
            stringIdx = idx;
            capoSemitones = capo;
            instType = inst;
            openMidiBase = (customOpenMidi > 0) ? customOpenMidi : OPEN_STRING_MIDI[Math.max(1, Math.min(6, idx))];
            rng = 13579 * (idx + 1);
        }

        boolean canAutoDamp() {
            return !letRing;
        }

        double randBipolar() {
            rng = rng * 1664525 + 1013904223;
            return rng / 2147483648.0;
        }

        void trigger(int fret, double durSec, Art art, int auxFret,
                     double rollDelaySec, double velocity) {
            if (fret < 0 && art != Art.DEAD_NOTE && art != Art.FRET_NOISE && art != Art.PICK_SCRAPE) return;
            recorded = false;
            currentFret = fret;
            currentArt = art;
            noteDurSec = Math.max(0.01, durSec);
            delayStartSec = Math.max(0.0, rollDelaySec);
            ageSec = 0.0;
            pickNoise = 0.0;
            pitchCountdown = 0;
            lastDamping = -1.0;
            dampRate = 1.0;
            nextRetriggerSec = 1e9;
            currentVelocity = Math.max(0.05, Math.min(1.5, velocity));

            boolean harmonic = (art == Art.HARMONIC || art == Art.ARTIFICIAL_HARM || art == Art.PINCH_HARM ||
                             art == Art.TAPPED_HARM || art == Art.SLAP_HARMONIC);
            letRing = (art == Art.LET_RING || harmonic);

            if (art == Art.FRET_NOISE || art == Art.PICK_SCRAPE) {
                numActivePartials = 0;
                for (int k = 0; k < MAX_PARTIALS; ++k) {
                    amp[k] = 0.0; re[k] = 0.0; im[k] = 0.0;
                }
                pitchModulated = false;
                transientEnv = 0.0;
                active = true;
                return;
            }

            double openMidi = (double)(openMidiBase + capoSemitones);
            double baseMidi = openMidi + Math.max(0, fret);

            if (art == Art.PREBEND) baseMidi += 2.0;
            if (art == Art.HARMONIC) {
                if (fret == 12) baseMidi = openMidi + 12.0;
                else if (fret == 7 || fret == 19) baseMidi = openMidi + 19.01955;
                else if (fret == 5) baseMidi = openMidi + 24.0;
                else if (fret == 4 || fret == 9) baseMidi = openMidi + 27.86314;
            } else if (art == Art.ARTIFICIAL_HARM || art == Art.PINCH_HARM || art == Art.TAPPED_HARM || art == Art.SLAP_HARMONIC) {
                int nodeOffset = (auxFret > fret) ? (auxFret - fret) : 12;
                if (nodeOffset == 7 || nodeOffset == 19) baseMidi = openMidi + fret + 19.01955;
                else if (nodeOffset == 5 || nodeOffset == 24) baseMidi = openMidi + fret + 24.0;
                else if (nodeOffset == 4 || nodeOffset == 9) baseMidi = openMidi + fret + 27.86314;
                else baseMidi = openMidi + fret + 12.0;
            }

            if (art == Art.SLIDE_IN) {
                int sf = (auxFret >= 0) ? auxFret : Math.max(0, fret - 2);
                slideStartMidi = openMidi + sf;
                slideEndMidi = baseMidi;
                currentMidi = slideStartMidi;
            } else if (art == Art.GRACE_NOTE) {
                int gf = (auxFret >= 0) ? auxFret : Math.max(0, fret - 2);
                slideStartMidi = openMidi + gf;
                slideEndMidi = baseMidi;
                currentMidi = slideStartMidi;
            } else if (art == Art.SLIDE || art == Art.SHIFT_SLIDE) {
                slideStartMidi = (auxFret >= 0) ? (openMidi + auxFret) : currentMidi;
                slideEndMidi = baseMidi;
                currentMidi = slideStartMidi;
            } else if (art == Art.SLIDE_OUT) {
                slideStartMidi = baseMidi;
                int endF = (auxFret >= 0) ? auxFret : Math.max(0, fret - 4);
                slideEndMidi = openMidi + endF;
                currentMidi = baseMidi;
            } else if (art == Art.TRILL) {
                int altF = (auxFret >= 0) ? auxFret : (fret + 2);
                trillAltMidi = openMidi + altF;
                currentMidi = baseMidi;
            } else {
                currentMidi = baseMidi;
                slideStartMidi = baseMidi;
                slideEndMidi = baseMidi;
            }
            targetMidi = baseMidi;

            if (art == Art.TREMOLO) nextRetriggerSec = 0.075;

            pitchModulated = (art == Art.SLIDE || art == Art.SHIFT_SLIDE ||
                                       art == Art.SLIDE_IN || art == Art.SLIDE_OUT ||
                                       art == Art.GRACE_NOTE ||
                                       art == Art.BEND_QUARTER || art == Art.BEND_HALF_UP ||
                                       art == Art.BEND_UP || art == Art.BEND_1_5_UP ||
                                       art == Art.BEND_UP_REL || art == Art.PREBEND_REL ||
                                       art == Art.BEND_HOLD_UP || art == Art.VIBRATO || art == Art.VIBRATO_WIDE ||
                                       art == Art.VIB_BEND_TAIL || art == Art.TREMOLO ||
                                       art == Art.TRILL || art == Art.STACCATO);

            if (instType.recordings != null && !harmonic && art != Art.DEAD_NOTE && art != Art.TREMOLO && art != Art.TAP) {
                boolean legato = art == Art.HAMMER || art == Art.PULL || art == Art.SLIDE || art == Art.SHIFT_SLIDE;
                recording.start(instType.recordings, baseMidi, sampleRate, currentVelocity,
                                brightnessOffset, pickPositionOffset, legato, art == Art.PALM_MUTE);
                recorded = true;
                active = true;
                numActivePartials = 0;
                return;
            }

            boolean isWound = (stringIdx >= 4);
            double beta = (instType == Instrument.NYLON_CLASSICAL) ? 0.21 : (isWound ? 0.162 : 0.144);
            beta += pickPositionOffset;
            double sustainMult = 1.0;
            if (instType == Instrument.NYLON_CLASSICAL) sustainMult = 0.85;
            else if (instType == Instrument.ELECTRIC_CLEAN) sustainMult = 1.45;
            else if (instType == Instrument.ELECTRIC_OVERDRIVE) sustainMult = 2.10;

            double baseSustain = (harmonic ? 3.6 : (isWound ? 2.55 : 2.05)) * sustainMult;
            if (art == Art.LET_RING) baseSustain *= 1.35;
            if (!harmonic) baseSustain *= Math.pow(0.98, (double)Math.max(0, fret));

            if (art == Art.PALM_MUTE) baseSustain *= 0.26;
            else if (art == Art.DEAD_NOTE) baseSustain = 0.032;

            boolean isLegato = (art == Art.HAMMER || art == Art.PULL || art == Art.SLIDE);

            double baseSlope = (instType == Instrument.NYLON_CLASSICAL) ? 1.58 :
                                (instType == Instrument.ELECTRIC_CLEAN) ? 1.12 :
                                (instType == Instrument.ELECTRIC_OVERDRIVE) ? 1.05 :
                                (isWound ? 1.30 : 1.20);
            double brightExp = baseSlope - 0.18 * (currentVelocity - 1.0) - brightnessOffset;
            brightExp = Math.max(0.92, Math.min(1.85, brightExp));

            double f0 = frequency(baseMidi);
            double B = (instType == Instrument.NYLON_CLASSICAL) ? 0.000018 : (isWound ? 0.000072 : 0.000042);
            numActivePartials = 0;

            for (int k = 1; k <= MAX_PARTIALS; ++k) {
                int idx = k - 1;
                double a = 0.0;
                double tau = 1.0;
                if (harmonic) {
                    if (k == 1) a = (art == Art.PINCH_HARM) ? 0.66 : 0.95;
                    else if (k == 2) a = (art == Art.PINCH_HARM) ? 0.65 : 0.26;
                    else if (k == 3) a = 0.09;
                    tau = baseSustain / (1.0 + 0.35 * (k - 1));
                } else if (art == Art.PALM_MUTE) {
                    double pluckComb = Math.abs(Math.sin(k * PI * 0.22));
                    double pmLp = Math.exp(-0.48 * (k - 1));
                    a = pluckComb * pmLp * 1.25;
                    tau = baseSustain / (1.0 + 0.45 * (k - 1));
                } else if (art == Art.DEAD_NOTE) {
                    a = (k <= 8) ? (0.35 / Math.pow((double)k, 0.7)) : 0.0;
                    tau = baseSustain / (1.0 + 0.25 * (k - 1));
                } else {
                    double pluckComb = Math.abs(Math.sin(k * PI * beta));
                    double slope = 1.0 / Math.pow((double)k, brightExp);
                    if (k == 2) slope *= 1.16;
                    if (k == 3) slope *= 1.08;
                    double newAmp = pluckComb * slope;
                    if (isLegato) {
                        double lf = Math.exp(-0.14 * (k - 1));
                        a = Math.max(amp[idx] * 0.65, newAmp * 0.82 * lf);
                    } else if (art == Art.TAP) {
                        double tfCurve = Math.exp(-0.08 * (k - 1));
                        a = newAmp * 0.95 * tfCurve;
                    } else {
                        a = newAmp;
                    }
                    double hiDamp = (instType == Instrument.NYLON_CLASSICAL) ? 0.085 : 0.042;
                    tau = baseSustain / (1.0 + 0.15 * (k - 1) + hiDamp * (k - 1) * (k - 1));
                }
                a *= currentVelocity;
                amp[idx] = a;
                initAmp[idx] = a;

                partialRatio[idx] = k * Math.sqrt(1.0 + B * k * k);
                re[idx] = a;
                im[idx] = 0.0;
                decayStep[idx] = Math.exp(-dt / tau);
            }

            setPitch(baseMidi);
            double instTransScale = (instType == Instrument.NYLON_CLASSICAL) ? 0.55 : 1.0;
            double velTrans = Math.pow(currentVelocity, 1.15) * instTransScale;
            if (art == Art.SLIDE) transientEnv = 0.15 * velTrans;
            else if (isLegato) transientEnv = 0.35 * velTrans;
            else if (art == Art.TAP || art == Art.TAPPED_HARM || art == Art.SLAP_HARMONIC) transientEnv = 0.82 * velTrans;
            else if (art == Art.DEAD_NOTE) transientEnv = 1.25 * velTrans;
            else if (harmonic) transientEnv = 0.25 * velTrans;
            else transientEnv = 0.90 * velTrans;

            transientFreq = (art == Art.TAP || art == Art.TAPPED_HARM || art == Art.SLAP_HARMONIC) ? (f0 * 4.2) : (f0 * 3.3);
            active = true;
        }

        private void setPitch(double midi) {
            double fundamental = frequency(midi);
            numActivePartials = 0;
            for (int idx = 0; idx < MAX_PARTIALS; idx++) {
                double hz = fundamental * partialRatio[idx];
                if (hz >= sampleRate * 0.45) break;
                numActivePartials = idx + 1;
                double delta = (2.0 * PI / sampleRate) * hz;
                cosDphi[idx] = Math.cos(delta);
                sinDphi[idx] = Math.sin(delta);
            }
        }

        double getInstantMidi() {
            double p = ageSec / Math.max(0.01, noteDurSec);
            if (p > 1.0) p = 1.0;

            if (currentArt == Art.GRACE_NOTE) {
                double gd = Math.min(0.036, noteDurSec * 0.25);
                if (ageSec < gd) return slideStartMidi;
                double trans = Math.min(1.0, (ageSec - gd) / 0.008);
                return slideStartMidi + (slideEndMidi - slideStartMidi) * trans;
            }
            if (currentArt == Art.SLIDE_IN) {
                double sd = Math.min(0.055, noteDurSec * 0.32);
                double sp = (ageSec < sd) ? (ageSec / sd) : 1.0;
                return slideStartMidi + (slideEndMidi - slideStartMidi) * (sp * sp * (3.0 - 2.0 * sp));
            }
            if (currentArt == Art.SLIDE || currentArt == Art.SHIFT_SLIDE) {
                double sd = Math.min(0.080, noteDurSec * 0.42);
                double sp = (ageSec < sd) ? (ageSec / sd) : 1.0;
                return slideStartMidi + (slideEndMidi - slideStartMidi) * (sp * sp * (3.0 - 2.0 * sp));
            }
            if (currentArt == Art.SLIDE_OUT) {
                if (p < 0.35) return slideStartMidi;
                double sp = (p - 0.35) / 0.65;
                return slideStartMidi + (slideEndMidi - slideStartMidi) * (sp * sp);
            }
            if (currentArt == Art.BEND_QUARTER || currentArt == Art.BEND_HALF_UP ||
                currentArt == Art.BEND_UP || currentArt == Art.BEND_1_5_UP) {
                double semis = 2.0;
                if (currentArt == Art.BEND_QUARTER) semis = 0.5;
                else if (currentArt == Art.BEND_HALF_UP) semis = 1.0;
                else if (currentArt == Art.BEND_1_5_UP) semis = 3.0;
                double bp = Math.min(1.0, p / 0.58);
                double s = bp * bp * (3.0 - 2.0 * bp);
                double vib = (p > 0.6) ? 0.08 * Math.sin(2.0 * PI * 5.5 * (ageSec - 0.5 * noteDurSec)) : 0.0;
                return targetMidi + semis * s + vib;
            }
            if (currentArt == Art.BEND_UP_REL) {
                double bendSemis = 0.0;
                if (p < 0.42) {
                    double bp = p / 0.42;
                    bendSemis = 2.0 * (bp * bp * (3.0 - 2.0 * bp));
                } else if (p < 0.54) {
                    bendSemis = 2.0;
                } else {
                    double rp = Math.min(1.0, (p - 0.54) / 0.40);
                    bendSemis = 2.0 * (1.0 - rp * rp * (3.0 - 2.0 * rp));
                }
                return targetMidi + bendSemis;
            }
            if (currentArt == Art.PREBEND_REL) {
                double bendSemis = 2.0;
                if (p > 0.18) {
                    double rp = Math.min(1.0, (p - 0.18) / 0.68);
                    bendSemis = 2.0 * (1.0 - rp * rp * (3.0 - 2.0 * rp));
                }
                return targetMidi + bendSemis;
            }
            if (currentArt == Art.BEND_HOLD_UP) {
                double bp = Math.min(1.0, p / 0.35);
                return targetMidi + 2.0 * (bp * bp * (3.0 - 2.0 * bp));
            }
            if (currentArt == Art.VIB_BEND_TAIL) {
                if (p < 0.76) {
                    double env = Math.min(1.0, ageSec / 0.15);
                    return targetMidi + env * 0.22 * Math.sin(2.0 * PI * 5.6 * ageSec);
                }
                double bp = (p - 0.76) / 0.24;
                return targetMidi + 2.0 * (bp * bp * (3.0 - 2.0 * bp));
            }
            if (currentArt == Art.VIBRATO || currentArt == Art.VIBRATO_WIDE) {
                double onset = Math.min(1.0, Math.max(0.0, (ageSec - 0.08) / 0.22));
                return targetMidi + onset * (currentArt == Art.VIBRATO_WIDE ? 0.50 : 0.21) * Math.sin(2.0 * PI * 5.5 * ageSec);
            }
            if (currentArt == Art.TRILL) {
                int cycle = (int)(ageSec / 0.052);
                return (cycle % 2 == 0) ? targetMidi : trillAltMidi;
            }
            return targetMidi;
        }

        double renderSample() {
            if (!active) return 0.0;
            if (delayStartSec > 0.0) {
                delayStartSec -= dt;
                return 0.0;
            }

            if (currentArt == Art.FRET_NOISE) {
                double dur = Math.min(0.11, noteDurSec);
                if (ageSec >= dur) { active = false; return 0.0; }
                double p = ageSec / dur;
                double env = Math.sin(PI * p);
                double fSweep = 2200.0 + 1800.0 * p;
                double grit = (Math.sin(2.0 * PI * fSweep * ageSec) + 0.5 * Math.sin(2.0 * PI * (fSweep * 1.43) * ageSec)) * randBipolar();
                ageSec += dt;
                return grit * env * currentVelocity * 0.14;
            }
            if (currentArt == Art.PICK_SCRAPE) {
                if (ageSec >= noteDurSec) { active = false; return 0.0; }
                double p = ageSec / noteDurSec;
                double env = (p < 0.08) ? (p / 0.08) : ((p > 0.82) ? ((1.0 - p) / 0.18) : 1.0);
                double fSweep = 650.0 + 1850.0 * p;
                double winding = Math.sin(2.0 * PI * (48.0 + 35.0 * p) * ageSec);
                double scrape = (0.55 + 0.45 * winding) * Math.sin(2.0 * PI * fSweep * ageSec) * (0.4 + 0.6 * randBipolar());
                ageSec += dt;
                return scrape * env * currentVelocity * 0.24;
            }

            if (currentArt == Art.STACCATO && ageSec >= noteDurSec * 0.42) dampRate = Math.max(dampRate, 32.0);
            if (currentArt == Art.SLIDE_OUT && ageSec >= noteDurSec * 0.45) dampRate = Math.max(dampRate, 14.0);
            if (currentArt == Art.TREMOLO && ageSec >= nextRetriggerSec && ageSec < noteDurSec * 0.92) {
                nextRetriggerSec += 0.075;
                for (int k = 0; k < numActivePartials; ++k) {
                    double magnitude = Math.hypot(re[k], im[k]);
                    double attack = Math.max(magnitude * 0.75, initAmp[k] * 0.88);
                    if (magnitude > 1e-10) {
                        re[k] *= attack / magnitude;
                        im[k] *= attack / magnitude;
                    } else {
                        re[k] = attack;
                        im[k] = 0.0;
                    }
                }
                transientEnv = 0.65 * currentVelocity;
            }

            double attEnv = (ageSec < 0.0020) ? (ageSec / 0.0020) : 1.0;
            double sum = 0.0;

            if (pitchModulated && pitchCountdown-- == 0) {
                currentMidi = getInstantMidi();
                if (recorded) recording.setPitch(currentMidi);
                else setPitch(currentMidi);
                pitchCountdown = pitchUpdateFrames - 1;
            }
            if (lastDamping != dampRate) {
                lastDamping = dampRate;
                extraDamp = Math.exp(-dt * Math.max(0.0, dampRate - 1.0));
            }
            if (recorded) {
                double value = recording.next(extraDamp);
                active = recording.isActive();
                ageSec += dt;
                return value * 0.59;
            }
            double energy = 0.0;
            for (int idx = 0; idx < numActivePartials; ++idx) {
                double r = re[idx];
                double i = im[idx];
                double decay = decayStep[idx] * extraDamp;
                double nr = (r * cosDphi[idx] - i * sinDphi[idx]) * decay;
                double ni = (r * sinDphi[idx] + i * cosDphi[idx]) * decay;
                re[idx] = nr;
                im[idx] = ni;
                sum += ni;
                energy += nr * nr + ni * ni;
            }
            if (energy < 1e-10 && ageSec > 0.05) active = false;

            double trans = 0.0;
            if (transientEnv > 1e-4) {
                double contact = randBipolar() * Math.sin(2.0 * PI * transientFreq * ageSec);
                pickNoise += pickNoiseAlpha * (contact - pickNoise);
                trans = pickNoise * transientEnv * 0.15 * attEnv;
                transientEnv *= transientDecay;
            }

            ageSec += dt;
            return (sum * attEnv + trans) * 0.22;
        }
    }
    private final GuitarString[] strings = new GuitarString[7];
    // A re-picked string keeps vibrating until the pick reaches it, then releases over four milliseconds.
    private final GuitarString[] previous = new GuitarString[7];
    private final int[] releaseRemaining = new int[7];
    private final BodyPercussion percussion;
    private final SympatheticResonator resonance;
    private final GuitarToneChain tone;
    private final BodyEarlyReflections reflections;
    private final StereoReverb reverb;
    private final double[] stereo = new double[2];

    ScoreSynth(int[] tuning, int capo, Instrument instrument, double brightnessOffset) {
        this(tuning, capo, instrument, brightnessOffset, REFERENCE_RATE);
    }

    ScoreSynth(int[] tuning, int capo, Instrument instrument, double brightnessOffset, int sampleRate) {
        if (sampleRate < 8000 || sampleRate > 96000) throw new IllegalArgumentException("Unsupported score sample rate");
        this.sampleRate = sampleRate;
        dt = 1.0 / sampleRate;
        releaseFrames = sampleRate / 250;
        pitchUpdateFrames = framesAtRate(16);
        pickNoiseAlpha = 1.0 - Math.exp(-2.0 * PI * 2900.0 / sampleRate);
        transientDecay = Math.exp(-1.0 / (sampleRate * 0.0033));
        percussion = new BodyPercussion();
        resonance = new SympatheticResonator();
        tone = new GuitarToneChain();
        reflections = new BodyEarlyReflections();
        reverb = new StereoReverb();
        for (int string = 1; string <= 6; string++) {
            strings[string] = new GuitarString();
            strings[string].init(string, capo, tuning[string], instrument);
            strings[string].brightnessOffset = brightnessOffset;
            previous[string] = new GuitarString();
            previous[string].init(string, capo, tuning[string], instrument);
            previous[string].brightnessOffset = brightnessOffset;
        }
        if (instrument.recordings != null) instrument.recordings.preload(sampleRate);
        resonance.init(tuning, capo, instrument);
        tone.init(instrument);
        reflections.init(Mic.BALANCED);
        reverb.init(tone.inst.recordings != null ? Mic.CLOSE : Mic.BALANCED);
    }

    void dampUnused(int usedMask) {
        for (int string = 1; string <= 6; string++) {
            if ((usedMask & (1 << string)) == 0 && strings[string].canAutoDamp()) strings[string].dampRate = 5.5;
        }
    }

    void changeChord(int[] fretsLowToHigh) {
        for (int s = 1; s <= 6; s++) {
            GuitarString voice = strings[s];
            if (voice.currentFret != fretsLowToHigh[6 - s]) voice.dampRate = Math.max(voice.dampRate, 42);
        }
    }

    void pick(int string, int fret, double duration, Art art, double delay, double velocity, double pickPosition) {
        pick(string, fret, duration, art, delay, velocity, pickPosition, -1);
    }

    void pick(int string, int fret, double duration, Art art, double delay, double velocity, double pickPosition, int auxFret) {
        GuitarString ringing = strings[string];
        if (art == Art.TIE) {
            if (ringing.active && ringing.currentFret == fret) {
                ringing.noteDurSec = Math.max(ringing.noteDurSec, ringing.ageSec + duration);
                ringing.dampRate = 1.0;
                return;
            }
            // A seek can begin at a continuation without a voice to extend.
            art = Art.PICK;
        }
        if (art == Art.PERC_TAP || art == Art.PERC_SLAP || art == Art.SLAP_STRUM || art == Art.SLAP_HARMONIC) {
            percussion.trigger(art, velocity);
            if (art == Art.PERC_TAP || art == Art.PERC_SLAP) return;
        }
        if (!ringing.active && auxFret < 0 && (art == Art.SLIDE || art == Art.SHIFT_SLIDE)) {
            auxFret = Math.max(0, fret - 2);
        }
        if (ringing.active) {
            strings[string] = previous[string];
            previous[string] = ringing;
            releaseRemaining[string] = (int) Math.ceil(delay * sampleRate) + releaseFrames;
            strings[string].rng = ringing.rng;
            strings[string].currentMidi = ringing.currentMidi;
            if (art == Art.HAMMER || art == Art.PULL || art == Art.SLIDE) {
                for (int i = 0; i < GuitarString.MAX_PARTIALS; i++) {
                    strings[string].amp[i] = i < ringing.numActivePartials ? Math.hypot(ringing.re[i], ringing.im[i]) : 0.0;
                }
            }
        }
        strings[string].pickPositionOffset = pickPosition;
        strings[string].trigger(fret, duration, art, auxFret, delay, velocity);
    }

    void trigger(int string, int fret, double duration, Art art, double delay, double velocity) {
        pick(string, fret, duration, art, delay, velocity, 0.0);
    }

    void chuck(double velocity) {
        for (int string = 1; string <= 6; string++) strings[string].dampRate = 42.0;
        percussion.trigger(Art.CHUCK_MUTE, velocity);
    }

    void render(short[] pcm, int offset, int frames, int tailFrame, boolean metronome, int clickAge, boolean accent) {
        for (int i = 0; i < frames; i++) {
            double left = 0.0, right = 0.0;
            for (int string = 1; string <= 6; string++) {
                double signal = strings[string].renderSample();
                if (releaseRemaining[string] > 0) {
                    double mix = Math.min(1.0, releaseRemaining[string] / (double) releaseFrames);
                    signal += previous[string].renderSample() * mix * mix * (3.0 - 2.0 * mix);
                    releaseRemaining[string]--;
                }
                double pan = (3.5 - string) * 0.072;
                left += signal * (1.0 - pan);
                right += signal * (1.0 + pan);
            }
            double hit = percussion.renderSample();
            left += hit;
            right += hit;
            double mono = 0.5 * (left + right);
            double body = tone.process(mono + resonance.process(mono));
            double width = tone.inst.recordings != null ? 0.25 : 0.62;
            reflections.process(body + (left - mono) * width, body + (right - mono) * width, stereo);
            reverb.process(stereo[0], stereo[1], stereo);
            double gain = 0.88;
            if (tailFrame >= 0) gain *= 1.0 - (tailFrame + i) / (double) sampleRate;
            double click = 0;
            if (metronome && clickAge + i < sampleRate / 25) {
                double t = (clickAge + i) / (double) sampleRate;
                click = 0.23 * Math.sin(2 * PI * (accent ? 1000 : 700) * t) * Math.exp(-145 * t);
            }
            for (int ch = 0; ch < 2; ch++) {
                double sample = stereo[ch] * 1.19;
                // Keep normal acoustic chords linear; round off only unusually loud peaks.
                if (tone.inst.recordings == null) sample = Math.tanh(sample);
                else if (Math.abs(sample) > 0.78) {
                    sample = Math.copySign(0.78 + 0.22 * Math.tanh((Math.abs(sample) - 0.78) / 0.22), sample);
                }
                double out = sample * gain + click;
                pcm[2 * (offset + i) + ch] = (short) Math.max(-32768.0, Math.min(32767.0, out * 32767.0));
            }
        }
    }
}
