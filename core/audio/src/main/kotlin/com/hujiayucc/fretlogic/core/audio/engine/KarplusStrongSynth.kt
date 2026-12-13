package com.hujiayucc.fretlogic.core.audio.engine

import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.playback.OverdriveAmp
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Polyphonic preview renderer with recorded acoustic plucks and a Karplus-Strong model for
 * electric tone, muted attacks and expressive timeline notes. The model uses:
 * - 1st-order Thiran / phase-matched All-pass fractional delay interpolation
 * - Frequency-equalized T60 decay compensation
 * - Pick-position comb-filtered pink noise excitation & muted chuck pulse
 * - 15ms exponential voice-stealing fade-out (click/pop-free switching)
 * - Master tanh soft limiting (|sample| < 1.0)
 * - Zero heap allocations inside the render loop
 */
class KarplusStrongSynth(
    sampleRateHz: Int = 44100,
    maxActiveVoices: Int = 12
) {
    companion object {
        private const val MAX_DELAY_LEN = 8192 // Includes MIDI 12 (C0) at 96 kHz.
        private const val TOTAL_POOL_SLOTS = 24
        private const val FADE_OUT_SEC = 0.015f
        private const val MODE_SMOOTH = 0
        private const val MODE_BEND_UP_REL = 1
        private const val MODE_BEND_HOLD_UP = 2
        private const val MODE_VIB_BEND_TAIL = 3
        private const val MODE_TRILL = 4
    }

    private class VoiceSlot {
        val delayLine = FloatArray(MAX_DELAY_LEN)
        val recording = AcousticStringSample()
        var recorded = false
        var active = false
        var isFadingOut = false
        var fadeGain = 1f
        var fadeCoeff = 0.99f

        var midi = -1
        var stringIndex = -1
        var ageSamples = 0L

        var writePos = 0
        var delaySamples = 64
        var apCoeff = 0f
        var apPrevIn = 0f
        var apPrevOut = 0f

        var lpWeight = 0.7f
        var lpPrev = 0f
        var feedbackRho = 0.995f
        var velocityGain = 0.5f
        var silentSamples = 0
        var attackGain = 1f
        var attackStep = 0f

        // DC blocker to prevent low-frequency offset buildup
        var dcPrevIn = 0f
        var dcPrevOut = 0f

        var movingDelay = 0.0
        var startDelay = 0.0
        var targetDelay = 0.0
        var movementFrames = 0
        var movementAge = 0
        var pitchMode = 0
        var trillPeriodFrames = 4410
        var vibratoPhase = 0.0
        var vibratoDepth = 0.0
    }

    @Volatile
    var sampleRate: Int = sampleRateHz
        private set

    private var overdrive: OverdriveAmp? = null

    @Volatile
    var maxVoices: Int = maxActiveVoices.coerceIn(1, 12)
        private set

    @Volatile
    var soundBank: SoundBankPreset = SoundBankPreset.ACOUSTIC_STEEL
        set(value) {
            synchronized(lock) {
                if (field == value) return
                field = value
                resetAmp()
            }
        }

    private fun resetAmp() {
        overdrive = if (soundBank == SoundBankPreset.ELECTRIC_OVERDRIVE) OverdriveAmp(sampleRate) else null
    }

    @Volatile
    var brightness: Float = SoundBankPreset.ACOUSTIC_STEEL.brightness

    private var dcPole = dcFilterPole(sampleRate)
    private fun dcFilterPole(rate: Int) = 0.995.pow(44100.0 / maxOf(rate, 44100)).toFloat()

    private var toneLow = 0f
    private var toneMix = 0f

    private val lock = Any()
    private val voices = Array(TOTAL_POOL_SLOTS) { VoiceSlot() }
    private val noiseScratch = FloatArray(MAX_DELAY_LEN)
    private var rngState: Int = 0x5A17C0DE

    // Metronome synthesis state (zero-alloc sine oscillator)
    private var metroActive = false
    private var metroPhase = 0.0
    private var metroPhaseInc = 0.0
    private var metroEnv = 0f
    private var metroEnvDecay = 0.99f
    private var metroGain = 0.25f

    private var globalAgeCounter = 0L

    fun reconfigure(newSampleRate: Int, newMaxVoices: Int) {
        synchronized(lock) {
            if (newSampleRate != sampleRate) {
                sampleRate = newSampleRate
                dcPole = dcFilterPole(newSampleRate)
                resetAmp()
                for (v in voices) {
                    v.active = false
                    v.isFadingOut = false
                }
                metroActive = false
                toneLow = 0f
                toneMix = 0f
            }
            maxVoices = newMaxVoices.coerceIn(1, 12)
        }
    }

    fun triggerNote(
        midi: Int,
        velocity: Float = 0.85f,
        stringIndex: Int = -1,
        strummed: Boolean = false,
        pickPositionOffset: Double = 0.0
    ) = startNote(midi, velocity, stringIndex, strummed, pickPositionOffset, useRecording = true)

    private fun startNote(midi: Int, velocity: Float, stringIndex: Int, strummed: Boolean,
                          pickPositionOffset: Double, useRecording: Boolean) {
        val clampedVel = velocity.coerceIn(0.05f, 1.0f)
        val freq = 440.0 * 2.0.pow((midi - 69) / 12.0)

        synchronized(lock) {
            if (stringIndex >= 0) {
                fadeOutStringLocked(stringIndex)
            }
            val slot = acquireSlotLocked()
            slot.midi = midi
            val preset = soundBank
            val bank = if (useRecording) preset.recordings else null
            slot.recorded = bank != null
            if (bank != null) {
                slot.recording.start(bank, midi.toDouble(), sampleRate,
                    clampedVel.toDouble(), (brightness - preset.brightness).toDouble(), pickPositionOffset, false, false)
                slot.active = true
                slot.isFadingOut = false
                slot.fadeGain = 1f
                slot.stringIndex = stringIndex
                slot.ageSamples = ++globalAgeCounter
            } else {
                initPluckSlotLocked(slot, freq, clampedVel, stringIndex, strummed, pickPositionOffset)
            }
        }
    }

    fun triggerMute(
        stringIndex: Int = -1,
        velocity: Float = 0.7f
    ) {
        val clampedVel = velocity.coerceIn(0.05f, 1.0f)
        synchronized(lock) {
            if (stringIndex >= 0) {
                fadeOutStringLocked(stringIndex)
            }
            val slot = acquireSlotLocked()
            slot.recorded = false
            slot.midi = -1
            initMuteSlotLocked(slot, clampedVel, stringIndex)
        }
    }

    fun fadeOutAllActive(keepStrings: Int = 0) = fadeExcept { voice ->
        voice.stringIndex >= 0 && (keepStrings and (1 shl voice.stringIndex)) != 0
    }

    internal fun dampForVoicing(voicing: ChordVoicing) = fadeExcept { voice ->
        voice.midi == voicing.strings.getOrNull(voice.stringIndex)?.midiNote
    }

    private inline fun fadeExcept(keep: (VoiceSlot) -> Boolean) {
        synchronized(lock) {
            val fadeCoeff = computeFadeCoeff(sampleRate)
            for (v in voices) {
                if (v.active && !v.isFadingOut && !keep(v)) {
                    v.isFadingOut = true
                    v.fadeCoeff = fadeCoeff
                }
            }
        }
    }

    internal fun triggerTabNote(
        midi: Int, velocity: Float, stringIndex: Int, art: TablatureTechnique, duration: Double, nodeOffset: Int?
    ) {
        if (art.isUnpitched) {
            triggerMute(stringIndex, velocity * if (art == PERC_TAP) 0.55f else 0.85f)
            return
        }
        synchronized(lock) {
            val previous = if (art.isConnection) voices.firstOrNull {
                !it.recorded && it.active && !it.isFadingOut && it.stringIndex == stringIndex
            } else null
            if (art == TIE && previous?.midi == midi) return
            if (previous != null && art != TIE) {
                val glide = if (art == HAMMER || art == PULL) 0.004 else (duration * 0.45).coerceIn(0.012, 0.12)
                setPitchMovement(previous, midi, glide, 0.0, MODE_SMOOTH)
                previous.midi = midi
                previous.velocityGain = maxOf(previous.velocityGain * 0.88f, velocity * 0.38f)
                return
            }
            val harmonic = art == HARMONIC || art.hasNode
            val initialMidi = when (art) {
                PREBEND, PREBEND_REL -> midi + 2
                SLIDE_IN, GRACE_NOTE -> (midi - 2).coerceAtLeast(24)
                HARMONIC, ARTIFICIAL_HARM, PINCH_HARM, TAPPED_HARM, SLAP_HARMONIC -> {
                    val semitones = when (nodeOffset) {
                        4, 9 -> 28
                        5, 24 -> 24
                        7, 19 -> 19
                        else -> 12
                    }
                    midi + semitones - if (art == HARMONIC) nodeOffset ?: 0 else 0
                }
                else -> midi
            }
            val quietAttack = art.isConnection || art == TAP
            startNote(initialMidi, if (quietAttack || harmonic) velocity * 0.72f else velocity,
                stringIndex, quietAttack, 0.0, useRecording = false)
            val voice = voices.firstOrNull { it.active && !it.isFadingOut && it.stringIndex == stringIndex } ?: return
            when (art) {
                HARMONIC, ARTIFICIAL_HARM, PINCH_HARM, TAPPED_HARM, SLAP_HARMONIC -> {
                    voice.lpWeight = minOf(voice.lpWeight, if (art == PINCH_HARM) 0.12f else 0.28f)
                    voice.feedbackRho = maxOf(voice.feedbackRho, 0.992f)
                }
                PALM_MUTE, STACCATO -> {
                    if (art == PALM_MUTE) voice.lpWeight = maxOf(voice.lpWeight, 0.74f)
                    voice.feedbackRho = (voice.feedbackRho * 0.93f).coerceIn(0.65f, 0.95f)
                }
                LET_RING -> voice.feedbackRho = maxOf(voice.feedbackRho, 0.998f)
                SLIDE_IN, GRACE_NOTE -> setPitchMovement(voice, midi, (duration * 0.35).coerceIn(0.025, 0.09), 0.0)
                SLIDE_OUT -> setPitchMovement(voice, (midi - 3).coerceAtLeast(24), duration.coerceIn(0.06, 0.45), 0.0)
                BEND_HALF_UP, BEND_UP, BEND_QUARTER -> {
                    val semitones = if (art == BEND_QUARTER) 0.5 else if (art == BEND_HALF_UP) 1.0 else 2.0
                    setPitchMovement(voice, midi + semitones, (duration * 0.70).coerceIn(0.04, 0.50), 0.0)
                }
                BEND_UP_REL -> setPitchMovement(voice, midi + 2, duration.coerceIn(0.12, 1.50), 0.0, MODE_BEND_UP_REL)
                BEND_HOLD_UP -> setPitchMovement(voice, midi + 2, duration.coerceIn(0.15, 1.80), 0.0, MODE_BEND_HOLD_UP)
                PREBEND_REL -> setPitchMovement(voice, midi, (duration * 0.65).coerceIn(0.06, 0.65), 0.0)
                VIBRATO, VIBRATO_WIDE -> setPitchMovement(voice, midi, 0.0, if (art == VIBRATO_WIDE) 0.5 else 0.22)
                VIB_BEND_TAIL -> setPitchMovement(voice, midi + 2, duration.coerceIn(0.20, 1.80), 0.22, MODE_VIB_BEND_TAIL)
                TRILL -> {
                    setPitchMovement(voice, midi + 2, duration.coerceIn(0.15, 2.50), 0.0, MODE_TRILL)
                    voice.trillPeriodFrames = (sampleRate * 0.095).roundToInt().coerceAtLeast(64)
                }
                SLAP_STRUM -> triggerMute(-1, velocity * 0.5f)
                PICK, GHOST_NOTE, ACCENT, TREMOLO, PREBEND, HAMMER, PULL, TIE, TAP, SLIDE, LEGATO_SLIDE,
                SLIDE_DOWN, SLIDE_UP, DEAD_NOTE, PERC_SLAP, PERC_TAP, STRUM_UP, STRUM_DOWN, ARP_ROLL, ARP_DOWN -> Unit
            }
        }
    }

    private fun setPitchMovement(
        voice: VoiceSlot,
        midi: Number,
        seconds: Double,
        vibratoSemitones: Double,
        mode: Int = MODE_SMOOTH
    ) {
        val frequency = 440.0 * 2.0.pow((midi.toDouble() - 69) / 12.0)
        voice.startDelay = voice.movingDelay.takeIf { it > 0.0 } ?: (voice.delaySamples + 1.0)
        voice.targetDelay = (sampleRate / frequency - (1.0 - voice.lpWeight)).coerceIn(3.0, MAX_DELAY_LEN - 3.0)
        voice.movingDelay = voice.startDelay
        voice.movementFrames = (seconds * sampleRate).roundToInt().coerceAtLeast(1)
        voice.movementAge = 0
        voice.pitchMode = mode
        voice.vibratoPhase = 0.0
        voice.vibratoDepth = 1.0 - 2.0.pow(-vibratoSemitones / 12.0)
    }

    fun triggerMetronome(isAccent: Boolean) {
        synchronized(lock) {
            val freq = if (isAccent) 1000.0 else 700.0
            val durSec = if (isAccent) 0.035 else 0.025
            metroPhase = 0.0
            metroPhaseInc = 2.0 * PI * freq / sampleRate
            metroEnv = 1.0f
            metroEnvDecay = exp(-4.5 / (durSec * sampleRate)).toFloat()
            metroGain = if (isAccent) 0.32f else 0.20f
            metroActive = true
        }
    }

    fun reset() {
        synchronized(lock) {
            for (v in voices) {
                v.active = false
                v.isFadingOut = false
            }
            metroActive = false
            resetAmp()
            toneLow = 0f
            toneMix = 0f
        }
    }

    /**
     * Renders [frameCount] mono audio samples into [outBuffer] with zero heap allocations.
     */
    fun renderBuffer(outBuffer: FloatArray, frameCount: Int) {
        renderBuffer(outBuffer, 0, frameCount.coerceAtMost(outBuffer.size))
    }

    internal fun renderBuffer(outBuffer: FloatArray, offset: Int, frameCount: Int) {
        val count = offset + frameCount
        synchronized(lock) {
            val drive = soundBank.saturationDrive
            val amp = overdrive
            val targetMix = ((brightness.coerceIn(0f, 1f) - SoundBankPreset.ACOUSTIC_STEEL.brightness) * 2f)
                .coerceAtLeast(-0.98f)
            val toneFollow = (1.0 - exp(-2.0 * PI * 1150.0 / sampleRate)).toFloat()
            val controlFollow = (1.0 - exp(-1.0 / (0.015 * sampleRate))).toFloat()
            for (i in offset until count) {
                var sum = 0f

                for (slotIdx in 0 until TOTAL_POOL_SLOTS) {
                    val v = voices[slotIdx]
                    if (!v.active) continue

                    var sampleOut = if (v.recorded) {
                        val output = v.recording.next(1.0).toFloat() * 0.48f
                        if (!v.recording.isActive) v.active = false
                        output
                    } else {
                        renderModelledVoice(v)
                    }

                    if (v.isFadingOut) {
                        sampleOut *= v.fadeGain
                        v.fadeGain *= v.fadeCoeff
                        if (v.fadeGain < 1e-4f) {
                            v.active = false
                            v.isFadingOut = false
                        }
                    } else if (!v.recorded && v.silentSamples > v.delaySamples * 2 + 128) {
                        v.active = false
                    }

                    sum += sampleOut
                }

                // Shape the guitar output without changing the string feedback or the click track.
                toneLow += toneFollow * (sum - toneLow)
                toneMix += controlFollow * (targetMix - toneMix)
                sum += toneMix * (sum - toneLow)

                if (amp != null) sum = amp.process(sum.toDouble()).toFloat()

                if (metroActive) {
                    val metroSample = sin(metroPhase).toFloat() * metroEnv * metroGain
                    metroPhase += metroPhaseInc
                    if (metroPhase >= 2.0 * PI) metroPhase -= 2.0 * PI
                    metroEnv *= metroEnvDecay
                    if (metroEnv < 1e-4f) {
                        metroActive = false
                    }
                    sum += metroSample
                }

                // Soft limit strictly within (-1.0, 1.0)
                val limited = tanh((sum * drive).toDouble()).toFloat()
                outBuffer[i] = limited.coerceIn(-0.9999f, 0.9999f)
            }
        }
    }

    private fun renderModelledVoice(v: VoiceSlot): Float {
        val apOut = if (v.movingDelay > 0.0) {
            val position = (v.movementAge.toDouble() / v.movementFrames).coerceIn(0.0, 1.0)
            var localVibScale = 1.0
            val eased = when (v.pitchMode) {
                MODE_BEND_UP_REL -> when {
                    position < 0.42 -> smoothStep(position / 0.42)
                    position < 0.56 -> 1.0
                    else -> 1.0 - smoothStep((position - 0.56) / 0.44)
                }
                MODE_BEND_HOLD_UP -> smoothStep((position / 0.35).coerceAtMost(1.0))
                MODE_VIB_BEND_TAIL -> if (position < 0.62) 0.0 else {
                    val t = smoothStep((position - 0.62) / 0.38)
                    localVibScale = 1.0 - t
                    t
                }
                MODE_TRILL -> {
                    val phaseInPeriod = (v.movementAge % v.trillPeriodFrames).toDouble() / v.trillPeriodFrames
                    if (phaseInPeriod < 0.5) 0.0 else 1.0
                }
                else -> smoothStep(position)
            }
            v.movingDelay = v.startDelay + (v.targetDelay - v.startDelay) * eased
            if (v.movementAge < v.movementFrames) v.movementAge++
            if (v.vibratoDepth > 0.0 && localVibScale > 0.0) {
                v.movingDelay *= 1.0 - v.vibratoDepth * localVibScale * (0.5 - 0.5 * cos(v.vibratoPhase))
                v.vibratoPhase += 2.0 * PI * 5.8 / sampleRate
                if (v.vibratoPhase >= 2.0 * PI) v.vibratoPhase -= 2.0 * PI
            }
            val whole = v.movingDelay.toInt()
            val fraction = (v.movingDelay - whole).toFloat()
            val read = (v.writePos - whole + MAX_DELAY_LEN) % MAX_DELAY_LEN
            v.delayLine[read] * (1f - fraction) +
                v.delayLine[(read - 1 + MAX_DELAY_LEN) % MAX_DELAY_LEN] * fraction
        } else {
            val read = (v.writePos - v.delaySamples + MAX_DELAY_LEN) % MAX_DELAY_LEN
            val delayed = v.delayLine[read]
            val filtered = v.apCoeff * delayed + v.apPrevIn - v.apCoeff * v.apPrevOut
            v.apPrevIn = delayed
            v.apPrevOut = filtered
            filtered
        }

        // Loop FIR low-pass damping: H_LP(z) = w + (1 - w)z^-1
        val lpOut = v.lpWeight * apOut + (1f - v.lpWeight) * v.lpPrev
        v.lpPrev = apOut

        val nextLoopSample = lpOut * v.feedbackRho
        v.delayLine[v.writePos] = nextLoopSample
        v.writePos = (v.writePos + 1) % MAX_DELAY_LEN

        // DC blocker
        val dcOut = nextLoopSample - v.dcPrevIn + dcPole * v.dcPrevOut
        v.dcPrevIn = nextLoopSample
        v.dcPrevOut = dcOut

        var output = dcOut * v.velocityGain
        if (v.attackGain < 1f) {
            output *= v.attackGain * v.attackGain * (3f - 2f * v.attackGain)
            v.attackGain = (v.attackGain + v.attackStep).coerceAtMost(1f)
        }
        if (abs(nextLoopSample) < 1e-5f) {
            v.silentSamples++
        } else {
            v.silentSamples = 0
        }
        return output
    }

    private fun fadeOutStringLocked(stringIndex: Int) {
        val fadeCoeff = computeFadeCoeff(sampleRate)
        for (v in voices) {
            if (v.active && !v.isFadingOut && v.stringIndex == stringIndex) {
                v.isFadingOut = true
                v.fadeCoeff = fadeCoeff
            }
        }
    }

    private fun acquireSlotLocked(): VoiceSlot {
        // Count currently non-fading active voices; steal oldest if at maxVoices
        var nonFadingCount = 0
        var oldestActive: VoiceSlot? = null
        for (v in voices) {
            if (v.active && !v.isFadingOut) {
                nonFadingCount++
                if (oldestActive == null || v.ageSamples < oldestActive.ageSamples) {
                    oldestActive = v
                }
            }
        }
        if (nonFadingCount >= maxVoices && oldestActive != null) {
            oldestActive.isFadingOut = true
            oldestActive.fadeCoeff = computeFadeCoeff(sampleRate)
        }

        // Prefer an inactive slot first
        for (v in voices) {
            if (!v.active) return v
        }

        // Otherwise reuse the quietest fading-out slot
        var bestSlot = voices[0]
        for (v in voices) {
            if (v.isFadingOut && (!bestSlot.isFadingOut || v.fadeGain < bestSlot.fadeGain)) {
                bestSlot = v
            }
        }
        return bestSlot
    }

    private fun initPluckSlotLocked(slot: VoiceSlot, freq: Double, velocity: Float, stringIndex: Int, strummed: Boolean,
        pickPositionOffset: Double) {
        val fs = sampleRate.toDouble()
        val preset = soundBank
        val userBright = brightness.coerceIn(0.05f, 0.95f)
        val period = fs / freq
        val omega0 = 2.0 * PI * freq / fs

        // Target T60 decay per cycle: rho(f) = 10^(-3 / (f * T60))
        val targetRho = 10.0.pow(-3.0 / (freq * preset.targetT60Sec))

        // Choose low-pass weight so |H_LP(w0)| stays safely above targetRho,
        // ensuring high frets achieve full target T60 sustain without premature roll-off.
        var w = (0.38 + 0.50 * userBright).coerceIn(0.38, 0.96)
        var lpMag = lpMagnitude(w, omega0)
        while (lpMag < targetRho + 0.0005 && w < 0.992) {
            w = (w + 0.02).coerceAtMost(0.992)
            lpMag = lpMagnitude(w, omega0)
        }

        val feedbackRho = (targetRho / lpMag).coerceAtMost(0.99995)

        // Exact phase delay of H_LP(z) = w + (1-w)z^-1 at fundamental omega0
        val lpPhaseDelay = if (omega0 > 1e-5) {
            atan2((1.0 - w) * sin(omega0), w + (1.0 - w) * cos(omega0)) / omega0
        } else {
            1.0 - w
        }

        val remainingDelay = (period - lpPhaseDelay).coerceAtLeast(3.0)
        val intDelay = floor(remainingDelay - 0.5).toInt().coerceIn(2, MAX_DELAY_LEN - 4)
        val fracDelay = (remainingDelay - intDelay).coerceIn(0.4, 1.6)

        // Phase-matched 1st-order All-pass coefficient at omega0
        val apCoeff = if (omega0 > 1e-5 && (1.0 + fracDelay) * omega0 * 0.5 < PI * 0.9) {
            sin((1.0 - fracDelay) * omega0 * 0.5) / sin((1.0 + fracDelay) * omega0 * 0.5)
        } else {
            (1.0 - fracDelay) / (1.0 + fracDelay)
        }

        // Generate pink noise burst with pick-position comb filtering
        val burstLen = (intDelay + 2).coerceIn(4, MAX_DELAY_LEN - 1)
        val pickDelay = (period * (preset.pickPositionRatio + pickPositionOffset)).roundToInt().coerceIn(1, burstLen - 1)
        generatePinkNoiseBurstLocked(burstLen)

        // Clear and fill delay line up to burstLen
        slot.delayLine.fill(0f)
        var peak = 1e-5f
        for (k in 0 until burstLen) {
            val comb = if (k >= pickDelay) {
                noiseScratch[k] - 0.85f * noiseScratch[k - pickDelay]
            } else {
                noiseScratch[k]
            }
            slot.delayLine[k] = comb
            val a = abs(comb)
            if (a > peak) peak = a
        }
        // Normalize excitation peak & remove DC bias
        var mean = 0f
        for (k in 0 until burstLen) mean += slot.delayLine[k]
        mean /= burstLen
        val normScale = 0.72f / peak
        // A pick displaces the string at the contact point. Keep some noise for the pick attack.
        val pickPosition = preset.pickPositionRatio
        for (k in 0 until burstLen) {
            val noise = (slot.delayLine[k] - mean) * normScale
            slot.delayLine[k] = if (strummed) {
                val phase = (k / period).mod(1.0).toFloat()
                val displacement = minOf(phase / pickPosition, (1f - phase) / (1f - pickPosition))
                0.80f * (displacement - 0.5f) + 0.34f * noise
            } else {
                noise
            }
        }

        slot.active = true
        slot.isFadingOut = false
        slot.fadeGain = 1f
        slot.fadeCoeff = computeFadeCoeff(sampleRate)
        slot.stringIndex = stringIndex
        slot.ageSamples = ++globalAgeCounter

        slot.writePos = burstLen % MAX_DELAY_LEN
        slot.delaySamples = intDelay
        slot.movingDelay = 0.0
        slot.pitchMode = 0
        slot.vibratoDepth = 0.0
        slot.vibratoPhase = 0.0
        slot.apCoeff = apCoeff.toFloat()
        slot.apPrevIn = 0f
        slot.apPrevOut = 0f
        slot.lpWeight = w.toFloat()
        slot.lpPrev = 0f
        slot.feedbackRho = feedbackRho.toFloat()
        slot.velocityGain = 0.55f * velocity
        slot.attackGain = if (strummed) 0f else 1f
        slot.attackStep = 1f / (sampleRate * 0.003f)
        slot.silentSamples = 0
        slot.dcPrevIn = 0f
        slot.dcPrevOut = 0f
    }

    private fun initMuteSlotLocked(slot: VoiceSlot, velocity: Float, stringIndex: Int) {
        val delay = (sampleRate / 150.0).roundToInt().coerceIn(8, MAX_DELAY_LEN / 2)
        generatePinkNoiseBurstLocked(delay)
        slot.delayLine.fill(0f)
        for (k in 0 until delay) {
            slot.delayLine[k] = noiseScratch[k] * 0.5f
        }

        slot.active = true
        slot.isFadingOut = false
        slot.fadeGain = 1f
        slot.fadeCoeff = computeFadeCoeff(sampleRate)
        slot.stringIndex = stringIndex
        slot.ageSamples = ++globalAgeCounter

        slot.writePos = delay % MAX_DELAY_LEN
        slot.delaySamples = delay
        slot.movingDelay = 0.0
        slot.pitchMode = 0
        slot.vibratoDepth = 0.0
        slot.vibratoPhase = 0.0
        slot.apCoeff = 0f
        slot.apPrevIn = 0f
        slot.apPrevOut = 0f
        slot.lpWeight = 0.45f
        slot.lpPrev = 0f
        slot.feedbackRho = 0.55f // High damping pulse per SPEC
        slot.velocityGain = 0.42f * velocity
        slot.attackGain = 1f
        slot.silentSamples = 0
        slot.dcPrevIn = 0f
        slot.dcPrevOut = 0f
    }

    private fun generatePinkNoiseBurstLocked(length: Int) {
        var b0 = 0f
        var b1 = 0f
        var b2 = 0f
        for (i in 0 until length) {
            val white = nextWhiteNoise()
            b0 = 0.99765f * b0 + white * 0.0990460f
            b1 = 0.96300f * b1 + white * 0.2965164f
            b2 = 0.57000f * b2 + white * 1.0526913f
            noiseScratch[i] = (b0 + b1 + b2 + white * 0.1848f) * 0.22f
        }
    }

    private fun nextWhiteNoise(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngState = x
        return (x.toFloat() / Int.MAX_VALUE.toFloat())
    }

    private fun lpMagnitude(w: Double, omega0: Double): Double {
        val oneMinusW = 1.0 - w
        return sqrt(w * w + oneMinusW * oneMinusW + 2.0 * w * oneMinusW * cos(omega0))
    }

    private fun computeFadeCoeff(fs: Int): Float =
        exp(-4.0f / (FADE_OUT_SEC * fs))

    private fun smoothStep(t: Double): Double {
        val c = t.coerceIn(0.0, 1.0)
        return c * c * (3.0 - 2.0 * c)
    }
}
