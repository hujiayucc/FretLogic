package com.hujiayucc.fretlogic.core.transcribe.decode

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.hujiayucc.fretlogic.core.transcribe.api.AudioDecoder
import com.hujiayucc.fretlogic.core.transcribe.inference.BasicPitchConstants
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudioTooLongException(val durationSec: Double, val maxDurationSec: Double) :
    IllegalArgumentException("Audio duration %.1fs exceeds limit %.1fs".format(durationSec, maxDurationSec))

class MediaCodecAudioDecoder(
    private val context: Context,
    private val resampleQuality: Int = 5
) : AudioDecoder {

    override suspend fun decodeToMono22050(
        uri: String,
        maxDurationSec: Double,
        onProgress: (Float) -> Unit
    ): FloatArray {
        val targetRate = BasicPitchConstants.AUDIO_SAMPLE_RATE
        val maxTargetSamples = (maxDurationSec * targetRate).toInt()

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var resampler: SpeexResampler? = null

        try {
            extractor.setDataSource(context, Uri.parse(uri), null)
            val trackIndex = findAudioTrack(extractor)
                ?: throw IllegalArgumentException("No audio track found in: $uri")
            extractor.selectTrack(trackIndex)

            val trackFormat = extractor.getTrackFormat(trackIndex)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalArgumentException("Missing MIME type")
            val durationUs = if (trackFormat.containsKey(MediaFormat.KEY_DURATION)) {
                trackFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            val durationSec = durationUs / 1_000_000.0
            if (durationSec > maxDurationSec) {
                throw AudioTooLongException(durationSec, maxDurationSec)
            }

            var sampleRate = trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var pcmEncoding = if (trackFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                trackFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(trackFormat, null, null, 0)
                start()
            }

            val chunks = ArrayList<FloatArray>(256)
            var totalSamples = 0
            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                currentCoroutineContext().ensureActive()

                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val read = extractor.readSampleData(inBuf, 0)
                        if (read < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                when (val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val fmt = codec.outputFormat
                        sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channelCount = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        pcmEncoding = if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else {
                            AudioFormat.ENCODING_PCM_16BIT
                        }
                        resampler?.close()
                        resampler = if (sampleRate != targetRate) {
                            SpeexResampler(sampleRate, targetRate, resampleQuality)
                        } else {
                            null
                        }
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val monoChunk = decodePcmToMonoFloat(outBuf, channelCount, pcmEncoding)

                            if (resampler == null && sampleRate != targetRate) {
                                resampler = SpeexResampler(sampleRate, targetRate, resampleQuality)
                            }
                            val resampled = resampler?.process(monoChunk) ?: monoChunk
                            if (resampled.isNotEmpty()) {
                                val remaining = maxTargetSamples - totalSamples
                                if (remaining <= 0) {
                                    throw AudioTooLongException(totalSamples.toDouble() / targetRate, maxDurationSec)
                                }
                                val toKeep = if (resampled.size > remaining) resampled.copyOf(remaining) else resampled
                                chunks += toKeep
                                totalSamples += toKeep.size
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)

                        if (durationUs > 0L) {
                            onProgress((bufferInfo.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 0.99f))
                        }
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            onProgress(1f)
            val output = FloatArray(totalSamples)
            var offset = 0
            for (c in chunks) {
                System.arraycopy(c, 0, output, offset, c.size)
                offset += c.size
            }
            return output
        } finally {
            resampler?.close()
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun findAudioTrack(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
            if (mime != null && mime.startsWith("audio/")) return i
        }
        return null
    }

    private fun decodePcmToMonoFloat(
        buffer: ByteBuffer,
        channels: Int,
        pcmEncoding: Int
    ): FloatArray {
        val ch = channels.coerceAtLeast(1)
        val ordered = buffer.slice().order(ByteOrder.LITTLE_ENDIAN)
        return when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val fb = ordered.asFloatBuffer()
                val frames = fb.remaining() / ch
                FloatArray(frames) {
                    var sum = 0f
                    for (c in 0 until ch) sum += fb.get()
                    (sum / ch).coerceIn(-1f, 1f)
                }
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                val frames = ordered.remaining() / ch
                FloatArray(frames) {
                    var sum = 0f
                    for (c in 0 until ch) {
                        val unsigned = ordered.get().toInt() and 0xFF
                        sum += (unsigned - 128) / 128f
                    }
                    (sum / ch).coerceIn(-1f, 1f)
                }
            }
            else -> {
                val sb = ordered.asShortBuffer()
                val frames = sb.remaining() / ch
                FloatArray(frames) {
                    var sum = 0f
                    for (c in 0 until ch) sum += sb.get() / 32768f
                    (sum / ch).coerceIn(-1f, 1f)
                }
            }
        }
    }
}
