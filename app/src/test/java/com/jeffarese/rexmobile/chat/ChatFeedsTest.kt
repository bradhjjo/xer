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
import okhttp3.HttpUrl.Companion.toHttpUrl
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeUnit.SECONDS

class ChatFeedsTest {
    private val http = OkHttpClient.Builder().readTimeout(0, SECONDS).build()
    private val host = HostConfig(id = "host", label = "Test", url = "https://rex.example")

    @Test fun healthyLegacyStreamStaysPinnedUntilFailure() = runBlocking<Unit> {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val changed = AtomicBoolean()
        val resolutions = AtomicInteger()
        val disconnect = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()
        ServerSocket(0).use { server ->
            server.soTimeout = 5_000
            val base = "http://127.0.0.1:${server.localPort}"
            val feeds = ChatFeeds(scope, http, resolve = { _, _ ->
                resolutions.incrementAndGet()
                val path = if (changed.get()) "rex" else "legacy"
                ChatResolution(ChatAvailability.Ready, ChatRoute("$base/$path".toHttpUrl()))
            })
            val worker = executor.submit {
                server.accept().use { socket ->
                    assertEquals("GET /legacy/v1/panes/a/chat HTTP/1.1", socket.requestLine())
                    socket.sse(transcript("legacy"))
                    assertTrue(disconnect.await(5, SECONDS))
                }
                server.accept().use { socket ->
                    assertEquals("GET /rex/v1/panes/a/chat HTTP/1.1", socket.requestLine())
                    socket.sse(transcript("rex"))
                    assertEquals(-1, socket.getInputStream().read())
                }
            }
            try {
                val feed = feeds.open(host, "a")
                withTimeout(5_000) { feed.state.first { it.items.singleOrNull()?.text == "legacy" } }
                changed.set(true)
                assertEquals(1, resolutions.get())
                assertEquals("/legacy/v1/panes/a", feeds.imagesFor(host, "a")?.pane?.encodedPath)
                disconnect.countDown()
                withTimeout(5_000) { feed.state.first { it.items.singleOrNull()?.text == "rex" } }
                assertEquals("/rex/v1/panes/a", feeds.imagesFor(host, "a")?.pane?.encodedPath)
                assertEquals(2, resolutions.get())
                scope.cancel()
                withContext(Dispatchers.IO) { worker.get(5, SECONDS) }
            } finally {
                scope.cancel()
                executor.shutdownNow()
            }
        }
    }

    private fun transcript(text: String) = """
        event: hello
        data: {"agent":"pi","generation":1}

        event: item
        data: {"id":"reply","role":"assistant","text":"$text","seq":1}

        event: synced
        data: {"generation":1,"seq":1}
    """.trimIndent()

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

    @Test fun `silent SSE goes offline and resumes without losing the transcript`() = runBlocking<Unit> {
        // Scale a configured inactivity timeout down, but leave an unbounded read unbounded.
        val client = http.newBuilder().addInterceptor { chain ->
            assertEquals(45_000, chain.readTimeoutMillis())
            val request = chain.request()
            if (request.url.queryParameter("since") == null) {
                chain.withReadTimeout(chain.readTimeoutMillis().coerceAtMost(250), MILLISECONDS).proceed(request)
            } else chain.proceed(request)
        }.build()
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val executor = Executors.newSingleThreadExecutor()
        ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 4_000
            val testHost = host.copy(chatFeedUrl = "http://127.0.0.1:${server.localPort}")
            val worker = executor.submit {
                server.accept().use { first ->
                    assertEquals("GET /v1/panes/a/chat HTTP/1.1", first.requestLine())
                    first.sse("""
                        event: hello
                        data: {"agent":"pi","generation":7}

                        event: item
                        data: {"id":"a","role":"assistant","text":"before","seq":1}

                        event: synced
                        data: {"generation":7,"seq":1}
                    """.trimIndent())
                    // No EOF, error or heartbeats from the server. The client must close first.
                    assertEquals(-1, first.getInputStream().read())
                }
                server.accept().use { retry ->
                    assertEquals("GET /v1/panes/a/chat?since=7%3A1 HTTP/1.1", retry.requestLine())
                    retry.sse("""
                        event: hello
                        data: {"agent":"pi","generation":7}

                        event: item
                        data: {"id":"a","role":"assistant","text":"stale","seq":1}

                        event: item
                        data: {"id":"b","role":"assistant","text":"after","seq":2}

                        event: synced
                        data: {"generation":7,"seq":2}
                    """.trimIndent())
                    assertEquals(-1, retry.getInputStream().read())
                }
            }
            try {
                val feed = ChatFeeds(scope, client).open(testHost, "a")
                val offline = withTimeout(3_000) { feed.state.first { it.status is ChatFeedStatus.Offline } }
                assertTrue(offline.synced)
                assertEquals(listOf("before"), offline.items.map { it.text })
                val recovered = withTimeout(3_000) { feed.state.first { it.status == ChatFeedStatus.Live && it.items.size == 2 } }
                assertEquals(listOf("before", "after"), recovered.items.map { it.text })
                scope.cancel()
                withContext(Dispatchers.IO) { worker.get(4, SECONDS) }
            } finally {
                scope.cancel()
                executor.shutdownNow()
            }
        }
    }

    @Test fun `network change replaces a silent connection for the newly selected pane`() = runBlocking<Unit> {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val grace = Channel<CompletableDeferred<Unit>>(Channel.UNLIMITED)
        val feeds = ChatFeeds(scope, http) {
            val end = CompletableDeferred<Unit>()
            grace.send(end)
            end.await()
        }
        val sendSynced = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()
        ServerSocket(0, 3, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            val testHost = host.copy(chatFeedUrl = "http://127.0.0.1:${server.localPort}")
            val worker = executor.submit {
                server.accept().use { oldPane ->
                    assertEquals("GET /v1/panes/a/chat HTTP/1.1", oldPane.requestLine())
                    oldPane.sse("""
                        event: hello
                        data: {"agent":"pi","generation":4}

                        event: item
                        data: {"id":"same","role":"assistant","text":"pane A","seq":1}

                        event: synced
                        data: {"generation":4,"seq":1}
                    """.trimIndent())
                    server.accept().use { selectedPane ->
                        assertEquals("GET /v1/panes/b/chat HTTP/1.1", selectedPane.requestLine())
                        selectedPane.sse("""
                            event: hello
                            data: {"agent":"pi","generation":4}

                            event: item
                            data: {"id":"same","role":"assistant","text":"pane B","seq":1}

                            event: synced
                            data: {"generation":4,"seq":1}
                        """.trimIndent())
                        assertEquals(-1, oldPane.getInputStream().read())
                        // The server keeps the new pane's old connection open until the client cancels it.
                        assertEquals(-1, selectedPane.getInputStream().read())
                    }
                }
                server.accept().use { retry ->
                    assertEquals("GET /v1/panes/b/chat?since=4%3A1 HTTP/1.1", retry.requestLine())
                    retry.sse("""
                        event: hello
                        data: {"agent":"codex","generation":5}

                        event: reset
                        data: {"generation":5}

                        event: item
                        data: {"id":"same","role":"assistant","text":"new session","seq":1}

                        event: synced
                        data: {"generation":4,"seq":9}
                    """.trimIndent())
                    assertTrue(sendSynced.await(5, SECONDS))
                    retry.getOutputStream().write("event: synced\ndata: {\"generation\":5,\"seq\":1}\n\n".toByteArray())
                    assertEquals(-1, retry.getInputStream().read())
                }
            }
            try {
                val a = feeds.open(testHost, "a")
                val aLive = withTimeout(5_000) { a.state.first { it.status == ChatFeedStatus.Live } }
                a.close()
                val expiry = withTimeout(5_000) { grace.receive() }
                val b = feeds.open(testHost, "b")
                val bLive = withTimeout(5_000) { b.state.first { it.status == ChatFeedStatus.Live } }
                assertEquals("pane A", aLive.items.single().text)
                assertEquals("pane B", bLive.items.single().text)
                expiry.complete(Unit)
                // Expiry and the call to onNetworkChanged share this test's dispatcher.
                yield()
                feeds.onNetworkChanged()
                val replay = withTimeout(5_000) { b.state.first { it.generation == 5L && !it.synced } }
                assertEquals(ChatFeedStatus.Connecting, replay.status)
                assertTrue(replay.items.isEmpty())
                sendSynced.countDown()
                val recovered = withTimeout(5_000) { b.state.first { it.status == ChatFeedStatus.Live } }
                assertEquals(5L, recovered.generation)
                assertEquals("new session", recovered.items.single().text)
                assertEquals(aLive, a.state.value)
                scope.cancel()
                withContext(Dispatchers.IO) { worker.get(5, SECONDS) }
            } finally {
                sendSynced.countDown()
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
