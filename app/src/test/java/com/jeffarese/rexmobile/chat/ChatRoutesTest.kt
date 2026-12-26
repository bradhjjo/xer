package com.jeffarese.rexmobile.chat

import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.rex.MemoryJournal
import com.jeffarese.rexmobile.rex.RexCallException
import com.jeffarese.rexmobile.rex.RexErrorBody
import com.jeffarese.rexmobile.rex.RexTunnel
import com.jeffarese.rexmobile.rex.TunnelPeer
import com.jeffarese.rexmobile.rex.TunnelWebSockets
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class ChatRoutesTest {
    private val host = HostConfig(id = "first", label = "First", url = "http://localhost:9999")
    private val oldHost = host.copy(chatFeedUrl = "https://feed.example")

    @Test fun respondingTunnelOutranksLegacyAndUsageWorksWithoutAnAddress() = runBlocking {
        val http = TunnelWebSockets { ws, bytes ->
            val request = bytes.utf8()
            val body = when {
                request.startsWith("GET /v1/health ") -> """{"ok":true,"version":"test","protocol":1}"""
                request.startsWith("GET /v1/usage ") -> """{"protocol":1,"agents":[{"name":"First agent","program":"pi"}]}"""
                else -> error(request)
            }
            ws.receive("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\n\r\n$body".encodeUtf8())
        }
        val tunnel = RexTunnel(this, http, { peer(http) }, MemoryJournal())
        try {
            val routes = HostChatRoutes(tunnel)
            assertEquals(ChatAvailability.Checking, routes.resolution.value.availability)
            val chosen = routes.resolve(oldHost)
            assertEquals(ChatAvailability.Ready, chosen.availability)
            assertNotNull(chosen.route?.tunnel)
            val feed = UsageFeed(http, routes::resolve)
            val state = feed.load(listOf(host))
            assertNull(state.error)
            assertEquals("First agent", state.usage?.agents?.single()?.agent?.name)
            assertEquals(host.id, state.usage?.agents?.single()?.hostId)
            assertEquals(true, state.showsUsage(listOf(host)))
            assertEquals(false, state.showsUsage(listOf(host.copy(id = "second"))))
        } finally {
            tunnel.dispose()
        }
    }

    @Test fun missingSocketFallsBackAndMovesToRexWhenHealthSucceeds() = runBlocking {
        var installed = false
        val http = TunnelWebSockets { ws, _ ->
            if (!installed) ws.end(1001, "data provider canceled")
            else {
                val body = """{"ok":true,"protocol":1}"""
                ws.receive("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\n\r\n$body".encodeUtf8())
            }
        }
        val tunnel = RexTunnel(this, http, { peer(http) }, MemoryJournal())
        try {
            val routes = HostChatRoutes(tunnel)
            assertEquals(ChatAvailability.NotInstalled, routes.resolve(host).availability)
            assertEquals(legacyChatRoute(oldHost), routes.resolve(oldHost).route)
            installed = true
            assertNotNull(routes.resolve(oldHost, force = true).route?.tunnel)
        } finally {
            tunnel.dispose()
        }
    }

    @Test fun oldRexAndOfflineAreDifferentSetupStates() = runBlocking {
        val http = TunnelWebSockets()
        val old = RexTunnel(this, http, { peer(http, tooOld = true) }, MemoryJournal())
        val offline = RexTunnel(this, http, { throw IOException("Offline") }, MemoryJournal())
        try {
            assertEquals(ChatAvailability.UpdateRex, HostChatRoutes(old).resolve(host).availability)
            assertEquals(ChatAvailability.Offline, HostChatRoutes(offline).resolve(host).availability)
            assertEquals(legacyChatRoute(oldHost), HostChatRoutes(old).resolve(oldHost).route)
        } finally {
            old.dispose()
            offline.dispose()
        }
    }

    private fun peer(http: TunnelWebSockets, tooOld: Boolean = false) = object : TunnelPeer {
        override val endpoint = http.endpoint
        override val clientId = "test"
        override val connection = http
        override val sessions = listOf("session")
        override suspend fun call(method: String, payload: JsonObject): JsonObject = buildJsonObject {
            when (method) {
                "session.attach" -> Unit
                "session.new_block" -> {
                    if (tooOld) throw RexCallException(method, RexErrorBody(code = "not_found", message = "Unknown flavor"))
                    put("block_id", "tunnel")
                }
                "data.connect" -> put("ticket", http.ticket)
                "session.list_blocks" -> Unit
                else -> error(method)
            }
        }
    }
}
