package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.jeffarese.rexmobile.chat.normalizeChatFeedAddress
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostStore
import com.jeffarese.rexmobile.ui.onboarding.AddressCheck
import com.jeffarese.rexmobile.ui.onboarding.AddressKeyboard
import com.jeffarese.rexmobile.ui.onboarding.checkAddress
import com.jeffarese.rexmobile.ui.onboarding.scanPairingCode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Composable
fun HostsScreen(model: AppModel, onBack: () -> Unit) {
    val hosts by model.hostStore.hosts.collectOnMain()
    val states by model.hostStates.collectOnMain()
    var editing by remember { mutableStateOf<HostConfig?>(null) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<HostConfig?>(null) }
    var importMessage by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().background(Rex.bg).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Rex.text) }
            Text("Hosts", style = MaterialTheme.typography.titleLarge, color = Rex.text, modifier = Modifier.weight(1f))
            IconButton(onClick = { adding = true }) { Icon(Icons.Outlined.Add, "Add host", tint = Rex.text) }
        }
        LazyColumn(contentPadding = readableListPadding(), modifier = Modifier.navigationBarsPadding()) {
            if (hosts.isEmpty()) {
                item("empty") {
                    Box(Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Rex.surface)) {
                        Text("No hosts yet.", color = Rex.textDim, modifier = Modifier.padding(16.dp))
                    }
                }
            } else {
                itemsIndexed(hosts, key = { _, h -> h.id }) { i, h ->
                    val st = states.firstOrNull { it.first.id == h.id }?.second
                    val first = i == 0
                    val last = i == hosts.lastIndex
                    val shape = RoundedCornerShape(
                        topStart = if (first) 18.dp else 0.dp, topEnd = if (first) 18.dp else 0.dp,
                        bottomStart = if (last) 18.dp else 0.dp, bottomEnd = if (last) 18.dp else 0.dp,
                    )
                    Column(Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()).fillMaxWidth().clip(shape).background(Rex.surface)) {
                        if (!first) HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 36.dp))
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            st?.let { ConnectionDot(it.status) }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f).animateContentSize(Motion.size())) {
                                Text(h.label, color = Rex.text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(h.url.removePrefix("https://"), color = Rex.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                AnimatedVisibility(
                                    visible = st?.error != null && st.status != ConnStatus.ONLINE,
                                    enter = expandVertically(Motion.size()) + fadeIn(Motion.fade()),
                                    exit = shrinkVertically(Motion.size()) + fadeOut(Motion.fade()),
                                ) {
                                    st?.error?.let { HostProblem(it, h.url, color = Rex.error, fontSize = 12.sp) }
                                }
                            }
                            IconButton(onClick = { editing = h }) { Icon(Icons.Outlined.Edit, "Edit", tint = Rex.textDim) }
                            IconButton(onClick = { removing = h }) { Icon(Icons.Outlined.Delete, "Remove", tint = Rex.textDim) }
                        }
                    }
                }
            }
            // Importing asks the hosts already here, so with none there is no one to ask.
            if (hosts.isNotEmpty()) item("import") {
                Row(
                    Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()).padding(top = 12.dp)
                        .fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Rex.surface).clickable(enabled = !importing) {
                            importing = true
                            scope.launch {
                                try {
                                    importMessage = importHosts(model)
                                } finally {
                                    importing = false
                                }
                            }
                        }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedContent(targetState = importing, transitionSpec = { Motion.crossFade() }, label = "import-icon") { busy ->
                        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Rex.accent)
                            else Icon(Icons.Outlined.CloudDownload, null, tint = Rex.accent, modifier = Modifier.size(22.dp))
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        AnimatedContent(targetState = importing, transitionSpec = { Motion.crossFade() }, label = "import-label") { busy ->
                            Text(
                                if (busy) "Asking your servers…" else "Import hosts from your servers",
                                color = if (busy) Rex.textDim else Rex.text, fontWeight = FontWeight.Medium,
                            )
                        }
                        Text("Adds the hosts each connected server lists (rex hosts).", color = Rex.textDim, fontSize = 13.sp)
                    }
                }
            }
            item("footer") {
                Text(
                    "Each host is a Rex server serving over Tailscale (rex server tailscale on). This phone must be on the same " +
                        "tailnet, signed in as the same Tailscale user unless the server allows other members.",
                    color = Rex.textFaint, fontSize = 13.sp,
                    modifier = Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()).padding(start = 4.dp, end = 4.dp, top = 12.dp),
                )
            }
        }
    }

    if (adding || editing != null) {
        HostDialog(model.hostStore, editing, onClose = { adding = false; editing = null })
    }
    removing?.let { h ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${h.label}?") },
            text = { Text("This only removes it from this phone. Nothing changes on the server.") },
            confirmButton = { TextButton(onClick = { model.hostStore.remove(h.id); removing = null }) { Text("Remove", color = Rex.error) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
    importMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { importMessage = null },
            title = { Text("Import hosts") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { importMessage = null }) { Text("OK") } },
        )
    }
}

/**
 * The URL to keep for [address], or why not: it isn't an address, or another of [hosts] than [editing] has it.
 * The store would quietly hand back that host, and the dialog close as if it had added one, so this names it.
 */
internal fun checkHostAddress(address: String, hosts: List<HostConfig>, editing: HostConfig?): AddressCheck {
    val check = checkAddress(address)
    if (check !is AddressCheck.Ok) return check
    val other = hosts.firstOrNull { it.id != editing?.id && it.url.equals(check.url, ignoreCase = true) }
    return if (other != null) AddressCheck.Invalid("Already added as ${other.label}") else check
}

/** Add a host, or edit [host]. */
@Composable
private fun HostDialog(store: HostStore, host: HostConfig?, onClose: () -> Unit) {
    var label by remember(host) { mutableStateOf(host?.label ?: "") }
    var address by remember(host) { mutableStateOf(host?.url?.removePrefix("https://") ?: "") }
    var chatAddress by remember(host) { mutableStateOf(host?.chatFeedUrl?.removePrefix("https://") ?: "") }
    var chatAddressError by remember(host) { mutableStateOf(false) }
    var error by remember(host) { mutableStateOf<String?>(null) }
    var scanProgress by remember(host) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val context = LocalContext.current

    fun save() {
        val url = when (val check = checkHostAddress(address, store.hosts.value, host)) {
            is AddressCheck.Invalid -> {
                error = check.message
                return
            }
            is AddressCheck.Ok -> check.url
        }
        if (host == null) store.add(label.trim(), url)
        else {
            val chatFeedUrl = try {
                normalizeChatFeedAddress(chatAddress)
            } catch (_: IllegalArgumentException) {
                chatAddressError = true
                return
            }
            store.update(host.copy(label = label.trim().ifBlank { host.label }, url = url, chatFeedUrl = chatFeedUrl))
        }
        onClose()
    }

    AlertDialog(
        onDismissRequest = onClose,
        // The dialog has its own window, so it must handle its own IME and system bar insets.
        properties = DialogProperties(decorFitsSystemWindows = false),
        modifier = Modifier.safeDrawingPadding(),
        title = { Text(if (host == null) "Add a host" else "Edit host") },
        text = {
            val focusManager = LocalFocusManager.current
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        focusManager.clearFocus()
                        scope.launch {
                            if (scanProgress != null) return@launch
                            error = null
                            try {
                                scanPairingCode(
                                    context,
                                    onProgress = { scanProgress = it },
                                    onAddress = {
                                        address = it.removePrefix("https://")
                                        error = null
                                    },
                                    onProblem = { error = it },
                                )
                            } finally {
                                scanProgress = null
                            }
                        }
                    },
                    enabled = scanProgress == null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.QrCodeScanner, null, tint = Rex.accent)
                    Spacer(Modifier.width(8.dp))
                    AnimatedContent(targetState = scanProgress != null, transitionSpec = { Motion.crossFade() }, label = "scan-progress") { scanning ->
                        Text(if (scanning) scanProgress.orEmpty() else "Scan pairing code", color = Rex.text)
                    }
                }
                OutlinedTextField(
                    address, { address = it; error = null },
                    label = { Text("Address") }, placeholder = { Text("studio-rex.tail1234.ts.net") }, singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    keyboardOptions = AddressKeyboard,
                    modifier = Modifier.focusRequester(focus),
                )
                if (host != null) OutlinedTextField(
                    chatAddress, { chatAddress = it; chatAddressError = false },
                    label = { Text("Chat feed address") }, placeholder = { Text("studio.tail1234.ts.net:8790") }, singleLine = true,
                    isError = chatAddressError,
                    supportingText = if (chatAddressError) ({ Text("Enter a host and port or an HTTPS URL") }) else null,
                    keyboardOptions = AddressKeyboard,
                )
                OutlinedTextField(
                    label, { label = it },
                    label = { Text("Name") }, placeholder = { Text("Studio") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                )
            }
            // The address first: here, in the dialog's own window, where the field is by the time this runs.
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(onClick = ::save) { Text("Save") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

/** Ask every connected host, all at once, which hosts it knows, and add those this phone doesn't have. */
internal suspend fun importHosts(model: AppModel): String = coroutineScope {
    val conns = model.connections.value
    // A host that isn't online can't answer: asking would only wait out the call's timeout.
    val lists = conns.filter { it.state.value.status == ConnStatus.ONLINE }
        .map { conn -> async { runCatching { conn.remoteHosts() }.getOrNull() } }
        .awaitAll().filterNotNull()
    val added = mutableListOf<String>()
    for (list in lists) {
        for (h in list.hosts) {
            val endpoint = h.endpoints.firstOrNull() ?: continue
            // A host's report gets the checks a typed address does: https://, or http:// only on a tailnet or this network.
            val url = (checkAddress(endpoint) as? AddressCheck.Ok)?.url ?: continue
            if (model.hostStore.hosts.value.any { it.url.equals(url, ignoreCase = true) }) continue
            model.hostStore.add(h.label, url, h.icon)
            added += h.label
        }
    }
    val unreachable = when (val n = conns.size - lists.size) {
        0 -> ""
        1 -> " One host couldn't be reached."
        else -> " $n hosts couldn't be reached."
    }
    when {
        lists.isEmpty() -> "None of your hosts could be reached."
        added.isEmpty() -> "No new hosts found.$unreachable"
        else -> "Added ${added.joinToString(", ")}.$unreachable"
    }
}
