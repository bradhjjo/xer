package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.chat.ChatFeedState

internal data class QueuedChatMessage(
    val sequence: Long,
    val generation: Long,
    val knownUserIds: Set<String>,
    val text: String,
    val hasFiles: Boolean,
) {
    val label get() = text.ifBlank { "Attachment" }
}

internal fun unseenChatMessages(messages: List<QueuedChatMessage>, feed: ChatFeedState): List<QueuedChatMessage> {
    val consumed = mutableSetOf<String>()
    val users = feed.items.filter { it.role == "user" }
    val unseen = messages.filter { message ->
        if (message.generation != feed.generation) return@filter false
        val accepted = users.firstOrNull {
            it.id !in message.knownUserIds && it.id !in consumed &&
                (userText(it).trim() == message.text ||
                    message.hasFiles && userText(it).trim().endsWith(message.text) &&
                    (it.images.isNotEmpty() || it.text.trimStart().startsWith('@')))
        }
        if (accepted != null) consumed += accepted.id
        accepted == null
    }
    return if (consumed.isEmpty()) unseen else unseen.map { it.copy(knownUserIds = it.knownUserIds + consumed) }
}
