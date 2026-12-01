package com.jeffarese.rexmobile.ui

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        assertEquals(listOf(MarkdownBlock.Paragraph("Name | Count |")), markdownBlocks("Name | Count |"))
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
