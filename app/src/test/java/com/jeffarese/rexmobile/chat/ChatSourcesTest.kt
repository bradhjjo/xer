package com.jeffarese.rexmobile.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatSourcesTest {
    @Test fun siteNamesFollowTheHostShape() {
        assertEquals("layer3labs", sourceSiteName("layer3labs.io"))
        assertEquals("blog", sourceSiteName("blog.google"))
        assertEquals("thomascherickal.medium.com", sourceSiteName("thomascherickal.medium.com"))
        assertEquals("example", sourceSiteName("www.example.com"))
        assertEquals("developer.example.com", sourceSiteName("www.developer.example.com"))
    }

    @Test fun iconsAreOnlyRequestedForPublicNames() {
        for (host in listOf("example.com", "BLOG.GOOGLE", "a.b.example.org.", "xn--caf-dma.fr")) {
            assertTrue(host, isPublicSourceHost(host))
        }
        for (host in listOf("192.0.2.1", "0x7f.0x0.0x0.0x1", "2130706433", "[::1]", "localhost",
            "nas", "phone.local", "phone.INTERNAL.", "a.ts.net", "ts.net", "a.b.ts.net",
            "test.invalid", "a.localhost", "bad..com", "foo.com/path", "foo.com:80", "foo.com?x=2",
            "foo.com@bar.com", "foo.com..")) {
            assertFalse(host, isPublicSourceHost(host))
        }
    }

    @Test fun sourcesShareTheMobileDetailBudgetAndAreEvicted() {
        val source = ChatSource("Guide", "https://example.org/guide")
        val tool = ChatTool("web_search", status = "completed", sources = listOf(source))
        val full = tool.copy(inputDetail = "x".repeat(16 * 1024), outputDetail = "x".repeat(16 * 1024))
        fun item(seq: Long, call: ChatTool) = ChatEvent.Item(ChatItem("$seq", role = "tool", tool = call, seq = seq))
        val timeline = ChatTimeline().reduce(listOf(ChatEvent.Hello("codex", 1), item(1, full), item(2, tool)))
        assertTrue(timeline.state.items[0].tool!!.sources.isEmpty())
        assertEquals(listOf(source), timeline.state.items[1].tool!!.sources)
        val updated = timeline.reduce((3L..66L).map { item(it, tool) })
        assertTrue(updated.state.items[1].tool!!.sources.isEmpty())
        assertEquals(listOf(source), updated.state.items.last().tool!!.sources)
    }
}
