package com.hujiayucc.fretlogic.core.audio.playback

import com.hujiayucc.fretlogic.core.audio.engine.KarplusStrongSynth
import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.model.StrumMode
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.PlaybackTick
import com.hujiayucc.fretlogic.core.theory.model.RhythmPattern
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Pure JVM offline audio renderer & 16-bit PCM WAV exporter for automated DSP verification.
 */
object WavExporter {

    /** Renders a non-looping score to a 48 kHz-compatible stereo PCM WAV file. */
    fun writeScoreStereo16BitWav(file: File, renderer: ScorePcmRenderer) {
        file.parentFile?.mkdirs()
        val rawPcm = File.createTempFile("fretlogic-score-", ".pcm", file.parentFile)
        try {
            var dataBytes = 0L
            FileOutputStream(rawPcm).buffered().use { output ->
                val samples = ShortArray(2048)
                while (!renderer.finished) {
                    val frames = renderer.render(samples) { }
                    if (frames <= 0) break
                    val chunkBytes = frames.toLong() * 4
                    if (dataBytes + chunkBytes > Int.MAX_VALUE - 36L) {
                        throw IOException("Rendered WAV exceeds the supported file size")
                    }
                    val pcm = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
                    repeat(frames * 2) { pcm.putShort(samples[it]) }
                    output.write(pcm.array())
                    dataBytes += chunkBytes
                }
            }
            val byteCount = dataBytes.toInt()
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(36 + byteCount)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16)
                putShort(1)
                putShort(2)
                putInt(renderer.sampleRate)
                putInt(renderer.sampleRate * 4)
                putShort(4)
                putShort(16)
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(byteCount)
            }
            FileOutputStream(file).use { output ->
                output.write(header.array())
                rawPcm.inputStream().buffered().use { it.copyTo(output) }
            }
        } finally {
            rawPcm.delete()
        }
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
