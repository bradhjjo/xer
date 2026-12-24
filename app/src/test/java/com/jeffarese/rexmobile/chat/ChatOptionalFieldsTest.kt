package com.jeffarese.rexmobile.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatOptionalFieldsTest {
    @Test fun `old and new tools decode on the same stream`() {
        fun decode(json: String) = (ChatSseEvent("item", json).decode() as ChatEvent.Item).item
        val old = decode("""{"id":"old","role":"tool","tool":{"name":"Bash","status":"completed"}}""")
        val new = decode("""
            {"id":"new","role":"tool","model":"demo","effort":"high","images":[{"id":"demo","mediaType":"image/png"}],
            "tool":{"name":"custom","status":"completed","kind":"question","addedLines":2,"removedLines":3,
            "questions":[{"question":"Pick two","answers":["One","Two"]}],
            "sources":[{"title":"Guide","url":"https://example.org/guide"}]}}
        """.trimIndent())
        assertNull(old.tool!!.kind)
        assertTrue(old.tool.questions.isEmpty())
        assertTrue(old.tool.sources.isEmpty())
        assertEquals(listOf(ChatSource("Guide", "https://example.org/guide")), new.tool!!.sources)
        assertEquals("question", new.tool.kind)
        assertEquals(2, new.tool.addedLines)
        assertEquals(3, new.tool.removedLines)
        assertEquals(listOf(QA("Pick two", "One, Two")), answeredQuestions(new.tool))
        assertEquals("demo", new.model)
        assertEquals("high", new.effort)
        assertEquals("image/png", new.images.single().mediaType)
    }

    @Test fun `only new live answers receive arrival times across resets and reconnects`() {
        fun answer(seq: Long) = ChatEvent.Item(ChatItem("$seq", role = "assistant", text = "Answer", seq = seq))
        val live = ChatTimeline().reduce(listOf(ChatEvent.Hello("omp", 1), answer(1), ChatEvent.Synced(1, 1), answer(2)))
        assertEquals("omp", live.state.agent)
        assertNull(live.state.items[0].liveArrivalNanos)
        assertNotNull(live.state.items[1].liveArrivalNanos)
        val resumed = live.reduce(listOf(ChatEvent.Hello("antigravity", 1), answer(3), ChatEvent.Synced(1, 3), answer(4)))
        assertEquals("antigravity", resumed.state.agent)
        assertNull(resumed.state.items[2].liveArrivalNanos)
        assertNotNull(resumed.state.items[3].liveArrivalNanos)
    }

    @Test fun `oversized answers share the optional tool detail budget`() {
        val detail = "d".repeat(16 * 1024)
        val call = ChatTool("custom", status = "completed", kind = "question", inputDetail = detail,
            outputDetail = detail, questions = listOf(ChatQuestion("Pick", listOf("One"))))
        val timeline = ChatTimeline().reduce(listOf(ChatEvent.Hello("omp", 1),
            ChatEvent.Item(ChatItem("1", role = "tool", seq = 1, tool = call))))
        val stored = timeline.state.items.single().tool!!
        assertTrue(stored.questions.isEmpty())
        assertEquals(detail, stored.outputDetail)
        assertEquals("question", stored.kind)
    }
}
