package com.hujiayucc.fretlogic.core.theory.codec

import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

@Serializable
enum class NumberedNotationMarkKind {
    REPEAT_START, REPEAT_END, FIRST_ENDING, SECOND_ENDING, FINAL_BARLINE, DC, DS, SEGNO, FINE, CODA, TO_CODA,
    DYNAMIC_PP, DYNAMIC_P, DYNAMIC_MP, DYNAMIC_MF, DYNAMIC_F, DYNAMIC_FF, SFZ,
    CRESCENDO, DIMINUENDO, TEMPO, RITARDANDO, ACCELERANDO, A_TEMPO,
    FERMATA, BREATH, ACCENT, STACCATO, TENUTO, UPPER_MORDENT, LOWER_MORDENT, TURN,
    GRACE_BEFORE, GRACE_AFTER, SLUR_START, SLUR_END;

    val atMeasureBoundary: Boolean
        get() = this == REPEAT_START || this == REPEAT_END || this == FINAL_BARLINE ||
            this == FIRST_ENDING || this == SECOND_ENDING
}

@Serializable
data class NumberedNotationScoreMark(
    val measure: Int,
    val startTick: Int,
    val kind: NumberedNotationMarkKind,
    val value: String = ""
) {
    internal fun validated(measureCount: Int, measureTicks: Int): NumberedNotationScoreMark {
        require(measure in 1..measureCount && startTick in 0 until measureTicks)
        val normalizedValue = if (kind == NumberedNotationMarkKind.TEMPO) {
            val tempo = requireNotNull(value.trim().toIntOrNull())
            require(tempo in 40..240)
            tempo.toString()
        } else {
            require(value.isBlank())
            ""
        }
        return copy(startTick = if (kind.atMeasureBoundary) 0 else startTick, value = normalizedValue)
    }

    internal fun position() = Triple(measure, startTick, kind)
}

internal val numberedNotationMarkOrder =
    compareBy<NumberedNotationScoreMark> { it.measure }.thenBy { it.startTick }.thenBy { it.kind.ordinal }

internal fun List<NumberedNotationScoreMark>.rescaleNumberedNotationMarks(
    sourceMeasureTicks: Int,
    targetMeasureTicks: Int
): List<NumberedNotationScoreMark> = map { mark ->
    val scaled = (mark.startTick.toFloat() * targetMeasureTicks / sourceMeasureTicks).roundToInt()
    mark.copy(startTick = if (mark.kind.atMeasureBoundary) 0 else scaled.coerceIn(0, targetMeasureTicks - 1))
}.distinctBy(NumberedNotationScoreMark::position).sortedWith(numberedNotationMarkOrder)

data class NumberedNotationPitch(
    val degree: Int,
    val accidental: String,
    val octaveShift: Int
)

data class NumberedNotationDuration(
    val underlines: Int = 0,
    val augmentationLines: Int = 0,
    val dots: Int = 0,
    val fraction: String? = null
)

data class NumberedNotationRest(
    val startTick: Int,
    val durationTicks: Int,
    val writtenDuration: NumberedNotationDuration? = null,
    val tupletCount: Int? = null
)

data class NumberedNotationTuplet(
    val firstTick: Int,
    val lastTick: Int,
    val count: Int,
    val writtenDuration: NumberedNotationDuration
)

/** Converts sounding pitches and timeline gaps into values used by the numbered-notation renderer. */
object NumberedNotation {
    fun pitch(
        midiNote: Int,
        tonicPitchClass: Int,
        mode: ScaleMode,
        preferFlats: Boolean = false
    ): NumberedNotationPitch {
        val scale = when (mode) {
            ScaleMode.MAJOR -> intArrayOf(0, 2, 4, 5, 7, 9, 11)
            ScaleMode.NATURAL_MINOR -> intArrayOf(0, 2, 3, 5, 7, 8, 10)
            ScaleMode.HARMONIC_MINOR -> intArrayOf(0, 2, 3, 5, 7, 8, 11)
            ScaleMode.DORIAN -> intArrayOf(0, 2, 3, 5, 7, 9, 10)
            ScaleMode.MIXOLYDIAN -> intArrayOf(0, 2, 4, 5, 7, 9, 10)
        }
        // Guitar notation sounds an octave below its written register, so written middle C is C3.
        val rawOffset = midiNote - (48 + tonicPitchClass.mod(12))
        val octaveShift = rawOffset.floorDiv(12)
        val interval = rawOffset.mod(12)
        val exactDegree = scale.indexOf(interval)
        if (exactDegree >= 0) return NumberedNotationPitch(exactDegree + 1, "", octaveShift)

        val lowerDegree = scale.indices.lastOrNull { scale[it] < interval } ?: scale.lastIndex
        val upperDegree = scale.indices.firstOrNull { scale[it] > interval } ?: 0
        val lowerDistance = if (scale[lowerDegree] < interval) interval - scale[lowerDegree]
        else interval + 12 - scale[lowerDegree]
        val upperDistance = if (scale[upperDegree] > interval) scale[upperDegree] - interval
        else scale[upperDegree] + 12 - interval
        return if (lowerDistance < upperDistance || (lowerDistance == upperDistance && !preferFlats)) {
            NumberedNotationPitch(lowerDegree + 1, "♯", octaveShift)
        } else {
            NumberedNotationPitch(upperDegree + 1, "♭", octaveShift + if (upperDegree == 0) 1 else 0)
        }
    }

    /** Quarter note is the unmarked value. Dots and lines are returned separately for drawing. */
    fun duration(durationTicks: Int, ticksPerBeat: Int): NumberedNotationDuration {
        require(durationTicks > 0)
        require(ticksPerBeat > 0)

        if (durationTicks % ticksPerBeat == 0) {
            return NumberedNotationDuration(augmentationLines = durationTicks / ticksPerBeat - 1)
        }

        for (dotCount in 0..2) {
            val dotNumerator = when (dotCount) {
                0 -> 1
                1 -> 3
                else -> 7
            }
            val dotDenominator = 1 shl dotCount
            for (power in -6..8) {
                val baseNumerator = if (power >= 0) 1 shl power else 1
                val baseDenominator = if (power >= 0) 1 else 1 shl -power
                val matches = durationTicks.toLong() * baseDenominator * dotDenominator ==
                    ticksPerBeat.toLong() * baseNumerator * dotNumerator
                if (matches) {
                    return if (power >= 0) {
                        NumberedNotationDuration(
                            augmentationLines = (1 shl power) - 1,
                            dots = dotCount
                        )
                    } else {
                        NumberedNotationDuration(underlines = -power, dots = dotCount)
                    }
                }
            }
        }

        val denominator = ticksPerBeat * 4
        val divisor = gcd(durationTicks, denominator)
        return NumberedNotationDuration(fraction = "${durationTicks / divisor}/${denominator / divisor}")
    }

    /** Finds silent spans between notes, including leading, trailing, and entirely silent measures. */
    fun rests(events: List<TablatureScoreEvent>, measureTicks: Int): List<NumberedNotationRest> {
        require(measureTicks > 0)
        var soundingUntil = 0
        val rests = mutableListOf<NumberedNotationRest>()
        events.asSequence()
            .filter { it.notes.isNotEmpty() }
            .sortedBy { it.startTick }
            .forEach { event ->
                val start = event.startTick.coerceIn(0, measureTicks)
                if (start > soundingUntil) {
                    rests += NumberedNotationRest(soundingUntil, start - soundingUntil)
                }
                val duration = event.notes.maxOf { note ->
                    note.durationTicks ?: event.durationTicks
                }.coerceAtLeast(1)
                soundingUntil = maxOf(soundingUntil, start + duration).coerceAtMost(measureTicks)
            }
        if (soundingUntil < measureTicks) {
            rests += NumberedNotationRest(soundingUntil, measureTicks - soundingUntil)
        }
        return rests
    }

    fun writtenRests(
        events: List<TablatureScoreEvent>,
        measureTicks: Int,
        ticksPerBeat: Int,
        ticksPerMeterBeat: Int = ticksPerBeat,
        ticksPerMeterBeatNumerator: Int = ticksPerMeterBeat,
        ticksPerMeterBeatDenominator: Int = 1
    ): List<NumberedNotationRest> =
        buildList {
            require(ticksPerBeat > 0)
            require(ticksPerMeterBeatNumerator > 0 && ticksPerMeterBeatDenominator > 0)
            for (rest in rests(events, measureTicks)) {
                var tick = rest.startTick
                val end = tick + rest.durationTicks
                while (tick < end) {
                    var beatIndex = (tick.toLong() * ticksPerMeterBeatDenominator /
                        ticksPerMeterBeatNumerator).toInt() + 1
                    var nextBeatTick = roundedMeterBeatTick(
                        beatIndex, ticksPerMeterBeatNumerator, ticksPerMeterBeatDenominator
                    )
                    while (nextBeatTick <= tick) {
                        beatIndex++
                        nextBeatTick = roundedMeterBeatTick(
                            beatIndex, ticksPerMeterBeatNumerator, ticksPerMeterBeatDenominator
                        )
                    }
                    val ticksUntilBeat = nextBeatTick - tick
                    val availableTicks = minOf(end - tick, ticksUntilBeat, ticksPerBeat)
                    val writtenRest = (availableTicks downTo 1).firstNotNullOfOrNull { candidate ->
                        val ordinaryDuration = duration(candidate, ticksPerBeat)
                        if (ordinaryDuration.fraction == null && ordinaryDuration.augmentationLines == 0) {
                            WrittenRestValue(candidate, ordinaryDuration, null)
                        } else {
                            tupletRestDuration(candidate, ticksPerBeat)?.let { (count, writtenDuration) ->
                                WrittenRestValue(candidate, writtenDuration, count)
                            }
                        }
                    }
                    if (writtenRest != null) {
                        add(NumberedNotationRest(
                            tick,
                            writtenRest.durationTicks,
                            writtenRest.writtenDuration.takeIf { writtenRest.tupletCount != null },
                            writtenRest.tupletCount
                        ))
                        tick += writtenRest.durationTicks
                    } else {
                        add(NumberedNotationRest(tick, availableTicks))
                        tick += availableTicks
                    }
                }
            }
        }

    private fun roundedMeterBeatTick(beatIndex: Int, numerator: Int, denominator: Int): Int {
        val scaledTick = beatIndex.toLong() * numerator
        return ((scaledTick + denominator / 2L) / denominator).toInt()
    }

    private data class WrittenRestValue(
        val durationTicks: Int,
        val writtenDuration: NumberedNotationDuration,
        val tupletCount: Int?
    )

    private fun tupletRestDuration(
        durationTicks: Int,
        ticksPerBeat: Int
    ): Pair<Int, NumberedNotationDuration>? {
        for (count in 3..maxOf(31, ticksPerBeat)) {
            val normalCount = Integer.highestOneBit(count)
            if (count == normalCount) continue
            for (power in -6..0) {
                val baseNumerator = if (power >= 0) 1 shl power else 1
                val baseDenominator = if (power >= 0) 1 else 1 shl -power
                for (dotCount in 0..2) {
                    val dotNumerator = when (dotCount) {
                        0 -> 1
                        1 -> 3
                        else -> 7
                    }
                    val dotDenominator = 1 shl dotCount
                    val actual = durationTicks.toLong() * baseDenominator * dotDenominator * count
                    val written = ticksPerBeat.toLong() * baseNumerator * dotNumerator * normalCount
                    if (actual == written) {
                        return count to durationFor(power, dotCount)
                    }
                }
            }
        }
        return null
    }

    private fun durationFor(power: Int, dots: Int): NumberedNotationDuration =
        if (power >= 0) {
            NumberedNotationDuration(augmentationLines = (1 shl power) - 1, dots = dots)
        } else {
            NumberedNotationDuration(underlines = -power, dots = dots)
        }

    /** Infer only contiguous groups whose total value exactly matches an ordinary subdivision. */
    fun tuplets(notesByTick: Map<Int, Int>, ticksPerBeat: Int): List<NumberedNotationTuplet> = buildList {
        val ticksInOrder = notesByTick.keys.sorted()
        var coveredUntil = 0
        for ((index, tick) in ticksInOrder.withIndex()) {
            val ticks = notesByTick.getValue(tick)
            if (tick < coveredUntil || duration(ticks, ticksPerBeat).fraction == null) continue
            for (count in listOf(6, 3, 5, 7)) {
                val normalCount = Integer.highestOneBit(count)
                val total = count * ticks
                if (total % normalCount != 0) continue
                val written = total / normalCount
                val value = duration(written, ticksPerBeat)
                if (value.fraction != null || value.augmentationLines > 0) continue
                if ((1 until count).any { offset ->
                        val nextTick = ticksInOrder.getOrNull(index + offset)
                        nextTick != tick + offset * ticks || notesByTick[nextTick] != ticks
                    }
                ) continue
                add(NumberedNotationTuplet(tick, tick + (count - 1) * ticks, count, value))
                coveredUntil = tick + total
                break
            }
        }
    }

    private fun gcd(left: Int, right: Int): Int {
        var a = left
        var b = right
        while (b != 0) {
            val remainder = a % b
            a = b
            b = remainder
        }
        return a.coerceAtLeast(1)
    }
}
