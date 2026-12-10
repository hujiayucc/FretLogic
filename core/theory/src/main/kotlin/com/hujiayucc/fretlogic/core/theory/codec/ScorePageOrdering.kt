package com.hujiayucc.fretlogic.core.theory.codec

import java.text.Normalizer
import kotlin.math.abs

data class ScorePageLineToken(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val elementCount: Int = 1
)

data class ScorePageCandidateInput(
    val originalIndex: Int,
    val pageWidth: Float,
    val pageHeight: Float,
    val staffSystems: List<TablatureStaffSystem>,
    val wholePageText: String,
    val lineTokens: List<ScorePageLineToken>,
    val marginLineTokens: List<ScorePageLineToken> = emptyList()
)

data class ScorePageKey(
    val originalIndex: Int,
    val pageNumber: Int?,
    val totalPages: Int?,
    val confidence: Int,
    val isOpeningPage: Boolean,
    val firstMeasureNumber: Int?
)

object ScorePageOrdering {
    private val tempoPattern = Regex("(?:=|♩|\\bbpm\\b)\\s*(\\d{2,3})", RegexOption.IGNORE_CASE)
    private val timeSigPattern = Regex("(?<!\\d)([1-9]|1[0-6])\\s*/\\s*(2|4|8|16)(?!\\d)")
    private val explicitKeywordPagePattern = Regex(
        "(?i)(?:\\b(?:page|pg\\.?|p\\.?)\\s*0*([1-9]\\d{0,2})(?:\\s*/\\s*0*([1-9]\\d{0,2}))?\\b|第\\s*0*([1-9]\\d{0,2})\\s*[页頁](?:\\s*/\\s*共?\\s*0*([1-9]\\d{0,2})\\s*[页頁]?)?)"
    )
    private val flankedDashPagePattern = Regex("^[-—–·]\\s*0*([1-9]\\d{0,2})\\s*[-—–·]$")
    private val fractionPagePattern = Regex("(?<!\\d)0*([1-9]\\d{0,2})\\s*/\\s*0*([1-9]\\d{0,2})(?!\\d)")
    private val standaloneIntPattern = Regex("^0*([1-9]\\d{0,2})$")
    private val dateContextPattern = Regex("\\b\\d{4}\\s*/\\s*\\d{1,2}\\s*/\\s*\\d{1,2}\\b")
    private val copyrightOrHeaderNoise = Regex("(?i)(?:版权|声明|禁止|违者|吉他世界|www\\.|http|capo|bpm|tuning)")

    private data class CandidateMatch(
        val page: Int,
        val total: Int?,
        val confidence: Int
    )

    fun extractPageKey(input: ScorePageCandidateInput, expectedTotalPages: Int? = null): ScorePageKey {
        val h = input.pageHeight.coerceAtLeast(1f)
        val w = input.pageWidth.coerceAtLeast(1f)
        val lines = mergeMarginAndWholeLines(input.lineTokens, input.marginLineTokens, h)
        val lastStaffBottom = input.staffSystems.lastOrNull()?.let { sys ->
            val sp = ((sys.stringLineY.last() - sys.stringLineY.first()) / 5f).coerceAtLeast(8f)
            sys.stringLineY.last() + sp * 1.4f
        }
        val firstStaffTop = input.staffSystems.firstOrNull()?.let { sys ->
            val sp = ((sys.stringLineY.last() - sys.stringLineY.first()) / 5f).coerceAtLeast(8f)
            sys.stringLineY.first() - sp * 0.5f
        }

        val bottomThreshold = maxOf(h * 0.80f, lastStaffBottom ?: (h * 0.82f))
        val topThreshold = minOf(h * 0.14f, firstStaffTop ?: (h * 0.14f))

        val matches = mutableListOf<CandidateMatch>()
        for (line in lines) {
            val norm = Normalizer.normalize(line.text.trim(), Normalizer.Form.NFKC)
            if (norm.isEmpty()) continue
            val cy = (line.top + line.bottom) / 2f
            val cx = (line.left + line.right) / 2f
            val cxRatio = cx / w
            val inBottomMargin = cy >= bottomThreshold
            val inTopMargin = cy <= topThreshold
            val inMargin = inBottomMargin || inTopMargin
            val insideAnyStaff = input.staffSystems.any { sys ->
                val sp = ((sys.stringLineY.last() - sys.stringLineY.first()) / 5f).coerceAtLeast(8f)
                cy >= sys.stringLineY.first() - sp * 2.2f && cy <= sys.stringLineY.last() + sp * 2.2f
            }

            // 1. Explicit "Page 2 / 3", "P.2", "第2页"
            explicitKeywordPagePattern.find(norm)?.let { m ->
                val p = (m.groupValues[1].ifEmpty { m.groupValues[3] }).toIntOrNull()
                val tot = (m.groupValues[2].ifEmpty { m.groupValues[4] }).toIntOrNull()
                if (p != null && p in 1..200 && (tot == null || p <= tot)) {
                    val bonus = if (inMargin) 45 else 35
                    matches += CandidateMatch(p, tot, bonus + totalBonus(tot, expectedTotalPages))
                }
            }

            // 2. "- 2 -" margin indicator
            if (inMargin && !insideAnyStaff) {
                flankedDashPagePattern.find(norm)?.let { m ->
                    val p = m.groupValues[1].toIntOrNull()
                    if (p != null && p in 1..200) {
                        matches += CandidateMatch(p, null, 38)
                    }
                }
            }

            // 3. Fraction "2/5", "3 / 5", "1/1" outside staff lines and dates
            if (inMargin && !insideAnyStaff && !dateContextPattern.containsMatchIn(norm) && !copyrightOrHeaderNoise.containsMatchIn(norm)) {
                fractionPagePattern.findAll(norm).forEach { m ->
                    val p = m.groupValues[1].toIntOrNull() ?: return@forEach
                    val tot = m.groupValues[2].toIntOrNull() ?: return@forEach
                    if (p in 1..99 && tot in 1..99 && p <= tot) {
                        val isFooterPosition = inBottomMargin || cy <= h * 0.09f
                        if (isFooterPosition) {
                            val score = (if (inBottomMargin) 36 else 30) + totalBonus(tot, expectedTotalPages)
                            matches += CandidateMatch(p, tot, score)
                        }
                    }
                }
            }

            // 4. Isolated single page integer in extreme bottom / top corner (never multi-token numbered-notation bar rows)
            if (!insideAnyStaff && !copyrightOrHeaderNoise.containsMatchIn(norm)) {
                val extremeBottom = cy >= maxOf(h * 0.87f, (lastStaffBottom ?: (h * 0.85f)))
                val extremeTopCorner = cy <= h * 0.08f && (cxRatio <= 0.18f || cxRatio >= 0.82f)
                if (extremeBottom || extremeTopCorner) {
                    val m = standaloneIntPattern.find(norm)
                    val p = m?.groupValues?.getOrNull(1)?.toIntOrNull()
                    val rowNeighbors = lines.count { other ->
                        other !== line && abs((other.top + other.bottom) / 2f - cy) <= maxOf(10f, h * 0.01f) &&
                            !copyrightOrHeaderNoise.containsMatchIn(Normalizer.normalize(other.text, Normalizer.Form.NFKC))
                    }
                    val validHorizontalPos = cxRatio <= 0.18f || cxRatio in 0.35f..0.65f || cxRatio >= 0.82f
                    if (p != null && p in 1..99 && line.elementCount <= 2 && rowNeighbors == 0 && validHorizontalPos) {
                        val bonus = if (extremeBottom) 24 else 20
                        matches += CandidateMatch(p, null, bonus)
                    }
                }
            }
        }

        val best = matches.maxByOrNull { it.confidence }
        val normalizedText = Normalizer.normalize(input.wholePageText, Normalizer.Form.NFKC)
        val hasTempo = tempoPattern.containsMatchIn(normalizedText)
        val hasTimeSig = timeSigPattern.containsMatchIn(normalizedText)
        val firstMeasure = detectFirstMeasureNumber(input, lines)
        val isOpening = hasTempo || hasTimeSig || (firstMeasure == 1)

        return ScorePageKey(
            originalIndex = input.originalIndex,
            pageNumber = best?.page,
            totalPages = best?.total,
            confidence = best?.confidence ?: 0,
            isOpeningPage = isOpening,
            firstMeasureNumber = firstMeasure
        )
    }

    fun sortPages(inputs: List<ScorePageCandidateInput>): List<Pair<ScorePageCandidateInput, ScorePageKey>> {
        if (inputs.size <= 1) {
            return inputs.map { it to extractPageKey(it, inputs.size) }
        }
        val expected = inputs.size
        val keys = inputs.map { extractPageKey(it, expected) }
        val hasExplicitPageOne = keys.any { it.pageNumber == 1 }

        val indexed = inputs.zip(keys)
        return indexed.sortedWith { (_, k1), (_, k2) ->
            // Effective sort page: if Page 1 omits explicit page number while Pages 2..N are numbered, treat opening unnumbered page as 1
            val p1 = effectiveSortPage(k1, hasExplicitPageOne)
            val p2 = effectiveSortPage(k2, hasExplicitPageOne)
            when {
                p1 != null && p2 != null && p1 != p2 -> p1.compareTo(p2)
                p1 != null && p2 == null -> -1
                p1 == null && p2 != null -> 1
                k1.isOpeningPage != k2.isOpeningPage -> if (k1.isOpeningPage) -1 else 1
                k1.firstMeasureNumber != null && k2.firstMeasureNumber != null && k1.firstMeasureNumber != k2.firstMeasureNumber ->
                    k1.firstMeasureNumber.compareTo(k2.firstMeasureNumber)
                else -> k1.originalIndex.compareTo(k2.originalIndex)
            }
        }
    }

    private fun effectiveSortPage(key: ScorePageKey, hasExplicitPageOne: Boolean): Int? {
        if (key.pageNumber != null) return key.pageNumber
        if (!hasExplicitPageOne && key.isOpeningPage) return 1
        return null
    }

    private fun totalBonus(tot: Int?, expected: Int?): Int {
        if (tot == null || expected == null || expected <= 1) return 0
        return if (tot == expected) 12 else 0
    }

    private fun detectFirstMeasureNumber(
        input: ScorePageCandidateInput,
        lines: List<ScorePageLineToken>
    ): Int? {
        val sys = input.staffSystems.firstOrNull() ?: return null
        val sp = ((sys.stringLineY.last() - sys.stringLineY.first()) / 5f).coerceAtLeast(8f)
        val topLineY = sys.stringLineY.first()
        val firstBarX = sys.measureBoundariesX.firstOrNull() ?: return null
        return lines.mapNotNull { line ->
            val norm = Normalizer.normalize(line.text.trim(), Normalizer.Form.NFKC)
            val num = standaloneIntPattern.find(norm)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
            if (num !in 1..500) return@mapNotNull null
            val cx = (line.left + line.right) / 2f
            val cy = (line.top + line.bottom) / 2f
            val nearBarStart = cx >= firstBarX - sp * 1.5f && cx <= firstBarX + sp * 3.5f
            val justAboveStaff = cy >= topLineY - sp * 2.5f && cy <= topLineY - sp * 0.1f
            if (nearBarStart && justAboveStaff) num else null
        }.minOrNull()
    }

    private fun mergeMarginAndWholeLines(
        wholeLines: List<ScorePageLineToken>,
        marginLines: List<ScorePageLineToken>,
        pageHeight: Float
    ): List<ScorePageLineToken> {
        if (marginLines.isEmpty()) return wholeLines
        val merged = wholeLines.toMutableList()
        val yTol = maxOf(10f, pageHeight * 0.008f)
        for (ml in marginLines) {
            val mCy = (ml.top + ml.bottom) / 2f
            val mCx = (ml.left + ml.right) / 2f
            val dup = merged.any { existing ->
                val eCy = (existing.top + existing.bottom) / 2f
                val eCx = (existing.left + existing.right) / 2f
                abs(eCy - mCy) <= yTol && abs(eCx - mCx) <= maxOf(40f, (existing.right - existing.left) * 0.8f) &&
                    existing.text.trim().isNotEmpty()
            }
            if (!dup) merged += ml
        }
        return merged
    }
}
