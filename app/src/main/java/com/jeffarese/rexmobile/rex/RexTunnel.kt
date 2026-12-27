package com.jeffarese.rexmobile.rex

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit.SECONDS

internal const val CHAT_SOCKET_PATH = "~/.local/state/xer/chatfeed.sock"
private const val FLAVOR = "com.superlogical.tunnel.dial"
internal const val TUNNEL_HTTP_BASE = "http://localhost"

internal class TunnelUnsupported(cause: Throwable) : IOException("Update Rex to use chat", cause)
internal class TunnelNoSession : IOException("Open a Rex session to use chat")

@Serializable
internal data class TunnelRecord(
    val session: String,
    val label: String,
    val owner: String,
    val block: String? = null,
    val retirementAttempts: Int = 0,
)

/** A journal per saved host and resolved Rex endpoint. Persist the label before sending new_block. */
internal interface TunnelJournal {
    fun read(endpoint: String): TunnelRecord?
    fun write(endpoint: String, record: TunnelRecord?)
}

internal interface TunnelPeer {
    val endpoint: String
    val clientId: String
    val connection: Any
    val sessions: List<String>
    suspend fun call(method: String, payload: JsonObject): JsonObject
}

internal class RexTunnel(
    private val scope: CoroutineScope,
    http: OkHttpClient,
    private val peer: suspend () -> TunnelPeer,
    private val journal: TunnelJournal,
    private val idleMs: Long = 30_000,
    private val path: String = CHAT_SOCKET_PATH,
) {
    private val mutex = Mutex()
    private val sockets = ConcurrentHashMap.newKeySet<TunnelSocket>()
    private var active: TunnelRecord? = null
    private var attachedConnection: Any? = null
    private var idle: Job? = null
    @Volatile private var removed = false

    // A reader held by back-pressure cannot process a pong queued behind the data frames.
    private val dataHttp = if (http.pingIntervalMillis == 0) http else http.newBuilder().pingInterval(0, SECONDS).build()

    // The placeholder HTTP authority is resolved locally and never makes a network connection.
    // The Rex control connection decides the actual host. Each host gets its own HTTP pool.
    val http: OkHttpClient = http.newBuilder()
        .socketFactory(TunnelSocketFactory {
            TunnelSocket(scope, dataHttp, ::ticket, ::released)
        })
        .proxy(Proxy.NO_PROXY)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                if (hostname != "localhost") throw java.net.UnknownHostException(hostname)
                return listOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
            }
        })
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(0, 1, SECONDS))
        .cache(null)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    private suspend fun ticket(socket: TunnelSocket): TunnelTicket = mutex.withLock {
        if (removed || socket.isClosed) throw IOException("Rex tunnel closed")
        sockets.add(socket)
        // Socket close and host removal can race registration.
        if (removed || socket.isClosed) {
            sockets.remove(socket)
            throw IOException("Rex tunnel closed")
        }
        idle?.cancel()
        val rex = peer()
        val record = ensureBlock(rex)
        try {
            val reply = rex.call("data.connect", blockPayload(record) {
                put("data_ref_id", "conn:${UUID.randomUUID().toString().replace("-", "")}")
                put("subprotocol", BYTES_PROTOCOL)
            })
            TunnelTicket(rex.endpoint, reply.str("ticket") ?: throw IOException("Rex returned no tunnel ticket"))
        } catch (e: RexCallException) {
            if (e.code in missingBlockCodes) {
                active = null
            }
            throw e
        }
    }

    private suspend fun ensureBlock(rex: TunnelPeer): TunnelRecord {
        val previous = journal.read(rex.endpoint)
        if (previous != null && previous == active && previous.owner == rex.clientId && previous.session in rex.sessions) {
            if (attachedConnection !== rex.connection) {
                // Rex can drop ownership without closing the block while the client is away.
                val owners = try {
                    rex.call("session.own_block", buildJsonObject {
                        put("session_id", previous.session)
                        put("mode", "request")
                        putJsonArray("block_ids") { add(requireNotNull(previous.block)) }
                    })
                } catch (e: RexCallException) {
                    if (e.code !in missingBlockCodes) throw e
                    JsonObject(emptyMap())
                }
                if (owners.objects("blocks").any { it.str("block_id") == previous.block && it.str("owner") == rex.clientId }) {
                    attachedConnection = rex.connection
                    return previous
                }
            } else return previous
        }
        cleanup(rex)
        val session = rex.sessions.firstOrNull() ?: throw TunnelNoSession()
        val pending = TunnelRecord(session, "xer chat ${UUID.randomUUID()}", rex.clientId)
        rex.call("session.attach", buildJsonObject { put("session_id", session) })
        return withContext(NonCancellable) {
            journal.write(rex.endpoint, pending)
            val result = try {
                rex.call("session.new_block", buildJsonObject {
                    put("session_id", session)
                    put("flavor", FLAVOR)
                    put("label", pending.label)
                    putJsonObject("options") { put("path", path) }
                })
            } catch (e: RexCallException) {
                journal.write(rex.endpoint, null)
                if (e.code in setOf("not_found", "method_not_found", "not_supported", "unknown_method")) {
                    throw TunnelUnsupported(e)
                }
                throw e
            }
            val block = result.str("block_id") ?: throw IOException("Rex returned no tunnel block")
            pending.copy(block = block).also {
                journal.write(rex.endpoint, it)
                active = it
                attachedConnection = rex.connection
            }
        }
    }

    /** On startup, a new control client, or the end of the session. Never provisions a block. */
    suspend fun reconcile(rex: TunnelPeer) = mutex.withLock {
        if (removed) return@withLock
        val saved = journal.read(rex.endpoint) ?: return@withLock
        if (saved != active || saved.owner != rex.clientId || saved.session !in rex.sessions ||
            (sockets.isEmpty() && idle?.isActive != true)) {
            sockets.toList().forEach { it.close() }
            cleanup(rex)
        }
    }

    private suspend fun cleanup(rex: TunnelPeer) {
        val saved = journal.read(rex.endpoint) ?: return
        if (saved == active) active = null
        cleanupRexTunnel(rex, journal, path)
    }

    private fun released(socket: TunnelSocket) {
        if (!sockets.remove(socket)) return
        scope.launch {
            mutex.withLock {
                if (removed || sockets.isNotEmpty()) return@withLock
                idle?.cancel()
                idle = scope.launch {
                    delay(idleMs)
                    mutex.withLock {
                        if (!removed && sockets.isEmpty()) ignoreCleanupFailure { cleanup(peer()) }
                    }
                }
            }
        }
    }

    suspend fun dispose() {
        removed = true
        sockets.toList().forEach { it.close() }
        mutex.withLock {
            idle?.cancel()
            ignoreCleanupFailure { cleanup(peer()) }
        }
    }

    private companion object {
        suspend fun ignoreCleanupFailure(block: suspend () -> Unit) {
            try {
                block()
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                // Keep the journal for the next control connection.
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the journal for the next control connection.
            }
        }
    }
}

/** A removed host's cleanup can use a temporary control connection without creating a new tunnel. */
internal suspend fun cleanupRexTunnel(rex: TunnelPeer, journal: TunnelJournal, path: String = CHAT_SOCKET_PATH) {
    val saved = journal.read(rex.endpoint) ?: return
    withContext(NonCancellable) {
        try {
            val session = buildJsonObject { put("session_id", saved.session) }
            rex.call("session.attach", session)
            val blocks = rex.call("session.list_blocks", session)
            val ids = blocks.objects("blocks").filter {
                it.str("label") == saved.label && it.str("flavor") == FLAVOR && it.str("placement") == "detached" &&
                    (saved.block == null || it.str("block_id") == saved.block) &&
                    (it.str("owner") == null || it.str("owner") == saved.owner)
            }.mapNotNull { it.str("block_id") }
            for (id in ids) {
                val record = saved.copy(block = id)
                try {
                    val info = try {
                        rex.call("com.superlogical.tunnel.info", blockPayload(record) { putJsonObject("args") {} })
                    } catch (e: RexCallException) {
                        // It needs a newer API revision than the app's connection has. The journal still knows its own block.
                        if (e.code != "revision_too_low") throw e
                        JsonObject(emptyMap())
                    }
                    val lastOwner = info.str("last_owner")
                    val ours = lastOwner == saved.owner || (lastOwner == null && saved.block == id)
                    val requestedPath = info.str("requested_path")
                    if (ours && (requestedPath == null || requestedPath == path)) {
                        rex.call("block.close", blockPayload(record))
                    }
                } catch (e: RexCallException) {
                    if (e.code !in missingBlockCodes) throw e
                }
            }
        } catch (e: RexCallException) {
            if (e.code !in missingBlockCodes) throw e
        }
        journal.write(rex.endpoint, null)
    }
}

private val missingBlockCodes = setOf("not_found", "session_not_found", "block_not_found")

private fun JsonObject.objects(key: String) = (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

private fun blockPayload(record: TunnelRecord, more: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}) =
    buildJsonObject {
        put("session_id", record.session)
        put("block_id", requireNotNull(record.block))
        more()
    }
