package com.jeffarese.rexmobile.model

import android.content.SharedPreferences
import com.jeffarese.rexmobile.chat.HostChatRoutes
import com.jeffarese.rexmobile.rex.ControlConnection
import com.jeffarese.rexmobile.rex.ControlListener
import com.jeffarese.rexmobile.rex.Welcome
import com.jeffarese.rexmobile.rex.cleanupRexTunnel
import com.jeffarese.rexmobile.rex.RexJson
import com.jeffarese.rexmobile.rex.RexTunnel
import com.jeffarese.rexmobile.rex.TunnelJournal
import com.jeffarese.rexmobile.rex.TunnelPeer
import com.jeffarese.rexmobile.rex.TunnelRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import java.io.IOException

internal class HostChatTunnel(
    private val host: HostConnection,
    scope: CoroutineScope,
    http: OkHttpClient,
    prefs: SharedPreferences,
) {
    private val journal = HostTunnelJournal(prefs, host.id)

    private val tunnel = RexTunnel(scope, http, ::peer, journal)
    val routes = HostChatRoutes(tunnel)

    private val reconcile = scope.launch(Dispatchers.IO) {
        host.state.map { Triple(it.status, it.clientId, it.sessions.map { s -> s.sessionId }) }
            .distinctUntilChanged().collect { (status, _, _) ->
                if (status == ConnStatus.ONLINE) {
                    try {
                        tunnel.reconcile(peer())
                    } catch (_: TimeoutCancellationException) {
                        // Leave the journal for the next attempt.
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Leave the journal for the next attempt.
                    }
                }
            }
    }

    private suspend fun peer(): TunnelPeer {
        val control: ControlConnection = host.ready(2_500)
        val state = host.state.value
        val id = control.welcome?.clientId ?: state.clientId ?: throw IOException("Rex has no client ID")
        return control.tunnelPeer(id, state.sessions.map { it.sessionId })
    }

    suspend fun dispose() {
        reconcile.cancel()
        tunnel.dispose()
    }
}

private class HostTunnelJournal(private val prefs: SharedPreferences, private val hostId: String) : TunnelJournal {
    private fun key(endpoint: String) = "$hostId:$endpoint"

    override fun read(endpoint: String) =
        prefs.getString(key(endpoint), null)?.let { RexJson.decodeFromString<TunnelRecord>(it) }

    override fun write(endpoint: String, record: TunnelRecord?) {
        // This must reach disk before asking Rex to create a block.
        val editor = prefs.edit()
        if (record == null) editor.remove(key(endpoint))
        else editor.putString(key(endpoint), RexJson.encodeToString(record))
        if (!editor.commit()) throw IOException("Couldn't save the Rex tunnel journal")
    }
}

private fun ControlConnection.tunnelPeer(id: String, sessionIds: List<String>) = object : TunnelPeer {
    override val endpoint = baseUrl
    override val clientId = id
    override val connection = this@tunnelPeer
    override val sessions = sessionIds

    override suspend fun call(method: String, payload: JsonObject): JsonObject =
        this@tunnelPeer.call(method, payload, 4_000) as? JsonObject ?: throw IOException("Unexpected Rex response")
}

/** A host removed while offline can still have a detached block waiting on its server. */
internal suspend fun recoverRemovedTunnels(
    prefs: SharedPreferences, http: OkHttpClient, savedHosts: () -> List<HostConfig>,
    hostId: String? = null,
) = kotlinx.coroutines.coroutineScope {
    val savedIds = savedHosts().mapTo(mutableSetOf()) { it.id }
    for (key in prefs.all.keys) {
        val id = key.substringBefore(':')
        val endpoint = key.substringAfter(':', "")
        if (id in savedIds || (hostId != null && hostId != id) || endpoint.isBlank()) continue
        launch(Dispatchers.IO) {
            val journal = HostTunnelJournal(prefs, id)
            var retry = 5_000L
            while (journal.read(endpoint) != null && savedHosts().none { it.id == id }) {
                val greeting = CompletableDeferred<Welcome>()
                val control = ControlConnection(http, endpoint, object : ControlListener {
                    override fun onWelcome(welcome: Welcome) { greeting.complete(welcome) }
                    override fun onEvent(seq: Long, event: JsonObject) = Unit
                    override fun onClosed(code: Int, reason: String) {
                        greeting.completeExceptionally(IOException("Rex unavailable for chat tunnel cleanup"))
                    }
                }, reconnectToken = null)
                try {
                    val client = withTimeout(5_000) { greeting.await() }
                    cleanupRexTunnel(control.tunnelPeer(client.clientId.orEmpty(), emptyList()), journal)
                } catch (_: TimeoutCancellationException) {
                    // Retry when the removed host can be reached.
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Retry when the removed host can be reached.
                } finally {
                    control.close()
                }
                if (journal.read(endpoint) == null) break
                delay(retry)
                retry = (retry * 2).coerceAtMost(60_000L)
            }
        }
    }
}
