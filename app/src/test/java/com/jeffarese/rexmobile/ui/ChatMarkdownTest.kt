package com.jeffarese.rexmobile.ui

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.jeffarese.rexmobile.chat.ColumnAlignment
import com.jeffarese.rexmobile.chat.MarkdownBlock
import com.jeffarese.rexmobile.chat.markdownBlocks
import com.jeffarese.rexmobile.chat.safeMarkdownUrl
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
        assertEquals(listOf(ColumnAlignment.Left, ColumnAlignment.Right, ColumnAlignment.Center), table.alignments)
        assertEquals(
            listOf(listOf("Name", "Count", "Status"), listOf("A|B", "42", "Ready"), listOf("Next", "", "")),
            table.rows,
        )
        assertEquals(listOf(ColumnAlignment.Auto, ColumnAlignment.Left),
            (markdownBlocks("A | B\n--- | :---\n1 | 2").single() as MarkdownBlock.Table).alignments)
        assertEquals(listOf(MarkdownBlock.Paragraph("Name | Count |")), markdownBlocks("Name | Count |"))
    }

    @Test
    fun onlyTheLongColumnsOfATableShrink() {
        // The last column takes the room to spare.
        assertEquals(listOf(50, 60, 190), tableColumnWidths(listOf(50, 60, 40), 300, 96))
        assertEquals(listOf(80, 170, 50), tableColumnWidths(listOf(80, 400, 50), 300, 96))
        assertEquals(listOf(50, 125, 125), tableColumnWidths(listOf(50, 400, 130), 300, 96))
        // Too narrow to wrap in, except for two columns, which are never stacked.
        assertEquals(null, tableColumnWidths(listOf(120, 400, 130), 260, 96))
        assertEquals(listOf(60, 60), tableColumnWidths(listOf(200, 200), 120, 96))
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
    fun oversizedTablesKeepEveryRowAndColumnInOneRawBlock() {
        for ((columns, bodyRows) in listOf(13 to 40, 13 to 1, 2 to 1000, 10 to 25, 256 to 1000)) {
            val header = List(columns) { "H$it" }.joinToString("|")
            val delimiter = List(columns) { "---" }.joinToString("|")
            val body = (1..bodyRows).joinToString("\n") { row ->
                if (columns == 256) "sparse $row|" else List(columns) { "row $row col $it" }.joinToString("|")
            }
            val table = "$header\n$delimiter\n$body"
            assertEquals(listOf(MarkdownBlock.RawTable(table), MarkdownBlock.Paragraph("After")),
                markdownBlocks("$table\n\nAfter"))
        }
    }

    @Test
    fun extraBodyCellsAlsoUseTheLosslessFallback() {
        val table = "| A | B |\n| --- | --- |\n| 1 | 2 | EXTRA\\|CELL |"
        assertEquals(listOf(MarkdownBlock.RawTable(table)), markdownBlocks(table))
    }

    @Test
    fun longKoreanParagraphRetainsSpansAcrossTheOldLimitAndAfterIt() {
        val longSpan = "긴 문단에도 서식이 남아 있어. ".repeat(210).trimEnd()
        val render = markdownInline("**처음** **$longSpan** [다음](https://example.org) `코드`")
        assertEquals("처음 $longSpan 다음 코드", render.text.normalizedSpaces())
        assertEquals(listOf("처음", longSpan), render.spanStyles.filter { it.item.fontWeight == FontWeight.Bold }
            .map { render.text.substring(it.start, it.end) })
        assertEquals("https://example.org", (render.getLinkAnnotations(0, render.length).single().item as LinkAnnotation.Url).url)
        val chip = render.getStringAnnotations(CHIP, 0, render.length).single()
        assertEquals("코드", render.text.substring(chip.start, chip.end).trim())
    }

    @Test
    fun inlineDelimiterRunsUseCommonMarkFlankingIncludingKoreanParticles() {
        for (literal in listOf("src/_internal_helper.kt", "2 *(-3)*4", "__배포__는", "**선택(기본값)**은")) {
            val formatted = markdownInline(literal)
            assertEquals(literal, formatted.text)
            assertTrue(formatted.spanStyles.isEmpty())
        }
        val formatted = markdownInline("**배포**는 (__배포__) 그리고 *(-3)*.")
        assertEquals("배포는 (배포) 그리고 (-3).", formatted.text)
        assertEquals(listOf("배포", "배포", "(-3)"), formatted.spanStyles.map { formatted.text.substring(it.start, it.end) })
    }

    @Test
    fun escapesAndCodeConsumeTheirDelimitersBeforeEmphasis() {
        val escaped = markdownInline("*a \\* b*")
        assertEquals("a * b", escaped.text)
        assertEquals(escaped.length, escaped.spanStyles.single().end)
        assertEquals("a \\ b", markdownInline("*a \\\\ b*").text)
        val code = markdownInline("**use `a**b` now** and *`a\\`* tail")
        assertEquals("use a**b now and a\\ tail", code.text.normalizedSpaces())
        assertEquals(2, code.getStringAnnotations(CHIP, 0, code.length).size)
        val bold = code.spanStyles.first { it.item.fontWeight == FontWeight.Bold }
        assertEquals("use a**b now", code.text.substring(bold.start, bold.end).normalizedSpaces())
    }

    private fun String.normalizedSpaces() = trim().replace(Regex("\\p{Zs}+"), " ")

    @Test
    fun longUnfinishedInlineDelimitersStayLiteralAndFast() {
        // Warm up the annotation path before measuring the report's 32,768-character cases.
        markdownInline("plain *italic* text")
        for (delimiters in listOf("`".repeat(32_768), "[".repeat(32_768), "[".repeat(32_768) + "](broken",
            "*".repeat(32_768), "2 *(-3)*4 ".repeat(2900))) {
            val input = "plain " + delimiters
            lateinit var rendered: String
            val elapsed = measureNanoTime { rendered = markdownInline(input).text }
            assertEquals(input, rendered)
            assertTrue("Parsing took ${elapsed / 1_000_000} ms", elapsed < 200_000_000)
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
    fun repeatedUnclosedBlockCommentsAreFastBelowTheBlockCap() {
        highlightCode("val a = /* closed */ 1\n/* open")
        val text = "/* still typing\n".repeat(16_000)
        lateinit var highlighted: androidx.compose.ui.text.AnnotatedString
        val elapsed = measureNanoTime { highlighted = highlightCode(text) }
        assertEquals(text, highlighted.text)
        assertEquals(0, highlighted.spanStyles.single().start)
        assertEquals(text.length, highlighted.spanStyles.single().end)
        assertTrue("Highlighting took ${elapsed / 1_000_000} ms", elapsed < 700_000_000)
    }

    @Test
    fun blockCommentEndsAtFirstCloserAndHighlightingResumes() {
        val text = "/* comment\n/* nested opener */\nreturn 1"
        assertEquals(listOf("/* comment\n/* nested opener */", "return", "1"),
            highlightCode(text).spanStyles.map { text.substring(it.start, it.end) })
    }

    @Test
    fun codeOverTheTotalHighlightCapStaysPlainAndComplete() {
        val text = "val x = 1\n".repeat(30_000)
        val highlighted = highlightCode(text)
        assertEquals(text, highlighted.text)
        assertTrue(highlighted.spanStyles.isEmpty())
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
