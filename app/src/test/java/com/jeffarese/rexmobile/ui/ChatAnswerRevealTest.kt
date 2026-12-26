package com.jeffarese.rexmobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatAnswerRevealTest {
    @Test fun `a short answer is written at the Claude app's pace`() {
        assertEquals(0f, chatRevealFront(CHAT_REVEAL_OPEN_NANOS, 3))
        assertEquals(1f, chatRevealFront(CHAT_REVEAL_OPEN_NANOS + CHAT_REVEAL_LINE_NANOS, 3), 0.001f)
        assertEquals(3 + CHAT_REVEAL_TAIL, chatRevealFront(CHAT_REVEAL_OPEN_NANOS + CHAT_REVEAL_LINE_NANOS * 4, 3), 0.001f)
    }

    @Test fun `a long answer is written faster, not longer`() {
        assertEquals((100 + CHAT_REVEAL_TAIL) / 2, chatRevealFront((CHAT_REVEAL_MAX_NANOS + CHAT_REVEAL_OPEN_NANOS) / 2, 100), 0.01f)
        assertEquals(100 + CHAT_REVEAL_TAIL, chatRevealFront(CHAT_REVEAL_MAX_NANOS, 100), 0.01f)
    }

    @Test fun `texts side by side are one line`() {
        assertEquals(listOf(20f, 50f, 70f), chatRevealBottoms(listOf(50f to 70f, 0f to 20f, 30f to 50f, 30f to 48f)))
    }

    @Test fun `a line has its room before it is written`() {
        val bottoms = listOf(20f, 40f, 60f)
        assertEquals(20f, chatRevealHeight(0f, bottoms, 75f))
        assertEquals(20f, chatRevealHeight(0.6f, bottoms, 75f), 0.01f)
        assertEquals(30f, chatRevealHeight(0.8f, bottoms, 75f), 0.01f)
        assertEquals(40f, chatRevealHeight(1f, bottoms, 75f), 0.01f)
        assertEquals(75f, chatRevealHeight(2f, bottoms, 75f), 0.01f)
    }

    @Test fun `history prior arrivals and disabled motion are immediately visible`() {
        assertTrue(chatRevealPending(2L, 1L, 2L, true))
        assertFalse(chatRevealPending(2L, 1L, 2L + CHAT_REVEAL_MAX_NANOS, true))
        assertFalse(chatRevealPending(null, 0L, 1L, true))
        assertFalse(chatRevealPending(1L, 2L, 2L, true))
        assertFalse(chatRevealPending(2L, 1L, 2L, false))
    }
}
