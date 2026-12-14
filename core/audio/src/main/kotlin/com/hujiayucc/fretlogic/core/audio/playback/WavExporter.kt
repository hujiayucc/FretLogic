package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.audio.engine.KarplusStrongSynth
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.model.StrumMode
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick
import com.hujiayucc.fretlogic.core.theory.model.RhythmPattern
import java.io.File
import java.io.FileOutputStream
import com.hujiayucc.fretlogic.core.audio.model.AudioBitDepth
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Streaming stereo export. The score clock includes count-in and the exact release tail. */
object WavExporter {
    @JvmOverloads
    fun writeScoreStereo16BitWav(file: File, renderer: ScorePcmRenderer, checkActive: () -> Unit = {}) {
        // The reference API intentionally matches the undithered ShortArray renderer byte for byte.
        file.parentFile?.mkdirs()
        val samples = ShortArray(8192)
        val bytes = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        file.outputStream().buffered().use { out ->
            out.write(header(renderer.sampleRate, renderer.remainingFrames, AudioBitDepth.PCM16))
            while (!renderer.finished) {
                checkActive()
                val frames = renderer.render(samples) {}
                check(frames > 0)
                bytes.asShortBuffer().put(samples, 0, frames * 2)
                out.write(bytes.array(), 0, frames * 4)
            }
        }
    }

    fun writeScore(file: File, renderer: ScorePcmRenderer, depth: AudioBitDepth, checkActive: () -> Unit = {}) {
        file.parentFile?.mkdirs()
        val frames = renderer.remainingFrames
        val mix = DoubleArray(8192)
        val encoder = PcmEncoder(depth.wav, mix.size)
        file.outputStream().buffered().use { out ->
            out.write(header(renderer.sampleRate, frames, depth.wav))
            var written = 0L
            while (!renderer.finished) {
                checkActive()
                val count = renderer.renderTimed(mix) { _, _ -> }
                check(count > 0)
                out.write(encoder.encode(mix, 0, count * 2), 0, count * 2 * depth.wav.bytes)
                written += count
            }
            check(written == frames)
        }
    }

    internal fun header(rate: Int, frames: Long, depth: AudioBitDepth): ByteArray {
        val align = 2 * depth.bytes
        val dataSize = Math.multiplyExact(frames, align.toLong())
        val floating = depth == AudioBitDepth.FLOAT32
        val extra = if (floating) 12 else 0
        val rf64 = dataSize > 0xffffffffL - 36 - extra
        val size = 44 + extra + if (rf64) 36 else 0
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put((if (rf64) "RF64" else "RIFF").toByteArray())
            putInt(if (rf64) -1 else (dataSize + size - 8).toInt())
            put("WAVE".toByteArray())
            if (rf64) {
                put("ds64".toByteArray())
                putInt(28)
                putLong(dataSize + size - 8)
                putLong(dataSize)
                putLong(frames)
                putInt(0)
            }
            put("fmt ".toByteArray())
            putInt(16)
            putShort(if (floating) 3 else 1)
            putShort(2)
            putInt(rate)
            putInt(rate * align)
            putShort(align.toShort())
            putShort((depth.bytes * 8).toShort())
            if (floating) {
                put("fact".toByteArray())
                putInt(4)
                putInt(frames.coerceAtMost(0xffffffffL).toInt())
            }
            put("data".toByteArray())
            putInt(if (rf64) -1 else dataSize.toInt())
        }.array()
    }

    fun writeMono16BitWav(file: File, samples: FloatArray, sampleRate: Int) {
        file.parentFile?.mkdirs()
        val dataBytes = samples.size * 2
        val totalSize = 36 + dataBytes

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(totalSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM chunk size
        header.putShort(1) // AudioFormat = 1 (PCM)
        header.putShort(1) // NumChannels = 1 (Mono)
        header.putInt(sampleRate)
        header.putInt(sampleRate * 2) // ByteRate
        header.putShort(2) // BlockAlign
        header.putShort(16) // BitsPerSample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataBytes)

        val pcmBytes = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) {
            val clamped = s.coerceIn(-0.9999f, 0.9999f)
            val pcm = (clamped * 32767f).roundToInt().toShort()
            pcmBytes.putShort(pcm)
        }

        FileOutputStream(file).use { out ->
            out.write(header.array())
            out.write(pcmBytes.array())
        }
    }

    /** Short renders can end while a string is still ringing. Avoid a discontinuity into silence. */
    private fun closeTail(samples: FloatArray, rate: Int): FloatArray {
        val count = minOf(rate / 200, samples.size / 4)
        for (i in 0 until count) {
            val t = i.toFloat() / count
            samples[samples.lastIndex - i] *= t * t * (3 - 2 * t)
        }
        return samples
    }

    fun renderSingleNote(
        midi: Int,
        durationSec: Float,
        sampleRate: Int = 44100,
        preset: SoundBankPreset = SoundBankPreset.ACOUSTIC_STEEL,
        maxVoices: Int = 12,
        velocity: Float = 0.85f
    ): FloatArray {
        val synth = KarplusStrongSynth(sampleRate, maxVoices).apply {
            soundBank = preset
            brightness = preset.brightness
        }
        val totalFrames = (durationSec * sampleRate).roundToInt()
        val out = FloatArray(totalFrames)
        synth.triggerNote(midi = midi, velocity = velocity, stringIndex = 0)
        synth.renderBuffer(out, totalFrames)
        return closeTail(out, sampleRate)
    }

    fun renderVoicingStrum(
        voicing: ChordVoicing,
        durationSec: Float,
        sampleRate: Int = 44100,
        strumMode: StrumMode = StrumMode.DOWN,
        preset: SoundBankPreset = SoundBankPreset.ACOUSTIC_STEEL,
        maxVoices: Int = 12
    ): FloatArray {
        val synth = KarplusStrongSynth(sampleRate, maxVoices).apply {
            soundBank = preset
            brightness = preset.brightness
        }
        val plans = RhythmSequencer.planVoicingStrum(voicing, strumMode)
        val totalFrames = (durationSec * sampleRate).roundToInt()
        val out = FloatArray(totalFrames)
        val scratch = FloatArray(1024)

        val triggerFrames = plans.map { (it.delayMs * sampleRate / 1000f).roundToInt() to it }
        var pos = 0
        while (pos < totalFrames) {
            var nextEvent = totalFrames
            for ((tf, plan) in triggerFrames) {
                if (tf == pos) {
                    synth.triggerPluck(plan)
                } else if (tf in (pos + 1) until nextEvent) {
                    nextEvent = tf
                }
            }
            val chunk = (nextEvent - pos).coerceAtMost(scratch.size)
            synth.renderBuffer(scratch, chunk)
            System.arraycopy(scratch, 0, out, pos, chunk)
            pos += chunk
        }
        return closeTail(out, sampleRate)
    }

    fun renderRapidVoicingSwitch(
        first: ChordVoicing,
        second: ChordVoicing,
        switchAtSec: Float,
        totalDurationSec: Float,
        sampleRate: Int = 44100
    ): FloatArray {
        val synth = KarplusStrongSynth(sampleRate, 12)
        val totalFrames = (totalDurationSec * sampleRate).roundToInt()
        val switchFrame = (switchAtSec * sampleRate).roundToInt().coerceIn(0, totalFrames)
        val out = FloatArray(totalFrames)
        val scratch = FloatArray(1024)

        val firstPlans = RhythmSequencer.planVoicingStrum(first, StrumMode.DOWN)
            .map { (it.delayMs * sampleRate / 1000f).roundToInt() to it }
            .filter { (frame, _) -> frame < switchFrame }
        val secondPlans = RhythmSequencer.planVoicingStrum(second, StrumMode.DOWN)
            .map { (switchFrame + (it.delayMs * sampleRate / 1000f).roundToInt()) to it }

        var pos = 0
        var switched = false
        while (pos < totalFrames) {
            if (!switched && pos == switchFrame) {
                synth.dampForVoicing(second)
                switched = true
            }
            for ((tf, p) in firstPlans) {
                if (tf == pos) synth.triggerPluck(p)
            }
            for ((tf, p) in secondPlans) {
                if (tf == pos) synth.triggerPluck(p)
            }

            var nextEvent = totalFrames
            if (!switched && switchFrame in (pos + 1) until nextEvent) nextEvent = switchFrame
            for ((tf, _) in firstPlans) if (tf in (pos + 1) until nextEvent) nextEvent = tf
            for ((tf, _) in secondPlans) if (tf in (pos + 1) until nextEvent) nextEvent = tf

            val chunk = (nextEvent - pos).coerceAtMost(scratch.size)
            synth.renderBuffer(scratch, chunk)
            System.arraycopy(scratch, 0, out, pos, chunk)
            pos += chunk
        }
        return closeTail(out, sampleRate)
    }

    fun renderProgression(
        voicings: List<ChordVoicing>,
        pattern: RhythmPattern,
        bpm: Int,
        durationSec: Float,
        sampleRate: Int = 44100,
        maxVoices: Int = 12,
        countIn: Boolean = false,
        metronome: Boolean = false,
        ticksOut: MutableList<PlaybackTick>? = null
    ): FloatArray {
        val synth = KarplusStrongSynth(sampleRate, maxVoices)
        val timeline = RhythmSequencer.ProgressionTimeline(
            voicings = voicings,
            pattern = pattern,
            bpm = bpm,
            loop = false,
            sampleRate = sampleRate,
            countInEnabled = countIn,
            metronomeEnabled = metronome
        )
        val totalFrames = (durationSec * sampleRate).roundToInt()
        val out = FloatArray(totalFrames)
        val scratch = FloatArray(1024)
        var pos = 0
        while (pos < totalFrames && !timeline.finished) {
            val chunk = (totalFrames - pos).coerceAtMost(scratch.size)
            timeline.renderFrames(synth, scratch, chunk) { tick ->
                ticksOut?.add(tick)
            }
            System.arraycopy(scratch, 0, out, pos, chunk)
            pos += chunk
        }
        if (pos < totalFrames) {
            // Render trailing decay
            while (pos < totalFrames) {
                val chunk = (totalFrames - pos).coerceAtMost(scratch.size)
                synth.renderBuffer(scratch, chunk)
                System.arraycopy(scratch, 0, out, pos, chunk)
                pos += chunk
            }
        }
        return closeTail(out, sampleRate)
    }
}
