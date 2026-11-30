package com.jeffarese.rexmobile.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatReducerTest {
    private fun item(id: String, seq: Long, text: String = id) = ChatEvent.Item(ChatItem(id = id, role = "tool", text = text, seq = seq))

    @Test fun `replacements keep position without changing earlier snapshots`() {
        val original = ChatTimeline().reduce(listOf(ChatEvent.Hello("pi", 4), item("a", 1), item("b", 2)))
        val updated = original.reduce(listOf(item("a", 3, "updated"), item("c", 4), item("c", 5, "finished")))
        assertEquals(listOf("a", "b", "c"), updated.state.items.map { it.id })
        assertEquals(listOf("updated", "b", "finished"), updated.state.items.map { it.text })
        assertEquals(listOf("a", "b"), original.state.items.map { it.text })
        assertEquals("4:5", updated.cursor)
    }

    @Test fun `generation change and explicit reset both clear history and cursor`() {
        val original = ChatTimeline().reduce(listOf(ChatEvent.Hello("pi", 4), item("a", 1)))
        val changed = original.reduce(ChatEvent.Hello("codex", 5))
        assertTrue(changed.state.items.isEmpty())
        assertEquals("codex", changed.state.agent)
        assertEquals("5:0", changed.cursor)
        val reset = original.reduce(listOf(ChatEvent.Reset(4), item("a", 1, "replayed"), ChatEvent.Synced(4, 1)))
        assertEquals(listOf("replayed"), reset.state.items.map { it.text })
        assertEquals(ChatFeedStatus.Live, reset.state.status)
        assertEquals("4:1", reset.cursor)
    }

    @Test fun `resume hello retains the cursor and ignores already seen sequence numbers`() {
        val empty = ChatTimeline()
        assertNull(empty.cursor)
        val caughtUp = empty.reduce(listOf(ChatEvent.Hello("pi", 8), item("a", 1), ChatEvent.Synced(8, 5)))
        assertEquals("8:5", caughtUp.cursor)
        val resumed = caughtUp.reduce(listOf(ChatEvent.Hello("pi", 8), item("a", 3, "stale")))
        assertEquals("8:5", resumed.cursor)
        assertEquals("a", resumed.state.items.single().text)
        val live = resumed.reduce(listOf(item("a", 6, "new"), ChatEvent.Synced(8, 6)))
        assertEquals("8:6", live.cursor)
        assertEquals("new", live.state.items.single().text)
    }
}
