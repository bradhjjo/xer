package com.jeffarese.rexmobile.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatAnswerRevealTest {
    @Test fun `live arrival after mounting has a fixed duration`() {
        assertEquals(0f, chatRevealProgress(2L, 1L, 2L, true))
        assertEquals(0.5f, chatRevealProgress(2L, 1L, 2L + CHAT_REVEAL_NANOS / 2, true))
        assertEquals(1f, chatRevealProgress(2L, 1L, 2L + CHAT_REVEAL_NANOS, true))
    }

    @Test fun `history prior arrivals and disabled motion are immediately visible`() {
        assertEquals(1f, chatRevealProgress(null, 0L, 1L, true))
        assertEquals(1f, chatRevealProgress(1L, 2L, 2L, true))
        assertEquals(1f, chatRevealProgress(2L, 1L, 2L, false))
    }
}
