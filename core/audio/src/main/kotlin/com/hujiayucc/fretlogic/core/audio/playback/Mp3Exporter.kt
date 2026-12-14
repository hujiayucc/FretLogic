package com.hujiayucc.fretlogic.core.audio.playback

import de.sciss.jump3r.mp3.*
import de.sciss.jump3r.mpg.MPGLib
import java.io.IOException
import java.io.OutputStream

/** Offline MPEG-1 Layer III export. Each export owns its encoder and its bit reservoir. */
object Mp3Exporter {
    const val SAMPLE_RATE = 48_000
    private const val FRAMES = 1152
    private const val BITRATE_KBPS = 192

    fun writeScore(output: OutputStream, renderer: ScorePcmRenderer, checkActive: () -> Unit = {}) {
        require(renderer.sampleRate == SAMPLE_RATE)
        checkActive()
        val encoder = createEncoder()
        val flags = encoder.lame_init()
        try {
            flags.num_channels = 2
            flags.in_samplerate = SAMPLE_RATE
            flags.out_samplerate = SAMPLE_RATE
            flags.mode = MPEGMode.JOINT_STEREO
            flags.VBR = VbrMode.vbr_off
            flags.brate = BITRATE_KBPS
            flags.quality = 3
            flags.bWriteVbrTag = false
            flags.write_id3tag_automatic = false
            check(encoder.lame_init_params(flags) == 0) { "Cannot initialize MP3 encoder" }

            val samples = ShortArray(FRAMES * 2)
            val left = IntArray(FRAMES)
            val right = IntArray(FRAMES)
            // LAME requires room for 1.25 bytes per input frame plus 7200 bytes.
            val encoded = ByteArray(FRAMES * 5 / 4 + 7200)
            fun emit(size: Int) {
                if (size < 0) throw IOException("MP3 encoder failed ($size)")
                if (size > 0) output.write(encoded, 0, size)
            }
            while (!renderer.finished) {
                checkActive()
                val frames = renderer.render(samples) {}
                check(frames > 0) { "Audio renderer stopped before the end of the score" }
                for (i in 0 until frames) {
                    // The integer API expects signed full-scale 32-bit PCM.
                    left[i] = samples[2 * i].toInt() shl 16
                    right[i] = samples[2 * i + 1].toInt() shl 16
                }
                emit(encoder.lame_encode_buffer_int(flags, left, right, frames, encoded, 0, encoded.size))
            }
            checkActive()
            emit(encoder.lame_encode_flush(flags, encoded, 0, encoded.size))
        } finally {
            encoder.lame_close(flags)
        }
    }

    // Use the encoder core directly. The desktop adapter depends on javax.sound.sampled.
    private fun createEncoder(): Lame {
        val lame = Lame()
        val gain = GainAnalysis()
        val bits = BitStream()
        val presets = Presets()
        val params = QuantizePVT()
        val quantize = Quantize()
        val tags = VBRTag()
        val version = Version()
        val id3 = ID3Tag()
        val reservoir = Reservoir()
        val huffman = Takehiro()
        val mpg = MPGLib()
        lame.setModules(gain, bits, presets, params, quantize, tags, version, id3, mpg)
        bits.setModules(gain, mpg, version, tags)
        id3.setModules(bits, version)
        presets.setModules(lame)
        quantize.setModules(bits, reservoir, params, huffman)
        params.setModules(huffman, reservoir, lame.enc.psy)
        reservoir.setModules(bits)
        huffman.setModules(params)
        tags.setModules(lame, bits, version)
        return lame
    }
}
