package com.hujiayucc.fretlogic.core.transcribe.inference

import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object BasicPitchConstants {
    const val AUDIO_SAMPLE_RATE = 22050
    const val FFT_HOP = 256
    const val AUDIO_N_SAMPLES = 43844
    const val ANNOT_N_FRAMES = 172
    const val N_FREQ_BINS_NOTES = 88
    const val N_FREQ_BINS_CONTOURS = 264
    const val CONTOURS_BINS_PER_SEMITONE = 3
    const val MIDI_OFFSET = 21
    const val N_OVERLAPPING_FRAMES = 30
    const val HALF_OVERLAP_FRAMES = N_OVERLAPPING_FRAMES / 2
    const val VALID_FRAMES_PER_WINDOW = ANNOT_N_FRAMES - N_OVERLAPPING_FRAMES
    const val OVERLAP_LEN = N_OVERLAPPING_FRAMES * FFT_HOP
    const val HOP_SIZE = AUDIO_N_SAMPLES - OVERLAP_LEN
    const val HEAD_PAD_SAMPLES = OVERLAP_LEN / 2
    const val FRAME_DURATION_SEC = FFT_HOP.toDouble() / AUDIO_SAMPLE_RATE.toDouble()
    const val UNWRAPPED_FRAME_DURATION_SEC =
        HOP_SIZE.toDouble() / (VALID_FRAMES_PER_WINDOW.toDouble() * AUDIO_SAMPLE_RATE.toDouble())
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
        originalSampleCount: Int,
        nBins: Int = BasicPitchConstants.N_FREQ_BINS_NOTES
    ): Array<FloatArray> {
        if (windows.isEmpty()) return emptyArray()
        val half = BasicPitchConstants.HALF_OVERLAP_FRAMES
        val validFramesPerWindow = BasicPitchConstants.VALID_FRAMES_PER_WINDOW
        val totalRawFrames = windows.size * validFramesPerWindow
        val expectedFrames = ((originalSampleCount.toDouble() / BasicPitchConstants.HOP_SIZE.toDouble()) * validFramesPerWindow)
            .toInt()
            .coerceIn(1, totalRawFrames)

        val result = Array(expectedFrames) { FloatArray(nBins) }
        var outIdx = 0
        for (win in windows) {
            for (f in half until (BasicPitchConstants.ANNOT_N_FRAMES - half)) {
                if (outIdx >= expectedFrames) break
                val copyBins = min(nBins, win[f].size)
                System.arraycopy(win[f], 0, result[outIdx], 0, copyBins)
                outIdx++
            }
            if (outIdx >= expectedFrames) break
        }
        return result
    }

    fun unwrapOutputCrossfaded(
        windows: List<Array<FloatArray>>,
        originalSampleCount: Int,
        nBins: Int = BasicPitchConstants.N_FREQ_BINS_NOTES
    ): Array<FloatArray> {
        if (windows.isEmpty()) return emptyArray()
        val totalFrames = max(
            1,
            ceil(originalSampleCount.toDouble() / BasicPitchConstants.FFT_HOP.toDouble()).toInt()
        )
        val half = BasicPitchConstants.HALF_OVERLAP_FRAMES
        val annotFrames = BasicPitchConstants.ANNOT_N_FRAMES
        val winWeights = FloatArray(annotFrames) { f ->
            when {
                f < half -> (f + 1).toFloat() / (half + 1).toFloat()
                f >= annotFrames - half -> (annotFrames - f).toFloat() / (half + 1).toFloat()
                else -> 1f
            }
        }

        val acc = Array(totalFrames) { FloatArray(nBins) }
        val weightSum = FloatArray(totalFrames)
        val hopDouble = BasicPitchConstants.FFT_HOP.toDouble()

        for (wi in windows.indices) {
            val win = windows[wi]
            val baseOffsetFrames = (wi * BasicPitchConstants.HOP_SIZE - BasicPitchConstants.HEAD_PAD_SAMPLES) / hopDouble
            val framesInWin = min(annotFrames, win.size)
            for (f in 0 until framesInWin) {
                val g = (baseOffsetFrames + f).roundToInt()
                if (g !in 0 until totalFrames) continue
                val wt = winWeights[f]
                val src = win[f]
                val dst = acc[g]
                val copyBins = min(nBins, src.size)
                for (b in 0 until copyBins) {
                    dst[b] += src[b] * wt
                }
                weightSum[g] += wt
            }
        }

        for (g in 0 until totalFrames) {
            val w = weightSum[g]
            if (w > 1e-6f) {
                val row = acc[g]
                for (b in 0 until nBins) {
                    row[b] /= w
                }
            }
        }
        return acc
    }

    fun getInferredOnsets(
        onsets: Array<FloatArray>,
        frames: Array<FloatArray>,
        nDiff: Int = 2,
        maxScale: Float = Float.POSITIVE_INFINITY
    ): Array<FloatArray> {
        val nFrames = min(onsets.size, frames.size)
        val nBins = BasicPitchConstants.N_FREQ_BINS_NOTES
        if (nFrames == 0) return emptyArray()

        val frameDiff = Array(nFrames) { FloatArray(nBins) }
        var maxOnset = 0f
        var maxDiff = 0f

        for (t in 0 until nFrames) {
            for (p in 0 until nBins) {
                if (onsets[t][p] > maxOnset) maxOnset = onsets[t][p]
                if (t >= nDiff) {
                    var minStep = Float.POSITIVE_INFINITY
                    for (n in 1..nDiff) {
                        val d = frames[t][p] - frames[t - n][p]
                        if (d < minStep) minStep = d
                    }
                    val positive = max(0f, minStep)
                    frameDiff[t][p] = positive
                    if (positive > maxDiff) maxDiff = positive
                }
            }
        }

        val scale = if (maxDiff > 1e-9f) min(maxOnset / maxDiff, maxScale) else 0f
        return Array(nFrames) { t ->
            FloatArray(nBins) { p ->
                max(onsets[t][p], frameDiff[t][p] * scale)
            }
        }
    }

    fun decodeNotes(
        frames: Array<FloatArray>,
        onsets: Array<FloatArray>,
        onsetThreshold: Float = 0.50f,
        frameThreshold: Float = 0.30f,
        minNoteDurationMs: Int = 60,
        energyToleranceFrames: Int = 11,
        melodiaTrick: Boolean = true,
        inferOnsets: Boolean = true,
        guitarMode: Boolean = false,
        frameDurationSec: Double = BasicPitchConstants.UNWRAPPED_FRAME_DURATION_SEC,
        contours: Array<FloatArray>? = null
    ): List<RawNoteEvent> {
        val nFrames = min(frames.size, onsets.size)
        if (nFrames == 0) return emptyList()
        val nBins = BasicPitchConstants.N_FREQ_BINS_NOTES
        val fps = BasicPitchConstants.AUDIO_SAMPLE_RATE.toDouble() / BasicPitchConstants.FFT_HOP.toDouble()
        val minNoteLenFrames = max(1, (minNoteDurationMs / 1000.0 * fps).roundToInt())
        val effectiveOnsets = if (inferOnsets) {
            getInferredOnsets(
                onsets = onsets,
                frames = frames,
                maxScale = if (guitarMode) 2.2f else Float.POSITIVE_INFINITY
            )
        } else {
            onsets
        }

        val remainingEnergy = Array(nFrames) { t -> frames[t].copyOf() }
        val notes = mutableListOf<RawNoteEvent>()

        // Match scipy.signal.argrelmax(onsets, axis=0) strict local peaks along time
        val onsetPeaks = mutableListOf<Pair<Int, Int>>()
        for (t in 1 until (nFrames - 1)) {
            val row = effectiveOnsets[t]
            val prevRow = effectiveOnsets[t - 1]
            val nextRow = effectiveOnsets[t + 1]
            for (p in 0 until nBins) {
                val v = row[p]
                if (v >= onsetThreshold && v > prevRow[p] && v > nextRow[p]) {
                    onsetPeaks += t to p
                }
            }
        }

        for ((startFrame, bin) in onsetPeaks.asReversed()) {
            if (startFrame >= nFrames - 1) continue

            if (guitarMode) {
                val afterEnd = min(nFrames, startFrame + 6)
                var afterSum = 0f
                for (t in startFrame until afterEnd) afterSum += frames[t][bin]
                val afterMean = afterSum / (afterEnd - startFrame).coerceAtLeast(1)

                val beforeStart = max(0, startFrame - 4)
                val beforeCount = startFrame - beforeStart
                val beforeMean = if (beforeCount > 0) {
                    var s = 0f
                    for (t in beforeStart until startFrame) s += frames[t][bin]
                    s / beforeCount
                } else {
                    0f
                }

                val rawOnset = onsets[startFrame][bin]
                if (rawOnset < onsetThreshold && afterMean < beforeMean * 1.45f + 0.12f) {
                    continue
                }
                // Suppress cross-string pluck bleed re-triggering an already-ringing string
                if (beforeMean >= 0.48f && afterMean < beforeMean * 1.15f + 0.05f && rawOnset < 0.80f) {
                    continue
                }
            }

            var i = startFrame + 1
            var belowCount = 0
            while (i < nFrames - 1 && belowCount < energyToleranceFrames) {
                if (remainingEnergy[i][bin] < frameThreshold) {
                    belowCount++
                } else {
                    belowCount = 0
                }
                i++
            }
            val endFrame = (i - belowCount).coerceAtLeast(startFrame + 1)
            val durFrames = endFrame - startFrame
            if (durFrames <= minNoteLenFrames) continue

            var sumConf = 0f
            for (t in startFrame until endFrame) {
                sumConf += frames[t][bin]
                remainingEnergy[t][bin] = 0f
                if (bin > 0) remainingEnergy[t][bin - 1] = 0f
                if (bin + 1 < nBins) remainingEnergy[t][bin + 1] = 0f
            }

            val conf = (sumConf / durFrames).coerceIn(0f, 1f)
            val onsetStrength = onsets[startFrame][bin].coerceIn(0f, 1f)
            val midiPitch = bin + BasicPitchConstants.MIDI_OFFSET

            if (guitarMode && contours != null && contours.isNotEmpty() && onsetStrength < 0.60f && conf < 0.45f) {
                if (!passesContourCenterCheck(contours, midiPitch, startFrame, endFrame)) continue
            }

            notes += RawNoteEvent(
                midiPitch = midiPitch,
                startTimeSec = frameToTimeSec(startFrame, frameDurationSec),
                endTimeSec = frameToTimeSec(endFrame, frameDurationSec),
                confidence = conf,
                onsetStrength = onsetStrength,
                isOnsetAnchored = true
            )
        }

        if (melodiaTrick) {
            val melodiaSeedThreshold = if (guitarMode) max(0.68f, frameThreshold + 0.35f) else frameThreshold
            while (true) {
                var bestT = -1
                var bestP = -1
                var bestVal = melodiaSeedThreshold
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

                remainingEnergy[bestT][bestP] = 0f

                var tEnd = bestT + 1
                var belowFwd = 0
                while (tEnd < nFrames - 1 && belowFwd < energyToleranceFrames) {
                    if (remainingEnergy[tEnd][bestP] < frameThreshold) {
                        belowFwd++
                    } else {
                        belowFwd = 0
                    }
                    remainingEnergy[tEnd][bestP] = 0f
                    if (bestP > 0) remainingEnergy[tEnd][bestP - 1] = 0f
                    if (bestP + 1 < nBins) remainingEnergy[tEnd][bestP + 1] = 0f
                    tEnd++
                }
                val endFrame = (tEnd - 1 - belowFwd).coerceAtLeast(bestT + 1)

                var tStart = bestT - 1
                var belowBack = 0
                while (tStart > 0 && belowBack < energyToleranceFrames) {
                    if (remainingEnergy[tStart][bestP] < frameThreshold) {
                        belowBack++
                    } else {
                        belowBack = 0
                    }
                    remainingEnergy[tStart][bestP] = 0f
                    if (bestP > 0) remainingEnergy[tStart][bestP - 1] = 0f
                    if (bestP + 1 < nBins) remainingEnergy[tStart][bestP + 1] = 0f
                    tStart--
                }
                val startFrame = (tStart + 1 + belowBack).coerceAtLeast(0).coerceAtMost(endFrame - 1)

                val durFrames = endFrame - startFrame
                if (durFrames <= minNoteLenFrames) continue

                var sumConf = 0f
                for (t in startFrame until endFrame) {
                    sumConf += frames[t][bestP]
                }

                val conf = (sumConf / durFrames).coerceIn(0f, 1f)
                val midiPitch = bestP + BasicPitchConstants.MIDI_OFFSET
                if (guitarMode && contours != null && contours.isNotEmpty() && conf < 0.45f) {
                    if (!passesContourCenterCheck(contours, midiPitch, startFrame, endFrame)) continue
                }

                notes += RawNoteEvent(
                    midiPitch = midiPitch,
                    startTimeSec = frameToTimeSec(startFrame, frameDurationSec),
                    endTimeSec = frameToTimeSec(endFrame, frameDurationSec),
                    confidence = conf,
                    onsetStrength = 0f,
                    isOnsetAnchored = false
                )
            }
        }

        return notes.sortedWith(compareBy<RawNoteEvent> { it.startTimeSec }.thenBy { it.midiPitch })
    }

    private fun passesContourCenterCheck(
        contours: Array<FloatArray>,
        midiPitch: Int,
        startFrame: Int,
        endFrame: Int
    ): Boolean {
        val centerBin = (midiPitch - BasicPitchConstants.MIDI_OFFSET) * BasicPitchConstants.CONTOURS_BINS_PER_SEMITONE + 1
        val maxBin = contours[0].size - 1
        if (centerBin !in 0..maxBin) return true
        val s = startFrame.coerceIn(0, contours.size - 1)
        val e = min(contours.size, s + min(6, (endFrame - startFrame).coerceAtLeast(1)))
        var centerEnergy = 0f
        var broadEnergy = 0f
        for (t in s until e) {
            val row = contours[t]
            for (d in -4..4) {
                val b = centerBin + d
                if (b in 0..maxBin) {
                    val v = row[b].coerceAtLeast(0f)
                    broadEnergy += v
                    if (d in -1..1) centerEnergy += v
                }
            }
        }
        if (broadEnergy <= 1e-5f) return true
        return (centerEnergy / broadEnergy) >= 0.45f
    }

    fun frameToTimeSec(
        frameIdx: Int,
        frameDurationSec: Double = BasicPitchConstants.UNWRAPPED_FRAME_DURATION_SEC
    ): Double = frameIdx * frameDurationSec

    fun extractPitchBendCents(
        contours: Array<FloatArray>,
        midiPitch: Int,
        startFrame: Int,
        endFrame: Int
    ): List<Float> {
        if (contours.isEmpty()) return emptyList()
        val s = startFrame.coerceIn(0, contours.size - 1)
        val e = endFrame.coerceIn(s + 1, contours.size)
        val centerBin = (midiPitch - BasicPitchConstants.MIDI_OFFSET) * BasicPitchConstants.CONTOURS_BINS_PER_SEMITONE + 1
        val maxBin = contours[0].size - 1
        if (centerBin !in 0..maxBin) return emptyList()

        val centsPerBin = 100f / BasicPitchConstants.CONTOURS_BINS_PER_SEMITONE.toFloat()
        val result = ArrayList<Float>(e - s)
        var anyEnergy = false
        for (t in s until e) {
            val row = contours[t]
            var weightedOffset = 0f
            var weightSum = 0f
            for (d in -2..2) {
                val b = centerBin + d
                if (b in 0..maxBin) {
                    val w = row[b]
                    if (w > 0f) {
                        weightedOffset += d * w
                        weightSum += w
                    }
                }
            }
            if (weightSum > 0.05f) {
                anyEnergy = true
                result += ((weightedOffset / weightSum) * centsPerBin).coerceIn(-100f, 100f)
            } else {
                result += 0f
            }
        }
        return if (anyEnergy) result else emptyList()
    }

    fun attachPitchBends(
        notes: List<RawNoteEvent>,
        contours: Array<FloatArray>,
        frameDurationSec: Double = BasicPitchConstants.UNWRAPPED_FRAME_DURATION_SEC
    ): List<RawNoteEvent> {
        if (notes.isEmpty() || contours.isEmpty()) return notes
        return notes.map { n ->
            val sf = (n.startTimeSec / frameDurationSec).roundToInt()
            val ef = max(sf + 1, (n.endTimeSec / frameDurationSec).roundToInt())
            val bends = extractPitchBendCents(contours, n.midiPitch, sf, ef)
            if (bends.isEmpty()) n else n.copy(pitchBendCents = bends)
        }
    }
}
