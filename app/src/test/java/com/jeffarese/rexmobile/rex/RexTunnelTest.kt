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
import okhttp3.Request
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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

    private class RexFixture(response: String = "first") : TunnelPeer {
        val http = TunnelWebSockets("http://localhost:${if (response == "first") 10000 else 10001}") { socket, bytes ->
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
                    put("last_owner", blocks.getValue(id).owner)
                    put("requested_path", CHAT_SOCKET_PATH)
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
