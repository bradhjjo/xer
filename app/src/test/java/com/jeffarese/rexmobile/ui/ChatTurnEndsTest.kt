package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.chat.ChatItem
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatTurnEndsTest {
    private fun item(id: String, role: String) = ChatItem(id, role = role, text = id)

    @Test
    fun anAnswerFollowedByTheUserOrNothingEndsTheTurn() {
        val items = listOf(item("q", "user"), item("a", "assistant"), item("q2", "user"), item("b", "assistant"))
        assertEquals(setOf("a", "b"), chatTurnEnds(items, working = false))
        assertEquals(setOf("a"), chatTurnEnds(items, working = true))
    }

    @Test
    fun aNoticeAfterTheAnswerDoesNotHideTheButtons() {
        val compacted = listOf(item("q", "user"), item("a", "assistant"), item("c", "notice"))
        assertEquals(setOf("a"), chatTurnEnds(compacted, working = false))
        assertEquals(setOf("a"), chatTurnEnds(compacted + item("q2", "user"), working = true))
    }

    @Test
    fun anAnswerBeforeMoreWorkIsNotTheEnd() {
        val items = listOf(item("q", "user"), item("a", "assistant"), item("n", "notice"), item("t", "tool"),
            item("b", "assistant"))
        assertEquals(setOf("b"), chatTurnEnds(items, working = false))
    }
}
