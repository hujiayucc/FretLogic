package com.hujiayucc.fretlogic.core.theory.codec

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

data class TablatureOcrToken(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class TablatureStaffSystem(
    val stringLineY: List<Float>,
    val measureBoundariesX: List<Float>
)

data class TablatureStemHint(
    val x: Float,
    val beats: Float,
    val isTriplet: Boolean = false
)

data class TablatureMeasureHint(
    val measure: Int,
    val openingRestBeats: Float = 0f,
    val stems: List<TablatureStemHint> = emptyList(),
    val wholeNoteX: Float? = null,
    val isConfirmedRest: Boolean = false,
    val rests: List<TablatureStemHint> = emptyList()
)

data class TablatureChordHint(
    val measure: Int,
    val x: Float,
    val name: String? = null,
    val stringFrets: List<Int?>
)

data class TablatureTechniqueHint(
    val measure: Int,
    val x: Float,
    val art: String,
    val stringNumber: Int? = null,
    val spanEndX: Float? = null
)

@Serializable
data class TablatureImportPreview(
    val score: TablatureScore,
    val ignoredNumbers: Int,
    val confirmedRestMeasures: Set<Int> = emptySet(),
    val pageEndMeasures: List<Int> = emptyList()
)

object TablatureImageImporter {
    private val fretNumber = Regex("(?<![A-Za-z0-9])(?:0|[1-9]|1[0-9]|2[0-4])(?![A-Za-z0-9])")
    private val deadNoteSymbol = Regex("^[xX×]+$")
    private val rollNoteSymbol = Regex("^ROLL$", RegexOption.IGNORE_CASE)

    fun parse(
        tokens: List<TablatureOcrToken>,
        systems: List<TablatureStaffSystem>,
        bpm: Int = 96,
        timeSignatureNumerator: Int = 4,
        beatUnit: Int = 4,
        ticksPerBeat: Int = 4,
        measureHints: List<TablatureMeasureHint> = emptyList(),
        techniqueHints: List<TablatureTechniqueHint> = emptyList(),
        chords: List<TablatureChordHint> = emptyList()
    ): Result<TablatureImportPreview> = runCatching {
        require(bpm in 40..240) { "Tempo must be between 40 and 240 BPM" }
        require(timeSignatureNumerator in 1..16) { "Time signature numerator is invalid" }
        require(beatUnit in setOf(2, 4, 8, 16)) { "Time signature denominator is invalid" }
        require(ticksPerBeat in 1..16) { "Beat resolution is invalid" }
        require(systems.isNotEmpty()) { "No six-string tablature staff was detected" }
        require(chords.all { it.stringFrets.size == 6 }) { "Each chord hint must map 6 strings" }

        val beatsPerBar = timeSignatureNumerator * 4f / beatUnit
        val exactMeasureTicks = beatsPerBar * ticksPerBeat
        val measureTicks = exactMeasureTicks.toInt()
        require(measureTicks > 0 && measureTicks.toFloat() == exactMeasureTicks) {
            "The selected beat resolution cannot represent this time signature"
        }
        val rawNotes = mutableListOf<RawNote>()
        val techniqueMarkers = mutableListOf<TechniqueMarker>()
        var ignoredNumbers = 0
        var measureOffset = 0
        val systemEndMeasures = mutableListOf<Int>()

        systems.forEach { system ->
            require(system.stringLineY.size == 6) { "A tablature staff must have six string lines" }
            val boundaries = system.measureBoundariesX.distinct().sorted().zipWithNext()
            require(boundaries.isNotEmpty()) { "No measure bounds were detected" }
            val lineSpacing = system.stringLineY.zipWithNext { upper, lower -> lower - upper }
                .filter { it > 0f }
                .average()
                .toFloat()
            require(lineSpacing.isFinite() && lineSpacing > 0f) { "Invalid tablature line spacing" }

            tokens.forEach tokenLoop@{ token ->
                val tokenCenterY = (token.top + token.bottom) / 2f
                val tokenText = token.text.trim()
                val dashedSpanMatch = dashedSpanToken.matchEntire(tokenText.lowercase())
                techniqueFor(token.text)?.let { art ->
                    val isSpanToken = art in setOf("VIBRATO", "PALM_MUTE", "LET_RING", "TRILL", "HARMONIC") ||
                        TablatureTechnique.fromWireId(art)?.hasNode == true
                    val centerX = if (isSpanToken || dashedSpanMatch != null) token.left else (token.left + token.right) / 2f
                    val measureIndex = boundaries.indexOfFirst { (left, right) -> centerX >= left && centerX < right }
                    if (measureIndex >= 0 &&
                        tokenCenterY >= system.stringLineY.first() - 3.4f * lineSpacing &&
                        tokenCenterY <= system.stringLineY.last() + 0.6f * lineSpacing
                    ) {
                        val stringHint = system.stringLineY.indices.minByOrNull { idx ->
                            abs(system.stringLineY[idx] - tokenCenterY)
                        }?.takeIf { idx ->
                            abs(system.stringLineY[idx] - tokenCenterY) <= lineSpacing * 0.48f
                        }?.plus(1)
                        val spanEnd = when {
                            art == "VIBRATO" && token.right > token.left -> token.right
                            dashedSpanMatch != null && token.right > token.left -> token.right
                            else -> null
                        }
                        techniqueMarkers += TechniqueMarker(
                            measureIndex = measureOffset + measureIndex,
                            x = centerX,
                            art = art,
                            stringNumber = stringHint,
                            spanEndX = spanEnd
                        )
                    }
                }
                val lineIndex = system.stringLineY.indices.minByOrNull { index ->
                    abs(system.stringLineY[index] - tokenCenterY)
                }
                if (lineIndex == null ||
                    abs(system.stringLineY[lineIndex] - tokenCenterY) > lineSpacing * 0.48f
                ) return@tokenLoop

                val isRollToken = rollNoteSymbol.matches(tokenText)
                val isDeadToken = deadNoteSymbol.matches(tokenText)
                val matches = fretNumber.findAll(token.text).toList()
                if (matches.isEmpty() && !isDeadToken && !isRollToken) return@tokenLoop
                val tokenWidth = (token.right - token.left).coerceAtLeast(0f)
                if (isDeadToken || isRollToken) {
                    val centerX = (token.left + token.right) / 2f
                    val measureIndex = boundaries.indexOfFirst { (left, right) -> centerX >= left && centerX < right }
                    if (measureIndex >= 0) {
                        val (left, right) = boundaries[measureIndex]
                        val relative = ((centerX - left) / (right - left)).coerceIn(0f, 0.9999f)
                        rawNotes += RawNote(
                            measureIndex = measureOffset + measureIndex,
                            tick = (relative * measureTicks).toInt(),
                            x = centerX,
                            stringNumber = lineIndex + 1,
                            fret = 0,
                            lineSpacing = lineSpacing,
                            art = if (isRollToken) "ROLL" else "DEAD_NOTE"
                        )
                    }
                    return@tokenLoop
                }
                matches.forEach matchLoop@{ match ->
                    val centerInText = (match.range.first + match.range.last + 1f) / (2f * token.text.length)
                    val centerX = token.left + tokenWidth * centerInText
                    val measureIndex = boundaries.indexOfFirst { (left, right) ->
                        centerX >= left && centerX < right
                    }
                    if (measureIndex < 0) {
                        ignoredNumbers++
                        return@matchLoop
                    }

                    val (left, right) = boundaries[measureIndex]
                    val relative = ((centerX - left) / (right - left)).coerceIn(0f, 0.9999f)
                    val tick = (relative * measureTicks).toInt()
                    rawNotes += RawNote(
                        measureIndex = measureOffset + measureIndex,
                        tick = tick,
                        x = centerX,
                        stringNumber = lineIndex + 1,
                        fret = match.value.toInt(),
                        lineSpacing = lineSpacing
                    )
                }
            }
            measureOffset += boundaries.size
            systemEndMeasures += measureOffset
        }

        require(rawNotes.isNotEmpty()) { "No fret numbers aligned with a tablature string" }
        techniqueHints.forEach { hint ->
            if (hint.measure in 1..measureOffset) {
                techniqueMarkers += TechniqueMarker(
                    measureIndex = hint.measure - 1,
                    x = hint.x,
                    art = hint.art,
                    stringNumber = hint.stringNumber,
                    spanEndX = hint.spanEndX
                )
            }
        }

        val resolvedRawNotes = resolveChordCrossAndRollNotes(rawNotes.distinct(), chords, measureOffset)
        val hintsByMeasure = measureHints.associateBy { it.measure - 1 }
        val markersByMeasure = techniqueMarkers.distinct().groupBy { it.measureIndex }
        val onsets = resolvedRawNotes.groupBy { it.measureIndex }.flatMap { (measureIndex, readNotes) ->
            val notes = applyTechniques(readNotes, markersByMeasure[measureIndex].orEmpty())
            val columns = mutableListOf<MutableList<RawNote>>()
            for (note in notes.sortedBy { it.x }) {
                val column = columns.lastOrNull()
                if (column != null && note.x - column.first().x <= note.lineSpacing * 0.42f &&
                    column.none { it.stringNumber == note.stringNumber }
                ) {
                    column.add(note)
                } else {
                    columns.add(mutableListOf(note))
                }
            }
            require(columns.size <= measureTicks) { "Too many onsets for the beat resolution" }
            assignMeasureOnsets(
                measureIndex = measureIndex,
                columns = columns,
                hint = hintsByMeasure[measureIndex],
                beatsPerBar = beatsPerBar,
                ticksPerBeat = ticksPerBeat,
                measureTicks = measureTicks
            )
        }

        val confirmedRestMeasures = (1..measureOffset).filterTo(linkedSetOf()) { measure ->
            val hint = hintsByMeasure[measure - 1]
            hint?.isConfirmedRest == true && resolvedRawNotes.none { it.measureIndex == measure - 1 }
        }

        TablatureImportPreview(
            score = TablatureScore(
                bpm = bpm,
                timeSignatureNumerator = timeSignatureNumerator,
                beatUnit = beatUnit,
                beatsPerBar = beatsPerBar,
                ticksPerBeat = ticksPerBeat,
                measureTicks = measureTicks,
                measureCount = measureOffset,
                systemEndMeasures = systemEndMeasures,
                events = completeMeasures(measureOffset, measureTicks, onsets)
            ),
            ignoredNumbers = ignoredNumbers,
            confirmedRestMeasures = confirmedRestMeasures
        )
    }

    fun mergePages(pages: List<TablatureImportPreview>): Result<TablatureImportPreview> = runCatching {
        require(pages.isNotEmpty()) { "At least one page preview is required to merge" }
        if (pages.size == 1) return@runCatching pages.single()
        val first = pages.first().score
        var measureOffset = 0
        val systemEndMeasures = mutableListOf<Int>()
        val combinedEvents = mutableListOf<TablatureScoreEvent>()
        val combinedRestMeasures = linkedSetOf<Int>()
        val pageEndMeasures = mutableListOf<Int>()
        var ignoredSum = 0

        val combinedInstruments = mutableListOf<MeasureInstruments>()
        val combinedSpans = mutableListOf<TablatureTechniqueSpan>()
        for (preview in pages) {
            val s = preview.score
            fun relocate(p: TablaturePosition) = p.copy(measure = measureOffset + p.measure,
                tick = (p.tick.toFloat() * first.measureTicks / s.measureTicks).roundToInt().coerceIn(0, first.measureTicks - 1))
            combinedInstruments += s.measureInstruments.map { it.copy(measure = it.measure + measureOffset) }
            combinedSpans += s.techniqueSpans.map { it.copy(start = relocate(it.start), end = relocate(it.end)) }
            ignoredSum += preview.ignoredNumbers
            preview.confirmedRestMeasures.forEach { m -> combinedRestMeasures += measureOffset + m }
            for (event in s.events) {
                if (event.notes.isEmpty()) continue
                val scaledStart = if (s.measureTicks == first.measureTicks) {
                    event.startTick
                } else {
                    (event.startTick.toFloat() * first.measureTicks / s.measureTicks)
                        .roundToInt()
                        .coerceIn(0, first.measureTicks - 1)
                }
                val scaledDur = if (s.measureTicks == first.measureTicks) {
                    event.durationTicks
                } else {
                    (event.durationTicks.toFloat() * first.measureTicks / s.measureTicks)
                        .roundToInt()
                        .coerceIn(1, first.measureTicks - scaledStart)
                }
                combinedEvents += event.copy(
                    measure = measureOffset + event.measure,
                    startTick = scaledStart,
                    durationTicks = scaledDur
                )
            }
            systemEndMeasures += s.systemEndMeasures.ifEmpty { listOf(s.measureCount) }.map { measureOffset + it }
            pageEndMeasures += preview.pageEndMeasures.ifEmpty { listOf(s.measureCount) }.map { measureOffset + it }
            measureOffset += s.measureCount
        }

        TablatureImportPreview(
            score = first.copy(
                measureCount = measureOffset,
                systemEndMeasures = systemEndMeasures,
                techniqueSpans = combinedSpans,
                measureInstruments = combinedInstruments,
                events = completeMeasures(measureOffset, first.measureTicks, combinedEvents)
            ).also { it.validateTechniqueSpans() },
            ignoredNumbers = ignoredSum,
            confirmedRestMeasures = combinedRestMeasures,
            pageEndMeasures = pageEndMeasures
        )
    }

}
