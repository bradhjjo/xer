package com.jeffarese.rexmobile.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddBox
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.model.INVALID_HOST_ADDRESS
import com.jeffarese.rexmobile.model.Liveness
import com.jeffarese.rexmobile.ui.onboarding.classify
import com.jeffarese.rexmobile.ui.onboarding.hint
import com.jeffarese.rexmobile.ui.onboarding.Problem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The longest Reconnect hosts waits for the hosts to be back before it names those that aren't. */
internal const val REFRESH_MS = 6_000L

/**
 * Reconnect hosts checks every host's connection, replacing one that doesn't answer,
 * and waits until all are online again, or [REFRESH_MS] at most. Returns the names of those that aren't.
 */
internal suspend fun refreshHosts(connections: List<HostConnection>, timeoutMs: Long = REFRESH_MS): List<String> {
    val checks = connections.map { c ->
        val answer = CompletableDeferred<Liveness>()
        c.connect()
        c.ensureAlive(force = true) { result, _ -> answer.complete(result) }
        c to answer
    }
    withTimeoutOrNull(timeoutMs) {
        checks.forEach { (c, answer) ->
            // One that didn't answer is being replaced, though it may not have gone offline yet.
            if (answer.await() == Liveness.SILENT) c.state.first { it.status != ConnStatus.ONLINE }
            c.state.first { it.status == ConnStatus.ONLINE }
        }
    }
    return connections.filter { it.state.value.status != ConnStatus.ONLINE }.map { it.config.label }
}

private val machineColors = listOf(
    Color(0xFFFF7A3C), Color(0xFFB87DFF), Color(0xFFE36CDA),
    Color(0xFF8F96FF), Color(0xFFC9A27E), Color(0xFFA9A9B8),
)

internal class MachineColors(index: Int, palette: Palette) {
    private val color = machineColors[index.mod(machineColors.size)]
    val badge = if (palette.dark) color else lerp(color, palette.text, 0.65f)
    val badgeText = palette.bg
    val header = badge.copy(alpha = 0.18f).compositeOver(palette.surface)
    val title = palette.text
    val secondary = Palette.legible(palette.textDim, palette.text, listOf(header, palette.keyActive))
}

/** Flat, opaque segments touch at the item boundaries. Only the fixed ends round the box. */
@Composable
internal fun Modifier.machineSegment(top: Boolean = false, bottom: Boolean = false): Modifier {
    val topCorner = if (top) 16.dp else 0.dp
    val bottomCorner = if (bottom) 16.dp else 0.dp
    val segment = padding(horizontal = 12.dp).fillMaxWidth()
    return (if (top || bottom) segment.clip(RoundedCornerShape(topCorner, topCorner, bottomCorner, bottomCorner)) else segment)
        .background(Rex.surface)
}

/** A host's name with how it is doing. A tap or a long press on it opens its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HostHeader(
    conn: HostConnection, config: HostConfig, state: HostState, stale: Boolean, address: String?, onEditHost: (String) -> Unit,
) {
    var newSession by remember { mutableStateOf(false) }
    val menus = LocalHoldMenus.current
    val key = "host/${conn.id}"
    // A quick reconnect leaves the header as it is, as it does the tabs below: see rememberStaleHosts.
    val online = state.status == ConnStatus.ONLINE || !stale && state.sessions.isNotEmpty()
    val working = if (!online) 0 else state.views.values.sumOf { view ->
        view.windows.orEmpty().count { tab -> tab.blocks.any { b -> state.blocks[b.blockId]?.statuses?.any { it.state == "working" } == true } }
    }
    val colors = remember(config.colorIndex, Rex.palette) { MachineColors(config.colorIndex ?: 0, Rex.palette) }
    val initial = config.label.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString().orEmpty()
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.background(colors.header).behindHoldMenu(key), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp)
                        .background(if (menus.open == key) Rex.keyActive else colors.header)
                        .combinedClickable(
                            role = Role.Button, onClickLabel = "Host menu", onClick = { menus.open = key },
                            onLongClickLabel = "Host menu", onLongClick = { menus.open = key },
                        ).padding(start = 12.dp, top = 3.dp, bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier.widthIn(min = 22.dp).heightIn(min = 22.dp)
                            .background(colors.badge, RoundedCornerShape(7.dp)).padding(horizontal = 3.dp)
                            .clearAndSetSemantics {},
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(initial, color = colors.badgeText, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
                    }
                    if (!online) ConnectionDot(state.status)
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(config.label, color = colors.title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        address?.let { Text(it, color = colors.secondary, fontSize = 12.sp, lineHeight = 16.sp) }
                    }
                    if (online) Text(
                        if (working > 0) "$working working" else "idle",
                        color = colors.secondary, fontSize = 12.sp, lineHeight = 16.sp,
                        modifier = Modifier.widthIn(max = 112.dp),
                    )
                }
                HoldMenu(key, "Host", config.label) {
                    buildList {
                        add(HoldAction("New session", Icons.Outlined.Add) { newSession = true })
                        if (!state.invalidAddress) add(HoldAction("Reconnect", Icons.Outlined.Refresh) { retryHost(conn) })
                        add(HoldAction("Edit host", Icons.Outlined.Edit) { onEditHost(config.id) })
                    }
                }
            }
            IconButton(onClick = { newSession = true }, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.AddBox, "New session", Modifier.size(18.dp), tint = colors.secondary)
            }
        }
        AnimatedContent(
            state.takeIf { stale }, contentKey = { it != null }, transitionSpec = { Motion.crossFade() }, label = "stale host",
        ) { displayed ->
            if (displayed != null) StaleLine(conn, config, displayed, onEditHost)
        }
    }
    if (newSession) NewSessionDialog(conn, onClose = { newSession = false })
}

/** Under an unreachable host's name: that its sessions below are as last seen, and why. */
@Composable
private fun StaleLine(conn: HostConnection, config: HostConfig, state: HostState, onEditHost: (String) -> Unit) {
    Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 2.dp)) {
        AnimatedContent(
            state, contentKey = { Triple(it.status == ConnStatus.IDLE, it.error != null, it.invalidAddress) },
            transitionSpec = { Motion.crossFade() }, label = "stale host detail",
        ) { displayed ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (displayed.status != ConnStatus.IDLE && !displayed.invalidAddress) {
                        CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        when {
                            displayed.invalidAddress -> "Invalid host address"
                            displayed.status == ConnStatus.IDLE -> "Not connected"
                            displayed.error != null -> "Offline · trying again…"
                            else -> "Reconnecting…"
                        },
                        color = Rex.textDim, fontSize = 13.sp,
                    )
                }
                displayed.error?.takeUnless { displayed.invalidAddress }?.let {
                    Text(hint(classify(it), config.url, it), color = Rex.textDim, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                HostRecovery(conn, config.id, displayed, onEditHost)
            }
        }
    }
}

@Composable
internal fun NewSessionDialog(conn: HostConnection, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var label by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    // The dialog stays up until the host answers, so a failure can be tried again with the name still there.
    fun create() {
        if (creating) return
        creating = true
        scope.launch {
            val id = try {
                attempt(context, conn, "start a session") { conn.newSession(label) }
            } finally {
                creating = false
            }
            if (id != null) onClose()
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("New session on ${conn.config.label}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            OutlinedTextField(
                label, { label = it }, label = { Text("Name (optional)") }, singleLine = true, enabled = !creating,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { create() }),
                modifier = Modifier.focusRequester(focus),
            )
            // Here, in the dialog's own window, where the field is by the time this runs.
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = {
            TextButton(onClick = ::create, enabled = !creating) {
                if (creating) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
                    Spacer(Modifier.width(8.dp))
                }
                Text("Create")
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
fun ConnectionDot(status: ConnStatus) {
    when (status) {
        ConnStatus.CONNECTING -> CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
        else -> Box(
            Modifier.size(8.dp).clip(CircleShape).background(
                when (status) {
                    ConnStatus.ONLINE -> Rex.online
                    ConnStatus.OFFLINE -> Rex.offline
                    else -> Rex.textFaint
                },
            ),
        )
    }
}

/** Why a host can't be reached, in terms of what to check, with the connection's own words faint under it. */
@Composable
internal fun HostProblem(error: String, url: String, color: Color = Rex.textDim, fontSize: TextUnit = 14.sp) {
    val problem = classify(error)
    Text(hint(problem, url, error), color = color, fontSize = fontSize)
    // The hint for an error it can't place already quotes it.
    if (problem != Problem.OTHER) {
        Text(error, color = Rex.textFaint, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private enum class HostBody { EMPTY, OFFLINE, ERROR, CONNECTING, IDLE }

private fun hostBodyKind(state: HostState): HostBody = when {
    state.status == ConnStatus.ONLINE -> HostBody.EMPTY
    state.status == ConnStatus.OFFLINE || (state.status == ConnStatus.CONNECTING && state.error != null) ->
        if (state.error == null) HostBody.OFFLINE else HostBody.ERROR
    state.status == ConnStatus.CONNECTING -> HostBody.CONNECTING
    else -> HostBody.IDLE
}

/** In place of the sessions of a host that has none to show. */
@Composable
internal fun HostStatusCard(conn: HostConnection, config: HostConfig, state: HostState, onEditHost: (String) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp),
    ) {
        AnimatedContent(
            state, contentKey = ::hostBodyKind, transitionSpec = { Motion.crossFade() }, label = "host status",
        ) { displayed ->
            Column(Modifier.animateContentSize(Motion.size())) {
                val error = displayed.error
                when {
                    displayed.status == ConnStatus.ONLINE -> Text("No sessions yet. Start one with the + button.", color = Rex.textDim, fontSize = 14.sp)
                    // The host keeps its last error while it tries again, so the card stays put between attempts
                    // instead of flicking to "Connecting…" and back each time.
                    displayed.status == ConnStatus.OFFLINE || (displayed.status == ConnStatus.CONNECTING && error != null) -> {
                        Text("Can't reach this host", color = Rex.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Spacer(Modifier.height(4.dp))
                        when {
                            displayed.invalidAddress -> Text("The saved host address is invalid.", color = Rex.textDim, fontSize = 14.sp)
                            error != null -> HostProblem(error, config.url)
                            else -> Text("Check that Rex is running and your phone can reach this server.", color = Rex.textDim, fontSize = 14.sp)
                        }
                        if (!displayed.invalidAddress) {
                            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = Rex.textFaint)
                                Spacer(Modifier.width(8.dp))
                                Text("Trying again…", color = Rex.textDim, fontSize = 13.sp)
                            }
                        }
                        HostRecovery(conn, config.id, displayed, onEditHost)
                    }
                    displayed.status == ConnStatus.CONNECTING -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
                        Spacer(Modifier.width(8.dp))
                        Text("Connecting…", color = Rex.textDim, fontSize = 14.sp)
                    }
                    else -> {
                        Text("Not connected", color = Rex.textDim, fontSize = 14.sp)
                        HostRecovery(conn, config.id, displayed, onEditHost)
                    }
                }
            }
        }
    }
}

private val HostState.invalidAddress get() = error?.startsWith(INVALID_HOST_ADDRESS) == true

private fun retryHost(conn: HostConnection) {
    conn.connect()
    conn.ensureAlive(force = true)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HostRecovery(conn: HostConnection, hostId: String, state: HostState, onEditHost: (String) -> Unit) {
    FlowRow {
        if (!state.invalidAddress) TextButton(onClick = { retryHost(conn) }) { Text("Retry", color = Rex.accent) }
        TextButton(onClick = { onEditHost(hostId) }) { Text("Edit host", color = Rex.accent) }
    }
}
