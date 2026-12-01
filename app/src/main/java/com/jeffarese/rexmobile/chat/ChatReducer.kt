package com.jeffarese.rexmobile.chat

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException

internal sealed interface ChatEvent {
    @Serializable data class Hello(val agent: String, val generation: Long) : ChatEvent
    @Serializable data class Reset(val generation: Long) : ChatEvent
    data class Item(val item: ChatItem) : ChatEvent
    @Serializable data class Synced(val generation: Long, val seq: Long) : ChatEvent
    @Serializable data class Unsupported(val reason: String) : ChatEvent
}

private val chatJson = Json { ignoreUnknownKeys = true }

internal fun ChatSseEvent.decode(): ChatEvent? = try {
    when (name) {
        "hello" -> chatJson.decodeFromString<ChatEvent.Hello>(data)
        "reset" -> chatJson.decodeFromString<ChatEvent.Reset>(data)
        "item" -> ChatEvent.Item(chatJson.decodeFromString<ChatItem>(data))
        "synced" -> chatJson.decodeFromString<ChatEvent.Synced>(data)
        "unsupported" -> chatJson.decodeFromString<ChatEvent.Unsupported>(data)
        else -> null
    }
} catch (_: IllegalArgumentException) {
    // Serialization exceptions can include the input payload.
    throw IOException("Invalid $name event from the chat feed")
}

internal class ChatTimeline private constructor(
    val state: ChatFeedState,
    private val seq: Long?,
    private val index: Map<String, Int>,
    private val detailPositions: Set<Int>,
) {
    constructor() : this(ChatFeedState(), null, emptyMap(), emptySet())

    val cursor: String? get() = seq?.let { "${state.generation}:$it" }

    fun reduce(event: ChatEvent): ChatTimeline = reduce(listOf(event))

    // Copy on the first write of each batch so published snapshots never change under the UI.
    fun reduce(events: List<ChatEvent>): ChatTimeline {
        if (events.isEmpty()) return this
        var status = state.status
        var agent = state.agent
        var generation = state.generation
        var seq = this.seq
        var items = state.items
        var index = this.index
        var editedItems: MutableList<ChatItem>? = null
        var editedIndex: MutableMap<String, Int>? = null
        var details = detailPositions
        var editedDetails: MutableSet<Int>? = null

        fun reset(newGeneration: Long) {
            generation = newGeneration
            seq = 0
            items = emptyList()
            index = emptyMap()
            editedItems = null
            editedIndex = null
            details = emptySet()
            editedDetails = null
        }

        for (event in events) when (event) {
            is ChatEvent.Hello -> {
                if (seq == null || generation != event.generation) reset(event.generation)
                agent = event.agent
                status = ChatFeedStatus.Connecting
            }
            is ChatEvent.Reset -> {
                reset(event.generation)
                status = ChatFeedStatus.Connecting
            }
            is ChatEvent.Item -> {
                val item = event.item
                if (seq == null || item.seq <= seq) continue
                val list = editedItems ?: items.toMutableList().also { editedItems = it }
                val prior = (editedIndex ?: index)[item.id]
                val position = prior ?: list.size
                if (prior == null) {
                    val positions = editedIndex ?: index.toMutableMap().also { editedIndex = it }
                    positions[item.id] = list.size
                    list.add(item)
                } else list[position] = item
                if (item.tool?.hasDetail == true || position in (editedDetails ?: details)) {
                    val recent = editedDetails ?: details.toMutableSet().also { editedDetails = it }
                    recent.remove(position)
                    if (item.tool?.hasDetail == true) recent.add(position)
                    // Keep older items, but only the most recent 2 MiB of optional detail
                    // (64 tools, each with up to two 16 KiB fields).
                    if (recent.size > 64) {
                        val oldest = recent.first()
                        recent.remove(oldest)
                        val oldItem = list[oldest]
                        list[oldest] = oldItem.copy(tool = oldItem.tool?.withoutDetail())
                    }
                }
                seq = item.seq
            }
            is ChatEvent.Synced -> if (seq != null && generation == event.generation) {
                seq = maxOf(seq, event.seq)
                status = ChatFeedStatus.Live
            }
            is ChatEvent.Unsupported -> {
                agent = null
                status = ChatFeedStatus.Unsupported(event.reason)
            }
        }
        return ChatTimeline(ChatFeedState(status, agent, generation, editedItems ?: items), seq,
            editedIndex ?: index, editedDetails ?: details)
    }
}
