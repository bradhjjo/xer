package com.jeffarese.rexmobile.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatSseTest {
    @Test fun `parses comments multiline data and all line endings across chunks`() {
        val stream = "\uFEFF: ping\r\nevent: hello\r\ndata: {\"agent\":\"pi\",\n" +
            "data:  \"generation\":7}\r\r: ping\n\nevent: item\ndata: 값 🐈\n\n"
        val parser = ChatSseParser()
        val events = stream.flatMap { parser.feed(charArrayOf(it)) }
        assertEquals(listOf(
            ChatSseEvent("hello", "{\"agent\":\"pi\",\n \"generation\":7}"),
            ChatSseEvent("item", "값 🐈"),
        ), events)
        assertEquals(ChatEvent.Hello("pi", 7), events.first().decode())
    }

    @Test fun `bounds both a single long line and a multiline event`() {
        for (chunk in listOf("x".repeat(8192), "data: x\n".repeat(1024))) {
            val parser = ChatSseParser()
            val chars = chunk.toCharArray()
            repeat(ChatSseParser.MAX_EVENT_BYTES / 8192) { assertTrue(parser.feed(chars).isEmpty()) }
            assertTrue(parser.feed(chars).isEmpty())
            assertEquals(listOf(ChatSseEvent("item", "ok")),
                parser.feed("\n\nevent: item\ndata: ok\n\n".toCharArray()))
        }
    }

    @Test fun `accepts exactly four MiB of UTF-8 and renders a notice for a larger legacy item`() {
        val prefix = "event: item\ndata: {\"id\":\"first\",\"seq\":1,\"role\":\"assistant\",\"text\":\""
        val suffix = "\"}\n\n"
        val bytes = ChatSseParser.MAX_EVENT_BYTES - prefix.length - suffix.length
        val text = "🐈".repeat(bytes / 4) + "x".repeat(bytes % 4)
        val hello = "event: hello\ndata: {\"agent\":\"claude\",\"generation\":1}\n\n"
        val next = "event: item\ndata: {\"id\":\"next\",\"seq\":3,\"role\":\"assistant\",\"text\":\"still here\"}\n\n"
        val synced = "event: synced\ndata: {\"generation\":1,\"seq\":3}\n\n"
        val parser = ChatSseParser()
        var timeline = ChatTimeline()
        fun feed(s: String) {
            // Odd chunk size splits surrogate pairs as well as SSE lines.
            s.chunked(8191).forEach { chunk -> timeline = timeline.reduce(parser.feed(chunk.toCharArray()).mapNotNull { it.decode() }) }
        }
        feed(hello + prefix + text + suffix)
        assertEquals(text, timeline.state.items.single().text)
        val oversized = prefix.replace("first", "extra").replace("seq\":1", "seq\":2") + text + "x" + suffix
        feed(oversized.dropLast(1))
        assertEquals(1, timeline.state.items.size)
        feed("\n")
        // A reconnect before a newer cursor must not duplicate the placeholder.
        assertEquals("1:1", timeline.cursor)
        feed(hello + oversized + next + synced)
        assertEquals(ChatFeedStatus.Live, timeline.state.status)
        assertEquals("1:3", timeline.cursor)
        assertEquals(listOf("assistant", "notice", "assistant"), timeline.state.items.map { it.role })
        assertEquals(listOf("A message was too large to show", "still here"), timeline.state.items.drop(1).map { it.text })
    }

    @Test fun `counts a split CRLF at the frame limit`() {
        val prefix = "event: item\r\ndata: "
        val suffix = "\r\n\r"
        val data = "x".repeat(ChatSseParser.MAX_EVENT_BYTES - prefix.length - suffix.length)
        val wire = (prefix + data + suffix).toCharArray()
        val parser = ChatSseParser()
        assertTrue(parser.feed(wire).isEmpty())
        assertEquals(listOf(ChatSseEvent("item", "", oversized = true)), parser.feed(charArrayOf('\n')))
        assertTrue(parser.feed(wire).isEmpty())
        assertEquals(ChatSseEvent("item", data), parser.endOfStream())
    }

    @Test fun `waits for blank line and distinguishes empty data from no data`() {
        val parser = ChatSseParser()
        assertTrue(parser.feed("event: unused\n\n: ping\nignored\ndata\n".toCharArray()).isEmpty())
        assertEquals(listOf(ChatSseEvent("message", "")), parser.feed(charArrayOf('\n')))
        assertTrue(parser.feed("event: item\ndata: unfinished".toCharArray()).isEmpty())
    }
}
