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
    fun restoredDraftHidesTheQueuedCopyImmediately() {
        val feed = ChatFeedState(generation = 7)
        val queue = listOf(QueuedChatMessage(1, 7, emptySet(), "Retry", false))
        assertEquals(queue, visibleQueuedMessages(queue, feed, "", ""))
        assertEquals(emptyList<QueuedChatMessage>(), visibleQueuedMessages(queue, feed, "Retry", ""))
        assertEquals(emptyList<QueuedChatMessage>(), visibleQueuedMessages(queue, feed, "", " Retry "))
    }

    @Test
    fun aSettledLiveFeedDropsAnUnmatchedSubmission() {
        val pane = PaneChatState()
        val feed = ChatFeedState(status = com.jeffarese.rexmobile.chat.ChatFeedStatus.Live, generation = 7)
        pane.queueChatMessage(feed, "Original wording", false)
        val rewritten = feed.copy(items = listOf(ChatItem("new", role = "user", text = "Rewritten text")))
        pane.reconcileQueue(rewritten.copy(status = com.jeffarese.rexmobile.chat.ChatFeedStatus.Connecting), settled = true)
        pane.reconcileQueue(rewritten)
        assertEquals(1, pane.queuedMessages.size)
        pane.reconcileQueue(rewritten, settled = true)
        assertEquals(0, pane.queuedMessages.size)
    }

    @Test
    fun manualModeRequiresPositiveEvidence() {
        val screen = com.jeffarese.rexmobile.terminal.ScreenInfo(claudeInput = "")
        assertEquals(null, claudeModeOption(screen))
        for (label in listOf("manual", "manual mode")) {
            assertEquals("manual", claudeModeOption(screen.copy(claudeMode = label))?.id)
        }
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
