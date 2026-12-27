package com.jeffarese.rexmobile.rex

import com.jeffarese.rexmobile.chat.ChatAvailability
import com.jeffarese.rexmobile.chat.HostChatRoutes
import com.jeffarese.rexmobile.model.HostConfig
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.encodeUtf8
import okio.buffer
import okio.sink
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeUnit.SECONDS

class RexTunnelTest {
    @Test fun concurrentRequestsReuseOneDetachedBlockAndIdleClosesIt() = runBlocking {
        val store = MemoryJournal()
        val rex = RexFixture()
        val tunnel = RexTunnel(this, rex.http, { rex }, store, idleMs = 70)
        try {
            assertNull(store.read(rex.endpoint))
            val requests = List(4) { async { get(tunnel) } }
            requests.forEach { assertEquals("first", it.await()) }
            assertEquals(1, rex.creates)
            assertEquals(4, rex.refs.toSet().size)
            assertTrue(rex.refs.all { it.matches(Regex("conn:[A-Za-z0-9]+")) })
            assertEquals(CHAT_SOCKET_PATH, rex.createdPath)
            withTimeout(2_000) { while (store.read(rex.endpoint) != null) delay(10) }
            assertEquals(listOf("tunnel-1"), rex.closed)
            assertEquals("first", get(tunnel))
            assertEquals(2, rex.creates)
        } finally {
            tunnel.dispose()
        }
        assertEquals(listOf("tunnel-1", "tunnel-2"), rex.closed)
    }

    @Test fun stalledHttpReaderSurvivesTheControlClientsPingInterval() = runBlocking {
        val pingIntervalMs = 50L
        val workers = Executors.newSingleThreadExecutor()
        val released = CountDownLatch(1)
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val rex = RexFixture(endpoint = "http://localhost:${server.localPort}")
            val http = OkHttpClient.Builder().pingInterval(pingIntervalMs, MILLISECONDS).build()
            val framesSent = CountDownLatch(1)
            val worker = workers.submit {
                server.accept().use { socket ->
                    val source = socket.source().buffer()
                    val sink = socket.sink().buffer()
                    var key: String? = null
                    while (true) {
                        val line = source.readUtf8LineStrict()
                        if (line.isEmpty()) break
                        if (line.startsWith("Sec-WebSocket-Key:", ignoreCase = true)) key = line.substringAfter(':').trim()
                    }
                    val accept = ("${requireNotNull(key)}258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encodeUtf8().sha1().base64()
                    sink.writeUtf8("HTTP/1.1 101 Switching Protocols\r\nConnection: Upgrade\r\nUpgrade: websocket\r\n" +
                        "Sec-WebSocket-Accept: $accept\r\nSec-WebSocket-Protocol: $BYTES_PROTOCOL\r\n\r\n").flush()
                    sink.writeByte(0x82).writeByte(32).write(ByteArray(32).apply { this[0] = 0x81.toByte() }).flush()
                    for (part in listOf("HTTP/1.1 200 OK\r\nContent-Length: 6\r\n\r\na", "bc", "def")) {
                        val data = part.encodeUtf8()
                        sink.writeByte(0x82).writeByte(data.size).write(data).flush()
                    }
                    // Leave the peer open without sending any pongs.
                    framesSent.countDown()
                    assertTrue(released.await(5, SECONDS))
                }
            }
            val tunnel = RexTunnel(this, http, { rex }, MemoryJournal())
            try {
                val request = Request.Builder().url(TUNNEL_HTTP_BASE).build()
                tunnel.http.newCall(request).execute().use { response ->
                    assertTrue(framesSent.await(2, SECONDS))
                    delay(6 * pingIntervalMs)
                    assertEquals("abcdef", requireNotNull(response.body).string())
                }
                assertEquals(pingIntervalMs.toInt(), http.pingIntervalMillis)
            } finally {
                released.countDown()
                tunnel.dispose()
                workers.shutdown()
                worker.get(5, SECONDS)
                http.dispatcher.executorService.shutdown()
            }
        }
    }

    @Test fun cleanupAcceptsAnOmittedPathButRejectsADifferentPath() = runBlocking {
        val rex = RexFixture()
        val store = MemoryJournal()
        val saved = TunnelRecord("s1", "xer chat orphan", "previous", "orphan")
        rex.blocks["orphan"] = saved
        store.write(rex.endpoint, saved)
        rex.reportedPath = "/other/service.sock"
        cleanupRexTunnel(rex, store)
        assertTrue(rex.closed.isEmpty())

        store.write(rex.endpoint, saved)
        rex.reportedPath = null
        cleanupRexTunnel(rex, store)
        assertEquals(listOf("orphan"), rex.closed)
        assertNull(store.read(rex.endpoint))
    }

    @Test fun aRexThatRefusesTunnelInfoStillLetsGoOfTheOldBlock() = runBlocking {
        val rex = RexFixture()
        val store = MemoryJournal()
        val saved = TunnelRecord("s1", "xer chat orphan", "previous", "orphan")
        rex.blocks["orphan"] = saved
        rex.blocks["other"] = saved.copy(block = "other")
        store.write(rex.endpoint, saved)
        rex.infoError = "revision_too_low"
        val tunnel = RexTunnel(this, rex.http, { rex }, store)
        try {
            assertEquals("first", get(tunnel))
            assertEquals(listOf("orphan"), rex.closed)
            assertEquals("tunnel-1", store.read(rex.endpoint)?.block)
        } finally {
            tunnel.dispose()
        }
    }

    @Test fun resumedClientReclaimsItsBlockAndAnotherClientCleansItUp() = runBlocking {
        val rex = RexFixture()
        val store = MemoryJournal()
        val tunnel = RexTunnel(this, rex.http, { rex }, store)
        try {
            assertEquals("first", get(tunnel))
            val original = store.read(rex.endpoint)
            rex.connection = Any()
            rex.currentOwner = null
            assertEquals("first", get(tunnel))
            assertEquals(original, store.read(rex.endpoint))
            assertEquals(1, rex.claims)
            rex.clientId = "client2"
            rex.connection = Any()
            rex.currentOwner = null
            tunnel.reconcile(rex)
            assertEquals(listOf("tunnel-1"), rex.closed)
            assertEquals("first", get(tunnel))
            assertNotEquals(original?.block, store.read(rex.endpoint)?.block)
        } finally {
            tunnel.dispose()
        }
    }

    @Test fun processDeathBeforeResponseRecoversByLabelWithoutTouchingAnothersBlock() = runBlocking {
        val rex = RexFixture()
        val store = MemoryJournal()
        val old = TunnelRecord("s1", "xer chat orphan", "previous")
        store.write(rex.endpoint, old)
        rex.blocks["orphan"] = old.copy(block = "orphan")
        rex.blocks["other"] = old.copy(block = "other", label = "someone else's block")
        rex.blocks["moved"] = old.copy(block = "moved")
        rex.placed.add("moved")
        rex.blocks["claimed"] = old.copy(block = "claimed", owner = "different owner")
        val tunnel = RexTunnel(this, rex.http, { rex }, store)
        tunnel.reconcile(rex)
        assertEquals(listOf("orphan"), rex.closed)
        assertTrue(rex.blocks.keys.containsAll(listOf("other", "moved", "claimed")))
        assertNull(store.read(rex.endpoint))
        assertEquals(0, rex.creates)
        tunnel.dispose()
    }

    @Test fun sessionEndAndNoSessionAreHandledWithoutCreatingAWindow() = runBlocking {
        val rex = RexFixture()
        val store = MemoryJournal()
        val tunnel = RexTunnel(this, rex.http, { rex }, store)
        assertEquals("first", get(tunnel))
        assertNotNull(store.read(rex.endpoint))
        rex.sessions = emptyList()
        rex.blocks.clear()
        tunnel.reconcile(rex)
        assertNull(store.read(rex.endpoint))
        val state = HostChatRoutes(tunnel).resolve(HostConfig(label = "Test", url = rex.endpoint))
        assertEquals(ChatAvailability.NoSession, state.availability)
        assertEquals(1, rex.creates)
        tunnel.dispose()
    }

    @Test fun eachHostWithTheSameHttpAuthorityUsesItsOwnTunnel() = runBlocking {
        val first = RexFixture()
        val second = RexFixture("second")
        val journal = MemoryJournal()
        val a = RexTunnel(this, first.http, { first }, journal)
        val b = RexTunnel(this, second.http, { second }, journal)
        try {
            assertEquals("first", get(a))
            assertEquals("second", get(b))
            assertEquals(setOf(first.endpoint), first.http.connections.map { it.request().url.toString().replace("/api/data", "").replace("ws:", "http:") }.toSet())
            assertEquals(1, first.refs.size)
            assertEquals(1, second.refs.size)
            a.dispose()
            assertFalse(second.blocks.isEmpty())
            assertEquals("second", get(b))
        } finally {
            a.dispose()
            b.dispose()
        }
    }

    private fun get(tunnel: RexTunnel): String =
        tunnel.http.newCall(Request.Builder().url(TUNNEL_HTTP_BASE).build()).execute().use {
            requireNotNull(it.body).string()
        }

    private class RexFixture(
        response: String = "first", endpoint: String = "http://localhost:${if (response == "first") 10000 else 10001}",
    ) : TunnelPeer {
        val http = TunnelWebSockets(endpoint) { socket, bytes ->
            if (bytes.utf8().startsWith("GET ")) {
                socket.receive("HTTP/1.1 200 OK\r\nContent-Length: ${response.length}\r\n\r\n$response".encodeUtf8())
            }
        }
        override val endpoint get() = http.endpoint
        override var sessions = listOf("s1")
        override var clientId = "client1"
        override var connection: Any = Any()
        var currentOwner: String? = null
        val blocks = linkedMapOf<String, TunnelRecord>()
        val placed = mutableSetOf<String>()
        val closed = mutableListOf<String>()
        val refs = mutableListOf<String>()
        var creates = 0
        var claims = 0
        var createdPath: String? = null
        var reportedPath: String? = CHAT_SOCKET_PATH
        var infoError: String? = null

        override suspend fun call(method: String, payload: JsonObject): JsonObject {
            val id = payload.str("block_id").orEmpty()
            return when (method) {
                "session.attach" -> JsonObject(emptyMap())
                "session.new_block" -> {
                    assertEquals("com.superlogical.tunnel.dial", payload.str("flavor"))
                    createdPath = payload.obj("options")?.str("path")
                    val key = "tunnel-${++creates}"
                    val record = TunnelRecord("s1", requireNotNull(payload.str("label")), clientId, key)
                    blocks[key] = record
                    currentOwner = clientId
                    buildJsonObject { put("block_id", key) }
                }
                "data.connect" -> {
                    assertTrue(id in blocks)
                    assertEquals(clientId, currentOwner)
                    assertEquals(BYTES_PROTOCOL, payload.str("subprotocol"))
                    refs.add(requireNotNull(payload.str("data_ref_id")))
                    buildJsonObject { put("ticket", http.ticket) }
                }
                "session.list_blocks" -> buildJsonObject {
                    putJsonArray("blocks") {
                        for ((key, block) in blocks) {
                            add(buildJsonObject {
                                put("label", block.label)
                                put("block_id", key)
                                put("flavor", "com.superlogical.tunnel.dial")
                                put("placement", if (key in placed) "placed" else "detached")
                                if (key == "claimed") put("owner", block.owner)
                            })
                        }
                    }
                }
                "com.superlogical.tunnel.info" -> buildJsonObject {
                    infoError?.let { throw RexCallException(method, RexErrorBody(it, status = 400)) }
                    put("last_owner", blocks.getValue(id).owner)
                    reportedPath?.let { put("requested_path", it) }
                }
                "block.close" -> buildJsonObject {
                    closed.add(id)
                    blocks.remove(id)
                }
                "session.own_block" -> buildJsonObject {
                    claims++
                    assertEquals("request", payload.str("mode"))
                    val key = blocks.keys.single()
                    currentOwner = clientId
                    putJsonArray("blocks") { add(buildJsonObject { put("block_id", key); put("owner", clientId) }) }
                }
                else -> error(method)
            }
        }
    }
}
