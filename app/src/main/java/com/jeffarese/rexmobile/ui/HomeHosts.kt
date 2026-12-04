package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.model.INVALID_HOST_ADDRESS
import com.jeffarese.rexmobile.model.Liveness
import com.jeffarese.rexmobile.ui.onboarding.Problem
import com.jeffarese.rexmobile.ui.onboarding.classify
import com.jeffarese.rexmobile.ui.onboarding.hint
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

@Composable
internal fun HostHeader(conn: HostConnection, state: HostState, stale: Boolean) {
    var menu by remember { mutableStateOf(false) }
    var newSession by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.DesktopWindows, null, tint = Rex.textDim, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                conn.config.label, style = MaterialTheme.typography.titleMedium, color = Rex.text,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreHoriz, "Host menu", tint = Rex.textDim) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("New session") }, onClick = { menu = false; newSession = true })
                    DropdownMenuItem(text = { Text("Reconnect") }, onClick = { menu = false; conn.connect(); conn.ensureAlive(force = true) })
                }
            }
        }
        AnimatedContent(
            state.takeIf { stale }, contentKey = { it != null }, transitionSpec = { Motion.crossFade() }, label = "stale host",
        ) { displayed ->
            if (displayed != null) StaleLine(conn, displayed)
        }
    }
    if (newSession) NewSessionDialog(conn, onClose = { newSession = false })
}

/** Under an unreachable host's name: that its sessions below are as last seen, and why. */
@Composable
private fun StaleLine(conn: HostConnection, state: HostState) {
    Column(Modifier.padding(start = 34.dp, end = 12.dp, bottom = 2.dp)) {
        AnimatedContent(
            state, contentKey = { Pair(it.status == ConnStatus.IDLE, it.error != null) },
            transitionSpec = { Motion.crossFade() }, label = "stale host detail",
        ) { displayed ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (displayed.status != ConnStatus.IDLE) {
                        CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        when {
                            displayed.status == ConnStatus.IDLE -> "Not connected"
                            displayed.error != null -> "Offline · trying again…"
                            else -> "Reconnecting…"
                        },
                        color = Rex.textDim, fontSize = 13.sp, maxLines = 1,
                    )
                }
                displayed.error?.let {
                    Text(hint(classify(it), conn.config.url, it), color = Rex.textFaint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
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
internal fun HostStatusCard(conn: HostConnection, state: HostState) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth()
            .clip(RoundedCornerShape(16.dp)).background(Rex.surface).padding(16.dp),
    ) {
        AnimatedContent(
            state, contentKey = ::hostBodyKind, transitionSpec = { Motion.crossFade() }, label = "host status",
        ) { displayed ->
            Column(Modifier.animateContentSize(Motion.size())) {
                val error = displayed.error
                when {
                    displayed.status == ConnStatus.ONLINE -> Text("No sessions yet. Start one from the ⋯ menu.", color = Rex.textDim, fontSize = 14.sp)
                    // The host keeps its last error while it tries again, so the card stays put between attempts
                    // instead of flicking to "Connecting…" and back each time.
                    displayed.status == ConnStatus.OFFLINE || (displayed.status == ConnStatus.CONNECTING && error != null) -> {
                        Text("Can't reach this host", color = Rex.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Spacer(Modifier.height(4.dp))
                        if (error != null) HostProblem(error, conn.config.url)
                        else Text("Is Tailscale on, and Rex running there?", color = Rex.textDim, fontSize = 14.sp)
                        // An address that can't be opened isn't tried again, and a retry would fail the same way.
                        if (error?.startsWith(INVALID_HOST_ADDRESS) != true) {
                            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = Rex.textFaint)
                                Spacer(Modifier.width(8.dp))
                                Text("Trying again…", color = Rex.textFaint, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                TextButton(onClick = { conn.connect(); conn.ensureAlive(force = true) }) { Text("Retry", color = Rex.accent) }
                            }
                        }
                    }
                    displayed.status == ConnStatus.CONNECTING -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
                        Spacer(Modifier.width(8.dp))
                        Text("Connecting…", color = Rex.textDim, fontSize = 14.sp)
                    }
                    else -> Text("Not connected", color = Rex.textDim, fontSize = 14.sp)
                }
            }
        }
    }
}
