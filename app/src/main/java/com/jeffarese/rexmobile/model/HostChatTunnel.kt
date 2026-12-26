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
import kotlinx.coroutines.coroutineScope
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
import java.util.concurrent.ConcurrentHashMap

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

private class HostTunnelJournal(
    private val prefs: SharedPreferences,
    private val hostId: String,
    private val matches: ((TunnelRecord) -> Boolean)? = null,
) : TunnelJournal {
    private fun key(endpoint: String) = "$hostId:$endpoint"

    override fun read(endpoint: String) =
        prefs.getString(key(endpoint), null)?.let { RexJson.decodeFromString<TunnelRecord>(it) }
            ?.takeIf { matches?.invoke(it) != false }

    override fun write(endpoint: String, record: TunnelRecord?) = synchronized(prefs) {
        if (matches != null && read(endpoint) == null) return@synchronized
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

/** Make a bounded number of cleanup attempts for the former endpoints of saved or removed hosts. */
internal class RetiredTunnelRecovery(
    private val prefs: SharedPreferences,
    private val http: OkHttpClient,
    private val savedHosts: () -> List<HostConfig>,
    private val retryDelayMs: Long = 5_000,
) {
    private val triedThisStart = ConcurrentHashMap.newKeySet<Pair<String, String>>()

    suspend fun recover(hostId: String? = null) = coroutineScope {
        for (key in prefs.all.keys) {
            val id = key.substringBefore(':')
            val endpoint = key.substringAfter(':', "")
            if ((hostId != null && hostId != id) || endpoint.isBlank() || !isRetired(id, endpoint)) continue
            launch(Dispatchers.IO) {
                val saved = HostTunnelJournal(prefs, id).read(endpoint) ?: return@launch
                if (!triedThisStart.add(key to saved.label)) return@launch
                val journal = HostTunnelJournal(prefs, id) {
                    it.label == saved.label && isRetired(id, endpoint)
                }
                try {
                    recoverEndpoint(endpoint, journal)
                } catch (_: IOException) {
                    // Leave cleanup pending if its budget cannot be saved.
                }
            }
        }
    }

    private fun isRetired(id: String, endpoint: String) =
        savedHosts().none { it.id == id && sameRexAddress(endpoint, it.url) }

    private suspend fun recoverEndpoint(endpoint: String, journal: TunnelJournal) {
        repeat(ATTEMPTS_PER_START) { attempt ->
            val saved = journal.read(endpoint) ?: return
            if (saved.retirementAttempts >= ATTEMPTS_TOTAL) {
                journal.write(endpoint, null)
                return
            }
            val charged = saved.copy(retirementAttempts = saved.retirementAttempts + 1)
            // A crash or cancellation after opening the connection must count toward the limit.
            journal.write(endpoint, charged)
            if (journal.read(endpoint) != charged) return
            try {
                attemptCleanup(endpoint, journal)
            } finally {
                if (charged.retirementAttempts >= ATTEMPTS_TOTAL) journal.write(endpoint, null)
            }
            if (journal.read(endpoint) == null) return
            if (attempt + 1 < ATTEMPTS_PER_START) delay(retryDelayMs)
        }
    }

    private suspend fun attemptCleanup(endpoint: String, journal: TunnelJournal) {
        val greeting = CompletableDeferred<Welcome>()
        var control: ControlConnection? = null
        try {
            val connection = ControlConnection(http, endpoint, object : ControlListener {
                override fun onWelcome(welcome: Welcome) { greeting.complete(welcome) }
                override fun onEvent(seq: Long, event: JsonObject) = Unit
                override fun onClosed(code: Int, reason: String) {
                    greeting.completeExceptionally(IOException("Rex unavailable for chat tunnel cleanup"))
                }
            }, reconnectToken = null)
            control = connection
            val client = withTimeout(5_000) { greeting.await() }
            cleanupRexTunnel(connection.tunnelPeer(client.clientId.orEmpty(), emptyList()), journal)
        } catch (_: TimeoutCancellationException) {
            // A later attempt can still reach the server.
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A later attempt can still reach the server.
        } finally {
            control?.close()
        }
    }

    private companion object {
        const val ATTEMPTS_PER_START = 2
        const val ATTEMPTS_TOTAL = 6
    }
}
