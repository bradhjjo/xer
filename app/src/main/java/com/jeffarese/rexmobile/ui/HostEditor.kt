package com.jeffarese.rexmobile.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jeffarese.rexmobile.chat.normalizeChatFeedAddress
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostStore
import com.jeffarese.rexmobile.model.NetworkWatch
import com.jeffarese.rexmobile.model.duplicateHost
import com.jeffarese.rexmobile.ui.onboarding.AddHostStep
import com.jeffarese.rexmobile.ui.onboarding.AddressCheck
import com.jeffarese.rexmobile.ui.onboarding.AddressKeyboard
import com.jeffarese.rexmobile.ui.onboarding.Probe
import com.jeffarese.rexmobile.ui.onboarding.TAILSCALE_PACKAGE
import com.jeffarese.rexmobile.ui.onboarding.TAILSCALE_PLAY
import com.jeffarese.rexmobile.ui.onboarding.Tailscale
import com.jeffarese.rexmobile.ui.onboarding.checkAddress
import com.jeffarese.rexmobile.ui.onboarding.scanPairingCode
import com.jeffarese.rexmobile.ui.onboarding.tailscaleState
import com.jeffarese.rexmobile.ui.onboarding.testConnection
import kotlinx.coroutines.launch

private const val CHAT_FEED_GUIDE = "https://github.com/bradhjjo/xer/blob/main/desktop/chatfeed/README.md"
internal typealias PairingScanner = suspend (Context, (String) -> Unit, (String) -> Unit, (String) -> Unit) -> Unit

internal fun checkHostAddress(address: String, hosts: List<HostConfig>, editing: HostConfig?): AddressCheck {
    val check = checkAddress(address)
    if (check !is AddressCheck.Ok) return check
    return duplicateHost(check.url, hosts, editing?.id)?.let { AddressCheck.Invalid("Already added as ${it.label}") } ?: check
}

@Composable
internal fun EditHostDialog(
    model: AppModel, hostId: String, chatSetup: Boolean = false,
    onChatSaved: (HostConfig) -> Unit = {}, onClose: () -> Unit,
) {
    val hosts by model.hostStore.hosts.collectOnMain()
    key(hostId) {
        val host = hosts.firstOrNull { it.id == hostId }
        if (host != null) HostEditorDialog(model, host, onChatSaved.takeIf { chatSetup }, onClose)
        else LaunchedEffect(Unit) { onClose() }
    }
}

@Composable
internal fun AddHostDialog(model: AppModel, onClose: () -> Unit) {
    HostEditorDialog(model, null, null, onClose)
}

@Composable
private fun HostEditorDialog(model: AppModel, host: HostConfig?, onChatSaved: ((HostConfig) -> Unit)?, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(
            modifier = Modifier.safeDrawingPadding().imePadding().padding(12.dp).widthIn(max = 480.dp).fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = Rex.surface,
        ) {
            if (host != null && onChatSaved != null) ChatOnlyEditor(model.hostStore, host, onChatSaved, onClose)
            else HostEditor(model, host = host, onSaved = onClose, onCancel = onClose)
        }
    }
}

/** The same form and save rules are used in first run and Settings. */
@Composable
internal fun HostEditor(
    model: AppModel,
    host: HostConfig? = null,
    initialAddress: String = "",
    onboarding: Boolean = false,
    scanner: PairingScanner = ::scanPairingCode,
    onCommitted: () -> Unit = {},
    onSaved: () -> Unit,
    onCancel: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val store = model.hostStore
    val step = remember(model, context) { AddHostStep(store, { tailscaleState(context) }) { testConnection(model.http, it) } }
    // Untouched edit fields can follow the store, even if the connection finds a different port meanwhile.
    var addressDraft by rememberSaveable { mutableStateOf<String?>(null) }
    var labelDraft by rememberSaveable { mutableStateOf<String?>(null) }
    var chatDraft by rememberSaveable { mutableStateOf<String?>(null) }
    var chatExpanded by rememberSaveable { mutableStateOf(host?.chatFeedUrl != null) }
    var approvedAddress by rememberSaveable { mutableStateOf<String?>(null) }
    var approvedFeed by rememberSaveable { mutableStateOf<String?>(null) }
    var reviewFeed by remember { mutableStateOf(false) }
    var chatError by remember { mutableStateOf(false) }
    var probe by remember { mutableStateOf<Probe>(Probe.Idle) }
    var canSaveOffline by remember { mutableStateOf(false) }
    var scanProgress by remember { mutableStateOf<String?>(null) }
    var connected by rememberSaveable { mutableStateOf<String?>(null) }
    var connectedDetails by rememberSaveable { mutableStateOf<String?>(null) }
    val busy = scanProgress != null || probe == Probe.Testing
    val editable = !busy && connected == null
    val address = addressDraft ?: host?.url?.removePrefix("https://") ?: initialAddress.removePrefix("https://")
    val label = labelDraft ?: host?.label.orEmpty()
    val chatAddress = chatDraft ?: host?.chatFeedUrl.orEmpty()
    val suggested = (checkAddress(address) as? AddressCheck.Ok)?.url?.let(HostStore::hostLabelFrom)

    fun changed(endpoint: Boolean = false) {
        if (endpoint) canSaveOffline = false
        if (endpoint || probe is Probe.Invalid) probe = Probe.Idle
        reviewFeed = false
    }

    fun save(offline: Boolean = false) {
        if (scanProgress != null || probe == Probe.Testing || connected != null) return
        focus.clearFocus()
        val current = store.hosts.value.firstOrNull { it.id == host?.id }
        if (host != null && current == null) return
        val url = when (val check = checkHostAddress(addressDraft ?: current?.url ?: address, store.hosts.value, current)) {
            is AddressCheck.Ok -> check.url
            is AddressCheck.Invalid -> { probe = Probe.Invalid(check.message); return }
        }
        val feed = if (chatExpanded && chatDraft != null) {
            try { normalizeChatFeedAddress(chatAddress) }
            catch (_: IllegalArgumentException) {
                chatError = true
                probe = Probe.Invalid("Check the chat feed address before saving.")
                return
            }
        } else current?.chatFeedUrl
        val addressChanged = current != null && !current.url.equals(url, ignoreCase = true)
        val existingFeed = current?.chatFeedUrl
        if (addressChanged && existingFeed != null && feed == existingFeed &&
            (approvedAddress != url || approvedFeed != feed)) {
            chatExpanded = true
            reviewFeed = true
            probe = Probe.Invalid("Review the existing chat feed before moving this host.")
            return
        }
        val name = labelDraft?.trim()?.ifBlank { current?.label.orEmpty() } ?: current?.label.orEmpty()

        fun commit(keptUrl: String): HostConfig? {
            val latest = store.hosts.value.firstOrNull { it.id == current?.id }
            if (current != latest) {
                probe = Probe.Invalid("This host changed while you were connecting. Review it and try again.")
                return null
            }
            return try {
                if (latest == null) store.add(name, keptUrl, chatFeedUrl = feed)
                else {
                    val other = duplicateHost(keptUrl, store.hosts.value, latest.id)
                    require(other == null) { "Already added as ${other?.label}" }
                    latest.copy(label = name, url = keptUrl, chatFeedUrl = feed).also(store::update)
                }
            } catch (e: IllegalArgumentException) {
                probe = Probe.Invalid(e.message ?: "Couldn't save this host.")
                null
            }
        }

        if (offline || current != null && !addressChanged) {
            if (commit(url) != null) onSaved()
            return
        }
        canSaveOffline = false
        probe = Probe.Testing
        scope.launch {
            val result = if (current == null) step.connect(url, name, feed) else step.verify(url)
            when (result) {
                is Probe.Connected -> (if (current == null) result.host else commit(result.host.url))?.let { saved ->
                    if (onboarding) {
                        onCommitted()
                        connected = saved.label
                        val sessions = when (result.sessions) {
                            0 -> "no sessions yet"
                            1 -> "1 session"
                            else -> "${result.sessions} sessions"
                        }
                        connectedDetails = listOfNotNull(result.version?.let { "Rex $it" }, sessions).joinToString(" · ")
                        probe = Probe.Idle
                    } else onSaved()
                }
                else -> {
                    probe = result
                    canSaveOffline = result is Probe.Failed || result is Probe.NeedsTailscale
                }
            }
        }
    }

    (probe as? Probe.NeedsTailscale)?.let { waiting ->
        fun retryIfOn() {
            if (probe == waiting && tailscaleState(context) == Tailscale.ON) save()
        }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { retryIfOn() }
        DisposableEffect(waiting) {
            val watch = NetworkWatch(context) { retryIfOn() }
            watch.start()
            onDispose { watch.stop() }
        }
    }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            when {
                connected != null -> "Connected to $connected"
                host != null -> "Edit host"
                else -> "Add a host"
            },
            style = MaterialTheme.typography.headlineSmall, color = Rex.text,
        )
        if (connected != null) {
            connectedDetails?.let { Text(it, color = Rex.textDim) }
            EditorAction(if (model.settings.watchInBackground.value) "Open xer" else "Next", onClick = onSaved)
        } else {
            Text("Use the address in Rex’s Server settings or scan the QR from rex server tailscale pair.", color = Rex.textDim)
            OutlinedButton(
                onClick = {
                    focus.clearFocus()
                    scanProgress = "Checking scanner…"
                    scope.launch {
                        try {
                            scanner(context, { scanProgress = it }, {
                                addressDraft = it.removePrefix("https://")
                                changed(endpoint = true)
                            }, { probe = Probe.Invalid(it) })
                        } finally { scanProgress = null }
                    }
                },
                enabled = editable,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.QrCodeScanner, null, tint = Rex.accent)
                Spacer(Modifier.width(8.dp))
                Text(scanProgress ?: "Scan pairing code", color = Rex.text)
            }
            OutlinedTextField(
                address, { addressDraft = it; changed(endpoint = true) },
                label = { Text("Address") }, placeholder = { Text("studio-rex.tail1234.ts.net") },
                supportingText = { Text("If Rex uses HTTP on your local network, include http:// and the port.") },
                singleLine = true, enabled = editable,
                keyboardOptions = AddressKeyboard.copy(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) }),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                label, { labelDraft = it; changed() },
                label = { Text("Name (optional)") }, placeholder = { Text(suggested ?: "Studio") },
                singleLine = true, enabled = editable,
                keyboardOptions = KeyboardOptions(imeAction = if (chatExpanded) ImeAction.Next else ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onNext = { focus.moveFocus(FocusDirection.Next) }, onDone = { save() },
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            if (chatExpanded) {
                Column(
                    Modifier.fillMaxWidth().background(Rex.surfaceHigh, RoundedCornerShape(16.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Chat feed · Optional", color = Rex.text, fontWeight = FontWeight.Medium)
                    ChatFields(
                        chatAddress, { chatDraft = it; chatError = false; changed() },
                        enabled = editable, error = chatError, onDone = { save() },
                    )
                    if (reviewFeed) {
                        Text("The Rex address changed. Keep the current chat feed only if it still belongs to this host.", color = Rex.textDim)
                        TextButton(onClick = {
                            approvedAddress = (checkAddress(address) as? AddressCheck.Ok)?.url
                            approvedFeed = host?.chatFeedUrl
                            changed()
                        }) { Text("Keep current chat feed", color = Rex.accent) }
                        TextButton(onClick = { chatDraft = ""; chatError = false; changed() }) {
                            Text("Remove chat feed", color = Rex.accent)
                        }
                    }
                    TextButton(enabled = editable, onClick = {
                        chatExpanded = false
                        chatError = false
                        changed()
                    }) { Text("Hide chat feed settings", color = Rex.accent) }
                }
            } else {
                OutlinedButton(enabled = editable, onClick = { chatExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (host?.chatFeedUrl == null) "Add a chat feed (optional)" else "Show chat feed settings", color = Rex.accent)
                }
                if (chatDraft != null) Text("Hidden chat feed changes won’t be saved.", color = Rex.textDim)
            }
            ConnectionFeedback(probe)
            EditorAction(
                when {
                    probe == Probe.Testing -> "Connecting…"
                    canSaveOffline -> "Retry"
                    onboarding -> "Connect"
                    else -> "Save"
                },
                enabled = editable,
                onClick = { save() },
            )
            if (canSaveOffline) {
                OutlinedButton(onClick = { save(offline = true) }, enabled = editable, modifier = Modifier.fillMaxWidth()) {
                    Text("Save offline", color = Rex.text)
                }
            }
            onCancel?.let { TextButton(onClick = it, modifier = Modifier.fillMaxWidth()) { Text("Cancel", color = Rex.textDim) } }
        }
    }
}

/** Terminal changes only the feed on its current host, without probing or moving its control connection. */
@Composable
private fun ChatOnlyEditor(store: HostStore, host: HostConfig, onSaved: (HostConfig) -> Unit, onClose: () -> Unit) {
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    fun save() {
        val latest = store.hosts.value.firstOrNull { it.id == host.id } ?: return
        val feed = try { normalizeChatFeedAddress(draft ?: latest.chatFeedUrl.orEmpty()) }
        catch (_: IllegalArgumentException) { error = true; return }
        focus.clearFocus()
        val saved = latest.copy(chatFeedUrl = feed)
        store.update(saved)
        onSaved(saved)
        onClose()
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (host.chatFeedUrl == null) "Set up chat" else "Edit chat feed", style = MaterialTheme.typography.headlineSmall, color = Rex.text)
        Text(host.label, color = Rex.text, fontWeight = FontWeight.Medium)
        Text(host.url, color = Rex.textDim)
        ChatFields(draft ?: host.chatFeedUrl.orEmpty(), { draft = it; error = false }, true, error, ::save)
        EditorAction("Save", onClick = ::save)
        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Cancel", color = Rex.textDim) }
    }
}

@Composable
private fun ChatFields(value: String, onChange: (String) -> Unit, enabled: Boolean, error: Boolean, onDone: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    Text("Chat needs a separate feed running on your desktop. Copy its base URL here. Leave it blank to use terminals only.", color = Rex.textDim)
    TextButton(onClick = { runCatching { uriHandler.openUri(CHAT_FEED_GUIDE) } }) {
        Text("Chat feed installation guide", color = Rex.accent)
    }
    OutlinedTextField(
        value, onChange,
        label = { Text("Chat feed address") }, placeholder = { Text("studio.tail1234.ts.net:8790") },
        enabled = enabled, singleLine = true, isError = error,
        supportingText = if (error) ({ Text("Use a base URL without credentials or a query. Use HTTPS outside your local network or tailnet.") }) else null,
        keyboardOptions = AddressKeyboard.copy(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun EditorAction(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(containerColor = Rex.accent),
    ) { Text(text) }
}

@Composable
private fun ConnectionFeedback(probe: Probe) {
    if (probe == Probe.Idle || probe is Probe.Connected) return
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().background(Rex.surfaceHigh, RoundedCornerShape(16.dp)).padding(14.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when (probe) {
            Probe.Testing -> Text("Checking the Rex connection…", color = Rex.textDim)
            is Probe.Invalid -> Text(probe.message, color = Rex.error)
            is Probe.Failed -> {
                Text("Couldn't connect", color = Rex.text, fontWeight = FontWeight.Medium)
                Text(probe.hint, color = Rex.textDim)
                Text("Save offline to keep this host and connect later.", color = Rex.textDim)
            }
            is Probe.NeedsTailscale -> {
                val missing = probe.state == Tailscale.MISSING
                Text("This address uses Tailscale", color = Rex.text, fontWeight = FontWeight.Medium)
                Text(
                    when (probe.state) {
                        Tailscale.MISSING -> "Install Tailscale and sign in to the server’s tailnet."
                        Tailscale.EXCLUDED -> "In Tailscale’s split tunneling settings, allow xer to use Tailscale."
                        else -> "Turn on Tailscale and check that you’re on the server’s tailnet."
                    },
                    color = Rex.textDim,
                )
                TextButton(onClick = {
                    runCatching {
                        val intent = if (missing) Intent(Intent.ACTION_VIEW, Uri.parse(TAILSCALE_PLAY))
                        else context.packageManager.getLaunchIntentForPackage(TAILSCALE_PACKAGE)
                        if (intent != null) context.startActivity(intent)
                    }
                }) { Text(if (missing) "Get Tailscale" else "Open Tailscale", color = Rex.accent) }
            }
            Probe.Idle, is Probe.Connected -> Unit
        }
    }
}
