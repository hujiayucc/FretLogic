package com.hujiayucc.fretlogic.ui.score

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.google.mlkit.common.MlKit
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.hujiayucc.fretlogic.core.theory.codec.ScorePageCandidateInput
import com.hujiayucc.fretlogic.core.theory.codec.ScorePageOrdering
import com.hujiayucc.fretlogic.core.theory.codec.TablatureChordHint
import com.hujiayucc.fretlogic.core.theory.codec.TablatureImageImporter
import com.hujiayucc.fretlogic.core.theory.codec.TablatureImportPreview
import com.hujiayucc.fretlogic.ui.score.recognition.DetectedStaffLayout
import com.hujiayucc.fretlogic.ui.score.recognition.TablatureStaffDetector
import java.io.IOException
import kotlinx.coroutines.Dispatchers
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
