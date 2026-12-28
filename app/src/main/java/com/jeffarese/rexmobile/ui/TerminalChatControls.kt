package com.jeffarese.rexmobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.jeffarese.rexmobile.chat.ChatAvailability
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostConnection

internal class TerminalChatControls(
    val host: HostConfig,
    val toggle: PaletteCommand?,
    val feedEnabled: Boolean,
    val supportKey: String?,
    /** Null where the chat feed can't run. */
    val setupChat: (() -> Unit)?,
    private val hostLabel: String?,
) {
    fun sessionLabel(session: String) = if (hostLabel == null) session else "$hostLabel · $session"
}

@Composable
internal fun terminalChatControls(
    model: AppModel, conn: HostConnection, sid: String, pane: PaneChatState?, active: Boolean,
    program: String, isClaude: Boolean, switchChat: () -> Unit,
): TerminalChatControls {
    val hosts by model.hostStore.hosts.collectOnMain()
    val host = hosts.firstOrNull { it.id == conn.id } ?: conn.config
    val label = remember(hosts, host) {
        if (hosts.size > 1) homeHostAddresses(hosts)[host.id] ?: host.label else null
    }
    val routes = model.chatRoutes(host)
    val result = routes?.resolution?.collectOnMain()?.value
    val probed = result?.availability ?: ChatAvailability.Checking
    val supportKey = result?.route?.supportKey(host)
    val availability = if (probed == ChatAvailability.Checking && host.chatFeedUrl != null) ChatAvailability.Ready else probed
    val eligible = pane != null && active && (pane.shown || canOfferChat(program, isClaude))
    val connStatus = conn.state.collectOnMain().value.status
    LaunchedEffect(routes, host, connStatus, eligible) {
        if (eligible && connStatus == ConnStatus.ONLINE) routes?.resolve(host, force = true)
    }
    val status = if (connStatus == ConnStatus.OFFLINE && host.chatFeedUrl == null) ChatAvailability.Offline else availability

    var settingUp by remember(conn, pane, active) { mutableStateOf(false) }
    val setup: () -> Unit = { if (eligible) settingUp = true }
    if (eligible && pane.shown && status == ChatAvailability.NotInstalled && !host.chatUnsupported) {
        LaunchedEffect(conn, pane) {
            if (!conn.chatSetupOffered) {
                conn.chatSetupOffered = true
                settingUp = true
            }
        }
    }
    if (settingUp && routes != null && eligible) {
        ChatSetupSheet(
            hostLabel = host.label,
            check = { routes.resolve(host, force = true).availability },
            install = { conn.installChatFeed(sid, CHAT_INSTALL_SCRIPT) },
            exited = { conn.state.value.blocks[it]?.exited == true },
            unsupported = { conn.exitCode(sid, it) == CHAT_UNSUPPORTED_EXIT },
            onReady = {
                settingUp = false
                conn.closeChatInstall()
                if (!pane.shown) switchChat()
            },
            onUnsupported = {
                conn.closeChatInstall()
                model.hostStore.hosts.value.firstOrNull { it.id == host.id && it.url == host.url }
                    ?.let { model.hostStore.update(it.copy(chatUnsupportedUrl = it.url)) }
            },
            onDismiss = { settingUp = false },
        )
    }
    val toggle = pane?.let {
        when {
            pane.shown -> chatViewCommand(true, null, switchChat)
            !canOfferChat(program, isClaude) -> chatViewCommand(false, "No supported agent detected", switchChat)
            status == ChatAvailability.NotInstalled && host.chatUnsupported -> chatViewCommand(false, CHAT_LINUX_ONLY, switchChat)
            status == ChatAvailability.NotInstalled ->
                PaletteCommand("chat-view", "Set up chat", keywords = listOf("chat", "install"), run = setup)
            else -> chatViewCommand(
                false, chatAvailabilityMessage(status) ?: chatUnavailable(pane, host, program, isClaude, supportKey), switchChat,
            )
        }
    }
    return TerminalChatControls(host, toggle, availability == ChatAvailability.Ready || pane?.shown == true, supportKey, setup.takeUnless { host.chatUnsupported }, label)
}

internal fun chatAvailabilityMessage(status: ChatAvailability): String? = when (status) {
    ChatAvailability.Checking -> "Checking chat…"
    ChatAvailability.NotInstalled -> "Chat isn’t installed on this host."
    ChatAvailability.UpdateRex -> "Update Rex on this host to use chat."
    ChatAvailability.Offline -> "Host offline"
    ChatAvailability.NoSession -> "Open a Rex session to use chat."
    ChatAvailability.Ready -> null
}
