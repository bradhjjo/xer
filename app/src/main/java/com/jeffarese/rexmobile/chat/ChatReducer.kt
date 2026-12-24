package com.jeffarese.rexmobile.chat

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException

internal sealed interface ChatEvent {
    @Serializable data class Hello(val agent: String, val generation: Long) : ChatEvent
    @Serializable data class Reset(val generation: Long) : ChatEvent
    data class Item(val item: ChatItem) : ChatEvent
    data object OversizedItem : ChatEvent
    @Serializable data class Synced(val generation: Long, val seq: Long) : ChatEvent
    @Serializable data class Unsupported(
        val reason: String, val waiting: Boolean = false, val waitingAgent: String? = null,
    ) : ChatEvent
}

private val chatJson = Json { ignoreUnknownKeys = true }

internal fun ChatSseEvent.decode(): ChatEvent? = try {
    when (name) {
        "hello" -> chatJson.decodeFromString<ChatEvent.Hello>(data)
        "reset" -> chatJson.decodeFromString<ChatEvent.Reset>(data)
        "item" -> if (oversized) ChatEvent.OversizedItem else ChatEvent.Item(chatJson.decodeFromString<ChatItem>(data))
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
    private val oversizedSinceCursor: Int,
) {
    constructor() : this(ChatFeedState(), null, emptyMap(), emptySet(), 0)

    val cursor: String? get() = seq?.let { "${state.generation}:$it" }

    fun reduce(event: ChatEvent): ChatTimeline = reduce(listOf(event))

    // Copy on the first write of each batch so published snapshots never change under the UI.
    fun reduce(events: List<ChatEvent>): ChatTimeline {
        if (events.isEmpty()) return this
        var status = state.status
        var synced = state.synced
        var agent = state.agent
        var generation = state.generation
        var seq = this.seq
        var oversized = oversizedSinceCursor
        var items = state.items
        var index = this.index
        var editedItems: MutableList<ChatItem>? = null
        var editedIndex: MutableMap<String, Int>? = null
        var details = detailPositions
        var editedDetails: MutableSet<Int>? = null

        fun reset(newGeneration: Long) {
            generation = newGeneration
            synced = false
            seq = 0
            oversized = 0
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
                oversized = 0
                agent = event.agent
                status = ChatFeedStatus.Connecting
            }
            is ChatEvent.Reset -> {
                reset(event.generation)
                status = ChatFeedStatus.Connecting
            }
            is ChatEvent.Item -> {
                val incoming = event.item
                if (seq == null || incoming.seq <= seq) continue
                val list = editedItems ?: items.toMutableList().also { editedItems = it }
                val prior = (editedIndex ?: index)[incoming.id]
                val previous = prior?.let(list::get)
                val arrival = if (status == ChatFeedStatus.Live && incoming.role == "assistant" &&
                    (previous == null || previous.text.isBlank() && incoming.text.isNotBlank()) && incoming.text.isNotBlank()
                ) System.nanoTime() else previous?.liveArrivalNanos
                val item = incoming.withBoundedToolDetails().copy(liveArrivalNanos = arrival)
                val position = prior ?: item.before?.let { (editedIndex ?: index)[it] } ?: list.size
                if (prior == null) {
                    val positions = editedIndex ?: index.toMutableMap().also { editedIndex = it }
                    if (position == list.size) {
                        list.add(item)
                        positions[item.id] = position
                    } else {
                        list.add(position, item)
                        for (i in position until list.size) positions[list[i].id] = i
                        // Detail eviction still follows recency, not presentation order.
                        val recent = editedDetails ?: details
                        if (recent.isNotEmpty()) {
                            editedDetails = recent.mapTo(linkedSetOf()) { if (it >= position) it + 1 else it }
                        }
                    }
                } else list[position] = item
                if (item.tool?.hasDetail == true || position in (editedDetails ?: details)) {
                    val recent = editedDetails ?: details.toMutableSet().also { editedDetails = it }
                    recent.remove(position)
                    if (item.tool?.hasDetail == true) recent.add(position)
                    // Keep older items, but only the most recent 2 MiB of optional tool detail and structured results
                    // (64 tools, each with up to 32 KiB of detail).
                    if (recent.size > 64) {
                        val oldest = recent.first()
                        recent.remove(oldest)
                        val oldItem = list[oldest]
                        list[oldest] = oldItem.copy(tool = oldItem.tool?.withoutDetail())
                    }
                }
                seq = item.seq
                oversized = 0
            }
            ChatEvent.OversizedItem -> if (seq != null) {
                // No usable item ID or seq. Anchor the placeholder to the last known
                // cursor to avoid adding it again when reconnecting from that cursor.
                val id = "\u0000oversized:$seq:${++oversized}"
                if (id !in (editedIndex ?: index)) {
                    val list = editedItems ?: items.toMutableList().also { editedItems = it }
                    val positions = editedIndex ?: index.toMutableMap().also { editedIndex = it }
                    positions[id] = list.size
                    list.add(ChatItem(id, role = "notice", text = "A message was too large to show"))
                }
            }
            is ChatEvent.Synced -> if (seq != null && generation == event.generation) {
                if (event.seq > seq) oversized = 0
                seq = maxOf(seq, event.seq)
                status = ChatFeedStatus.Live
                synced = true
            }
            is ChatEvent.Unsupported -> {
                reset(generation)
                seq = null
                val waitingForAntigravity = event.reason == "No Antigravity transcript is owned by the pane process"
                val waitingForOmp = event.reason == "No OMP session matches the process"
                val waitingForClaude = event.waitingAgent == "claude"
                agent = when {
                    waitingForClaude -> "claude"
                    event.waiting -> "codex"
                    waitingForAntigravity -> "antigravity"
                    waitingForOmp -> "omp"
                    else -> null
                }
                status = when {
                    waitingForClaude -> ChatFeedStatus.WaitingForClaude(event.reason)
                    event.waiting -> ChatFeedStatus.WaitingForCodex(event.reason)
                    waitingForAntigravity -> ChatFeedStatus.WaitingForAntigravity("Send a message to start the Antigravity conversation.")
                    waitingForOmp -> ChatFeedStatus.WaitingForOmp("Send a message to start the oh-my-pi conversation.")
                    else -> ChatFeedStatus.Unsupported(event.reason)
                }
            }
        }
        return ChatTimeline(ChatFeedState(status, agent, generation, editedItems ?: items, synced), seq,
            editedIndex ?: index, editedDetails ?: details, oversized)
    }
}

private const val TOOL_DETAIL_BYTES = 16 * 1024

/** The two detail slots share their budget with structured results. */
private fun ChatItem.withBoundedToolDetails(): ChatItem {
    val tool = tool ?: return this
    val inputBytes = tool.inputDetail?.toByteArray()?.size ?: 0
    val outputBytes = tool.outputDetail?.toByteArray()?.size ?: 0
    val inputFits = inputBytes <= TOOL_DETAIL_BYTES
    val outputFits = outputBytes <= TOOL_DETAIL_BYTES
    var remaining = TOOL_DETAIL_BYTES * 2 - (if (inputFits) inputBytes else 0) - (if (outputFits) outputBytes else 0)
    val sources = boundedChatSources(tool.sources, remaining)
    remaining -= sources.sumOf(ChatSource::retainedBytes)
    val questionsFit = tool.questions.all { question ->
        remaining -= 32 + question.question.toByteArray().size
        remaining >= 0 && question.answers.all { answer ->
            remaining -= 16 + answer.toByteArray().size
            remaining >= 0
        }
    }
    return if (inputFits && outputFits && questionsFit && sources == tool.sources) this else copy(tool = tool.copy(
        inputDetail = tool.inputDetail.takeIf { inputFits },
        outputDetail = tool.outputDetail.takeIf { outputFits },
        inputTruncated = tool.inputTruncated || !inputFits,
        outputTruncated = tool.outputTruncated || !outputFits,
        questions = tool.questions.takeIf { questionsFit }.orEmpty(),
        sources = sources,
    ))
}
