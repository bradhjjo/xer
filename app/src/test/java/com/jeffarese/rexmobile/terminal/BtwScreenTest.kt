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
        assertEquals(listOf("2야."), readSideChatScreen(lines, question)?.rows?.map { it.text })
        assertNull(readSideChatScreen(lines, "What is 2+2?"))
    }

    @Test
    fun readsTheCompletedFullscreenOverlay() {
        val lines = listOf(
            "▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔",
            "  /btw what is 1+1", "", "    1+1은 2야.", "", "  c to copy · f to fork · Esc to close", "",
        )
        assertEquals(listOf("1+1은 2야."), readSideChatScreen(lines, question)?.rows?.map { it.text })
    }

    @Test
    fun wrappedFooterKeepsAnswerParagraphs() {
        val lines = listOf(
            "  /btw what is 1+1", "", "    First line.", "", "      Indented line.", "",
            "  c to copy · f to fork ·", "  Esc to close",
        )
        assertEquals(listOf("First line.", "", "  Indented line."), readSideChatScreen(lines, question)?.rows?.map { it.text })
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
        assertEquals((1..13).map { "- $it" }, top.rows.map { it.text })
        assertEquals(rowsOf("- 14", "- 15", "- 16"), sideChatNewRows(top.rows, middle.rows))
        assertEquals(rowsOf("- 17", "- 18"), sideChatNewRows(middle.rows, bottom.rows))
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
        assertEquals(rowsOf("One", "Two", "Three", "Four"), first.rows)
        assertEquals(rowsOf("Five", "Six", "Seven"), sideChatNewRows(first.rows, rowsOf("Four", "Five", "Six", "Seven")))
        assertNull(sideChatNewRows(first.rows, rowsOf("Five", "Six", "Seven", "Eight")))
    }

    private fun rowsOf(vararg text: String) = text.map { SideChatRow(it) }

    @Test
    fun readsTheOverlayOfClaude2_1_358WithEarlierQuestionsAndWrappedHints() {
        val lines = listOf(
            "▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔", "  /btw an earlier one", "  /btw what is 1+1", "", "    1 + 1 = 2", "",
            "  tab to browse · c to copy · f to fork · x to clear", "  history · esc to close",
        )
        assertEquals(listOf("1 + 1 = 2"), readSideChatScreen(lines, question)?.rows?.map { it.text })
        assertNull(readSideChatScreen(lines, "an earlier one"))
    }

    @Test
    fun anUnansweredOverlayIsOpenButHasNoReply() {
        for (hints in listOf(listOf("  esc to close"), listOf("  tab to browse · x to clear history · esc", "  to close"))) {
            val lines = listOf("  /btw what is 1+1", "", "    ✻ Answering…", "") + hints
            assertNull(readSideChatScreen(lines, question))
            assertTrue(sideChatOpen(lines))
            assertTrue(sideChatOpenFor(lines, question))
            assertFalse(sideChatOpenFor(lines, "What is 2+2?"))
        }
        assertFalse(sideChatOpen(listOf("❯ /btw what is 1+1", "", "────", "❯ ", "────", "  ? for shortcuts")))
    }

    @Test
    fun numberedReplyIsNotAMenu() {
        val lines = listOf(
            "  /btw which one?", "", "    1. Keep the first", "    2. Drop the second", "", "  c to copy · f to fork · esc to close",
        )
        assertNull(ScreenReader.read(lines, cursorRow = -1).prompt)
    }

    @Test
    fun joinsWrappedLinesAndKeepsBreaks() {
        assertEquals("one two three four\n\nfive", sideChatMarkdown(rowsOf("one two", "three four", "", "five"), room = 11))
        assertEquals("one\n\ntwo", sideChatMarkdown(rowsOf("one", "two"), room = 40))
        assertEquals("- one two\n- three", sideChatMarkdown(rowsOf("- one", "  two", "- three"), room = 8))
        assertEquals("가나 다라 마바", sideChatMarkdown(rowsOf("가나 다라", "마바"), room = 10))
    }
}
