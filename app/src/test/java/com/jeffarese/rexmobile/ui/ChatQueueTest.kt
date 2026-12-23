package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.chat.ChatFeedState
import com.jeffarese.rexmobile.chat.ChatItem
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatQueueTest {
    @Test
    fun oneFeedItemTakesOnlyOneOfTwoIdenticalQueuedMessages() {
        val older = ChatItem("old", role = "user", text = "Retry")
        val original = ChatFeedState(generation = 7, items = listOf(older))
        val queue = listOf(1L, 2L).map { QueuedChatMessage(it, 7, setOf(older.id), "Retry", false) }
        assertEquals(queue, unseenChatMessages(queue, original))

        val first = original.copy(items = original.items + older.copy(id = "one"))
        val remaining = unseenChatMessages(queue, first)
        assertEquals(listOf(2L), remaining.map { it.sequence })
        assertEquals(remaining, unseenChatMessages(remaining, first))

        val second = first.copy(items = first.items + older.copy(id = "two"))
        assertEquals(emptyList<QueuedChatMessage>(), unseenChatMessages(remaining, second))
        assertEquals(emptyList<QueuedChatMessage>(), unseenChatMessages(queue, first.copy(generation = 8)))
    }

    @Test
    fun timeDividerRequiresAtLeastAnHourSinceThePreviousMessage() {
        val items = listOf(
            ChatItem("a", role = "user", ts = "2026-12-22T00:00:00Z"),
            ChatItem("b", role = "user", ts = "2026-12-22T00:59:59Z"),
            ChatItem("c", role = "user", ts = "2026-12-22T01:59:59Z"),
        )
        assertEquals(setOf("c"), chatTimeDividers(items, ZoneOffset.UTC, Instant.parse("2026-12-22T12:00:00Z")).keys)
    }
}
