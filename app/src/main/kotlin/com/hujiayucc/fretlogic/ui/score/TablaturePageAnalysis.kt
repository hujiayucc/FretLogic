package com.hujiayucc.fretlogic.ui.score

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognizer
import com.hujiayucc.fretlogic.core.theory.codec.TablatureChordHint
import com.hujiayucc.fretlogic.core.theory.codec.TablatureImageImporter
import com.hujiayucc.fretlogic.core.theory.codec.TablatureImportPreview
import com.hujiayucc.fretlogic.core.theory.codec.TablatureMeasureHint
import com.hujiayucc.fretlogic.core.theory.codec.TablatureOcrToken
import com.hujiayucc.fretlogic.core.theory.codec.TablatureStaffSystem
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechniqueHint
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.ui.score.recognition.AnalyzedChordDiagram
import com.hujiayucc.fretlogic.ui.score.recognition.AnalyzedMeasureResult
import com.hujiayucc.fretlogic.ui.score.recognition.AnalyzedNoteSlot
import com.hujiayucc.fretlogic.ui.score.recognition.DetectedStaffLayout
import com.hujiayucc.fretlogic.ui.score.recognition.SegmentedChordLabelsSheet
import com.hujiayucc.fretlogic.ui.score.recognition.SegmentedDigitsSheet
import com.hujiayucc.fretlogic.ui.score.recognition.SegmentedHeaderSheet
import com.hujiayucc.fretlogic.ui.score.recognition.TablatureHeaderImage
import com.hujiayucc.fretlogic.ui.score.recognition.TablaturePixelAnalyzer
import com.hujiayucc.fretlogic.ui.score.recognition.TablatureStaffDetector
import java.text.Normalizer

internal data class AnalyzedScoreLayout(
    val headerTokens: List<TablatureOcrToken>,
    val rawHeaderTokens: List<TablatureOcrToken>,
    val measureResults: List<AnalyzedMeasureResult>,
    val measureBoundsByNumber: Map<Int, Triple<TablatureStaffSystem, Float, Float>>
)

internal data class ParsedTabPage(
    val preview: TablatureImportPreview,
    val lastChord: TablatureChordHint?
)

internal suspend fun parseTabCandidate(
    recognized: Text,
    bitmap: Bitmap?,
    recognizer: TextRecognizer,
    staffLayout: DetectedStaffLayout,
    preferredBpm: Int,
    fallbackTimeSignature: Pair<Int, Int> = 4 to 4,
    initialChord: TablatureChordHint? = null,
    isLastPage: Boolean = false
): ParsedTabPage? {
    val staffSystems = staffLayout.systems
    if (staffSystems.isEmpty()) return null
    val bpm = detectedTempo(recognized.text) ?: preferredBpm
    val time = detectedTimeSignatureOrNull(recognized.text) ?: fallbackTimeSignature
    val wholePageTokens = tablatureTokens(recognized, staffSystems)
    val initialChords = initialChord?.let { listOf(it.copy(measure = 1, x = -1000f)) }.orEmpty()

    fun parse(
        tokens: List<TablatureOcrToken>,
        measureHints: List<TablatureMeasureHint> = emptyList(),
        techniqueHints: List<TablatureTechniqueHint> = emptyList(),
        chords: List<TablatureChordHint> = initialChords
    ) = TablatureImageImporter.parse(
        tokens = tokens,
        systems = staffSystems,
        bpm = bpm,
        timeSignatureNumerator = time.first,
        beatUnit = time.second,
        ticksPerBeat = 8,
        measureHints = measureHints,
        techniqueHints = techniqueHints,
        chords = chords
    ).getOrNull()

    if (bitmap == null) {
        return parse(wholePageTokens)?.let { ParsedTabPage(it, initialChord) }
    }

    val luma = TablatureStaffDetector.bitmapToLuma(bitmap)
    val analyzed = analyzeSystemsAndHeaders(bitmap, recognizer, staffLayout, luma)
    val chordDiagrams = analyzed.measureResults.flatMap { it.chordDiagrams }
    val chordHints = initialChords + resolveChordHints(bitmap, chordDiagrams, recognized, analyzed.rawHeaderTokens, recognizer)
    val vibrato = TablaturePixelAnalyzer.detectVibratoMarkers(luma, bitmap.width, bitmap.height, staffSystems, chordDiagrams)
    val noteTokens = recognizeSegmentedNoteTokens(
        bitmap = bitmap,
        recognizer = recognizer,
        measureResults = analyzed.measureResults,
        measureBoundsByNumber = analyzed.measureBoundsByNumber,
        wholePageTokens = wholePageTokens,
        vibrato = vibrato
    )
    val inlineTechniqueWords = wholePageTokens.filter { token ->
        token.text.any(Char::isLetter) && isHeaderTechniqueToken(token.text) &&
            analyzed.headerTokens.none { existing ->
                kotlin.math.abs(existing.left - token.left) < 12f &&
                    kotlin.math.abs(existing.top - token.top) < 12f
            }
    }

    val structuredTokens = noteTokens + analyzed.headerTokens + inlineTechniqueWords + vibrato
    val lastMeasure = analyzed.measureResults.lastOrNull()?.measure
    val measureHints = analyzed.measureResults.map { result ->
        val isTerminalBlankMeasure = isLastPage && result.measure == lastMeasure &&
            result.noteSlots.isEmpty() && result.techniqueHints.isEmpty() && result.chordDiagrams.isEmpty()
        if (isTerminalBlankMeasure) result.measureHint.copy(isConfirmedRest = true) else result.measureHint
    }
    val techniqueHints = analyzed.measureResults.flatMap { it.techniqueHints }

    val preview = parse(structuredTokens, measureHints, techniqueHints, chordHints)
        ?: parse(wholePageTokens + analyzed.headerTokens + vibrato, measureHints, techniqueHints, chordHints)
    return preview?.let { ParsedTabPage(it, chordHints.lastOrNull()) }
}

internal suspend fun resolveChordHints(
    sourceBitmap: Bitmap,
    diagrams: List<AnalyzedChordDiagram>,
    recognized: Text,
    rawHeaderTokens: List<TablatureOcrToken>,
    recognizer: TextRecognizer
): List<TablatureChordHint> {
    if (diagrams.isEmpty()) return emptyList()
    val fretSlots = diagrams.mapNotNull { it.baseFretSlot }
    val fretBySlot = HashMap<AnalyzedNoteSlot, Int>()
    val wholePageDigits = ocrElements(recognized).filter { it.text.toIntOrNull() in 1..20 }

    for (batch in fretSlots.chunked(48)) {
        val sheet = SegmentedDigitsSheet(batch)
        try {
            val result = recognizer.process(InputImage.fromBitmap(sheet.bitmap, 0)).awaitResult()
            val (mapped, missed) = sheet.mapRecognizedElements(ocrSymbolsForSheet(result))
            mapped.forEach { tok ->
                val v = tok.text.toIntOrNull()?.takeIf { it in 1..20 } ?: return@forEach
                val owner = batch.minByOrNull { s ->
                    kotlin.math.abs((s.origLeft + s.origRight) / 2f - (tok.left + tok.right) / 2f) +
                        kotlin.math.abs((s.origTop + s.origBottom) / 2f - (tok.top + tok.bottom) / 2f)
                }
                if (owner != null) fretBySlot[owner] = v
            }
            for (slot in missed) {
                val rec = recoverMissedSlotToken(slot, recognizer, wholePageDigits)?.text?.toIntOrNull()
                if (rec != null && rec in 1..20) fretBySlot[slot] = rec
            }
        } finally {
            sheet.bitmap.recycle()
        }
    }

    val allLabels = (ocrElements(recognized) + rawHeaderTokens).distinctBy {
        "${it.text}@${it.left.toInt()},${it.top.toInt()}"
    }
    val initialLabels = HashMap<AnalyzedChordDiagram, String>()
    for (diagram in diagrams) {
        val width = (diagram.boxRight - diagram.boxLeft).coerceAtLeast(20f)
        val nearby = allLabels.filter { tok ->
            val cx = (tok.left + tok.right) / 2f
            val cy = (tok.top + tok.bottom) / 2f
            cx in (diagram.boxLeft - width * 0.45f)..(diagram.boxRight + width * 0.45f) &&
                cy in diagram.labelTop..(diagram.boxTop - 2f)
        }
        val combined = nearby
            .groupBy { tok -> ((tok.top + tok.bottom) / 2f / 12f).toInt() }
            .maxByOrNull { (_, rowTokens) -> rowTokens.maxOf { (it.top + it.bottom) / 2f } }
            ?.value
            ?.sortedBy { it.left }
            ?.joinToString("") { it.text.trim() }
            ?.let { raw -> Normalizer.normalize(raw, Normalizer.Form.NFKC) }
            ?.takeIf { it.any(Char::isLetter) }
        if (combined != null) initialLabels[diagram] = combined
    }

    val missingLabelDiagrams = diagrams.filter { it !in initialLabels }
    for (batch in missingLabelDiagrams.chunked(16)) {
        val sheet = SegmentedChordLabelsSheet(sourceBitmap, batch)
        try {
            val result = recognizer.process(InputImage.fromBitmap(sheet.bitmap, 0)).awaitResult()
            initialLabels.putAll(sheet.mapLabelsByDiagram(ocrElements(result)))
        } finally {
            sheet.bitmap.recycle()
        }
    }

    val openMidi = TuningCatalog.get(TuningPresetId.STANDARD).openMidiNotes
    val parenFretRegex = Regex("\\((\\d{1,2})\\)")
    val leadAccidentalRegex = Regex("^([#♯♭b])([A-Ga-g])(.*)$")
    val sharpOcrPrefixRegex = Regex("^([iIHtl1|])([GCFADgcfad])(.*)$")
    val resolvedShapeCache = HashMap<List<Int?>, Int>()

    return diagrams.map { diagram ->
        val combinedLabel = initialLabels[diagram]
        val labelFret = combinedLabel?.let { parenFretRegex.find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
            ?.takeIf { it in 1..20 }
        val slotFret = diagram.baseFretSlot?.let { fretBySlot[it] }?.takeIf { it in 1..20 }

        val inferredBarreFret = if (labelFret == null && slotFret == null &&
            diagram.relativeFrets.any { it == 1 } && combinedLabel != null
        ) {
            val cleaned = parenFretRegex.replace(combinedLabel, "").trim()
            val normalizedChord = when {
                leadAccidentalRegex.matches(cleaned) -> leadAccidentalRegex.replace(cleaned) { m ->
                    "${m.groupValues[2]}${m.groupValues[1]}${m.groupValues[3]}"
                }
                diagram.baseFretSlot != null && sharpOcrPrefixRegex.matches(cleaned) ->
                    sharpOcrPrefixRegex.replace(cleaned) { m -> "${m.groupValues[2]}#${m.groupValues[3]}" }
                else -> cleaned
            }
            val rootSpec = ChordParser.parse(normalizedChord)?.root ?: ChordParser.parseNote(normalizedChord)?.first
            val rootStringIdx = diagram.relativeFrets.indexOfFirst { it == 1 }
            if (rootSpec != null && rootStringIdx in 0..1) {
                val rootPc = rootSpec.pitchClass.value
                val openPc = ((openMidi[rootStringIdx] % 12) + 12) % 12
                val delta = (rootPc - openPc + 12) % 12
                if (delta == 0) 12 else delta
            } else null
        } else null

        val cachedUnnumberedBarre = if (labelFret == null && slotFret == null && inferredBarreFret == null &&
            diagram.baseFretSlot == null && diagram.relativeFrets.none { it == 0 } && diagram.relativeFrets.any { it == 1 }
        ) {
            resolvedShapeCache[diagram.relativeFrets]
        } else null

        val baseFret = labelFret ?: slotFret ?: inferredBarreFret ?: cachedUnnumberedBarre ?: 1
        if (diagram.baseFretSlot == null && (labelFret != null || inferredBarreFret != null)) {
            resolvedShapeCache.putIfAbsent(diagram.relativeFrets, baseFret)
        }
        val mappedFrets = diagram.relativeFrets.map { rel ->
            when (rel) {
                null -> null
                0 -> 0
                else -> (baseFret + rel - 1).coerceIn(1, 24)
            }
        }
        TablatureChordHint(
            measure = diagram.measure,
            x = diagram.startX,
            name = combinedLabel,
            stringFrets = mappedFrets
        )
    }
}

internal suspend fun analyzeSystemsAndHeaders(
    bitmap: Bitmap,
    recognizer: TextRecognizer,
    staffLayout: DetectedStaffLayout,
    luma: IntArray
): AnalyzedScoreLayout {
    val headerTokens = mutableListOf<TablatureOcrToken>()
    val rawHeaderTokens = mutableListOf<TablatureOcrToken>()
    val measureResults = mutableListOf<AnalyzedMeasureResult>()
    val measureBoundsByNumber = HashMap<Int, Triple<TablatureStaffSystem, Float, Float>>()
    var measureNumber = 0

    staffLayout.systems.forEachIndexed { sIdx, system ->
        val ceilingY = staffLayout.headerCeilingsY.getOrElse(sIdx) { 0f }
        val header = TablatureHeaderImage(bitmap, system, ceilingY)
        try {
            val result = recognizer.process(InputImage.fromBitmap(header.bitmap, 0)).awaitResult()
            val located = ocrElements(result).map(header::locate)
            rawHeaderTokens += located
            headerTokens += located.filter { isHeaderTechniqueToken(it.text) }
        } finally {
            header.bitmap.recycle()
        }
        val bounds = system.measureBoundariesX.zipWithNext()
        bounds.forEachIndexed { bIdx, (left, right) ->
            measureNumber++
            measureBoundsByNumber[measureNumber] = Triple(system, left, right)
            measureResults += TablaturePixelAnalyzer.analyzeMeasure(
                luma = luma,
                width = bitmap.width,
                height = bitmap.height,
                system = system,
                measureNumber = measureNumber,
                leftBoundary = left,
                rightBoundary = right,
                isFirstInSystem = bIdx == 0,
                isLastInSystem = bIdx == bounds.lastIndex,
                headerCeilingY = ceilingY
            )
        }
    }

    val microHeaderSlots = measureResults.flatMap { it.headerSlots }
    val microHeaderTokens = mutableListOf<TablatureOcrToken>()
    for (batch in microHeaderSlots.chunked(32)) {
        val sheet = SegmentedHeaderSheet(batch)
        try {
            val result = recognizer.process(InputImage.fromBitmap(sheet.bitmap, 0)).awaitResult()
            microHeaderTokens += sheet.mapRecognizedElements(ocrElements(result))
                .filter { isHeaderTechniqueToken(it.text) }
        } finally {
            sheet.bitmap.recycle()
        }
    }
    microHeaderTokens.forEach { micro ->
        val microCx = (micro.left + micro.right) / 2f
        val overlaps = headerTokens.any { existing ->
            val existCx = (existing.left + existing.right) / 2f
            kotlin.math.abs(existCx - microCx) <= 12f && kotlin.math.abs(existing.top - micro.top) <= 14f
        }
        if (!overlaps) headerTokens += micro
    }
    return AnalyzedScoreLayout(headerTokens, rawHeaderTokens, measureResults, measureBoundsByNumber)
}
