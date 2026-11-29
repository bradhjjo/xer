package com.jeffarese.rexmobile.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BtwScreenTest {
    private val question = "what is 1+1"

    @Test
    fun normalPromptBeforeAndAfterEscapeHasNoAnswer() {
        assertNull(readSideChatScreen(listOf(
            "────────────────────────────────────────────────────────────────────────────────",
            "❯ Try \"fix lint errors\"",
            "────────────────────────────────────────────────────────────────────────────────",
            "  ⏵⏵ auto mode on (shift+tab to cycle) · ← for agents                      /rc",
        ), question))
        assertNull(readSideChatScreen(listOf(
            "────────────────────────────────────────────────────────────────────────────────",
            "❯ ",
            "────────────────────────────────────────────────────────────────────────────────",
            "  ⏵⏵ auto mode on (shift+tab to cycle) · ← for agents",
        ), question))
    }

    @Test
    fun commandEchoAndWaitingOverlayHaveNoAnswer() {
        assertNull(readSideChatScreen(listOf("❯ /btw what is 1+1", "", "· Hyperspacing…", "", "❯ "), question))
        assertNull(readSideChatScreen(listOf(
            "❯ /btw what is 1+1", "", "  /btw what is 1+1", "", "    ✻ Answering…", "", "  Esc to close",
        ), question))
    }

    @Test
    fun readsTheCompletedClassicOverlayForTheRequestedQuestion() {
        val lines = listOf(
            "❯ /btw what is 1+1", "", "  /btw what is 1+1", "", "    2야.", "", "  c to copy · f to fork · Esc to close",
        )
        assertEquals(listOf("2야."), readSideChatScreen(lines, question)?.rows)
        assertNull(readSideChatScreen(lines, "What is 2+2?"))
    }

    @Test
    fun readsTheCompletedFullscreenOverlay() {
        val lines = listOf(
            "▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔",
            "  /btw what is 1+1", "", "    1+1은 2야.", "", "  c to copy · f to fork · Esc to close", "",
        )
        assertEquals(listOf("1+1은 2야."), readSideChatScreen(lines, question)?.rows)
    }

    @Test
    fun wrappedFooterKeepsAnswerParagraphs() {
        val lines = listOf(
            "  /btw what is 1+1", "", "    First line.", "", "      Indented line.", "",
            "  c to copy · f to fork ·", "  Esc to close",
        )
        assertEquals(listOf("First line.", "", "  Indented line."), readSideChatScreen(lines, question)?.rows)
    }

    @Test
    fun scrollableOverlayKeepsTheNewRowsFromEachObservedWindow() {
        val question = "Print the numbers from 1 through 18 as a markdown bullet list, one number per line."
        val header = listOf(
            "❯ /btw Print the numbers from 1 through 18 as a markdown bullet list, one",
            "  number per line.", "",
            "  /btw Print the numbers from 1 through 18 as a markdown bullet list, one numbe…", "",
        )
        val footer = listOf("", "  ↑/↓ to scroll · c to copy · f to fork · Esc to close")
        fun window(numbers: IntRange) = requireNotNull(readSideChatScreen(header + numbers.map { "    - $it" } + footer, question))
        val top = window(1..13)
        val middle = window(4..16)
        val bottom = window(6..18)
        assertTrue(top.scrollable)
        assertEquals((1..13).map { "- $it" }, top.rows)
        assertEquals(listOf("- 14", "- 15", "- 16"), sideChatNewRows(top.rows, middle.rows))
        assertEquals(listOf("- 17", "- 18"), sideChatNewRows(middle.rows, bottom.rows))
        assertNull(sideChatNewRows(top.rows, bottom.rows))
        assertTrue(readSideChatScreen(header + "    - 1" + listOf("", "  ↑/↓ to scroll ·", "  c to copy · f to fork · Esc to close"), question)?.scrollable == true)
    }

    @Test
    fun fullscreenHistoryShowsAJumpToBottomCueAboveItsPrompt() {
        val prompt = listOf("────────────────", "❯ ", "────────────────", "  ⏵⏵ auto mode on (shift+tab to cycle)")
        assertTrue(claudeHistoryVisible(listOf("                           Jump to bottom (ctrl+End) ↓", "") + prompt))
        assertFalse(claudeHistoryVisible(listOf("✻ Crunched for 3s · done 10:36 PM", "") + prompt))
    }

    @Test
    fun scrollableReplyWindowPreservesOnlyNewRows() {
        val lines = listOf(
            "  /btw what is…", "", "    One", "    Two", "    Three", "    Four", "",
            "  ↑/↓ to scroll · c to copy · f to fork · Esc to close",
        )
        val first = readSideChatScreen(lines, question)!!
        assertTrue(first.scrollable)
        assertEquals(listOf("One", "Two", "Three", "Four"), first.rows)
        assertEquals(listOf("Five", "Six", "Seven"), sideChatNewRows(first.rows, listOf("Four", "Five", "Six", "Seven")))
        assertNull(sideChatNewRows(first.rows, listOf("Five", "Six", "Seven", "Eight")))
    }
}
