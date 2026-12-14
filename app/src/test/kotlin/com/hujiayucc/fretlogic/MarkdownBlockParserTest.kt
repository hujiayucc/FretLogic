package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.ui.score.MarkdownBlock
import com.hujiayucc.fretlogic.ui.score.MarkdownBlockParser
import com.hujiayucc.fretlogic.ui.score.StreamingMarkdownParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MarkdownBlockParserTest {
    @Test
    fun parsesHeadingsParagraphsInlineStylesAndSoftLineBreaks() {
        val blocks = MarkdownBlockParser.parse(
            "# One\n## Two\n### Three\n#### Four\n\nPlain **bold** _italic_ ~~gone~~ and `code`.\nNext line."
        )
        assertEquals(listOf(1, 2, 3, 4), blocks.take(4).map { assertIs<MarkdownBlock.Heading>(it).level })
        val paragraph = assertIs<MarkdownBlock.Paragraph>(blocks[4])
        assertEquals("Plain bold italic gone and code.\nNext line.", paragraph.spans.joinToString("") { it.text })
        assertTrue(paragraph.spans.any { it.text == "bold" && it.style.bold })
        assertTrue(paragraph.spans.any { it.text == "italic" && it.style.italic })
        assertTrue(paragraph.spans.any { it.text == "gone" && it.style.strike })
        assertTrue(paragraph.spans.any { it.text == "code" && it.style.code })
    }

    @Test
    fun parsesFencedCodeNestedListsQuotesRulesAndTables() {
        val blocks = MarkdownBlockParser.parse(
            """```kotlin
                |val answer = 42
                |```
                |
                |- parent
                |  - child
                |- sibling
                |
                |> quoted **text**
                |
                |---
                |
                || key | value |
                || --- | :---: |
                || root | C     |
                |""".trimMargin()
        )
        val code = assertIs<MarkdownBlock.Code>(blocks[0])
        assertEquals("kotlin", code.language)
        assertTrue(code.closed)
        assertTrue(code.content.contains("val answer = 42"))
        val list = assertIs<MarkdownBlock.ListBlock>(blocks[1])
        assertEquals(2, list.items.size)
        val nested = assertIs<MarkdownBlock.ListBlock>(list.items.first().blocks.last())
        assertEquals("child", assertIs<MarkdownBlock.Paragraph>(nested.items.single().blocks.single()).spans.single().text)
        assertIs<MarkdownBlock.Quote>(blocks[2])
        assertIs<MarkdownBlock.Rule>(blocks[3])
        val table = assertIs<MarkdownBlock.Table>(blocks[4])
        assertEquals(listOf("key", "value"), table.headings.map { it.joinToString("") { span -> span.text } })
        assertEquals("C", table.rows.single()[1].single().text)
    }

    @Test
    fun incompleteInlineAndFenceMarkersRemainSafePreviews() {
        val blocks = MarkdownBlockParser.parse("**unfinished\n\n```text\npartial <script>")
        val paragraph = assertIs<MarkdownBlock.Paragraph>(blocks[0])
        assertEquals("**unfinished", paragraph.spans.joinToString("") { it.text })
        assertFalse(paragraph.spans.any { it.style.bold })
        val code = assertIs<MarkdownBlock.Code>(blocks[1])
        assertFalse(code.closed)
        assertEquals("partial <script>", code.content)
    }

    @Test
    fun streamingParserKeepsClosedBlocksAndUpdatesOnlyTheOpenTail() {
        val parser = StreamingMarkdownParser()
        val first = parser.parse("# Stable\n\nfirst paragraph")
        val second = parser.parse("# Stable\n\nfirst paragraph\n\n**active")
        assertSame(first.first(), second.first())
        assertEquals(3, second.size)
        assertEquals("**active", assertIs<MarkdownBlock.Paragraph>(second.last()).spans.joinToString("") { it.text })
    }
}
