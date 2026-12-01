package com.jeffarese.rexmobile.ui

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlin.system.measureNanoTime
import org.junit.Test

class ChatMarkdownTest {
    @Test
    fun tableRetainsAlignmentEscapedPipesAndPartialRows() {
        val blocks = markdownBlocks("Name | Count | Status\n:--- | ---: | :---:\nA\\|B | 42 | Ready\nNext |")
        val table = blocks.single() as MarkdownBlock.Table
        assertTrue(!table.isTruncated)
        assertEquals(listOf(ColumnAlignment.Left, ColumnAlignment.Right, ColumnAlignment.Center), table.alignments)
        assertEquals(
            listOf(listOf("Name", "Count", "Status"), listOf("A|B", "42", "Ready"), listOf("Next", "", "")),
            table.rows,
        )
        assertEquals(listOf(MarkdownBlock.Paragraph("Name | Count |")), markdownBlocks("Name | Count |"))
    }

    @Test
    fun longRuleLinesAreSafeInBlocksAndTableLookahead() {
        val rule = "- ".repeat(10_000)
        assertEquals(listOf(MarkdownBlock.Rule), markdownBlocks(rule))

        val tableRule = "_ ".repeat(10_000)
        val blocks = markdownBlocks("Name | Count\n--- | ---\n$tableRule| 42\n\n***")
        val table = blocks.first() as MarkdownBlock.Table
        assertEquals(listOf(tableRule.trimEnd(), "42"), table.rows[1])
        assertEquals(MarkdownBlock.Rule, blocks.last())
    }

    @Test
    fun oversizedTablesBoundEachDimensionAndKeepFollowingBlocks() {
        for ((columns, bodyRows) in listOf(256 to 1, 2 to 1000, 10 to 25, 256 to 1000)) {
            val header = List(columns) { "H$it" }.joinToString("|")
            val delimiter = List(columns) { "---" }.joinToString("|")
            val blocks = markdownBlocks("$header\n$delimiter\n" + "a|\n".repeat(bodyRows) + "\nAfter")
            val table = blocks.first() as MarkdownBlock.Table
            assertTrue(table.isTruncated)
            assertTrue(table.alignments.size <= 12)
            assertTrue(table.rows.size <= 32)
            assertTrue(table.rows.sumOf { it.size } <= 192)
            assertEquals("H0", table.rows[0][0])
            assertEquals("a", table.rows[1][0])
            assertEquals(MarkdownBlock.Paragraph("After"), blocks.last())
        }
    }

    @Test
    fun longUnfinishedInlineDelimitersFallBackQuickly() {
        // Warm up the annotation path before measuring the report's 32,768-character cases.
        markdownInline("plain *italic* text")
        for (delimiter in listOf('`', '[')) {
            val input = "plain " + delimiter.toString().repeat(32_768)
            lateinit var rendered: String
            val elapsed = measureNanoTime { rendered = markdownInline(input).text }
            assertEquals(input, rendered)
            assertTrue("$delimiter took ${elapsed / 1_000_000} ms", elapsed < 200_000_000)
        }
    }

    @Test
    fun longQuotedCodeLineIsPlainWithoutLosingNearbyHighlighting() {
        val longLine = "\"" + "a".repeat(10_000) + "\""
        val source = "val a = 1\n$longLine\nreturn a"
        val highlighted = highlightCode(source)
        assertEquals(source, highlighted.text)
        assertEquals(listOf("val", "1", "return"), highlighted.spanStyles.map { source.substring(it.start, it.end) })
    }

    @Test
    fun quotesContainNestedListsAndTaskState() {
        val blocks = markdownBlocks("> 12. Parent\n>     continued\n>     - [x] Done\n>     - [ ] Open\n\n***")
        val quote = blocks.first() as MarkdownBlock.Quote
        val parent = quote.blocks.single() as MarkdownBlock.ListLine
        assertEquals("12.", parent.marker)
        assertEquals(
            listOf(
                MarkdownBlock.Paragraph("Parent continued"),
                MarkdownBlock.ListLine("•", listOf(MarkdownBlock.Paragraph("Done")), true),
                MarkdownBlock.ListLine("•", listOf(MarkdownBlock.Paragraph("Open")), false),
            ),
            parent.blocks,
        )
        assertEquals(MarkdownBlock.Rule, blocks.last())
    }

    @Test
    fun unclosedFenceKeepsItsRawContent() {
        val fence = "\u0060\u0060\u0060"
        assertEquals(
            listOf(MarkdownBlock.Code("sh", "| literal |\n# literal")),
            markdownBlocks(fence + "sh\n| literal |\n# literal\n"),
        )
    }

    @Test
    fun inlineStylesAndLinksKeepVisibleText() {
        val formatted = markdownInline("*italic* ***both*** ~~deleted~~ [link](https://example.org/a_(b)) www.example.org.")
        assertEquals("italic both deleted link www.example.org.", formatted.text)
        assertEquals(FontStyle.Italic, formatted.spanStyles[0].item.fontStyle)
        assertEquals(FontWeight.Bold, formatted.spanStyles[1].item.fontWeight)
        assertEquals(FontStyle.Italic, formatted.spanStyles[1].item.fontStyle)
        assertEquals(TextDecoration.LineThrough, formatted.spanStyles[2].item.textDecoration)
        assertEquals(
            listOf("https://example.org/a_(b)", "https://www.example.org"),
            formatted.getLinkAnnotations(0, formatted.length).map { (it.item as LinkAnnotation.Url).url },
        )
    }

    @Test
    fun unsafeLinksHaveNoClickAnnotation() {
        val formatted = markdownInline("[local](file:///test) [script](javascript:alert(1)) [relative](/path)")
        assertEquals("local script relative", formatted.text)
        assertEquals(emptyList<Any>(), formatted.getLinkAnnotations(0, formatted.length))
        assertNull(safeMarkdownUrl("https:///missing-host"))
        assertNull(safeMarkdownUrl("https://example.org\\@other.org"))
    }
}
