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
            repeat(32) { assertTrue(parser.feed(chars).isEmpty()) }
            assertTrue(parser.feed(chars).isEmpty())
            assertEquals(listOf(ChatSseEvent("item", "ok")),
                parser.feed("\n\nevent: item\ndata: ok\n\n".toCharArray()))
        }
    }

    @Test fun `waits for blank line and distinguishes empty data from no data`() {
        val parser = ChatSseParser()
        assertTrue(parser.feed("event: unused\n\n: ping\nignored\ndata\n".toCharArray()).isEmpty())
        assertEquals(listOf(ChatSseEvent("message", "")), parser.feed(charArrayOf('\n')))
        assertTrue(parser.feed("event: item\ndata: unfinished".toCharArray()).isEmpty())
    }
}
