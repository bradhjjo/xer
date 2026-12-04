package com.jeffarese.rexmobile.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ChatFeedAddressTest {
    @Test fun `blank disables chat and addresses default to HTTPS`() {
        assertNull(normalizeChatFeedAddress(" \n "))
        assertEquals("https://studio.ts.net:8790", normalizeChatFeedAddress(" Studio.ts.net:8790/ "))
        assertEquals("https://studio.ts.net/feed", normalizeChatFeedAddress("https://studio.ts.net:443/feed/"))
        assertEquals("https://[::1]:8790", normalizeChatFeedAddress("[::1]:8790"))
    }

    @Test fun `plain http only for a tailnet or local address`() {
        assertEquals("http://studio.ts.net:8790", normalizeChatFeedAddress("http://studio.ts.net:8790"))
        assertEquals("http://10.0.2.2:8790", normalizeChatFeedAddress("http://10.0.2.2:8790"))
        assertThrows(IllegalArgumentException::class.java) { normalizeChatFeedAddress("http://feed.example.com") }
    }

    @Test fun `stored addresses keep the existing lenient policy without adding HTTPS`() {
        assertEquals("http://u:p@feed.example.com/feed?since=1#chat",
            parseStoredChatFeedBase(" http://u:p@feed.example.com/feed?since=1#chat/ ")?.toString())
        assertEquals("https://studio.ts.net/feed",
            parseStoredChatFeedBase(" https://studio.ts.net/feed/// ")?.toString())
        for (address in listOf(null, " ", "studio.ts.net:8790", "https:///")) {
            assertNull(parseStoredChatFeedBase(address))
        }
    }

    @Test fun `rejects malformed or non-base URLs`() {
        for (address in listOf("studio.ts.net:bad", "https:///", "https://u@studio.ts.net",
            "https://studio.ts.net?since=1", "https://studio.ts.net/#chat", "not an address")) {
            assertThrows(address, IllegalArgumentException::class.java) { normalizeChatFeedAddress(address) }
        }
    }
}
