package com.hujiayucc.fretlogic.core.transcribe.inference

import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

object BasicPitchConstants {
    const val AUDIO_SAMPLE_RATE = 22050
    const val FFT_HOP = 256
    const val AUDIO_N_SAMPLES = 43844
    const val ANNOT_N_FRAMES = 172
    const val N_FREQ_BINS_NOTES = 88
    const val MIDI_OFFSET = 21
    const val N_OVERLAPPING_FRAMES = 30
    const val HALF_OVERLAP_FRAMES = N_OVERLAPPING_FRAMES / 2
    const val OVERLAP_LEN = N_OVERLAPPING_FRAMES * FFT_HOP
    const val HOP_SIZE = AUDIO_N_SAMPLES - OVERLAP_LEN
    const val HEAD_PAD_SAMPLES = OVERLAP_LEN / 2
    const val FRAME_DURATION_SEC = FFT_HOP.toDouble() / AUDIO_SAMPLE_RATE.toDouble()
}

data class BasicPitchWindowOutput(
    val note: Array<FloatArray>,
    val onset: Array<FloatArray>
)

object BasicPitchPostProcessor {

    fun buildPaddedAudio(pcm22050: FloatArray): FloatArray {
        val headPad = BasicPitchConstants.HEAD_PAD_SAMPLES
        val nSamples = BasicPitchConstants.AUDIO_N_SAMPLES
        val hop = BasicPitchConstants.HOP_SIZE

        val minLen = headPad + pcm22050.size
        val windowCount = if (minLen <= nSamples) {
            1
        } else {
            1 + ceil((minLen - nSamples).toDouble() / hop.toDouble()).toInt()
        }
        val totalLen = nSamples + (windowCount - 1) * hop
        val padded = FloatArray(totalLen)
        System.arraycopy(pcm22050, 0, padded, headPad, pcm22050.size)
        return padded
    }

    fun windowCountForPadded(paddedLength: Int): Int {
        if (paddedLength <= BasicPitchConstants.AUDIO_N_SAMPLES) return 1
        return 1 + (paddedLength - BasicPitchConstants.AUDIO_N_SAMPLES) / BasicPitchConstants.HOP_SIZE
    }

    fun unwrapOutput(
        windows: List<Array<FloatArray>>,
        originalSampleCount: Int
    ): Array<FloatArray> {
        if (windows.isEmpty()) return emptyArray()
        val half = BasicPitchConstants.HALF_OVERLAP_FRAMES
        val validFramesPerWindow = BasicPitchConstants.ANNOT_N_FRAMES - 2 * half
        val totalRawFrames = windows.size * validFramesPerWindow
        val expectedFrames = ceil(originalSampleCount.toDouble() / BasicPitchConstants.FFT_HOP).toInt()
            .coerceIn(1, totalRawFrames)

        val result = Array(expectedFrames) { FloatArray(BasicPitchConstants.N_FREQ_BINS_NOTES) }
        var outIdx = 0
        for (win in windows) {
            for (f in half until (BasicPitchConstants.ANNOT_N_FRAMES - half)) {
                if (outIdx >= expectedFrames) break
                System.arraycopy(win[f], 0, result[outIdx], 0, BasicPitchConstants.N_FREQ_BINS_NOTES)
                outIdx++
            }
            if (outIdx >= expectedFrames) break
        }
        return result
    }

    fun decodeNotes(
        frames: Array<FloatArray>,
        onsets: Array<FloatArray>,
        onsetThreshold: Float = 0.50f,
        frameThreshold: Float = 0.30f,
        minNoteDurationMs: Int = 60,
        energyToleranceFrames: Int = 2,
        melodiaTrick: Boolean = true
    ): List<RawNoteEvent> {
        val nFrames = min(frames.size, onsets.size)
        if (nFrames == 0) return emptyList()
        val nBins = BasicPitchConstants.N_FREQ_BINS_NOTES
        val minNoteLenFrames = max(
            1,
            (minNoteDurationMs / 1000.0 / BasicPitchConstants.FRAME_DURATION_SEC).toInt()
        )

        val remainingEnergy = Array(nFrames) { t -> frames[t].copyOf() }
        val notes = mutableListOf<RawNoteEvent>()

        val onsetPeaks = mutableListOf<Pair<Int, Int>>()
        for (t in 0 until nFrames) {
            for (p in 0 until nBins) {
                val v = onsets[t][p]
                if (v < onsetThreshold) continue
                val prev = if (t > 0) onsets[t - 1][p] else 0f
                val next = if (t + 1 < nFrames) onsets[t + 1][p] else 0f
                if (v >= prev && v >= next) {
                    onsetPeaks += t to p
                }
            }
        }

        for ((startFrame, bin) in onsetPeaks.asReversed()) {
            var i = startFrame + 1
            var belowCount = 0
            var peakConf = max(onsets[startFrame][bin], remainingEnergy[startFrame][bin])

            while (i < nFrames) {
                val e = remainingEnergy[i][bin]
                if (e >= frameThreshold) {
                    belowCount = 0
                    if (e > peakConf) peakConf = e
                } else {
                    belowCount++
                    if (belowCount > energyToleranceFrames) break
                }
                i++
            }
            val endFrame = (i - belowCount).coerceAtLeast(startFrame + 1)
            val durFrames = endFrame - startFrame

            for (t in startFrame until endFrame) {
                remainingEnergy[t][bin] = 0f
                if (bin > 0) remainingEnergy[t][bin - 1] *= 0.5f
                if (bin + 1 < nBins) remainingEnergy[t][bin + 1] *= 0.5f
            }

            if (durFrames >= minNoteLenFrames) {
                notes += RawNoteEvent(
                    midiPitch = bin + BasicPitchConstants.MIDI_OFFSET,
                    startTimeSec = startFrame * BasicPitchConstants.FRAME_DURATION_SEC,
                    endTimeSec = endFrame * BasicPitchConstants.FRAME_DURATION_SEC,
                    confidence = peakConf.coerceIn(0f, 1f)
                )
            }
        }

        if (melodiaTrick) {
            while (true) {
                var bestT = -1
                var bestP = -1
                var bestVal = frameThreshold
                for (t in 0 until nFrames) {
                    val row = remainingEnergy[t]
                    for (p in 0 until nBins) {
                        if (row[p] > bestVal) {
                            bestVal = row[p]
                            bestT = t
                            bestP = p
                        }
                    }
                }
                if (bestT < 0) break

                var tStart = bestT
                var belowBack = 0
                while (tStart > 0) {
                    if (remainingEnergy[tStart - 1][bestP] >= frameThreshold) {
                        tStart--
                        belowBack = 0
                    } else if (belowBack < energyToleranceFrames) {
                        tStart--
                        belowBack++
                    } else {
                        break
                    }
                }
                tStart += belowBack

                var tEnd = bestT + 1
                var belowFwd = 0
                while (tEnd < nFrames) {
                    if (remainingEnergy[tEnd][bestP] >= frameThreshold) {
                        tEnd++
                        belowFwd = 0
                    } else if (belowFwd < energyToleranceFrames) {
                        tEnd++
                        belowFwd++
                    } else {
                        break
                    }
                }
                tEnd = (tEnd - belowFwd).coerceAtLeast(tStart + 1)

                for (t in tStart until tEnd) {
                    remainingEnergy[t][bestP] = 0f
                    if (bestP > 0) remainingEnergy[t][bestP - 1] *= 0.5f
                    if (bestP + 1 < nBins) remainingEnergy[t][bestP + 1] *= 0.5f
                }

                if (tEnd - tStart >= minNoteLenFrames) {
                    notes += RawNoteEvent(
                        midiPitch = bestP + BasicPitchConstants.MIDI_OFFSET,
                        startTimeSec = tStart * BasicPitchConstants.FRAME_DURATION_SEC,
                        endTimeSec = tEnd * BasicPitchConstants.FRAME_DURATION_SEC,
                        confidence = bestVal.coerceIn(0f, 1f)
                    )
                }
            }
        }

        return notes.sortedWith(compareBy<RawNoteEvent> { it.startTimeSec }.thenBy { it.midiPitch })
    }
}
