package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.transcribe.decode.SpeexResampler
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpeexResamplerChirpTest {

    @Test
    fun chirp44100To22050AttenuatesAboveNyquistWithoutAliasing() {
        verifyChirpAntiAliasing(inSampleRate = 44100)
    }

    @Test
    fun chirp48000To22050AttenuatesAboveNyquistWithoutAliasing() {
        verifyChirpAntiAliasing(inSampleRate = 48000)
    }

    @Test
    fun highFrequencyTone16kHzIsSuppressedByOver40dB() {
        for (inRate in intArrayOf(44100, 48000)) {
            val totalIn = inRate * 2
            val passTone = FloatArray(totalIn) { i -> 0.8f * sin(2.0 * PI * 1000.0 * i / inRate).toFloat() }
            val stopTone = FloatArray(totalIn) { i -> 0.8f * sin(2.0 * PI * 16000.0 * i / inRate).toFloat() }

            val outPass = resampleInChunks(passTone, inRate, 22050, quality = 5)
            val outStop = resampleInChunks(stopTone, inRate, 22050, quality = 5)

            // Skip initial 100ms filter transient
            val skip = 2205
            val rmsPass = rms(outPass, skip, outPass.size)
            val rmsStop = rms(outStop, skip, outStop.size)
            val attenuationDb = 20.0 * log10(rmsPass / rmsStop.coerceAtLeast(1e-9))

            assertTrue(rmsPass > 0.45, "1kHz passband RMS too low at $inRate Hz: $rmsPass")
            assertTrue(
                attenuationDb > 40.0,
                "Expected >40 dB attenuation at 16kHz from $inRate Hz, got $attenuationDb dB"
            )
        }
    }

    private fun verifyChirpAntiAliasing(inSampleRate: Int) {
        val durationSec = 4.0
        val totalIn = (inSampleRate * durationSec).toInt()
        val f0 = 200.0
        val f1 = 20_000.0
        val sweepRate = (f1 - f0) / durationSec

        // Linear chirp x(t) = 0.8 * sin(2*pi*(f0*t + 0.5*k*t^2))
        val input = FloatArray(totalIn) { idx ->
            val t = idx.toDouble() / inSampleRate
            val phase = 2.0 * PI * (f0 * t + 0.5 * sweepRate * t * t)
            (0.8 * sin(phase)).toFloat()
        }

        val out22050 = resampleInChunks(input, inSampleRate, 22050, quality = 5)
        val expectedOutLen = (totalIn * 22050.0 / inSampleRate).toInt()
        assertTrue(
            kotlin.math.abs(out22050.size - expectedOutLen) < 256,
            "Unexpected resampled size ${out22050.size} vs $expectedOutLen"
        )

        // [0.2s, 1.4s] -> f(t) in [1.1kHz, 6.5kHz], cleanly inside passband
        val passStart = (0.2 * 22050).toInt()
        val passEnd = (1.4 * 22050).toInt()
        val passRms = rms(out22050, passStart, passEnd)

        // [2.8s, 3.8s] -> f(t) in [12.8kHz, 17.3kHz], strictly above 11.025kHz Nyquist
        val stopStart = (2.8 * 22050).toInt()
        val stopEnd = (3.8 * 22050).toInt().coerceAtMost(out22050.size)
        val stopRms = rms(out22050, stopStart, stopEnd)

        val suppressionDb = 20.0 * log10(passRms / stopRms.coerceAtLeast(1e-9))
        assertTrue(passRms > 0.45, "Passband RMS too low: $passRms")
        assertTrue(
            suppressionDb > 35.0,
            "Expected >35 dB alias suppression above 11.025kHz from $inSampleRate Hz, got $suppressionDb dB"
        )
    }

    private fun resampleInChunks(input: FloatArray, inRate: Int, outRate: Int, quality: Int): FloatArray {
        val chunkSize = 1024
        val chunks = ArrayList<FloatArray>()
        var total = 0
        SpeexResampler(inRate, outRate, quality).use { resampler ->
            val buf = FloatArray(chunkSize)
            var offset = 0
            while (offset < input.size) {
                val n = minOf(chunkSize, input.size - offset)
                System.arraycopy(input, offset, buf, 0, n)
                val out = resampler.process(buf, n)
                if (out.isNotEmpty()) {
                    chunks += out
                    total += out.size
                }
                offset += n
            }
        }
        val merged = FloatArray(total)
        var pos = 0
        for (c in chunks) {
            System.arraycopy(c, 0, merged, pos, c.size)
            pos += c.size
        }
        assertEquals(total, pos)
        return merged
    }

    private fun rms(samples: FloatArray, start: Int, end: Int): Double {
        var sumSq = 0.0
        val count = (end - start).coerceAtLeast(1)
        for (i in start until end) {
            val v = samples[i].toDouble()
            sumSq += v * v
        }
        return sqrt(sumSq / count)
    }
}
