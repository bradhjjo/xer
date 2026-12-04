package com.jeffarese.rexmobile.ui

import android.os.SystemClock
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** Lives as long as its AppModel. Closed panes are kept for undo and reentry. */
internal class PaneChatStore {
    private val panes = mutableStateMapOf<Pair<String, String>, PaneChatState>()

    fun getOrCreate(hostId: String, blockId: String): PaneChatState =
        panes.getOrPut(hostId to blockId) { PaneChatState(this) }

    fun find(hostId: String, blockId: String): PaneChatState? = panes[hostId to blockId]

    /** Snapshot on main before an IO scan so photos retained by other panes aren't treated as orphans. */
    fun retainedCameraFiles(): Set<File> = buildSet {
        for (pane in panes.values) {
            val draft = pane.attachments
            for (attachment in draft.files) attachment.cameraFile?.let { add(it) }
            draft.pendingCamera?.let { add(it) }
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
    val attachments = ChatAttachmentDraft()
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
