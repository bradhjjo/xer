package com.jeffarese.rexmobile.chat

import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.rex.RexTunnel
import com.jeffarese.rexmobile.rex.TUNNEL_HTTP_BASE
import com.jeffarese.rexmobile.rex.TunnelNoSession
import com.jeffarese.rexmobile.rex.TunnelStreamClosed
import com.jeffarese.rexmobile.rex.TunnelUnsupported
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit.SECONDS

internal enum class ChatAvailability { Checking, Ready, NotInstalled, UpdateRex, Offline, NoSession }

internal data class ChatRoute(val base: HttpUrl, val tunnel: OkHttpClient? = null) {
    fun supportKey(host: HostConfig) = if (tunnel == null) host.chatFeedUrl else "rex:${host.url}"

    val sse by lazy { tunnel?.newBuilder()?.readTimeout(45, SECONDS)?.build() }
    val images by lazy { tunnel?.let(::ChatImages) }
    val usage by lazy { tunnel?.newBuilder()?.callTimeout(15, SECONDS)?.build() }
}
internal data class ChatResolution(val availability: ChatAvailability, val route: ChatRoute? = null)

internal fun legacyChatRoute(host: HostConfig) = parseStoredChatFeedBase(host.chatFeedUrl)?.let(::ChatRoute)

internal fun chooseChatRoute(tunnel: ChatResolution, legacy: ChatRoute?): ChatResolution =
    if (tunnel.route != null || legacy == null) tunnel else ChatResolution(ChatAvailability.Ready, legacy)

/** Briefly shares health results among the pane, its images and Usage. An SSE stream keeps its route until it fails. */
internal class HostChatRoutes(tunnel: RexTunnel) {
    private val route = ChatRoute(TUNNEL_HTTP_BASE.toHttpUrl(), tunnel.http)
    private val health = tunnel.http.newBuilder().callTimeout(6, SECONDS).readTimeout(5, SECONDS).build()
    private val mutex = Mutex()
    private var lastCheck: ChatResolution? = null
    private var checkedAt = 0L
    private val _resolution = MutableStateFlow(ChatResolution(ChatAvailability.Checking))
    val resolution = _resolution.asStateFlow()

    suspend fun resolve(host: HostConfig, force: Boolean = false): ChatResolution = mutex.withLock {
        val cached = lastCheck?.takeIf { !force && System.nanoTime() - checkedAt < SECONDS.toNanos(4) }
        val probe = cached ?: checkHealth().also {
            lastCheck = it
            checkedAt = System.nanoTime()
        }
        chooseChatRoute(probe, legacyChatRoute(host)).also { _resolution.value = it }
    }

    private suspend fun checkHealth(): ChatResolution {
        val url = route.base.newBuilder().addPathSegments("v1/health").build()
        val result = try {
            health.newCall(Request.Builder().url(url).build()).readOnIo {
                execute().use { response ->
                    if (!response.isSuccessful) return@use ChatAvailability.NotInstalled
                    val body = response.body?.source() ?: return@use ChatAvailability.Offline
                    if (body.request(4097)) return@use ChatAvailability.Offline
                    val json = runCatching { Json.parseToJsonElement(body.readUtf8()) as? JsonObject }.getOrNull()
                    val ok = (json?.get("ok") as? JsonPrimitive)?.booleanOrNull == true
                    val protocol = (json?.get("protocol") as? JsonPrimitive)?.intOrNull
                    if (ok && protocol == 1) ChatAvailability.Ready else ChatAvailability.NotInstalled
                }
            }
        } catch (e: IOException) {
            generateSequence<Throwable>(e) { it.cause }.firstNotNullOfOrNull {
                when {
                    it is TunnelUnsupported -> ChatAvailability.UpdateRex
                    it is TunnelNoSession -> ChatAvailability.NoSession
                    it is TunnelStreamClosed && it.code == 1001 && it.reason == "data provider canceled" ->
                        ChatAvailability.NotInstalled
                    else -> null
                }
            } ?: ChatAvailability.Offline
        }
        return ChatResolution(result, route.takeIf { result == ChatAvailability.Ready })
    }
}

internal typealias ResolveChat = suspend (HostConfig, Boolean) -> ChatResolution

internal suspend fun <T> Call.readOnIo(read: Call.() -> T): T = coroutineScope {
    val job = async(Dispatchers.IO) { read() }
    try {
        job.await()
    } finally {
        cancel()
    }
}
