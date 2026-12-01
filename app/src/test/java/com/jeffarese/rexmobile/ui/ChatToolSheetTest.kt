package com.jeffarese.rexmobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatToolSheetTest {
    @Test fun commandAndOutputPreserveWhitespaceAndBlankLines() {
        assertEquals(emptyList<ToolCodeRow>(), toolCodeRows(""))
        assertEquals(listOf(ToolCodeRow(1, " echo test"), ToolCodeRow(2, ""), ToolCodeRow(3, "  x"), ToolCodeRow(4, "")),
            toolCodeRows(" echo test\r\n\r\n  x\n"))
    }

    @Test fun readKeepsOriginalNumbersAndIndentation() {
        assertEquals(listOf(ToolCodeRow(41, "   x"), ToolCodeRow(42, ""), ToolCodeRow(43, "")),
            toolCodeRows("   41\t   x\n   42\t\n", numberedRead = true))
        assertEquals(listOf(ToolCodeRow(1, "41\tx"), ToolCodeRow(2, "50\ty")),
            toolCodeRows("41\tx\n50\ty", numberedRead = true))
    }

    @Test fun truncatedReadKeepsOriginalNumbersEvenIfTheLastGutterIsCutOff() {
        assertEquals(listOf(ToolCodeRow(318, "\t indented"), ToolCodeRow(319, "partial")),
            toolCodeRows("  318→\t indented\n  319→partial\n   32", numberedRead = true, truncated = true))
    }

    @Test fun collapsedReadUsesValidatedJsonBoundaryNotNumbersInsideContent() {
        val json = """{"test":"echo payment tests: 2 failed"}"""
        assertEquals(listOf(ToolCodeRow(1, json), ToolCodeRow(2, "")),
            toolCodeRows("1 $json 2", numberedRead = true))
        assertEquals(listOf(ToolCodeRow(7, "[1,2]")), toolCodeRows("7 [1,2]", numberedRead = true))
        for (text in listOf("1 {not valid json} 2", "1 $json 9", "1 content 2 more")) {
            assertEquals(listOf(ToolCodeRow(1, text)), toolCodeRows(text, numberedRead = true))
        }
        assertEquals(listOf(ToolCodeRow(1, "1 $json 2")), toolCodeRows("1 $json 2"))
    }

    @Test fun giantLinesAreBoundedWithoutSplittingUnicodeOrRenumbering() {
        val long = "a".repeat(511) + "😀" + "b".repeat(9000)
        val rows = toolCodeRows("$long\nlast")
        val firstLine = rows.dropLast(1)
        assertEquals(long, firstLine.joinToString("") { it.text })
        assertFalse(firstLine.first().continuation)
        assertTrue(firstLine.drop(1).all { it.continuation && it.lineNumber == 1 })
        assertTrue(firstLine.all { it.text.length <= 512 && !it.text.last().isHighSurrogate() })
        assertEquals(ToolCodeRow(2, "last"), rows.last())
    }

    @Test fun largeMultilineOutputRetainsAllRows() {
        val rows = toolCodeRows((1..25_000).joinToString("\n") { "row $it" })
        assertEquals(25_000, rows.size)
        assertEquals(ToolCodeRow(25_000, "row 25000"), rows.last())
    }

    @Test fun pathAndCommandInputAreDistinguished() {
        for (path in listOf("/project dir/app/package.json", "C:\\Users\\app\\package.json", "package.json")) {
            assertEquals("package.json", path.substring(toolFileNameStart(path)))
        }
        assertTrue(isCommandTool("Bash"))
        assertTrue(isCommandTool("exec_command"))
        assertTrue(isCommandTool("PowerShell"))
        assertFalse(isCommandTool("Read"))
    }

    @Test fun pathEllipsisKeepsTheLongestSuffixWithoutSplittingUnicode() {
        val path = "/long/name/package.json"
        assertEquals(0, toolPathSuffix(path) { it.length <= path.length })
        assertEquals("package.json", path.substring(toolPathSuffix(path) { it.length <= 13 }))
        assertEquals("x", "😀x".substring(toolPathSuffix("😀x") { it.length <= 2 }))
    }

    @Test fun statusLabelIncludesRunningCompletedAndFailures() {
        assertEquals(listOf("Running", "Completed", "Error", "Denied", "Failed"),
            listOf("running", "completed", "error", "denied", "failed").map(::toolStatusLabel))
    }
}
