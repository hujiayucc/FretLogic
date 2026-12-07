package com.hujiayucc.fretlogic.ui.score

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import androidx.core.graphics.createBitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKit
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.hujiayucc.fretlogic.core.theory.codec.ScorePageCandidateInput
import com.hujiayucc.fretlogic.core.theory.codec.ScorePageLineToken
import com.hujiayucc.fretlogic.core.theory.codec.ScorePageOrdering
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
import com.hujiayucc.fretlogic.ui.score.recognition.TablatureMeasureImage
import com.hujiayucc.fretlogic.ui.score.recognition.TablaturePixelAnalyzer
import com.hujiayucc.fretlogic.ui.score.recognition.TablatureStaffDetector
import com.hujiayucc.fretlogic.ui.score.recognition.vibratoDigitImage
import java.io.IOException
import java.text.Normalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

private const val maxScoreFileBytes = 1_000_000

private object ScoreRecognitionRuntime {
    @Volatile
    private var initialized = false

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        MlKit.initialize(context.applicationContext)
        initialized = true
    }
}

internal suspend fun readScoreText(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > maxScoreFileBytes) throw IOException("Score file is too large")
            output.write(buffer, 0, count)
        }
        output.toString(Charsets.UTF_8.name())
    } ?: throw IOException("Unable to read selected score")
}

internal suspend fun recognizeScoreImage(
    context: Context,
    uri: Uri,
    preferredBpm: Int = 96
): ScoreImageRecognitionResult = recognizeScoreImages(context, listOf(uri), preferredBpm)

internal suspend fun recognizeScoreImages(
    context: Context,
    uris: List<Uri>,
    preferredBpm: Int = 96
): ScoreImageRecognitionResult = recognizeScoreSources(
    context = context,
    count = uris.size,
    preferredBpm = preferredBpm,
    loadImage = { index -> InputImage.fromFilePath(context, uris[index]) }
)

internal suspend fun recognizeScoreBitmap(context: Context, bitmap: Bitmap): String =
    recognizeScoreBitmapResult(context, bitmap).text

internal suspend fun recognizeScoreBitmapResult(
    context: Context,
    bitmap: Bitmap,
    preferredBpm: Int = 96
): ScoreImageRecognitionResult = recognizeScoreBitmapsResult(context, listOf(bitmap), preferredBpm)

internal suspend fun recognizeScoreBitmapsResult(
    context: Context,
    bitmaps: List<Bitmap>,
    preferredBpm: Int = 96
): ScoreImageRecognitionResult = recognizeScoreSources(
    context = context,
    count = bitmaps.size,
    preferredBpm = preferredBpm,
    loadImage = { index -> InputImage.fromBitmap(bitmaps[index], 0) }
)

private suspend fun recognizeScoreSources(
    context: Context,
    count: Int,
    preferredBpm: Int,
    loadImage: (Int) -> InputImage
): ScoreImageRecognitionResult = withContext(Dispatchers.IO) {
    require(count > 0) { "At least one score image is required" }
    ScoreRecognitionRuntime.initialize(context)
    val latin = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    try {
        if (count == 1) {
            val image = loadImage(0)
            val bitmap = image.bitmapInternal
            val layout = bitmap?.let(TablatureStaffDetector::detectWithLayout)
                ?: DetectedStaffLayout(emptyList(), emptyList())
            val recognized = latin.process(image).awaitResult()
            val width = (bitmap?.width ?: image.width).toFloat()
            val height = (bitmap?.height ?: image.height).toFloat()
            val key = ScorePageOrdering.extractPageKey(
                ScorePageCandidateInput(
                    originalIndex = 0,
                    pageWidth = width,
                    pageHeight = height,
                    staffSystems = layout.systems,
                    wholePageText = recognized.text,
                    lineTokens = ocrLines(recognized)
                )
            )
            return@withContext ScoreImageRecognitionResult(
                text = recognized.text,
                tablature = parseTabCandidate(
                    recognized = recognized,
                    bitmap = bitmap,
                    recognizer = latin,
                    staffLayout = layout,
                    preferredBpm = preferredBpm,
                    isLastPage = true
                )?.preview,
                pageCount = 1,
                pageNumbers = listOf(key.pageNumber)
            )
        }

        // Pass 1 (low-memory): collect whole-page OCR, staff layout, and margin OCR without retaining all Bitmaps
        data class ScannedScorePage(
            val layout: DetectedStaffLayout,
            val recognized: Text,
            val candidate: ScorePageCandidateInput
        )

        val scanned = (0 until count).map { index ->
            val image = loadImage(index)
            val bitmap = image.bitmapInternal
            val layout = bitmap?.let(TablatureStaffDetector::detectWithLayout)
                ?: DetectedStaffLayout(emptyList(), emptyList())
            val recognized = latin.process(image).awaitResult()
            val marginLines = bitmap?.let { recognizeMarginLineTokens(it, layout.systems, latin) }.orEmpty()
            val candidate = ScorePageCandidateInput(
                originalIndex = index,
                pageWidth = (bitmap?.width ?: image.width).toFloat(),
                pageHeight = (bitmap?.height ?: image.height).toFloat(),
                staffSystems = layout.systems,
                wholePageText = recognized.text,
                lineTokens = ocrLines(recognized),
                marginLineTokens = marginLines
            )
            ScannedScorePage(layout, recognized, candidate)
        }

        val orderedPairs = ScorePageOrdering.sortPages(scanned.map { it.candidate })
        val orderedPages = orderedPairs.map { (cand, key) -> scanned[cand.originalIndex] to key }
        val sharedBpm = orderedPages.firstNotNullOfOrNull { (page, _) -> detectedTempo(page.recognized.text) } ?: preferredBpm
        val sharedTimeSig = orderedPages.firstNotNullOfOrNull { (page, _) -> detectedTimeSignatureOrNull(page.recognized.text) } ?: (4 to 4)

        val parsedTabs = mutableListOf<TablatureImportPreview>()
        var carryChord: TablatureChordHint? = null
        orderedPages.forEachIndexed { pageIndex, (page, _) ->
            if (page.layout.systems.isEmpty()) return@forEachIndexed
            val reload = loadImage(page.candidate.originalIndex)
            val parsed = parseTabCandidate(
                recognized = page.recognized,
                bitmap = reload.bitmapInternal,
                recognizer = latin,
                staffLayout = page.layout,
                preferredBpm = sharedBpm,
                fallbackTimeSignature = sharedTimeSig,
                initialChord = carryChord,
                isLastPage = pageIndex == orderedPages.lastIndex
            )
            if (parsed != null) {
                parsedTabs += parsed.preview
                if (parsed.lastChord != null) carryChord = parsed.lastChord
            }
        }

        val mergedTab = parsedTabs.takeIf { it.isNotEmpty() }?.let {
            TablatureImageImporter.mergePages(it).getOrNull()
        }
        ScoreImageRecognitionResult(
            text = orderedPages.joinToString("\n\u000c\n") { (page, _) -> page.recognized.text },
            tablature = mergedTab,
            pageCount = orderedPages.size,
            pageNumbers = orderedPages.map { (_, key) -> key.pageNumber }
        )
    } finally {
        latin.close()
    }
}

internal data class ScoreImageRecognitionResult(
    val text: String,
    val tablature: TablatureImportPreview?,
    val pageCount: Int = 1,
    val pageNumbers: List<Int?> = emptyList()
)

private data class AnalyzedScoreLayout(
    val headerTokens: List<TablatureOcrToken>,
    val rawHeaderTokens: List<TablatureOcrToken>,
    val measureResults: List<AnalyzedMeasureResult>,
    val measureBoundsByNumber: Map<Int, Triple<TablatureStaffSystem, Float, Float>>
)

private data class ParsedTabPage(
    val preview: TablatureImportPreview,
    val lastChord: TablatureChordHint?
)

private suspend fun parseTabCandidate(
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

private suspend fun resolveChordHints(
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

private suspend fun analyzeSystemsAndHeaders(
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

private suspend fun recognizeSegmentedNoteTokens(
    bitmap: Bitmap,
    recognizer: TextRecognizer,
    measureResults: List<AnalyzedMeasureResult>,
    measureBoundsByNumber: Map<Int, Triple<TablatureStaffSystem, Float, Float>>,
    wholePageTokens: List<TablatureOcrToken>,
    vibrato: List<TablatureOcrToken>
): List<TablatureOcrToken> {
    val allSlots = measureResults.flatMap { it.noteSlots }
    val (preclassifiedSlots, ocrSlots) = allSlots.partition { it.preclassifiedText != null }
    val mappedFretTokens = mutableListOf<TablatureOcrToken>()
    preclassifiedSlots.forEach { slot ->
        mappedFretTokens += TablatureOcrToken(
            text = slot.preclassifiedText!!,
            left = slot.origLeft,
            top = slot.origTop,
            right = slot.origRight,
            bottom = slot.origBottom
        )
    }
    val missedSlots = mutableListOf<AnalyzedNoteSlot>()

    for (batch in ocrSlots.chunked(48)) {
        val sheet = SegmentedDigitsSheet(batch)
        try {
            val result = recognizer.process(InputImage.fromBitmap(sheet.bitmap, 0)).awaitResult()
            val (mapped, missed) = sheet.mapRecognizedElements(ocrSymbolsForSheet(result))
            mappedFretTokens += mapped
            missedSlots += missed
        } finally {
            sheet.bitmap.recycle()
        }
    }

    val wholePageDigits = wholePageTokens.filter { it.text.toIntOrNull() in 0..24 }
    for (slot in missedSlots) {
        recoverMissedSlotToken(slot, recognizer, wholePageDigits)?.let { mappedFretTokens += it }
    }

    val tokensByMeasure = HashMap<Int, MutableList<TablatureOcrToken>>()
    mappedFretTokens.forEach { tok ->
        val cx = (tok.left + tok.right) / 2f
        val cy = (tok.top + tok.bottom) / 2f
        val ownerMeasure = measureBoundsByNumber.entries.firstOrNull { (_, entry) ->
            val (sys, left, right) = entry
            val spacing = (sys.stringLineY.last() - sys.stringLineY.first()) / 5f
            cx >= left && cx <= right &&
                cy >= sys.stringLineY.first() - spacing && cy <= sys.stringLineY.last() + spacing
        }?.key
        if (ownerMeasure != null) {
            tokensByMeasure.getOrPut(ownerMeasure) { mutableListOf() }.add(tok)
        }
    }

    val fallbackTokens = mutableListOf<TablatureOcrToken>()
    for (res in measureResults) {
        if (tokensByMeasure[res.measure].orEmpty().isNotEmpty() || res.measureHint.isConfirmedRest) continue
        val (system, left, right) = measureBoundsByNumber[res.measure] ?: continue
        fallbackTokens += recoverEmptyMeasureTokens(bitmap, recognizer, system, left, right, vibrato)
    }
    return mappedFretTokens + fallbackTokens
}

private suspend fun recoverMissedSlotToken(
    slot: AnalyzedNoteSlot,
    recognizer: TextRecognizer,
    wholePageDigits: List<TablatureOcrToken>
): TablatureOcrToken? {
    suspend fun recognizeIsolated(smooth: Boolean): String? {
        val isolated = SegmentedDigitsSheet.buildIsolatedSlotBitmap(slot, smooth = smooth)
        return try {
            val result = recognizer.process(InputImage.fromBitmap(isolated, 0)).awaitResult()
            SegmentedDigitsSheet.normalizeDigitText(result.text).toIntOrNull()?.takeIf { it in 0..24 }?.toString()
        } finally {
            isolated.recycle()
        }
    }
    suspend fun recognizeAnchored(): String? {
        val (anchored, slotLeft, slotRight) = SegmentedDigitsSheet.buildAnchoredSlotBitmap(slot)
        return try {
            val result = recognizer.process(InputImage.fromBitmap(anchored, 0)).awaitResult()
            val inside = ocrSymbolsForSheet(result).filter { tok ->
                val cx = (tok.left + tok.right) / 2f
                cx in (slotLeft - 6f)..(slotRight + 6f)
            }.joinToString("") { it.text }
            SegmentedDigitsSheet.normalizeDigitText(inside).toIntOrNull()?.takeIf { it in 0..24 }?.toString()
        } finally {
            anchored.recycle()
        }
    }
    val fret = recognizeIsolated(smooth = false)
        ?: recognizeAnchored()
        ?: recognizeIsolated(smooth = true)
        ?: wholePageDigits.firstOrNull { digit ->
            val dCx = (digit.left + digit.right) / 2f
            val dCy = (digit.top + digit.bottom) / 2f
            val sCx = (slot.origLeft + slot.origRight) / 2f
            val sCy = (slot.origTop + slot.origBottom) / 2f
            val spanW = maxOf(10f, (slot.origRight - slot.origLeft) * 0.85f)
            val spanH = maxOf(10f, (slot.origBottom - slot.origTop) * 0.85f)
            kotlin.math.abs(dCx - sCx) <= spanW && kotlin.math.abs(dCy - sCy) <= spanH
        }?.text
    return fret?.let {
        TablatureOcrToken(it, slot.origLeft, slot.origTop, slot.origRight, slot.origBottom)
    }
}

private suspend fun recoverEmptyMeasureTokens(
    bitmap: Bitmap,
    recognizer: TextRecognizer,
    system: TablatureStaffSystem,
    left: Float,
    right: Float,
    vibrato: List<TablatureOcrToken>
): List<TablatureOcrToken> {
    val crop = TablatureMeasureImage(bitmap, system, left, right)
    try {
        val retry = recognizer.process(InputImage.fromBitmap(crop.bitmap, 0)).awaitResult()
        val recovered = ocrElements(retry).mapNotNull(crop::locate).mapNotNull(::normalizeRecoveredFret)
            .toMutableList()
        if (recovered.size > 1) {
            for (string in system.stringLineY.indices) {
                val row = crop.isolateString(string)
                try {
                    val result = recognizer.process(InputImage.fromBitmap(row, 0)).awaitResult()
                    val extra = ocrElements(result).mapNotNull { crop.locateString(it, string) }
                        .mapNotNull(::normalizeRecoveredFret)
                    recovered += extra.filter { candidate ->
                        recovered.none { it.top == candidate.top &&
                            it.left < candidate.right && it.right > candidate.left }
                    }
                } finally {
                    row.recycle()
                }
            }
        }
        return if (recovered.isNotEmpty()) recovered else recoverVibratoNote(recognizer, bitmap, system, left, right, vibrato)
    } finally {
        crop.bitmap.recycle()
    }
}

private suspend fun recoverVibratoNote(
    recognizer: TextRecognizer,
    bitmap: Bitmap,
    system: TablatureStaffSystem,
    left: Float,
    right: Float,
    vibrato: List<TablatureOcrToken>
): List<TablatureOcrToken> = buildList {
    val spacing = (system.stringLineY.last() - system.stringLineY.first()) / 5f
    val top = system.stringLineY.first()
    val marker = vibrato.firstOrNull { it.left in left..right && it.top in (top - 5f * spacing)..top }
        ?: return@buildList
    for (y in system.stringLineY) {
        val digit = vibratoDigitImage(bitmap, marker.left, y, spacing)
        try {
            val result = recognizer.process(InputImage.fromBitmap(digit, 0)).awaitResult()
            val text = Normalizer.normalize(result.text.trim(), Normalizer.Form.NFKC)
                .trim('(', ')', ' ', '[', ']')
            if (text.toIntOrNull() in 0..24) {
                add(TablatureOcrToken(text, marker.left - 1, y - 1, marker.left + 1, y + 1))
            }
        } finally {
            digit.recycle()
        }
    }
}

private fun normalizeRecoveredFret(token: TablatureOcrToken): TablatureOcrToken? {
    val text = Normalizer.normalize(token.text, Normalizer.Form.NFKC)
    return token.copy(text = text).takeIf { text.any(Char::isDigit) }
}

private suspend fun recognizeMarginLineTokens(
    bitmap: Bitmap,
    systems: List<TablatureStaffSystem>,
    recognizer: TextRecognizer
): List<ScorePageLineToken> {
    if (bitmap.width < 120 || bitmap.height < 120) return emptyList()
    val bands = buildList {
        val topH = (bitmap.height * 0.13f).toInt().coerceIn(32, bitmap.height)
        add(0 to topH)
        val staffBot = systems.lastOrNull()?.let { sys ->
            val sp = ((sys.stringLineY.last() - sys.stringLineY.first()) / 5f).coerceAtLeast(8f)
            (sys.stringLineY.last() + sp * 1.4f).toInt()
        }
        val botStart = maxOf((bitmap.height * 0.80f).toInt(), staffBot ?: (bitmap.height * 0.84f).toInt())
            .coerceIn(0, bitmap.height - 24)
        add(botStart to bitmap.height)
    }
    val out = mutableListOf<ScorePageLineToken>()
    val scale = 2
    for ((y0, y1) in bands) {
        val bandH = y1 - y0
        if (bandH <= 8) continue
        val strip = createBitmap(bitmap.width * scale, bandH * scale)
        try {
            Canvas(strip).apply {
                drawColor(Color.WHITE)
                drawBitmap(
                    bitmap,
                    Rect(0, y0, bitmap.width, y1),
                    Rect(0, 0, strip.width, strip.height),
                    null
                )
            }
            val result = recognizer.process(InputImage.fromBitmap(strip, 0)).awaitResult()
            out += ocrLines(result).map { line ->
                line.copy(
                    left = line.left / scale,
                    top = y0 + line.top / scale,
                    right = line.right / scale,
                    bottom = y0 + line.bottom / scale
                )
            }
        } finally {
            strip.recycle()
        }
    }
    return out
}

private fun ocrLines(recognized: Text): List<ScorePageLineToken> =
    recognized.textBlocks.flatMap { block ->
        block.lines.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            ScorePageLineToken(
                text = line.text,
                left = box.left.toFloat(),
                top = box.top.toFloat(),
                right = box.right.toFloat(),
                bottom = box.bottom.toFloat(),
                elementCount = line.elements.size.coerceAtLeast(1)
            )
        }
    }

private fun isHeaderTechniqueToken(raw: String): Boolean {
    val norm = Normalizer.normalize(raw.trim(), Normalizer.Form.NFKC)
    if (norm.isEmpty()) return false
    if (norm == "1/2" || norm == "1/4") return true
    return norm.none(Char::isDigit)
}

private fun ocrSymbolsForSheet(recognized: Text): List<TablatureOcrToken> =
    recognized.textBlocks.flatMap { block ->
        block.lines.flatMap { line ->
            line.elements.flatMap { element ->
                val syms = element.symbols
                if (syms.isEmpty()) {
                    listOfNotNull(element.boundingBox?.let { box ->
                        TablatureOcrToken(
                            element.text, box.left.toFloat(), box.top.toFloat(),
                            box.right.toFloat(), box.bottom.toFloat()
                        )
                    })
                } else {
                    syms.mapNotNull { sym ->
                        val box = sym.boundingBox ?: return@mapNotNull null
                        TablatureOcrToken(
                            sym.text, box.left.toFloat(), box.top.toFloat(),
                            box.right.toFloat(), box.bottom.toFloat()
                        )
                    }
                }
            }
        }
    }.sortedBy { it.left }

private fun ocrElements(recognized: Text): List<TablatureOcrToken> =
    recognized.textBlocks.flatMap { block ->
        block.lines.flatMap { line ->
            line.elements.mapNotNull { element ->
                val box = element.boundingBox ?: return@mapNotNull null
                TablatureOcrToken(
                    element.text, box.left.toFloat(), box.top.toFloat(),
                    box.right.toFloat(), box.bottom.toFloat()
                )
            }
        }
    }

private fun tablatureTokens(
    recognized: Text,
    systems: List<TablatureStaffSystem>
): List<TablatureOcrToken> {
    val elements = recognized.textBlocks.flatMap { it.lines }.flatMap { it.elements }
    val rawTokens = elements.flatMapIndexed { elementIndex, element ->
        element.symbols.mapIndexedNotNull { index, symbol ->
            val box = symbol.boundingBox ?: return@mapIndexedNotNull null
            val token = TablatureOcrToken(symbol.text, box.left.toFloat(), box.top.toFloat(),
                box.right.toFloat(), box.bottom.toFloat())
            LocatedSymbol(token, elementIndex, index)
        }
    }
    val numericSymbols = rawTokens.filter { it.token.text.matches(singleDigit) }
    val mergedNumbers = mutableListOf<TablatureOcrToken>()
    systems.forEach { system ->
        val spacing = system.stringLineY.zipWithNext { upper, lower -> lower - upper }
            .filter { it > 0f }
            .average()
            .toFloat()
        system.stringLineY.forEach { lineY ->
            val row = numericSymbols.filter { token ->
                kotlin.math.abs((token.token.top + token.token.bottom) / 2f - lineY) <= spacing * 0.48f
            }.sortedBy { it.token.left }
            var index = 0
            while (index < row.size) {
                val symbol = row[index++]
                val current = symbol.token
                val following = row.getOrNull(index)
                if (following != null) {
                    val next = following.token
                    val gap = next.left - current.right
                    val sameElement = following.elementIndex == symbol.elementIndex
                    val consecutive = sameElement && following.symbolIndex == symbol.symbolIndex + 1
                    val maximumGap = spacing * if (consecutive) 0.42f else 0.15f
                    val canJoin = !sameElement || consecutive
                    val combined = current.text + next.text
                    val sameHeight = kotlin.math.abs(next.top + next.bottom - current.top - current.bottom) <= spacing * 0.5f
                    if (canJoin && gap in -spacing * 0.2f..maximumGap && sameHeight && combined.toIntOrNull() in 10..24) {
                        mergedNumbers += current.copy(
                            text = combined,
                            right = next.right,
                            top = minOf(current.top, next.top),
                            bottom = maxOf(current.bottom, next.bottom)
                        )
                        index++
                        continue
                    }
                }
                mergedNumbers += current
            }
        }
    }
    val fallbackElements = elements.filter { it.symbols.isEmpty() }.mapNotNull { element ->
        val box = element.boundingBox ?: return@mapNotNull null
        TablatureOcrToken(element.text, box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat())
    }
    val techniqueWords = ocrElements(recognized).filter { token -> !token.text.any(Char::isDigit) }
    val inlineMarks = rawTokens.map { it.token }.filter { it.text == "/" || it.text == "~" }
    return (fallbackElements + mergedNumbers + techniqueWords + inlineMarks).distinct()
}

private val singleDigit = Regex("[0-9]")

private data class LocatedSymbol(val token: TablatureOcrToken, val elementIndex: Int, val symbolIndex: Int)

private fun detectedTempo(text: String): Int? =
    Regex("(?:=|♩)\\s*(\\d{2,3})").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
        ?.takeIf { it in 40..240 }

private fun detectedTimeSignatureOrNull(text: String): Pair<Int, Int>? {
    val match = Regex("(?<!\\d)([1-9]|1[0-6])\\s*/\\s*(2|4|8|16)(?!\\d)").find(text)
    return match?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { numerator ->
        match.groupValues.getOrNull(2)?.toIntOrNull()?.let { denominator -> numerator to denominator }
    }
}

private suspend fun <T> Task<T>.awaitResult(): T =
    suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { value ->
            if (continuation.isActive) continuation.resumeWith(Result.success(value))
        }
        addOnFailureListener { failure ->
            if (continuation.isActive) continuation.resumeWith(Result.failure(failure))
        }
        addOnCanceledListener {
            if (continuation.isActive) continuation.cancel()
        }
    }
