package com.jeffarese.rexmobile.chat

import com.jeffarese.rexmobile.model.HostConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS

class ChatFeedsTest {
    private val http = OkHttpClient.Builder().readTimeout(0, SECONDS).build()
    private val host = HostConfig(id = "host", label = "Test", url = "https://rex.example")

    @Test fun `blank is not configured and feed identity includes host and pane`() {
        val scope = CoroutineScope(SupervisorJob())
        try {
            val feeds = ChatFeeds(scope, http)
            val first = feeds.open(host, "a")
            assertEquals(ChatFeedStatus.NotConfigured, first.state.value.status)
            assertSame(first.state, feeds.open(host.copy(chatFeedUrl = " "), "a").state)
            assertNotSame(first.state, feeds.open(host, "b").state)
            assertNotSame(first.state, feeds.open(host.copy(id = "other"), "a").state)
        } finally {
            scope.cancel()
        }
    }

    @Test fun `shares live SSE through grace and resumes after failure with items intact`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val grace = Channel<CompletableDeferred<Unit>>(Channel.UNLIMITED)
        val feeds = ChatFeeds(scope, http) {
            val end = CompletableDeferred<Unit>()
            grace.send(end)
            end.await()
        }
        val disconnect = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()
        ServerSocket(0, 3, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 8_000
            val testHost = host.copy(chatFeedUrl = "http://127.0.0.1:${server.localPort}/feed")
            val path = "/feed/v1/panes/block%3Aone%2Ftwo%20%2B/chat"
            val worker = executor.submit {
                server.accept().use { socket ->
                    assertEquals("GET $path HTTP/1.1", socket.requestLine())
                    socket.sse("""
                        : ping
                        event: hello
                        data: {"pane":"block:one/two +","agent":"pi","generation":7,"session":"test"}

                        event: item
                        data: {"id":"a","role":"assistant",
                        data: "text":"안녕 🐈","seq":1}

                        event: synced
                        data: {"generation":7,"seq":1}
                    """.trimIndent())
                    assertTrue(disconnect.await(8, SECONDS))
                }
                server.accept().use { socket ->
                    assertEquals("GET $path?since=7%3A1 HTTP/1.1", socket.requestLine())
                    socket.getOutputStream().write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                }
                server.accept().use { socket ->
                    assertEquals("GET $path?since=7%3A1 HTTP/1.1", socket.requestLine())
                    socket.sse("""
                        event: hello
                        data: {"agent":"pi","generation":7}

                        event: item
                        data: {"id":"a","role":"assistant","text":"resumed","seq":2}

                        event: synced
                        data: {"generation":7,"seq":2}
                    """.trimIndent())
                    assertEquals(-1, socket.getInputStream().read())
                }
            }
            try {
                val first = feeds.open(testHost, "block:one/two +")
                val second = feeds.open(testHost, "block:one/two +")
                assertSame(first.state, second.state)
                first.close()
                first.close()
                yield()
                assertTrue(grace.tryReceive().isFailure)
                val live = withTimeout(5_000) { second.state.first { it.status == ChatFeedStatus.Live } }
                assertEquals("안녕 🐈", live.items.single().text)
                second.close()
                val oldGrace = withTimeout(5_000) { grace.receive() }
                val reopened = feeds.open(testHost, "block:one/two +")
                assertSame(first.state, reopened.state)
                oldGrace.complete(Unit)
                disconnect.countDown()
                val refused = ChatFeedStatus.Offline("The chat feed refused this phone: check its --allow-login")
                assertEquals(live.items, withTimeout(6_000) { reopened.state.first { it.status == refused } }.items)
                withTimeout(6_000) { reopened.state.first { it.status == ChatFeedStatus.Live && it.items.single().text == "resumed" } }

                reopened.close()
                withTimeout(5_000) { grace.receive() }.complete(Unit)
                withContext(Dispatchers.IO) { worker.get(5, SECONDS) }
                assertNotSame(reopened.state, feeds.open(testHost, "block:one/two +").state)
            } finally {
                disconnect.countDown()
                scope.cancel()
                executor.shutdownNow()
            }
        }
    }

    private fun Socket.requestLine(): String {
        soTimeout = 8_000
        val reader = getInputStream().bufferedReader()
        val request = checkNotNull(reader.readLine())
        val headers = generateSequence { reader.readLine()?.takeIf { it.isNotEmpty() } }.toList()
        assertTrue(headers.any { it.equals("Accept: text/event-stream", ignoreCase = true) })
        return request
    }

    private fun Socket.sse(events: String) {
        val out = getOutputStream()
        out.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n".toByteArray())
        for (byte in "$events\n\n".toByteArray(Charsets.UTF_8)) out.write(byte.toInt())
        out.flush()
    }
}
