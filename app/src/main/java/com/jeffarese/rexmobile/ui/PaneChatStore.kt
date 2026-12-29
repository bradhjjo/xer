package com.jeffarese.rexmobile.ui

import android.os.SystemClock
import com.jeffarese.rexmobile.chat.ChatFeedState
import com.jeffarese.rexmobile.chat.ChatFeedStatus
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.WeakHashMap

/** Lives as long as its AppModel. Closed panes are kept for undo and reentry. */
internal class PaneChatStore {
    private val panes = mutableStateMapOf<Pair<String, String>, PaneChatState>()
    // An outgoing composer or upload can still hold a forgotten pane. Keep its photos out of
    // the cache scan until those users let go, without retaining the old draft ourselves.
    private val outgoing = WeakHashMap<PaneChatState, Unit>()

    fun getOrCreate(hostId: String, blockId: String): PaneChatState =
        panes.getOrPut(hostId to blockId) { PaneChatState(this) }

    fun find(hostId: String, blockId: String): PaneChatState? = panes[hostId to blockId]

    fun forgetHosts(hostIds: Set<String>) {
        panes.entries.removeAll { (key, pane) ->
            if (key.first !in hostIds) false
            else {
                outgoing[pane] = Unit
                true
            }
        }
    }

    /** Snapshot on main before an IO scan so photos retained by other panes aren't treated as orphans. */
    fun retainedCameraFiles(): Set<File> = buildSet {
        fun retain(draft: ChatAttachmentDraft) {
            for (attachment in draft.files) attachment.cameraFile?.let { add(it) }
            draft.pendingCamera?.let { add(it) }
        }
        for (pane in panes.values.asSequence() + outgoing.keys.asSequence()) {
            retain(pane.attachments)
            retain(pane.terminalAttachments)
        }
    }
}

internal class PaneChatState(val store: PaneChatStore? = null) {
    var shown by mutableStateOf(false)
    val scroll = LazyListState()
    val modeBounds = ChatModeBounds()
    val preview = ChatPreviewState()

    fun toggleMode() {
        if (!shown) scroll.requestScrollToItem(0)
        shown = !shown
    }
    var draft by mutableStateOf("")
    var queuedMessages by mutableStateOf<List<QueuedChatMessage>>(emptyList())
        private set
    private var queueSequence = 0L

    fun queueChatMessage(feed: ChatFeedState, text: String, hasFiles: Boolean) {
        val known = feed.items.filter { it.role == "user" }.mapTo(mutableSetOf()) { it.id }
        queuedMessages = (queuedMessages + QueuedChatMessage(++queueSequence, feed.generation, known, text.trim(), hasFiles))
            .takeLast(20)
    }

    fun reconcileQueue(feed: ChatFeedState, settled: Boolean = false) {
        queuedMessages = if (settled && feed.synced && feed.status == ChatFeedStatus.Live)
            emptyList() else unseenChatMessages(queuedMessages, feed)
    }

    // Terminal and chat have separate drafts but share Claude's last visible settings.
    var terminalDraft = ""
    var claudeMode: String? = null
    var claudeModel: String? = null
    var claudeEffort: String? = null
    val attachments = ChatAttachmentDraft()
    val terminalAttachments = ChatAttachmentDraft()
    val sideChats = SideChats()
    var error by mutableStateOf<String?>(null)
    var unsupportedFor by mutableStateOf<Pair<String?, String>?>(null)
    /** When Stop last sent Escape here, on [SystemClock.uptimeMillis]; 0 once the guard ends. */
    var stopSentAt by mutableStateOf(0L)

    val stopGuardActive: Boolean get() = stopSentAt != 0L

    fun markStopSent(now: Long) {
        stopSentAt = now
    }

    fun clearStopGuardIfCurrent(sentAt: Long) {
        if (stopSentAt == sentAt) stopSentAt = 0L
    }
}
