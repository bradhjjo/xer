package com.jeffarese.rexmobile.chat

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * One entry of an agent's conversation as the desktop chat feed (desktop/chatfeed) sends it.
 * The feed reads the agent's own session log, so this is what the agent recorded, not what
 * its TUI happened to draw. An item that arrives again with the same [id] replaces the earlier
 * one, such as a tool call that has finished.
 */
@Serializable
data class ChatItem(
    val id: String,
    val turn: String? = null,
    /** user, assistant, tool or notice. Unknown roles are shown as notices. */
    val role: String,
    /** Markdown for user and assistant items, plain text for notices, often empty for tools. */
    val text: String = "",
    val tool: ChatTool? = null,
    /** ISO-8601, or null when the log has no time for it. */
    val ts: String? = null,
    val partial: Boolean = false,
    /** The feed's order within one [ChatFeedState.generation]; used to resume after a drop. */
    val seq: Long = 0,
    /** Timing for the turn opened by this user item, when supplied by the agent log. */
    val durationMs: Long? = null,
    val thinkingDurationMs: Long? = null,
    /** Optional session divider kind. Unknown kinds still display as plain notices. */
    val noticeKind: String? = null,
    /** A confirmed queued prompt was shown before this already-streamed row. */
    val before: String? = null,
    val images: List<ChatImage> = emptyList(),
    /** The API model id and effort that produced an answer or tool call, such as "claude-opus-5-5". */
    val model: String? = null,
    val effort: String? = null,
    @Transient internal val liveArrivalNanos: Long? = null,
)

@Serializable
data class ChatImage(val id: String, val mediaType: String, val width: Int? = null, val height: Int? = null)

internal val ChatItem.isSessionNotice: Boolean
    get() = role == "notice" && when (noticeKind) {
        "context_cleared", "context_compacted", "turn_interrupted" -> true
        null -> text.trim() == "[Request interrupted by user]"
        else -> false
    }

@Serializable
data class ChatQuestion(val question: String, val answers: List<String>)

@Serializable
data class ChatTool(
    val name: String,
    val input: String? = null,
    val output: String? = null,
    /** running, completed, error or denied. */
    val status: String,
    /** Optional whitespace-preserving prefixes for the detail sheet, not the feed preview. */
    val inputDetail: String? = null,
    val outputDetail: String? = null,
    val inputTruncated: Boolean = false,
    val outputTruncated: Boolean = false,
    /** Optional display label supplied by the tool call, not a replacement for its input. */
    val description: String? = null,
    val kind: String? = null,
    val addedLines: Int? = null,
    val removedLines: Int? = null,
    val questions: List<ChatQuestion> = emptyList(),
    /** "running" while a shell this call detached is alive, then "ended". Null for other calls and older feeds. */
    val background: String? = null,
    val sources: List<ChatSource> = emptyList(),
) {
    internal val hasDetail get() = inputDetail != null || outputDetail != null || questions.isNotEmpty() || sources.isNotEmpty()

    internal fun withoutDetail() = copy(
        inputDetail = null, outputDetail = null, inputTruncated = false, outputTruncated = false, questions = emptyList(),
        sources = emptyList(),
    )
}

sealed interface ChatFeedStatus {
    /** Rex answered, and no feed is listening on the host. */
    data object NotConfigured : ChatFeedStatus
    data object Connecting : ChatFeedStatus
    data object UpdateRex : ChatFeedStatus
    data object NoSession : ChatFeedStatus
    /** Local Claude is running, but its active transcript is not available yet. */
    data class WaitingForClaude(val reason: String) : ChatFeedStatus
    /** Codex is running, but has not published a transcript we can read yet. */
    data class WaitingForCodex(val reason: String) : ChatFeedStatus
    /** omp is running, but has not written the first turn of this session. */
    data class WaitingForOmp(val reason: String) : ChatFeedStatus
    /** Antigravity is running, but /clear has not yet produced a new transcript. */
    data class WaitingForAntigravity(val reason: String) : ChatFeedStatus
    /** Streaming: [ChatFeedState.items] holds the whole conversation so far. */
    data object Live : ChatFeedStatus
    /** The feed answered but has no supported agent in this pane, such as a plain shell. */
    data class Unsupported(val reason: String) : ChatFeedStatus
    /** The feed can't be reached or failed; it is retried with a backoff. */
    data class Offline(val message: String) : ChatFeedStatus
}

data class ChatFeedState(
    val status: ChatFeedStatus = ChatFeedStatus.Connecting,
    /** claude, codex, pi, omp or antigravity, as the feed detected it. */
    val agent: String? = null,
    /** Changes when the agent starts another session (such as /clear); items are replaced, not merged. */
    val generation: Long = 0,
    /** In the order each id was first seen; a replaced item keeps its place. */
    val items: List<ChatItem> = emptyList(),
    /** Initial history for this generation has arrived, even if the connection is now retrying. */
    val synced: Boolean = status == ChatFeedStatus.Live,
    internal val supportKey: String? = null,
)

/** The live conversation of one pane. Open it with [ChatFeeds.open] and close it when the chat view leaves. */
interface ChatFeed {
    val state: StateFlow<ChatFeedState>
    fun close()
}
