package com.hujiayucc.fretlogic.core.transcribe.decode

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.hujiayucc.fretlogic.core.transcribe.inference.BasicPitchConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

class MicAudioRecorder {

    @SuppressLint("MissingPermission")
    suspend fun recordToWav(
        outputFile: File,
        onLevel: (Float) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        val sampleRate = BasicPitchConstants.AUDIO_SAMPLE_RATE
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val sources = intArrayOf(
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        var recorder: AudioRecord? = null
        for (source in sources) {
            val candidate = try {
                AudioRecord(
                    source,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            } catch (_: Exception) {
                null
            }
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                recorder = candidate
                break
            } else {
                candidate?.release()
            }
        }
        val activeRecorder = checkNotNull(recorder) { "AudioRecord init failed" }

        outputFile.parentFile?.mkdirs()
        var totalPcmBytes = 0L
        val shortBuf = ShortArray(minBuf / 2)
        val byteBuf = ByteArray(shortBuf.size * 2)

        RandomAccessFile(outputFile, "rw").use { raf ->
            raf.setLength(0)
            raf.write(ByteArray(44))
            try {
                activeRecorder.startRecording()
                while (isActive) {
                    val read = activeRecorder.read(shortBuf, 0, shortBuf.size)
                    if (read > 0) {
                        var peak = 0
                        for (i in 0 until read) {
                            val s = shortBuf[i].toInt()
                            peak = max(peak, abs(s))
                            byteBuf[i * 2] = (s and 0xFF).toByte()
                            byteBuf[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
                        }
                        raf.write(byteBuf, 0, read * 2)
                        totalPcmBytes += read * 2L
                        onLevel((peak / 32768f).coerceIn(0f, 1f))
                    }
                }
            } finally {
                try { activeRecorder.stop() } catch (_: Exception) {}
                activeRecorder.release()
                writeWavHeader(raf, sampleRate, totalPcmBytes)
            }
        }
        outputFile
    }

    private fun writeWavHeader(raf: RandomAccessFile, sampleRate: Int, pcmBytes: Long) {
        val byteRate = sampleRate * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt((36 + pcmBytes).toInt())
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(pcmBytes.toInt())
        }
        raf.seek(0)
        raf.write(header.array())
    }
}
