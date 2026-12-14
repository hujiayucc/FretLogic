package com.hujiayucc.fretlogic.core.transcribe.decode

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.hujiayucc.fretlogic.core.transcribe.api.AudioDecoder
import com.hujiayucc.fretlogic.core.transcribe.api.StereoPcm
import com.hujiayucc.fretlogic.core.transcribe.inference.BasicPitchConstants
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

class AudioTooLongException(val durationSec: Double, val maxDurationSec: Double) :
    IllegalArgumentException("Audio duration %.1fs exceeds limit %.1fs".format(durationSec, maxDurationSec))

class MediaCodecAudioDecoder(
    private val context: Context,
    private val resampleQuality: Int = 5
) : AudioDecoder {

    override suspend fun decodeToMono22050(
        uri: String,
        maxDurationSec: Double,
        clipStartSec: Double?,
        clipEndSec: Double?,
        onProgress: (Float) -> Unit
    ): FloatArray {
        val targetRate = BasicPitchConstants.AUDIO_SAMPLE_RATE
        val maxTargetSamples = (maxDurationSec * targetRate).toInt()
        val chunks = ArrayList<FloatArray>(256)
        var totalSamples = 0
        var resampler: SpeexResampler? = null
        var currentRate = 0

        try {
            decodePcmStream(
                uri = uri,
                maxDurationSec = maxDurationSec,
                clipStartSec = clipStartSec,
                clipEndSec = clipEndSec,
                onProgress = onProgress
            ) { buffer, sampleRate, channelCount, pcmEncoding ->
                if (sampleRate != currentRate) {
                    resampler?.close()
                    resampler = if (sampleRate != targetRate) {
                        SpeexResampler(sampleRate, targetRate, resampleQuality)
                    } else null
                    currentRate = sampleRate
                }
                val monoChunk = decodePcmToMonoFloat(buffer, channelCount, pcmEncoding)
                val out = resampler?.process(monoChunk) ?: monoChunk
                if (out.isNotEmpty()) {
                    val remaining = maxTargetSamples - totalSamples
                    if (remaining <= 0) {
                        throw AudioTooLongException(totalSamples.toDouble() / targetRate, maxDurationSec)
                    }
                    val toKeep = if (out.size > remaining) out.copyOf(remaining) else out
                    chunks += toKeep
                    totalSamples += toKeep.size
                }
            }
            val flushed = resampler?.flush()
            if (flushed != null && flushed.isNotEmpty()) {
                val remaining = maxTargetSamples - totalSamples
                if (remaining > 0) {
                    val toKeep = if (flushed.size > remaining) flushed.copyOf(remaining) else flushed
                    chunks += toKeep
                    totalSamples += toKeep.size
                }
            }
        } finally {
            resampler?.close()
        }

        val output = FloatArray(totalSamples)
        var offset = 0
        for (c in chunks) {
            System.arraycopy(c, 0, output, offset, c.size)
            offset += c.size
        }
        return output
    }

    override suspend fun decodeToStereo44100(
        uri: String,
        maxDurationSec: Double,
        clipStartSec: Double?,
        clipEndSec: Double?,
        onProgress: (Float) -> Unit
    ): StereoPcm {
        val targetRate = 44100
        val maxTargetSamples = (maxDurationSec * targetRate).toInt()
        val leftChunks = ArrayList<FloatArray>(256)
        val rightChunks = ArrayList<FloatArray>(256)
        var totalSamples = 0
        var leftResampler: SpeexResampler? = null
        var rightResampler: SpeexResampler? = null
        var currentRate = 0

        try {
            decodePcmStream(
                uri = uri,
                maxDurationSec = maxDurationSec,
                clipStartSec = clipStartSec,
                clipEndSec = clipEndSec,
                onProgress = onProgress
            ) { buffer, sampleRate, channelCount, pcmEncoding ->
                if (sampleRate != currentRate) {
                    leftResampler?.close()
                    rightResampler?.close()
                    if (sampleRate != targetRate) {
                        leftResampler = SpeexResampler(sampleRate, targetRate, resampleQuality)
                        rightResampler = SpeexResampler(sampleRate, targetRate, resampleQuality)
                    } else {
                        leftResampler = null
                        rightResampler = null
                    }
                    currentRate = sampleRate
                }
                val (leftRaw, rightRaw) = decodePcmToStereoFloat(buffer, channelCount, pcmEncoding)
                val leftOut = leftResampler?.process(leftRaw) ?: leftRaw
                val rightOut = rightResampler?.process(rightRaw) ?: rightRaw
                val count = minOf(leftOut.size, rightOut.size)
                if (count > 0) {
                    val remaining = maxTargetSamples - totalSamples
                    if (remaining <= 0) {
                        throw AudioTooLongException(totalSamples.toDouble() / targetRate, maxDurationSec)
                    }
                    val keep = minOf(count, remaining)
                    leftChunks += if (leftOut.size == keep) leftOut else leftOut.copyOf(keep)
                    rightChunks += if (rightOut.size == keep) rightOut else rightOut.copyOf(keep)
                    totalSamples += keep
                }
            }
            val flushedL = leftResampler?.flush()
            val flushedR = rightResampler?.flush()
            if (flushedL != null && flushedR != null) {
                val count = minOf(flushedL.size, flushedR.size)
                val remaining = maxTargetSamples - totalSamples
                val keep = minOf(count, remaining)
                if (keep > 0) {
                    leftChunks += if (flushedL.size == keep) flushedL else flushedL.copyOf(keep)
                    rightChunks += if (flushedR.size == keep) flushedR else flushedR.copyOf(keep)
                    totalSamples += keep
                }
            }
        } finally {
            leftResampler?.close()
            rightResampler?.close()
        }

        val leftMerged = FloatArray(totalSamples)
        val rightMerged = FloatArray(totalSamples)
        var offset = 0
        for (i in leftChunks.indices) {
            val l = leftChunks[i]
            val r = rightChunks[i]
            System.arraycopy(l, 0, leftMerged, offset, l.size)
            System.arraycopy(r, 0, rightMerged, offset, r.size)
            offset += l.size
        }
        return StereoPcm(leftMerged, rightMerged, targetRate)
    }

    /** Stream only the selected PCM frames. No original metadata or out-of-range audio travels. */
    suspend fun writeClip(uri: String, start: Double, duration: Double, file: java.io.File) {
        require(duration > 0 && duration <= 601)
        java.io.RandomAccessFile(file, "rw").use { output ->
            output.setLength(0)
            output.seek(44)
            var rate = 0
            decodePcmStream(uri, 601.0, start, start + duration, {}) { buffer, hz, channels, encoding ->
                require(rate == 0 || rate == hz)
                rate = hz
                val (left, right) = decodePcmToStereoFloat(buffer, channels, encoding)
                val bytes = ByteBuffer.allocate(left.size * 4).order(ByteOrder.LITTLE_ENDIAN)
                for (i in left.indices) {
                    bytes.putShort((left[i].coerceIn(-1f, 1f) * 32767).roundToInt().toShort())
                    bytes.putShort((right[i].coerceIn(-1f, 1f) * 32767).roundToInt().toShort())
                }
                output.write(bytes.array())
            }
            val size = (output.length() - 44).toInt()
            require(size > 0 && kotlin.math.abs(size / 4.0 / rate - duration) < 0.15)
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray()).putInt(size + 36).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(2).putInt(rate).putInt(rate * 4)
                .putShort(4).putShort(16).put("data".toByteArray()).putInt(size)
            output.seek(0)
            output.write(header.array())
        }
    }

    private suspend fun decodePcmStream(
        uri: String,
        maxDurationSec: Double,
        clipStartSec: Double?,
        clipEndSec: Double?,
        onProgress: (Float) -> Unit,
        onPcmChunk: (buffer: ByteBuffer, sampleRate: Int, channelCount: Int, pcmEncoding: Int) -> Unit
    ) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        try {
            extractor.setDataSource(context, Uri.parse(uri), null)
            val trackIndex = findAudioTrack(extractor)
                ?: throw IllegalArgumentException("No audio track found in: $uri")
            extractor.selectTrack(trackIndex)

            val trackFormat = extractor.getTrackFormat(trackIndex)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalArgumentException("Missing MIME type")
            val totalDurationUs = if (trackFormat.containsKey(MediaFormat.KEY_DURATION)) {
                trackFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            val startUs = ((clipStartSec ?: 0.0).coerceAtLeast(0.0) * 1_000_000.0).toLong()
            val endUs = clipEndSec?.let { (it * 1_000_000.0).toLong() }
                ?.takeIf { it > startUs }

            val effectiveDurationUs = when {
                endUs != null && totalDurationUs > 0L -> (minOf(endUs, totalDurationUs) - startUs).coerceAtLeast(0L)
                endUs != null -> (endUs - startUs).coerceAtLeast(0L)
                totalDurationUs > 0L -> (totalDurationUs - startUs).coerceAtLeast(0L)
                else -> 0L
            }
            val effectiveDurationSec = effectiveDurationUs / 1_000_000.0
            if (effectiveDurationSec > maxDurationSec) {
                throw AudioTooLongException(effectiveDurationSec, maxDurationSec)
            }

            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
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
                        val sampleTimeUs = extractor.sampleTime
                        if (read < 0 || (endUs != null && sampleTimeUs > endUs + 250_000L)) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, read, sampleTimeUs, 0)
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
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        val ptsUs = bufferInfo.presentationTimeUs
                        if (outBuf != null && bufferInfo.size > 0 && (endUs == null || ptsUs < endUs)) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val chunkDurationUs = estimateBufferDurationUs(
                                byteSize = bufferInfo.size,
                                sampleRate = sampleRate,
                                channels = channelCount,
                                pcmEncoding = pcmEncoding
                            )
                            val bufEndUs = ptsUs + chunkDurationUs
                            if (bufEndUs > startUs) {
                                trimBufferByTimeIfNeeded(
                                    buffer = outBuf,
                                    ptsUs = ptsUs,
                                    clipStartUs = startUs,
                                    clipEndUs = endUs,
                                    sampleRate = sampleRate,
                                    channels = channelCount,
                                    pcmEncoding = pcmEncoding
                                )?.let { sliced ->
                                    onPcmChunk(sliced, sampleRate, channelCount, pcmEncoding)
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)

                        if (effectiveDurationUs > 0L) {
                            val elapsed = (ptsUs - startUs).coerceAtLeast(0L)
                            onProgress((elapsed.toFloat() / effectiveDurationUs).coerceIn(0f, 0.99f))
                        }
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 ||
                            (endUs != null && ptsUs >= endUs)
                        ) {
                            outputDone = true
                        }
                    }
                }
            }
            onProgress(1f)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }

    private fun bytesPerSample(pcmEncoding: Int): Int = when (pcmEncoding) {
        AudioFormat.ENCODING_PCM_FLOAT -> 4
        AudioFormat.ENCODING_PCM_8BIT -> 1
        else -> 2
    }

    private fun estimateBufferDurationUs(
        byteSize: Int,
        sampleRate: Int,
        channels: Int,
        pcmEncoding: Int
    ): Long {
        val frameBytes = bytesPerSample(pcmEncoding) * channels.coerceAtLeast(1)
        val frames = byteSize / frameBytes.coerceAtLeast(1)
        return (frames * 1_000_000L) / sampleRate.coerceAtLeast(1)
    }

    private fun trimBufferByTimeIfNeeded(
        buffer: ByteBuffer,
        ptsUs: Long,
        clipStartUs: Long,
        clipEndUs: Long?,
        sampleRate: Int,
        channels: Int,
        pcmEncoding: Int
    ): ByteBuffer? {
        val frameBytes = bytesPerSample(pcmEncoding) * channels.coerceAtLeast(1)
        val totalFrames = buffer.remaining() / frameBytes
        if (totalFrames <= 0) return null

        val skipFrames = if (ptsUs < clipStartUs) {
            (((clipStartUs - ptsUs) / 1_000_000.0) * sampleRate).roundToInt().coerceIn(0, totalFrames)
        } else 0

        val keepUntilFrame = if (clipEndUs != null) {
            (((clipEndUs - ptsUs) / 1_000_000.0) * sampleRate).roundToInt().coerceIn(0, totalFrames)
        } else totalFrames

        if (keepUntilFrame <= skipFrames) return null
        val dup = buffer.slice()
        dup.position(skipFrames * frameBytes)
        dup.limit(keepUntilFrame * frameBytes)
        return dup.slice()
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

    private fun decodePcmToStereoFloat(
        buffer: ByteBuffer,
        channels: Int,
        pcmEncoding: Int
    ): Pair<FloatArray, FloatArray> {
        val ch = channels.coerceAtLeast(1)
        val ordered = buffer.slice().order(ByteOrder.LITTLE_ENDIAN)
        return when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val fb = ordered.asFloatBuffer()
                val frames = fb.remaining() / ch
                val left = FloatArray(frames)
                val right = FloatArray(frames)
                for (i in 0 until frames) {
                    val l = fb.get().coerceIn(-1f, 1f)
                    val r = if (ch > 1) fb.get().coerceIn(-1f, 1f) else l
                    for (extra in 2 until ch) fb.get()
                    left[i] = l
                    right[i] = r
                }
                left to right
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                val frames = ordered.remaining() / ch
                val left = FloatArray(frames)
                val right = FloatArray(frames)
                for (i in 0 until frames) {
                    val l = (((ordered.get().toInt() and 0xFF) - 128) / 128f).coerceIn(-1f, 1f)
                    val r = if (ch > 1) (((ordered.get().toInt() and 0xFF) - 128) / 128f).coerceIn(-1f, 1f) else l
                    for (extra in 2 until ch) ordered.get()
                    left[i] = l
                    right[i] = r
                }
                left to right
            }
            else -> {
                val sb = ordered.asShortBuffer()
                val frames = sb.remaining() / ch
                val left = FloatArray(frames)
                val right = FloatArray(frames)
                for (i in 0 until frames) {
                    val l = (sb.get() / 32768f).coerceIn(-1f, 1f)
                    val r = if (ch > 1) (sb.get() / 32768f).coerceIn(-1f, 1f) else l
                    for (extra in 2 until ch) sb.get()
                    left[i] = l
                    right[i] = r
                }
                left to right
            }
        }
    }
}
