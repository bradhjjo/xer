package com.jeffarese.rexmobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostConnection

internal class TerminalChatControls(
    val host: HostConfig,
    val toggle: PaletteCommand?,
    val editFeed: () -> Unit,
    private val hostLabel: String?,
) {
    fun sessionLabel(session: String) = if (hostLabel == null) session else "$hostLabel · $session"
}

/** A feed edit keeps the control connection alive. Observe the saved host directly so the
 * transcript and its images switch together, without waiting for a terminal state change. */
@Composable
internal fun terminalChatControls(
    model: AppModel, conn: HostConnection, pane: PaneChatState?, active: Boolean,
    program: String, isClaude: Boolean, switchChat: () -> Unit,
): TerminalChatControls {
    val hosts by model.hostStore.hosts.collectOnMain()
    val host = hosts.firstOrNull { it.id == conn.id } ?: conn.config
    val label = remember(hosts, host) {
        if (hosts.size > 1) homeHostAddresses(hosts)[host.id] ?: host.label else null
    }
    var editing by remember(conn, pane, active) { mutableStateOf(false) }
    val edit: () -> Unit = { if (active) editing = true }
    if (editing && pane != null && active) {
        EditHostDialog(model, host.id, chatSetup = true, onChatSaved = { saved ->
            if (model.connection(saved.id) === conn) {
                if (pane.shown && saved.chatFeedUrl.isNullOrBlank()) switchChat()
                else if (!pane.shown && chatUnavailable(pane, saved, program, isClaude) == null) switchChat()
            }
        }) { editing = false }
    }
    val toggle = pane?.let {
        if (!pane.shown && host.chatFeedUrl.isNullOrBlank() && canOfferChat(program, isClaude)) {
            PaletteCommand("chat-view", "Set up chat", keywords = listOf("chat view", "feed", "address"), run = edit)
        } else {
            chatViewCommand(pane.shown, chatUnavailable(pane, host, program, isClaude), switchChat)
        }
    }
    return TerminalChatControls(host, toggle, edit, label)
}
