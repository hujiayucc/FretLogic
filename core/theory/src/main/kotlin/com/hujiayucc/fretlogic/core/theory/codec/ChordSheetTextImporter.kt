package com.hujiayucc.fretlogic.core.theory.codec

import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.model.ChordSpec
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.NoteLetter
import com.hujiayucc.fretlogic.core.theory.model.NoteSpelling
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ProgressionBar
import com.hujiayucc.fretlogic.core.theory.model.ScaleMode
import java.util.UUID

data class ChordSheetImportPreview(
    val progression: Progression,
    val recognizedLines: Int,
    val ignoredLines: Int,
    val requiresStructureReview: Boolean
)

object ChordSheetTextImporter {
    private val bracketedChord = Regex("\\[([^\\]]{1,24})]")
    private val sectionHeading = Regex(
        "(?i)^(intro|verse|chorus|bridge|outro|pre[- ]?chorus|主歌|副歌|前奏|间奏|尾奏)\\s*[:：-]\\s*"
    )
    private val repeatMarkers = Regex("(?i)(\\|\\|:?|: ?\\|\\|?|\\b[12]\\.|D\\.?S\\.?|D\\.?C\\.?|Coda|Fine)")
    private val fretNumber = Regex("(?<![A-Za-z])(?:0|[1-9]|1[0-9]|2[0-4])(?![A-Za-z])")
    private val techniqueMarker = Regex("(?i)\\b(?:P|H|PO|HO|SL|SLIDE|FULL|BEND|VIB|TAP|TR)\\b")

    fun looksLikeSingleNoteTab(raw: String): Boolean {
        val tabHeader = Regex("(?i)\\bT\\s*A\\s*B\\b").containsMatchIn(raw) ||
            Regex("(?im)^\\s*T\\s*$[\\s\\S]*?^\\s*A\\s*$[\\s\\S]*?^\\s*B\\s*$")
                .containsMatchIn(raw)
        val fretCount = fretNumber.findAll(raw).count()
        val techniqueCount = techniqueMarker.findAll(raw).count()
        return fretCount >= 12 && (tabHeader || techniqueCount >= 3)
    }

    fun parse(
        raw: String,
        keyRoot: NoteSpelling = NoteSpelling(NoteLetter.C),
        mode: ScaleMode = ScaleMode.MAJOR,
        customQualities: List<ChordQualitySpec> = emptyList()
    ): Result<ChordSheetImportPreview> = runCatching {
        require(raw.length <= 200_000) { "Score text is too long" }
        val bars = mutableListOf<ProgressionBar>()
        var recognizedLines = 0
        var ignoredLines = 0

        raw.lineSequence().forEachIndexed { lineIndex, sourceLine ->
            val line = sourceLine.trim()
            if (line.isBlank()) return@forEachIndexed
            val marked = bracketedChord.findAll(line).map { it.groupValues[1].trim() }.toList()
            val tokens = if (marked.isNotEmpty()) {
                marked
            } else {
                val content = sectionHeading.replace(line, "")
                    .replace(Regex("\\s+[–—-]\\s+"), "|")
                splitChordRow(content) { it.isWhitespace() || it in "|,，;；" }
                    .map { it.trim().trim('{', '}', ':', '：', '.', '。') }
                    .filter(String::isNotBlank)
            }
            val parsed = tokens.mapNotNull { token ->
                parseChord(token, keyRoot, mode, customQualities)
            }
            val isChordRow = marked.isNotEmpty() ||
                (parsed.size == tokens.size && parsed.isNotEmpty()) ||
                (parsed.size >= 2 && parsed.size * 2 >= tokens.size)

            if (isChordRow && parsed.isNotEmpty()) {
                recognizedLines++
                parsed.forEachIndexed { tokenIndex, chord ->
                    bars += ProgressionBar(
                        id = "score_line_${lineIndex + 1}_${tokenIndex + 1}",
                        chord = chord
                    )
                }
            } else {
                ignoredLines++
            }
        }

        require(bars.isNotEmpty()) { "No chord symbols were recognized" }
        ChordSheetImportPreview(
            progression = Progression(id = "score_import_${UUID.randomUUID()}", bars = bars),
            recognizedLines = recognizedLines,
            ignoredLines = ignoredLines,
            requiresStructureReview = repeatMarkers.containsMatchIn(raw)
        )
    }

    private fun parseChord(
        token: String,
        keyRoot: NoteSpelling,
        mode: ScaleMode,
        customQualities: List<ChordQualitySpec>
    ): ChordSpec? {
        // Strip grouping punctuation on a chord row, preserving parentheses inside chord names.
        val symbol = when {
            token.startsWith('(') -> token.removePrefix("(").removeSuffix(")")
            '(' !in token -> token.trimEnd(')')
            else -> token
        }
        return ChordParser.parse(symbol, customQualities) ?: ChordParser.parseRomanNumeral(symbol, keyRoot, mode)
    }
}

/** A comma or space inside an attached suffix, e.g. C7(b9, #11), belongs to that chord. */
internal inline fun splitChordRow(text: String, separator: (Char) -> Boolean): List<String> = buildList {
    var start = 0
    var suffixDepth = 0
    text.forEachIndexed { i, c ->
        when {
            c == '(' && i > start && text[i - 1] != '(' && !text[i - 1].isWhitespace() -> suffixDepth++
            c == ')' && suffixDepth > 0 -> suffixDepth--
            suffixDepth == 0 && separator(c) -> {
                if (start < i) add(text.substring(start, i))
                start = i + 1
            }
        }
    }
    if (start < text.length) add(text.substring(start))
}
