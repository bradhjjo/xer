package com.jeffarese.rexmobile.rex

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS

class TunnelSocketTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val workers = Executors.newCachedThreadPool()
    private val http = TunnelWebSockets()

    private fun connect(): TunnelSocket = TunnelSocket(scope, http, { TunnelTicket(http.endpoint, http.ticket) })
        .apply { connect(InetSocketAddress("localhost", 80), 1_000) }

    @After fun tearDown() {
        http.connections.forEach { it.cancel() }
        workers.shutdownNow()
        scope.cancel()
    }

    @Test fun splitFramesLargeFramesAndHalfClose() {
        connect().use { socket ->
            val ws = http.connections.single()
            val large = ByteArray(700_000) { it.toByte() }
            val sender = workers.submit {
                ws.receive(byteArrayOf(7, 8).toByteString())
                ws.receive(large.toByteString())
                ws.receive(ByteString.EMPTY)
            }
            assertEquals(7, socket.getInputStream().read())
            assertEquals(8, socket.getInputStream().read())
            assertArrayEquals(large, socket.getInputStream().readBytes())
            sender.get(2, SECONDS)
            socket.getOutputStream().write(large)
            socket.shutdownOutput()
            assertArrayEquals(large, ByteArrayOutputStream().apply {
                ws.sent.dropLast(1).forEach { write(it.toByteArray()) }
            }.toByteArray())
            assertTrue(ws.sent.dropLast(1).all { it.size <= 64 * 1024 })
            assertEquals(ByteString.EMPTY, ws.sent.last())
            assertThrows(SocketException::class.java) { socket.getOutputStream().write(1) }
            ws.end(1000)
            assertEquals(-1, socket.getInputStream().read())
        }
    }

    @Test fun backPressureInBothDirectionsAndCancellation() {
        connect().use { socket ->
            val ws = http.connections.single()
            ws.receive(byteArrayOf(42).toByteString())
            val receiving = CountDownLatch(1)
            val receive = workers.submit {
                receiving.countDown()
                ws.receive(byteArrayOf(43).toByteString())
            }
            assertTrue(receiving.await(1, SECONDS))
            assertFalse(receive.isDone)
            assertEquals(42, socket.getInputStream().read())
            receive.get(2, SECONDS)
            assertEquals(43, socket.getInputStream().read())

            ws.queued = 4L * 64 * 1024
            val writing = CountDownLatch(1)
            val write = workers.submit<Throwable?> {
                writing.countDown()
                runCatching { socket.getOutputStream().write(2) }.exceptionOrNull()
            }
            assertTrue(writing.await(1, SECONDS))
            assertTrue(ws.sent.isEmpty())
            val reading = CountDownLatch(1)
            val read = workers.submit<Throwable?> {
                reading.countDown()
                runCatching { socket.getInputStream().read() }.exceptionOrNull()
            }
            assertTrue(reading.await(1, SECONDS))
            socket.close()
            assertTrue(read.get(1, SECONDS) is SocketException)
            assertTrue(write.get(1, SECONDS) is SocketException)
            assertTrue(ws.canceled)
        }
    }

    @Test fun outputResumesAfterWebSocketDrains() {
        connect().use { socket ->
            val ws = http.connections.single()
            ws.queued = Long.MAX_VALUE
            val write = workers.submit { socket.getOutputStream().write(42) }
            assertThrows(java.util.concurrent.TimeoutException::class.java) { write.get(80, java.util.concurrent.TimeUnit.MILLISECONDS) }
            ws.queued = 0
            write.get(1, SECONDS)
            assertEquals(listOf(byteArrayOf(42).toByteString()), ws.sent)
        }
    }

    @Test fun timeoutAndCloseCodesAreDistinguishableFromEof() {
        connect().use { socket ->
            socket.soTimeout = 30
            assertThrows(SocketTimeoutException::class.java) { socket.getInputStream().read() }
            val ws = http.connections.single()
            ws.end(1001, "data provider canceled")
            val error = assertThrows(TunnelStreamClosed::class.java) { socket.getInputStream().read() }
            assertEquals(1001, error.code)
            assertEquals("data provider canceled", error.reason)
        }
        connect().use { socket ->
            http.connections.last().end(1000)
            assertEquals(1000, assertThrows(TunnelStreamClosed::class.java) { socket.getInputStream().read() }.code)
        }
    }
}

internal class TunnelWebSockets(
    val endpoint: String = "http://localhost:9999",
    private val respond: (Stream, ByteString) -> Unit = { _, _ -> },
) : OkHttpClient() {
    val ticket: String = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16))
    val connections = CopyOnWriteArrayList<Stream>()

    override fun newWebSocket(request: Request, listener: WebSocketListener): WebSocket {
        assertEquals("/api/data", request.url.encodedPath)
        assertEquals(BYTES_PROTOCOL, request.header("Sec-WebSocket-Protocol"))
        val socket = Stream(request, listener).also { connections.add(it) }
        listener.onOpen(socket, Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(101).message("Switching Protocols").header("Sec-WebSocket-Protocol", BYTES_PROTOCOL).build())
        return socket
    }

    inner class Stream(private val request: Request, private val listener: WebSocketListener) : WebSocket {
        val sent = CopyOnWriteArrayList<ByteString>()
        @Volatile var queued = 0L
        @Volatile var canceled = false
        private var hello = false

        override fun request() = request
        override fun queueSize() = queued
        override fun cancel() { canceled = true }
        override fun close(code: Int, reason: String?) = true
        override fun send(text: String) = error("Unexpected text")
        override fun send(bytes: ByteString): Boolean {
            if (!hello) {
                hello = true
                assertArrayEquals(DataHandshake.hello(ticket), bytes.toByteArray())
                receive(ByteArray(32).apply { this[0] = 0x81.toByte() }.toByteString())
            } else {
                sent.add(bytes)
                respond(this, bytes)
            }
            return true
        }
        fun receive(bytes: ByteString) = listener.onMessage(this, bytes)
        fun end(code: Int, reason: String = "") = listener.onClosing(this, code, reason)
    }
}
