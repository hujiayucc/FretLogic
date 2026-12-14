package com.hujiayucc.fretlogic.ui.score

internal data class MarkdownStyle(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val strike: Boolean = false,
    val code: Boolean = false
)

internal data class MarkdownSpan(val text: String, val style: MarkdownStyle = MarkdownStyle())

internal sealed interface MarkdownBlock {
    data class Heading(val level: Int, val spans: List<MarkdownSpan>) : MarkdownBlock
    data class Paragraph(val spans: List<MarkdownSpan>) : MarkdownBlock
    data class Code(val language: String, val content: String, val closed: Boolean) : MarkdownBlock
    data class ListBlock(val ordered: Boolean, val items: List<ListItem>) : MarkdownBlock
    data class Quote(val blocks: List<MarkdownBlock>) : MarkdownBlock
    data object Rule : MarkdownBlock
    data class Table(val headings: List<List<MarkdownSpan>>, val rows: List<List<List<MarkdownSpan>>>) : MarkdownBlock
}

internal data class ListItem(val blocks: List<MarkdownBlock>)

internal object MarkdownBlockParser {
    private val heading = Regex("^ {0,3}(#{1,4})(?:[ \\t]+|$)(.*)$")
    private val listMarker = Regex("^( *)([-+*]|[0-9]+[.)])[ \\t]+(.*)$")
    private val quote = Regex("^ {0,3}> ?(.*)$")
    private val fence = Regex("^ {0,3}(`{3,}|~{3,})(.*)$")
    private val rule = Regex("^ {0,3}(?:(?:\\*\\s*){3,}|(?:-\\s*){3,}|(?:_\\s*){3,})$")

    fun parse(source: String): List<MarkdownBlock> = parseLines(source.replace("\r\n", "\n").replace('\r', '\n').split('\n'))

    private fun parseLines(lines: List<String>): List<MarkdownBlock> {
        val result = mutableListOf<MarkdownBlock>()
        var index = 0
        while (index < lines.size) {
            val line = lines[index]
            if (line.isBlank()) {
                index++
                continue
            }
            val fenceMatch = fence.matchEntire(line)
            if (fenceMatch != null) {
                val marker = fenceMatch.groupValues[1]
                val language = fenceMatch.groupValues[2].trim()
                val content = mutableListOf<String>()
                index++
                var closed = false
                while (index < lines.size) {
                    val candidate = lines[index]
                    val closing = Regex("^ {0,3}${Regex.escape(marker.first().toString())}{${marker.length},}[ \\t]*$")
                    if (closing.matches(candidate)) {
                        closed = true
                        index++
                        break
                    }
                    content += candidate
                    index++
                }
                result += MarkdownBlock.Code(language, content.joinToString("\n"), closed)
                continue
            }
            val headingMatch = heading.matchEntire(line)
            if (headingMatch != null) {
                result += MarkdownBlock.Heading(
                    headingMatch.groupValues[1].length,
                    parseInline(headingMatch.groupValues[2].replace(Regex("[ \\t]+#+[ \\t]*$"), ""))
                )
                index++
                continue
            }
            if (rule.matches(line)) {
                result += MarkdownBlock.Rule
                index++
                continue
            }
            if (quote.matches(line)) {
                val quotedLines = mutableListOf<String>()
                while (index < lines.size) {
                    val match = quote.matchEntire(lines[index]) ?: break
                    quotedLines += match.groupValues[1]
                    index++
                }
                result += MarkdownBlock.Quote(parseLines(quotedLines))
                continue
            }
            if (listMarker.matches(line)) {
                val (block, next) = parseList(lines, index)
                result += block
                index = next
                continue
            }
            val tableEnd = tableEnd(lines, index)
            if (tableEnd != null) {
                val headings = splitTableRow(lines[index]).map(::parseInline)
                val rows = (index + 2 until tableEnd).map { row ->
                    val cells = splitTableRow(lines[row])
                    List(headings.size) { col -> parseInline(cells.getOrElse(col) { "" }) }
                }
                result += MarkdownBlock.Table(headings, rows)
                index = tableEnd
                continue
            }

            val paragraph = mutableListOf(line)
            index++
            while (index < lines.size && lines[index].isNotBlank() && !startsBlock(lines, index)) {
                paragraph += lines[index]
                index++
            }
            result += MarkdownBlock.Paragraph(parseInline(paragraph.joinToString("\n")))
        }
        return result
    }

    private fun parseList(lines: List<String>, start: Int): Pair<MarkdownBlock.ListBlock, Int> {
        val first = listMarker.matchEntire(lines[start]) ?: error("Expected a list marker")
        val baseIndent = first.groupValues[1].length
        val ordered = first.groupValues[2].first().isDigit()
        val items = mutableListOf<ListItem>()
        var index = start
        while (index < lines.size) {
            val match = listMarker.matchEntire(lines[index]) ?: break
            val indent = match.groupValues[1].length
            val currentOrdered = match.groupValues[2].first().isDigit()
            if (indent != baseIndent || currentOrdered != ordered) break
            val itemLines = mutableListOf(match.groupValues[3])
            index++
            while (index < lines.size) {
                val next = lines[index]
                if (next.isBlank()) {
                    val following = lines.getOrNull(index + 1)
                    if (following != null && following.isNotBlank() && leadingSpaces(following) > baseIndent) {
                        itemLines += ""
                        index++
                        continue
                    }
                    index++
                    break
                }
                val nestedMarker = listMarker.matchEntire(next)
                if (nestedMarker != null && nestedMarker.groupValues[1].length == baseIndent) break
                val indentation = leadingSpaces(next)
                if (indentation <= baseIndent) break
                itemLines += next.drop(minOf(indentation, baseIndent + 2))
                index++
            }
            items += ListItem(parseLines(itemLines))
        }
        return MarkdownBlock.ListBlock(ordered, items) to index
    }

    private fun startsBlock(lines: List<String>, index: Int): Boolean {
        val line = lines[index]
        if (heading.matches(line) || fence.matches(line) || rule.matches(line) || quote.matches(line) || listMarker.matches(line)) {
            return true
        }
        return tableEnd(lines, index) != null
    }

    private fun tableEnd(lines: List<String>, start: Int): Int? {
        if (start + 1 >= lines.size || '|' !in lines[start] || !isTableDivider(lines[start + 1])) return null
        var index = start + 2
        while (index < lines.size && '|' in lines[index] && lines[index].isNotBlank()) index++
        return index
    }

    private fun isTableDivider(line: String): Boolean {
        val cells = splitTableRow(line)
        return cells.isNotEmpty() && cells.all { it.matches(Regex("\\s*:?-{3,}:?\\s*")) }
    }

    private fun splitTableRow(line: String): List<String> =
        line.trim().removePrefix("|").removeSuffix("|").split(Regex("(?<!\\\\)\\|"))
            .map { it.trim().replace("\\|", "|") }

    private fun leadingSpaces(line: String): Int = line.takeWhile { it == ' ' }.length

    private fun parseInline(text: String): List<MarkdownSpan> {
        val result = mutableListOf<MarkdownSpan>()
        val plain = StringBuilder()
        fun flush(style: MarkdownStyle = MarkdownStyle()) {
            if (plain.isNotEmpty()) {
                appendSpan(result, plain.toString(), style)
                plain.setLength(0)
            }
        }
        var index = 0
        while (index < text.length) {
            if (text[index] == '\\' && index + 1 < text.length && text[index + 1] in "\\`*_~") {
                plain.append(text[index + 1])
                index += 2
                continue
            }
            val delimiter = listOf("**", "__", "~~", "`", "*", "_")
                .firstOrNull { text.startsWith(it, index) && (it != "_" || underscoreCanOpen(text, index)) }
            if (delimiter == null) {
                plain.append(text[index++])
                continue
            }
            val closing = findClosing(text, delimiter, index + delimiter.length)
            if (closing < 0 || closing == index + delimiter.length) {
                plain.append(delimiter)
                index += delimiter.length
                continue
            }
            flush()
            val inner = text.substring(index + delimiter.length, closing)
            val nested = if (delimiter == "`") listOf(MarkdownSpan(inner, MarkdownStyle(code = true))) else {
                val style = when (delimiter) {
                    "**", "__" -> MarkdownStyle(bold = true)
                    "~~" -> MarkdownStyle(strike = true)
                    else -> MarkdownStyle(italic = true)
                }
                parseInline(inner).map { span -> span.copy(style = combine(style, span.style)) }
            }
            nested.forEach { appendSpan(result, it.text, it.style) }
            index = closing + delimiter.length
        }
        flush()
        return result
    }

    private fun findClosing(text: String, delimiter: String, from: Int): Int {
        var index = from
        while (index <= text.length - delimiter.length) {
            if (text[index] == '\\') {
                index += 2
                continue
            }
            if (text.startsWith(delimiter, index)) return index
            index++
        }
        return -1
    }

    private fun underscoreCanOpen(text: String, index: Int): Boolean =
        index == 0 || !text[index - 1].isLetterOrDigit()

    private fun combine(parent: MarkdownStyle, child: MarkdownStyle) = MarkdownStyle(
        bold = parent.bold || child.bold,
        italic = parent.italic || child.italic,
        strike = parent.strike || child.strike,
        code = parent.code || child.code
    )

    private fun appendSpan(target: MutableList<MarkdownSpan>, text: String, style: MarkdownStyle) {
        if (text.isEmpty()) return
        val last = target.lastOrNull()
        if (last != null && last.style == style) target[target.lastIndex] = last.copy(text = last.text + text)
        else target += MarkdownSpan(text, style)
    }
}

/** Reuses fully closed block nodes while reparsing only the unfinished tail of a stream. */
internal class StreamingMarkdownParser {
    private var stableSource = ""
    private var stableBlocks = emptyList<MarkdownBlock>()

    fun parse(source: String): List<MarkdownBlock> {
        if (!source.startsWith(stableSource)) {
            stableSource = ""
            stableBlocks = emptyList()
        }
        val normalized = source.replace("\r\n", "\n").replace('\r', '\n')
        if (!normalized.startsWith(stableSource)) {
            stableSource = ""
            stableBlocks = emptyList()
        }
        for (boundary in stableBoundaries(normalized, stableSource.length).asReversed()) {
            val added = normalized.substring(stableSource.length, boundary)
            val parsed = MarkdownBlockParser.parse(added)
            if (parsed.lastOrNull() is MarkdownBlock.ListBlock || parsed.lastOrNull() is MarkdownBlock.Quote) continue
            if (parsed.isNotEmpty()) {
                stableBlocks += parsed
                stableSource = normalized.substring(0, boundary)
                break
            }
        }
        return stableBlocks + MarkdownBlockParser.parse(normalized.substring(stableSource.length))
    }

    private fun stableBoundaries(source: String, minimum: Int): List<Int> {
        var inFence: Char? = null
        var fenceWidth = 0
        var seenContent = false
        var previousBlankStart = -1
        val candidates = mutableListOf<Int>()
        var offset = 0
        for (line in source.splitToSequence('\n')) {
            val trimmed = line.trimStart()
            val marker = trimmed.firstOrNull()?.takeIf { it == '`' || it == '~' }
            if (marker != null && trimmed.takeWhile { it == marker }.length >= 3) {
                val width = trimmed.takeWhile { it == marker }.length
                if (inFence == null) {
                    inFence = marker
                    fenceWidth = width
                } else if (inFence == marker && width >= fenceWidth) {
                    inFence = null
                }
            }
            if (inFence == null) {
                if (line.isBlank()) {
                    if (seenContent && previousBlankStart < 0) previousBlankStart = offset
                } else {
                    if (previousBlankStart >= minimum) candidates += offset
                    previousBlankStart = -1
                    seenContent = true
                }
            }
            offset += line.length + 1
        }
        return candidates
    }
}
