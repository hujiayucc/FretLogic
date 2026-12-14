package com.hujiayucc.fretlogic.core.audio.engine

import com.hujiayucc.fretlogic.core.audio.model.MAX_PCM_RATE
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.model.writtenOffset
import com.hujiayucc.fretlogic.core.audio.playback.InstrumentTone
import com.hujiayucc.fretlogic.core.audio.playback.OutputStage
import com.hujiayucc.fretlogic.core.audio.playback.StringPitch
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Polyphonic preview renderer with recorded acoustic plucks and a Karplus-Strong model for
 * electric tone, muted attacks and expressive timeline notes. The model uses:
 * - 1st-order Thiran / phase-matched All-pass fractional delay interpolation
 * - Frequency-equalized T60 decay compensation
 * - Pick-position comb-filtered pink noise excitation & muted chuck pulse
 * - 15ms exponential voice-stealing fade-out (click/pop-free switching)
 * - DC removal and a soft knee on the complete bus including metronome
 * - Zero heap allocations inside the render loop
 */
class KarplusStrongSynth(
    sampleRateHz: Int = 44100,
    maxActiveVoices: Int = 12
) {
    companion object {
        private const val TOTAL_POOL_SLOTS = 24
        private const val FADE_OUT_SEC = 0.015f
        private const val MODE_SMOOTH = 0
        private const val MODE_BEND_UP_REL = 1
        private const val MODE_BEND_HOLD_UP = 2
        private const val MODE_VIB_BEND_TAIL = 3
        private const val MODE_TRILL = 4
        private const val MODE_GRACE = 5
        private const val MODE_SLIDE_OUT = 6
    }

    private class VoiceSlot(capacity: Int) {
        var delayLine = FloatArray(capacity)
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
        val tuning = StringDelay()
        var retuneFade = 0
        var age = 0.0
        var tremoloUntil = 0.0
        var retrigger = 0.0
        var tremoloGain = 1f
        var attackSeconds = 0.003
        var apPrevIn = 0f
        var apPrevOut = 0f

        var lpPrev = 0f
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
        var targetFrequency = 0.0
    }

    @Volatile
    var sampleRate: Int = sampleRateHz
        private set

    private val output = OutputStage(sampleRate)
    private var tone = InstrumentTone(SoundBankPreset.ACOUSTIC_STEEL, sampleRate)
    private var previousSample = 0f
    private var transitionStart = 0f
    private var transitionLeft = 0
    internal val nonFiniteSamples get() = output.nonFinite()

    @Volatile
    var maxVoices: Int = maxActiveVoices.coerceIn(1, 12)
        private set

    @Volatile
    var soundBank: SoundBankPreset = SoundBankPreset.ACOUSTIC_STEEL
        set(value) {
            synchronized(lock) {
                if (field == value) return
                field = value
                resetTone()
            }
        }

    private fun resetTone() {
        tone = InstrumentTone(soundBank, sampleRate)
        output.setRate(sampleRate)
        transitionStart = previousSample
        transitionLeft = if (previousSample == 0f) 0 else sampleRate / 500
    }

    @Volatile
    var brightness: Float = SoundBankPreset.ACOUSTIC_STEEL.brightness

    private var dcPole = dcFilterPole(sampleRate)
    private fun dcFilterPole(rate: Int) = exp(-2 * PI * 6.0 / rate).toFloat()

    private var toneLow = 0f
    private var toneMix = 0f

    private val lock = Any()
    private var delayLength = StringDelay.capacityAt(sampleRate)
    private val voices = Array(TOTAL_POOL_SLOTS) { VoiceSlot(delayLength) }
    private var noiseScratch = FloatArray(delayLength)
    private var noiseSource = FloatArray(delayLength + 2)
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
        require(newSampleRate in 8000..MAX_PCM_RATE)
        synchronized(lock) {
            if (newSampleRate != sampleRate) {
                val oldRate = sampleRate
                val ratio = newSampleRate.toDouble() / oldRate
                sampleRate = newSampleRate
                dcPole = dcFilterPole(newSampleRate)
                resetTone()
                val capacity = StringDelay.capacityAt(sampleRate)
                if (capacity != delayLength) {
                    delayLength = capacity
                    noiseScratch = FloatArray(capacity)
                    noiseSource = FloatArray(capacity + 2)
                }
                for (v in voices) {
                    val oldLine = v.delayLine
                    val oldWrite = v.writePos
                    if (oldLine.size != capacity) {
                        v.delayLine = FloatArray(capacity)
                        v.writePos = oldWrite and (capacity - 1)
                    }
                    if (!v.active) continue
                    v.fadeCoeff = computeFadeCoeff(sampleRate)
                    if (v.recorded) {
                        v.recording.changeRate(sampleRate)
                        continue
                    }
                    // The old ring and its write position must stay paired across a resize.
                    val history = if (oldLine === v.delayLine) oldLine.copyInto(noiseScratch) else oldLine
                    val tuning = v.tuning
                    val phaseDelay = oldRate / tuning.frequency - tuning.delay
                    val period = (v.movingDelay.takeIf { it > 0 } ?: tuning.delay) + phaseDelay
                    for (n in 1..delayLength) {
                        val at = n / ratio
                        // An upsampler needs samples newer than the write head. Use the last
                        // complete period there, never stale samples from a previous ring wrap.
                        v.delayLine[(v.writePos - n) and (delayLength - 1)] =
                            if (at > history.size - 2) 0f
                            else history.interpolateDelay(oldWrite, if (at < 2) at + period else at)
                    }
                    tuning.tune(sampleRate, tuning.frequency, tuning.fundamentalSeconds, tuning.fifthSeconds)
                    v.apPrevIn = v.lpPrev
                    v.apPrevOut = v.lpPrev
                    v.attackStep = (1.0 / (sampleRate * v.attackSeconds)).toFloat()
                    v.silentSamples = (v.silentSamples * ratio).roundToInt()
                    v.retuneFade = (v.retuneFade * ratio).roundToInt().coerceAtMost(sampleRate / 1000)
                    if (v.movingDelay > 0) {
                        v.movementFrames = (v.movementFrames * ratio).roundToInt().coerceAtLeast(1)
                        v.movementAge = (v.movementAge * ratio).roundToInt()
                        v.trillPeriodFrames = (v.trillPeriodFrames * ratio).roundToInt().coerceAtLeast(1)
                        val newPhaseDelay = sampleRate / tuning.frequency - tuning.delay
                        v.movingDelay = period * ratio - newPhaseDelay
                        v.startDelay = (v.startDelay + phaseDelay) * ratio - newPhaseDelay
                        v.targetDelay = (sampleRate / v.targetFrequency - newPhaseDelay).coerceIn(3.0, delayLength - 3.0)
                    }
                }
                metroPhaseInc /= ratio
                metroEnvDecay = metroEnvDecay.toDouble().pow(1 / ratio).toFloat()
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
    ) = startNote(midi, velocity, stringIndex, strummed, pickPositionOffset, PICK, midi.toDouble(), useRecording = true)

    private fun startNote(midi: Int, velocity: Float, stringIndex: Int, strummed: Boolean,
                          pickPositionOffset: Double, art: TablatureTechnique, soundingMidi: Double,
                          useRecording: Boolean = false) {
        val clampedVel = velocity.coerceIn(0.05f, 1.0f)
        val freq = 440.0 * 2.0.pow((soundingMidi - 69) / 12.0)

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
                initPluckSlotLocked(slot, freq, clampedVel, stringIndex, strummed, pickPositionOffset, art)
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
        voice.midi == voicing.strings.getOrNull(voice.stringIndex)?.midiNote?.plus(soundBank.writtenOffset(voicing.tuning))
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

    internal fun releaseString(stringIndex: Int) {
        synchronized(lock) { fadeOutStringLocked(stringIndex) }
    }

    internal fun triggerTabNote(
        midi: Int, velocity: Float, stringIndex: Int, art: TablatureTechnique, duration: Double, nodeOffset: Int?
    ) {
        if (art.isUnpitched) {
            triggerMute(stringIndex, velocity * when (art) {
                PERC_TAP -> 0.55f
                PERC_SLAP -> 1.0f
                else -> 0.85f
            })
            return
        }
        synchronized(lock) {
            val previous = if (art.isConnection) voices.firstOrNull {
                !it.recorded && it.active && !it.isFadingOut && it.stringIndex == stringIndex
            } else null
            if (art == TIE && previous?.midi == midi) return
            if (previous != null && art != TIE && art != SLIDE_UP && art != SLIDE_DOWN) {
                val glide = if (art == HAMMER || art == PULL) 0.004 else minOf(.08, duration * .42)
                setPitchMovement(previous, midi, glide, 0.0, MODE_SMOOTH)
                previous.midi = midi
                previous.tremoloUntil = 0.0
                previous.tremoloGain = 1f
                previous.velocityGain = maxOf(previous.velocityGain * 0.88f, velocity * 0.38f)
                return
            }
            val harmonic = art == HARMONIC || art.hasNode
            val shift = art == SLIDE_UP || art == SLIDE_DOWN
            val initialMidi = when (art) {
                PREBEND, PREBEND_REL -> midi + 2.0
                SLIDE_IN, GRACE_NOTE -> (midi - 2).coerceAtLeast(12).toDouble()
                SLIDE_UP, SLIDE_DOWN -> previous?.midi?.toDouble() ?: midi.toDouble()
                HARMONIC, ARTIFICIAL_HARM, PINCH_HARM, TAPPED_HARM, SLAP_HARMONIC -> {
                    midi + StringPitch.harmonic(nodeOffset ?: 12) - if (art == HARMONIC) nodeOffset ?: 0 else 0
                }
                else -> midi.toDouble()
            }
            val quietAttack = (art.isConnection && !shift) || art == TAP
            startNote(midi, if (quietAttack || harmonic) velocity * 0.72f else velocity,
                stringIndex, quietAttack, 0.0, art, initialMidi)
            val voice = voices.firstOrNull { it.active && !it.isFadingOut && it.stringIndex == stringIndex } ?: return
            when (art) {
                SLIDE_UP, SLIDE_DOWN -> setPitchMovement(voice, midi, minOf(duration * .42, .080), 0.0)
                TREMOLO -> {
                    voice.tremoloUntil = duration * .92
                    voice.retrigger = .075
                }
                SLAP_HARMONIC -> triggerMute(-1, velocity * .35f)
                SLIDE_IN -> setPitchMovement(voice, midi, minOf(duration * .32, .055), 0.0)
                GRACE_NOTE -> setPitchMovement(voice, midi, minOf(duration * .25, .036) + .008, 0.0, MODE_GRACE)
                SLIDE_OUT -> setPitchMovement(voice, (midi - 4).coerceAtLeast(12), duration, 0.0, MODE_SLIDE_OUT)
                BEND_HALF_UP, BEND_UP, BEND_QUARTER -> {
                    val semitones = if (art == BEND_QUARTER) 0.5 else if (art == BEND_HALF_UP) 1.0 else 2.0
                    setPitchMovement(voice, midi + semitones, (duration * 0.70).coerceIn(0.04, 0.50), 0.0)
                }
                BEND_UP_REL -> setPitchMovement(voice, midi + 2, duration.coerceIn(0.12, 1.50), 0.0, MODE_BEND_UP_REL)
                BEND_HOLD_UP -> setPitchMovement(voice, midi + 2, duration.coerceIn(0.15, 1.80), 0.0, MODE_BEND_HOLD_UP)
                PREBEND_REL -> setPitchMovement(voice, midi, (duration * 0.65).coerceIn(0.06, 0.65), 0.0)
                VIBRATO, VIBRATO_WIDE -> setPitchMovement(voice, midi, 0.0, if (art == VIBRATO_WIDE) 0.5 else 0.21)
                VIB_BEND_TAIL -> setPitchMovement(voice, midi + 2, duration.coerceIn(0.20, 1.80), 0.22, MODE_VIB_BEND_TAIL)
                TRILL -> {
                    setPitchMovement(voice, midi + 2, duration.coerceIn(0.15, 2.50), 0.0, MODE_TRILL)
                    voice.trillPeriodFrames = (sampleRate * 0.104).roundToInt().coerceAtLeast(64)
                }
                SLAP_STRUM -> triggerMute(-1, velocity * 0.5f)
                PICK, GHOST_NOTE, ACCENT, PREBEND, HAMMER, PULL, TIE, TAP, SLIDE, LEGATO_SLIDE, HARMONIC,
                ARTIFICIAL_HARM, PINCH_HARM, TAPPED_HARM, PALM_MUTE, LET_RING, STACCATO, DEAD_NOTE,
                PERC_SLAP, PERC_TAP, STRUM_UP, STRUM_DOWN, ARP_ROLL, ARP_DOWN -> Unit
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
        voice.startDelay = voice.movingDelay.takeIf { it > 0.0 } ?: voice.tuning.delay
        voice.targetFrequency = frequency
        voice.targetDelay = (sampleRate / frequency - (sampleRate / voice.tuning.frequency - voice.tuning.delay)).coerceIn(3.0, delayLength - 3.0)
        voice.movingDelay = voice.startDelay
        voice.movementFrames = (seconds * sampleRate).roundToInt().coerceAtLeast(1)
        voice.movementAge = 0
        voice.pitchMode = mode
        voice.vibratoPhase = 0.0
        voice.vibratoDepth = vibratoSemitones * 0.057762265046662105 // ln(2) / 12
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
            previousSample = 0f
            output.reset()
            resetTone()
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
            val targetMix = ((brightness.coerceIn(0f, 1f) - soundBank.brightness) * 2f)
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
                    } else if (!v.recorded && v.silentSamples > v.tuning.whole * 2 + sampleRate / 350) {
                        v.active = false
                    }

                    sum += sampleOut
                }

                // Shape the guitar output without changing the string feedback or the click track.
                toneLow += toneFollow * (sum - toneLow)
                toneMix += controlFollow * (targetMix - toneMix)
                sum += toneMix * (sum - toneLow)

                sum = tone.process(sum.toDouble()).toFloat()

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

                var sample = output.process((sum * drive).toDouble()).toFloat()
                if (transitionLeft > 0) {
                    sample += (transitionStart - sample) * transitionLeft / (sampleRate / 500)
                    transitionLeft--
                }
                outBuffer[i] = sample
                previousSample = sample
            }
        }
    }

    private fun renderModelledVoice(v: VoiceSlot): Float {
        v.age += 1.0 / sampleRate
        if (v.retrigger < v.tremoloUntil) {
            v.tremoloGain = ((v.retrigger - v.age) / .0015).coerceIn(0.0, 1.0).toFloat()
        }
        if (v.age >= v.retrigger && v.age < v.tremoloUntil) {
            v.retrigger += .075
            v.tremoloGain = 1f
            v.attackGain = 0f
            v.apPrevIn = 0f
            v.apPrevOut = 0f
            v.lpPrev = 0f
            excite(v, sampleRate / v.tuning.frequency, false, 0.0, TREMOLO)
        }
        val tuning = v.tuning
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
                MODE_GRACE -> smoothStep(1.0 - (v.movementFrames - v.movementAge) / (sampleRate * .008))
                MODE_SLIDE_OUT -> ((position - .35) / .65).coerceAtLeast(0.0).let { it * it }
                MODE_TRILL -> {
                    val phaseInPeriod = (v.movementAge % v.trillPeriodFrames).toDouble() / v.trillPeriodFrames
                    if (phaseInPeriod < 0.5) 0.0 else 1.0
                }
                else -> smoothStep(position)
            }
            v.movingDelay = v.startDelay + (v.targetDelay - v.startDelay) * eased
            if (v.movementAge < v.movementFrames) v.movementAge++
            if (v.vibratoDepth > 0.0 && localVibScale > 0.0) {
                val onset = ((v.age - .08) / .22).coerceIn(0.0, 1.0)
                v.movingDelay *= exp(-v.vibratoDepth * onset * localVibScale * sin(v.vibratoPhase))
                v.vibratoPhase += 2.0 * PI * 5.5 / sampleRate
                if (v.vibratoPhase >= 2.0 * PI) v.vibratoPhase -= 2.0 * PI
            }
            val moved = v.delayLine.interpolateDelay(v.writePos, v.movingDelay.coerceIn(3.0, delayLength - 3.0))
            if (position == 1.0 && (v.vibratoDepth == 0.0 || localVibScale == 0.0)) {
                val hz = sampleRate / (v.movingDelay + sampleRate / tuning.frequency - tuning.delay)
                tuning.tune(sampleRate, hz, tuning.fundamentalSeconds, tuning.fifthSeconds)
                v.movingDelay = 0.0
                v.apPrevIn = moved
                v.apPrevOut = moved
                v.retuneFade = sampleRate / 1000
            }
            moved
        } else {
            val read = (v.writePos - tuning.whole) and (delayLength - 1)
            val delayed = v.delayLine[read]
            val filtered = tuning.allPass * delayed + v.apPrevIn - tuning.allPass * v.apPrevOut
            v.apPrevIn = delayed
            v.apPrevOut = filtered
            if (v.retuneFade == 0) filtered else {
                val linear = v.delayLine.interpolateDelay(v.writePos, tuning.delay)
                filtered + (linear - filtered) * v.retuneFade-- / (sampleRate / 1000)
            }
        }
        v.lpPrev = apOut + tuning.pole * (v.lpPrev - apOut)
        val nextLoopSample = v.lpPrev * tuning.feedback
        v.delayLine[v.writePos] = nextLoopSample
        v.writePos = (v.writePos + 1) and (delayLength - 1)

        // DC blocker
        val dcOut = nextLoopSample - v.dcPrevIn + dcPole * v.dcPrevOut
        v.dcPrevIn = nextLoopSample
        v.dcPrevOut = dcOut

        var output = dcOut * v.velocityGain * v.tremoloGain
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

    private fun initPluckSlotLocked(slot: VoiceSlot, freq: Double, velocity: Float, stringIndex: Int,
        strummed: Boolean, pickPositionOffset: Double, art: TablatureTechnique) {
        val preset = soundBank
        val harmonic = art == HARMONIC || art.hasNode
        val base = preset.targetT60Sec * (261.63 / freq).pow(0.23).coerceIn(.58, 1.65)
        val seconds = when {
            art == PALM_MUTE -> .42
            art == STACCATO -> .68
            art == LET_RING -> base * 1.35
            harmonic -> base * 1.1
            else -> base
        }
        val brightnessLoss = (0.16 + 0.4 * brightness.coerceIn(0f, 1f))
        val high = seconds * if (art == PALM_MUTE) .14 else brightnessLoss
        slot.tuning.tune(sampleRate, freq, seconds, high)
        slot.stringIndex = stringIndex
        excite(slot, sampleRate / slot.tuning.frequency, strummed, pickPositionOffset, art)
        activate(slot, stringIndex, velocity * .55f, if (strummed) .003 else .0015)
    }

    private fun activate(slot: VoiceSlot, stringIndex: Int, gain: Float, attack: Double) {
        slot.active = true
        slot.isFadingOut = false
        slot.fadeGain = 1f
        slot.fadeCoeff = computeFadeCoeff(sampleRate)
        slot.stringIndex = stringIndex
        slot.ageSamples = ++globalAgeCounter
        slot.age = 0.0
        slot.tremoloUntil = 0.0
        slot.tremoloGain = 1f
        slot.movingDelay = 0.0
        slot.retuneFade = 0
        slot.pitchMode = 0
        slot.vibratoDepth = 0.0
        slot.vibratoPhase = 0.0
        slot.apPrevIn = slot.delayLine[slot.writePos - slot.tuning.whole - 1]
        slot.apPrevOut = slot.delayLine[slot.writePos - 1]
        slot.lpPrev = slot.apPrevOut
        slot.velocityGain = gain
        slot.attackGain = 0f
        slot.attackSeconds = attack
        slot.attackStep = (1.0 / (sampleRate * attack)).toFloat()
        slot.silentSamples = 0
        slot.dcPrevIn = 0f
        slot.dcPrevOut = 0f
    }

    /** Excite the delay line with a plucked string spectrum and a repeatable, band-limited pick attack. */
    private fun excite(slot: VoiceSlot, period: Double, strummed: Boolean, pickOffset: Double, art: TablatureTechnique) {
        val count = (slot.tuning.whole + 3).coerceIn(4, delayLength - 1)
        val harmonic = art == HARMONIC || art.hasNode
        val pick = (soundBank.pickPositionRatio + pickOffset).coerceIn(.025, .95)
        val electric = soundBank.recordings == null
        val stringIndex = slot.stringIndex
        val open = when (stringIndex) {
            0 -> 40
            1 -> 45
            2 -> 50
            3 -> 55
            4 -> 59
            else -> 64
        }
        val lengthRatio = 2.0.pow((slot.midi - open).coerceIn(0, 24) / 12.0)
        val partials = minOf(32, (minOf(8600.0, .40 * sampleRate) / slot.tuning.frequency).toInt()).coerceAtLeast(1)
        slot.delayLine.fill(0f)
        // The excitation spectrum is specified in Hz so a higher output rate never adds noise octaves.
        for (n in 1..partials) {
            val pickup = if (electric && !harmonic) .45 + .55 * abs(InstrumentTone.pickup(n.toDouble(), lengthRatio)) else 1.0
            val amplitude = when {
                art == PINCH_HARM && n == 2 -> .90
                harmonic -> when (n) { 1 -> 1.0; 2 -> .24; 3 -> .06; else -> 0.0 }
                art == PALM_MUTE -> exp(-.55 * (n - 1))
                else -> sin(PI * n * pick) / sin(PI * pick) / n.toDouble().pow(if (strummed) 1.85 else 1.45)
            } * pickup
            if (amplitude == 0.0) continue
            val angle = 2 * PI * n / period
            val c = cos(angle)
            val s = sin(angle)
            // The most recent history should approach the same phase as the first feedback sample.
            var re = amplitude * cos(count * angle)
            var im = -amplitude * sin(count * angle)
            for (i in 0 until count) {
                slot.delayLine[i] += im.toFloat()
                val next = re * c - im * s
                im = im * c + re * s
                re = next
            }
        }
        generatePinkNoiseBurstLocked(count)
        val noiseGain = when {
            art == TAPPED_HARM -> .53f
            harmonic -> .04f
            strummed -> .09f
            else -> .15f
        }
        var peak = .01f
        var mean = 0f
        for (i in 0 until count) {
            val taper = minOf(1f, minOf(i, count - 1 - i) * 8f / count)
            slot.delayLine[i] += noiseGain * noiseScratch[i] * taper
            peak = maxOf(peak, abs(slot.delayLine[i]))
            mean += slot.delayLine[i]
        }
        mean /= count
        for (i in 0 until count) slot.delayLine[i] = (slot.delayLine[i] - mean) * (.72f / peak)
        slot.writePos = count
    }

    private fun initMuteSlotLocked(slot: VoiceSlot, velocity: Float, stringIndex: Int) {
        slot.tuning.tune(sampleRate, 150.0, .07, .025)
        val delay = slot.tuning.whole + 3
        generatePinkNoiseBurstLocked(delay)
        slot.delayLine.fill(0f)
        for (k in 0 until delay) slot.delayLine[k] = noiseScratch[k] * .5f
        slot.writePos = delay
        activate(slot, stringIndex, .42f * velocity, .0007)
    }

    private fun generatePinkNoiseBurstLocked(length: Int) {
        // Fixed excitation clock, independent of playback rate.
        val step = minOf(16000, sampleRate).toDouble() / sampleRate
        var b0 = 0f
        var b1 = 0f
        var b2 = 0f
        for (i in 0 until minOf(delayLength, (length * step).toInt() + 2)) {
            val white = nextWhiteNoise()
            b0 = 0.99765f * b0 + white * 0.0990460f
            b1 = 0.96300f * b1 + white * 0.2965164f
            b2 = 0.57000f * b2 + white * 1.0526913f
            noiseSource[i] = (b0 + b1 + b2 + white * 0.1848f) * 0.22f
        }
        for (i in 0 until length) {
            val position = i * step
            val index = position.toInt()
            noiseScratch[i] = noiseSource[index] + (noiseSource[index + 1] - noiseSource[index]) * (position - index).toFloat()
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

    private fun computeFadeCoeff(fs: Int): Float =
        exp(-4.0f / (FADE_OUT_SEC * fs))

    private fun smoothStep(t: Double): Double {
        val c = t.coerceIn(0.0, 1.0)
        return c * c * (3.0 - 2.0 * c)
    }
}
