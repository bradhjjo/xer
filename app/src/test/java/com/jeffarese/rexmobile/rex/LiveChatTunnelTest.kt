package com.jeffarese.rexmobile.rex

import com.jeffarese.rexmobile.chat.ChatAvailability
import com.jeffarese.rexmobile.chat.HostChatRoutes
import com.jeffarese.rexmobile.model.HostConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/** Run via app/src/test/scripts/live-chat-tunnel.py. Uses a temporary HTTP socket, reached through real Rex. */
class LiveChatTunnelTest {
    @Test fun healthAndStreamingSseOverRex() = runBlocking {
        val controlSocket = System.getenv("XER_REX_PROBE_CONTROL_SOCKET")
        val url = "http://127.0.0.1"
        val session = System.getenv("XER_REX_PROBE_SESSION")
        val path = System.getenv("XER_REX_PROBE_SOCKET")
        assumeTrue(controlSocket != null && session != null && path != null)
        requireNotNull(controlSocket)
        requireNotNull(session)
        requireNotNull(path)
        val http = OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
            .socketFactory(UnixProbeSockets(controlSocket)).build()
        val greeting = CompletableDeferred<Welcome>()
        val control = ControlConnection(http, url, object : ControlListener {
            override fun onWelcome(welcome: Welcome) { greeting.complete(welcome) }
            override fun onEvent(seq: Long, event: JsonObject) = Unit
            override fun onClosed(code: Int, reason: String) {
                greeting.completeExceptionally(IllegalStateException("Rex closed ($code): $reason"))
            }
        }, reconnectToken = null)
        val journal = MemoryJournal()
        var tunnel: RexTunnel? = null
        try {
            val client = withTimeout(5_000) { greeting.await() }
            control.call("session.attach", buildJsonObject { put("session_id", session) })
            tunnel = RexTunnel(this, http, {
                object : TunnelPeer {
                    override val endpoint = url
                    override val clientId = requireNotNull(client.clientId)
                    override val connection = control
                    override val sessions = listOf(session)
                    override suspend fun call(method: String, payload: JsonObject) =
                        control.call(method, payload, 4_000) as JsonObject
                }
            }, journal, path = path)
            val routes = HostChatRoutes(tunnel)
            assertEquals(ChatAvailability.Ready, routes.resolve(HostConfig(label = "Probe", url = url)).availability)
            val block = requireNotNull(journal.read(url)?.block)
            println("HTTP health over Rex: ready; block $block")

            val request = Request.Builder().url("$TUNNEL_HTTP_BASE/v1/panes/probe/chat")
                .header("Accept", "text/event-stream").build()
            tunnel.http.newCall(request).execute().use { response ->
                assertEquals(200, response.code)
                val source = requireNotNull(response.body).source()
                assertEquals("data: first", source.readUtf8Line())
                assertEquals("", source.readUtf8Line())
                val first = System.nanoTime()
                assertEquals("data: second", source.readUtf8Line())
                val gap = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - first)
                assertTrue("SSE arrived in one burst: ${gap}ms", gap >= 350)
                println("Rex SSE: two events with ${gap}ms between reads")
            }
            assertEquals(block, journal.read(url)?.block)
            // Simulate process death by giving up the control connection before cleanup. A new
            // client must be able to attach and close just this journaled block.
            control.abandon()
            val cleanup = CompletableDeferred<Welcome>()
            val next = ControlConnection(http, url, object : ControlListener {
                override fun onWelcome(welcome: Welcome) { cleanup.complete(welcome) }
                override fun onEvent(seq: Long, event: JsonObject) = Unit
                override fun onClosed(code: Int, reason: String) {
                    cleanup.completeExceptionally(IllegalStateException("Cleanup connection closed ($code): $reason"))
                }
            }, reconnectToken = null)
            try {
                val owner = withTimeout(5_000) { cleanup.await() }
                cleanupRexTunnel(object : TunnelPeer {
                    override val endpoint = url
                    override val clientId = requireNotNull(owner.clientId)
                    override val connection = next
                    override val sessions = emptyList<String>()
                    override suspend fun call(method: String, payload: JsonObject) =
                        next.call(method, payload, 4_000) as JsonObject
                }, journal, path = path)
                assertNull(journal.read(url))
                val blocks = next.call("session.list_blocks", buildJsonObject { put("session_id", session) })
                assertTrue("Leftover test block $block", block !in blocks.toString())
                println("Verified a new Rex client closed block $block")
            } finally {
                next.close()
            }
        } finally {
            withContext(NonCancellable) {
                tunnel?.dispose()
                control.close()
                http.dispatcher.executorService.shutdown()
            }
        }
    }
}

internal class MemoryJournal : TunnelJournal {
    private val records = mutableMapOf<String, TunnelRecord>()
    @Synchronized override fun read(endpoint: String) = records[endpoint]
    @Synchronized override fun write(endpoint: String, record: TunnelRecord?) {
        if (record == null) records.remove(endpoint) else records[endpoint] = record
    }
}


/** The local Rex endpoint stays on its Unix socket for the entire probe. */
private class UnixProbeSockets(private val path: String) : SocketFactory() {
    override fun createSocket() = object : Socket() {
        private lateinit var channel: SocketChannel

        override fun connect(endpoint: SocketAddress, timeout: Int) {
            channel = SocketChannel.open(UnixDomainSocketAddress.of(path))
        }
        override fun setSoTimeout(timeout: Int) = Unit
        override fun close() { if (::channel.isInitialized) channel.close() }
        override fun isConnected() = ::channel.isInitialized && channel.isConnected
        override fun isClosed() = ::channel.isInitialized && !channel.isOpen

        override fun getInputStream() = object : InputStream() {
            override fun read(): Int {
                val one = ByteArray(1)
                return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
            }
            override fun read(bytes: ByteArray, start: Int, count: Int) =
                channel.read(ByteBuffer.wrap(bytes, start, count))
        }

        override fun getOutputStream() = object : OutputStream() {
            override fun write(byte: Int) = write(byteArrayOf(byte.toByte()), 0, 1)
            override fun write(bytes: ByteArray, start: Int, count: Int) {
                val buffer = ByteBuffer.wrap(bytes, start, count)
                while (buffer.hasRemaining()) channel.write(buffer)
            }
        }
    }

    override fun createSocket(host: String, port: Int): Socket = error("Use createSocket()")
    override fun createSocket(host: InetAddress, port: Int): Socket = error("Use createSocket()")
    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket = error("Use createSocket()")
    override fun createSocket(host: InetAddress, port: Int, localHost: InetAddress, localPort: Int): Socket = error("Use createSocket()")
}
