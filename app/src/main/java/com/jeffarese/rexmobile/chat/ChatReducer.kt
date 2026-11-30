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
} catch (e: IllegalArgumentException) {
    throw IOException("Invalid $name event from the chat feed", e)
}

internal class ChatTimeline private constructor(
    val state: ChatFeedState,
    private val seq: Long?,
    private val index: Map<String, Int>,
) {
    constructor() : this(ChatFeedState(), null, emptyMap())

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

        fun reset(newGeneration: Long) {
            generation = newGeneration
            seq = 0
            items = emptyList()
            index = emptyMap()
            editedItems = null
            editedIndex = null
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
                val position = (editedIndex ?: index)[item.id]
                if (position == null) {
                    val positions = editedIndex ?: index.toMutableMap().also { editedIndex = it }
                    positions[item.id] = list.size
                    list.add(item)
                } else list[position] = item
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
        return ChatTimeline(ChatFeedState(status, agent, generation, editedItems ?: items), seq, editedIndex ?: index)
    }
}
