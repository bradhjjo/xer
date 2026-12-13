package com.jeffarese.rexmobile.chat

import com.jeffarese.rexmobile.model.HostConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit.SECONDS

/** Opens the chat feed of a pane. One feed per host and block is shared by whoever has it open. */
class ChatFeeds internal constructor(
    private val scope: CoroutineScope,
    private val http: OkHttpClient,
    private val waitForGrace: suspend () -> Unit,
) {
    constructor(scope: CoroutineScope, http: OkHttpClient) : this(scope, http, { delay(30_000) })

    private data class Key(val hostId: String, val blockId: String)

    private class Entry(val address: String?) {
        val state = MutableStateFlow(ChatFeedState(
            status = if (address == null) ChatFeedStatus.NotConfigured else ChatFeedStatus.Connecting,
        ))
        val view = state.asStateFlow()
        var references = 0
        var expiry: Job? = null
        var stream: Job? = null
    }

    private val entries = mutableMapOf<Key, Entry>()
    private val networkChanges = MutableStateFlow(0L)
    // Chatfeed sends a heartbeat every 15 s. Bound inactivity without timing out the whole stream
    // or changing the timeouts for Rex connections and image requests.
    private val sseHttp by lazy {
        http.newBuilder().readTimeout(45, SECONDS).build()
    }
    private val images by lazy { ChatImages(http) }

    internal fun onNetworkChanged() {
        networkChanges.update { it + 1 }
    }

    internal fun imagesFor(host: HostConfig, blockId: String?): ChatImageSource? {
        val pane = paneEndpoint(host.chatFeedUrl, blockId) ?: return null
        return ChatImageSource(pane, images)
    }

    fun open(host: HostConfig, blockId: String): ChatFeed = synchronized(entries) {
        val key = Key(host.id, blockId)
        val address = host.chatFeedUrl?.trim()?.takeIf { it.isNotEmpty() }
        val existing = entries[key]
        val entry = if (existing != null && existing.address == address) existing else {
            // Don't reuse a conversation after the settings point to a different service.
            existing?.expiry?.cancel()
            existing?.stream?.cancel()
            Entry(address).also { next ->
                entries[key] = next
                if (address != null) next.stream = scope.launch { stream(next, address, blockId) }
            }
        }
        entry.references++
        entry.expiry?.cancel()
        entry.expiry = null
        object : ChatFeed {
            private var closed = false
            override val state: StateFlow<ChatFeedState> = entry.view

            override fun close() = synchronized(entries) {
                if (closed) return@synchronized
                closed = true
                entry.references--
                if (entry.references != 0 || entries[key] !== entry) return@synchronized
                entry.expiry = scope.launch {
                    waitForGrace()
                    synchronized(entries) {
                        if (isActive && entry.references == 0 && entries[key] === entry) {
                            entries.remove(key)
                            entry.stream?.cancel()
                        }
                    }
                }
            }
        }
    }

    private suspend fun stream(entry: Entry, address: String, blockId: String) {
        val pane = paneEndpoint(address, blockId)
        if (pane == null) {
            entry.state.value = ChatFeedState(status = ChatFeedStatus.Offline("Invalid chat feed address"))
            return
        }
        val endpoint = pane.newBuilder().addPathSegment("chat").build()
        var timeline = ChatTimeline()
        // A network change interrupts both a blocked read and retry backoff. Finish cancelling
        // the old read before reconnecting, so only one socket can advance this pane's cursor.
        networkChanges.collectLatest {
            val current = entry.state.value
            if (current.status == ChatFeedStatus.Live) {
                entry.state.value = current.copy(status = ChatFeedStatus.Connecting)
            }
            var backoff = 1_000L
            while (true) {
                val url = endpoint.newBuilder().apply {
                    timeline.cursor?.let { addQueryParameter("since", it) }
                }.build()
                val message = try {
                    readEvents(url) { events ->
                        if (events.any { it is ChatEvent.Hello }) backoff = 1_000L
                        timeline = timeline.reduce(events)
                        entry.state.value = timeline.state.visibleHistory()
                    }
                    "The chat feed disconnected"
                } catch (e: IOException) {
                    e.message ?: "The chat feed could not be reached"
                }
                currentCoroutineContext().ensureActive()
                entry.state.value = timeline.state.visibleHistory().copy(status = ChatFeedStatus.Offline(message))
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(15_000L)
            }
        }
    }

    private suspend fun readEvents(url: HttpUrl, onEvents: (List<ChatEvent>) -> Unit) = coroutineScope {
        val call = sseHttp.newCall(Request.Builder().url(url).header("Accept", "text/event-stream").build())
        val read = async(Dispatchers.IO) {
            call.execute().use { response ->
                if (response.code == 403) throw IOException("The chat feed refused this phone: check its --allow-login")
                if (!response.isSuccessful) throw IOException("The chat feed returned HTTP ${response.code}")
                val body = response.body ?: throw IOException("The chat feed sent no response body")
                val type = body.contentType()
                if (type?.type != "text" || type.subtype != "event-stream") {
                    throw IOException("The chat feed did not send an event stream")
                }
                val parser = ChatSseParser()
                val reader = body.byteStream().reader(Charsets.UTF_8)
                val buffer = CharArray(8_192)
                while (isActive) {
                    val size = reader.read(buffer)
                    val events = if (size < 0) listOfNotNull(parser.endOfStream()?.decode())
                    else parser.feed(buffer, size).mapNotNull { it.decode() }
                    ensureActive()
                    if (events.isNotEmpty()) onEvents(events)
                    if (size < 0) break
                }
            }
        }
        try {
            read.await()
        } finally {
            // Cancel the socket before waiting for the IO child, which may be blocked reading.
            call.cancel()
        }
    }
}

// Keep the cursor and pending history in the reducer, not in the published transcript.
private fun ChatFeedState.visibleHistory() = if (synced) this else copy(items = emptyList())

private fun paneEndpoint(address: String?, blockId: String?): HttpUrl? {
    if (blockId == null) return null
    val base = parseStoredChatFeedBase(address) ?: return null
    val encodedId = URLEncoder.encode(blockId, "UTF-8").replace("+", "%20")
    return base.newBuilder().addPathSegments("v1/panes").addEncodedPathSegment(encodedId).build()
}
