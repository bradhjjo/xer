package com.jeffarese.rexmobile.ui

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.DeferredTargetAnimation
import androidx.compose.animation.core.ExperimentalAnimatableApi
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.model.INVALID_HOST_ADDRESS
import com.jeffarese.rexmobile.model.Liveness
import com.jeffarese.rexmobile.model.PanePrompt
import com.jeffarese.rexmobile.model.PanePrompts
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.rex.RexCallException
import com.jeffarese.rexmobile.rex.SessionSummary
import com.jeffarese.rexmobile.rex.WindowView
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.ui.onboarding.Problem
import com.jeffarese.rexmobile.ui.onboarding.classify
import com.jeffarese.rexmobile.ui.onboarding.hint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

/** Where to go when a row is tapped. */
data class Target(val hostId: String, val sessionId: String, val windowId: String, val blockId: String?)

/** How long a host with sessions may be away before Home shows them as out of date. */
private const val STALE_AFTER_MS = 1000L

/** The longest Reconnect hosts waits for the hosts to be back before it names those that aren't. */
internal const val REFRESH_MS = 6_000L

/** How wide Home's content grows: on a tablet, an unfolded phone or in landscape, a column in the middle. */
private val MAX_CONTENT_WIDTH = 640.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(model: AppModel, onOpen: (Target) -> Unit, onHosts: () -> Unit, onSettings: () -> Unit = onHosts) {
    // Current from the first frame, so a restored scroll position isn't lost to an empty list.
    val hosts by model.hostStates.collectOnMain()
    // A preference, not just screen state: it stays as the user left it across launches.
    var watchOnly by remember { mutableStateOf(model.prefs.getBoolean("watch_only", false)) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    // Set when the user opens search, so the keyboard comes up then, not when Home comes back with it open.
    var focusSearch by remember { mutableStateOf(false) }
    var collapsed by rememberSaveable { mutableStateOf(setOf<String>()) }
    var paletteShown by remember { mutableStateOf(false) }
    var palettePull by remember { mutableStateOf(0f) }
    // Sessions a new tab is being opened in, so a second tap on "+" doesn't open another.
    var addingTab by remember { mutableStateOf(setOf<String>()) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val context = LocalContext.current
    var updateSheet by remember { mutableStateOf(false) }
    val rootFeedback = LocalManagementFeedback.current
    val feedback = rootFeedback ?: remember(scope) { ManagementFeedback(scope) }
    val snackbar = feedback.snackbar
    var sessionToRename by remember { mutableStateOf<SessionManagementTarget?>(null) }
    var sessionToClose by remember { mutableStateOf<SessionManagementTarget?>(null) }

    fun requestRenameSession(target: SessionManagementTarget) { sessionToRename = target }
    fun requestCloseSession(target: SessionManagementTarget) { sessionToClose = target }
    // The board's cards on screen: the alerts they move for need no banner over them. A card scrolled away still gets one.
    LaunchedEffect(list) {
        snapshotFlow {
            list.layoutInfo.visibleItemsInfo.mapNotNullTo(HashSet()) { (it.key as? String)?.removePrefix("agent-")?.takeIf { k -> k != it.key } }
        }.collect { model.cardsOnScreen = it }
    }
    DisposableEffect(Unit) { onDispose { model.cardsOnScreen = emptySet() } }
    // Claude's prompts on the Needs you cards, read while Home shows them, and the answers under way.
    val prompts = remember { BoardPrompts() }
    val haptics = rememberViewHaptics()

    fun newTab(conn: HostConnection, sessionId: String) {
        val key = "${conn.id}/$sessionId"
        if (key in addingTab) return
        addingTab = addingTab + key
        scope.launch {
            val wid = try {
                attempt(context, conn, "open a tab") { conn.newWindow(sessionId) }
            } finally {
                addingTab = addingTab - key
            }
            if (wid != null) onOpen(Target(conn.id, sessionId, wid, null))
        }
    }

    fun setWatchOnly(on: Boolean) {
        watchOnly = on
        model.prefs.edit().putBoolean("watch_only", on).apply()
    }

    /**
     * Answer [e]'s Claude with [option] of [prompt], then say in the snackbar how that went, as its notification
     * would. The answer goes on if Home doesn't: only what Home says of it goes with Home.
     */
    fun answer(e: BoardEntry, prompt: PanePrompt, option: PromptOption) {
        if (e.key in prompts.answering) return
        prompts.answering[e.key] = option
        haptics.confirm()
        scope.launch {
            val result = try {
                model.scope.async {
                    model.connection(prompt.hostId)?.let { model.prompts.answer(it, prompt, option) } ?: PanePrompts.Answer.UNREACHABLE
                }.await()
            } finally {
                prompts.answering.remove(e.key)
            }
            prompts.answered(e, result)
            val message = when (result) {
                PanePrompts.Answer.ANSWERED -> "Answered: ${option.label}"
                PanePrompts.Answer.UNCONFIRMED -> "Sent ${option.label}, but Claude didn't seem to take it"
                PanePrompts.Answer.CHANGED -> "Not answered: the screen has changed since"
                PanePrompts.Answer.UNREACHABLE -> "Not answered: couldn't reach ${e.hostLabel}"
                // The answer under way says how it went.
                PanePrompts.Answer.BUSY -> return@launch
            }
            // Taken, the card leaves once Claude goes on; otherwise the pane is the place to see why.
            val open = if (result == PanePrompts.Answer.ANSWERED) null else "Open"
            snackbar.currentSnackbarData?.dismiss()
            val opened = snackbar.showSnackbar(
                message, actionLabel = open, duration = if (open == null) SnackbarDuration.Short else SnackbarDuration.Long,
            ) == SnackbarResult.ActionPerformed
            if (opened) onOpen(Target(e.hostId, e.sessionId, e.window.windowId, e.blockId))
        }
    }

    // Back closes search before it leaves the app.
    BackHandler(enabled = searching) {
        searching = false
        query = ""
    }

    val stale = rememberStaleHosts(hosts)
    // What an unreachable host last said may no longer be true, so it isn't counted or offered as waiting.
    val live = hosts.filter { it.first.id !in stale }
    val board = remember(live) { agentBoard(live.map { (c, st) -> c.config to st }) }
    // A search hides the board, and with it the answers.
    if (query.isBlank()) {
        prompts.ReadScreens(model, board, online = hosts.filter { it.second.status == ConnStatus.ONLINE }.map { it.first.id }.toSet())
    }
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    val filtering = watchOnly || query.isNotBlank()
    // Build the lazy list from this snapshot, not the host flow, which may change before items compose.
    val shown = remember(hosts, query, watchOnly) {
        hosts.map { (conn, state) ->
            ShownHost(conn, state, state.sessions.map { s ->
                s to state.views[s.sessionId]?.windows.orEmpty().filter { w ->
                    matches(w, state.blocks, query) &&
                        (!watchOnly || w.blocks.any { state.blocks[it.blockId]?.statuses?.isNotEmpty() == true })
                }
            })
        }
    }
    val nothingShown = filtering && (board.isEmpty() || query.isNotBlank()) && shown.any { it.state.sessions.isNotEmpty() } &&
        shown.all { h -> h.sessions.all { it.second.isEmpty() } }

    BoxWithConstraints(Modifier.fillMaxSize().background(Rex.bg)) {
        // Wider than a phone, the list keeps a phone's measure in the middle, and scrolls from anywhere across.
        val side = ((maxWidth - MAX_CONTENT_WIDTH) / 2).coerceAtLeast(0.dp)
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().pullForPalette(
                    canStart = { !list.canScrollBackward },
                    onProgress = { palettePull = it },
                    onOpen = { paletteShown = true },
                ),
                // The end clears the bottom bar, and the keyboard when search has it up.
                contentPadding = PaddingValues(
                    start = side, end = side,
                    bottom = WindowInsets.navigationBars.union(WindowInsets.ime).asPaddingValues().calculateBottomPadding() + 88.dp,
                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp,
                ),
            ) {
                item("update") { UpdateCard(model.updater, onOpen = { updateSheet = true }) }
                item("search") {
                    HomeRowVisibility(searching) {
                        SearchField(query, autoFocus = focusSearch && searching, onFocused = { focusSearch = false }) {
                            if (searching) query = it
                        }
                    }
                }
                // Prompts that need a person come first; their tabs are still in their sessions.
                if (board.isNotEmpty() && query.isBlank()) {
                    val multiHost = live.size > 1
                    item("board-needs-you") { BoardHeader(board.size, Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade())) }
                    itemsIndexed(board, key = { _, e -> "agent-${e.key}" }) { i, e ->
                        AgentCard(
                            e, multiHost, now, first = i == 0, last = i == board.lastIndex, onOpen,
                            prompt = prompts.promptOf(e), answering = prompts.answering[e.key],
                            onAnswer = { p, o -> answer(e, p, o) }, modifier = Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()),
                        )
                    }
                    item("board-end") { Spacer(Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()).height(6.dp)) }
                }
                item("empty") { HomeRowVisibility(shown.isEmpty()) { EmptyState(onHosts) } }
                item("no-match") {
                    HomeRowVisibility(nothingShown) { NothingShown(query, watchOnly, onShowAll = { setWatchOnly(false) }) }
                }
                shown.forEach { (conn, state, sessions) ->
                    val isStale = conn.id in stale
                    item("host-${conn.id}") { Box(Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade())) { HostHeader(conn, state, isStale) } }
                    if (state.sessions.isEmpty()) {
                        item("host-status-${conn.id}") { Box(Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade())) { HostStatusCard(conn, state) } }
                    }
                    sessions.forEach session@{ (s, windows) ->
                        if (filtering && windows.isEmpty()) return@session
                        val view = state.views[s.sessionId]
                        val key = "${conn.id}/${s.sessionId}"
                        val isCollapsed = key in collapsed && query.isBlank()
                        item("session-$key") {
                            val managementTarget = SessionManagementTarget(conn, s.sessionId, view?.label ?: s.label)
                            SessionHeader(
                                label = managementTarget.label,
                                collapsed = isCollapsed,
                                adding = key in addingTab,
                                onToggle = { collapsed = if (key in collapsed) collapsed - key else collapsed + key },
                                canToggle = query.isBlank(),
                                onAdd = { newTab(conn, s.sessionId) },
                                onRename = { requestRenameSession(managementTarget) },
                                onClose = { requestCloseSession(managementTarget) },
                                modifier = Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()).dimmed(isStale),
                            )
                        }
                        item("windows-$key") {
                            HomeRowVisibility(!isCollapsed, Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()).dimmed(isStale)) {
                                val body = SessionBodyState(windows, view != null)
                                AnimatedContent(
                                    body, contentKey = { it.kind }, transitionSpec = { Motion.crossFade() },
                                    label = "session tabs",
                                ) { tabs ->
                                    if (tabs.windows.isEmpty()) EmptySession(tabs.loaded)
                                    else WindowGroup(model, feedback, conn, s.sessionId, tabs.windows, state.blocks, live = !isStale, onOpen)
                                }
                            }
                        }
                    }
                }
            }
            if (palettePull > 0f) {
                LinearProgressIndicator(
                    progress = { palettePull },
                    modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 4.dp).width(52.dp),
                    color = Rex.accent,
                    trackColor = Rex.accentSoft,
                )
            }
        }

        // The list scrolls under the see-through status bar; this keeps the clock and icons readable over it.
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Rex.bg.copy(alpha = .92f)))

        BottomBar(
            watchOnly = watchOnly,
            searching = searching,
            hasUnseen = board.isNotEmpty() || hosts.any { (_, state) -> state.blocks.values.any { it.unseen } },
            updatePending = updatePending(model.updater),
            onSettings = onSettings,
            onWatch = { setWatchOnly(!watchOnly) },
            onSearch = {
                searching = !searching
                if (searching) {
                    focusSearch = true
                    // The box goes at the top of the list, which may be scrolled away; it takes the focus once it shows.
                    scope.launch { list.animateScrollToItem(0) }
                } else query = ""
            },
            modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = MAX_CONTENT_WIDTH),
        )

        // Just above the bottom bar, which is 80dp tall.
        if (rootFeedback == null) {
            ManagementSnackbarHost(
                feedback,
                Modifier.align(Alignment.BottomCenter).widthIn(max = MAX_CONTENT_WIDTH)
                    .navigationBarsPadding().imePadding().padding(start = 16.dp, end = 16.dp, bottom = 80.dp),
            )
        }
    }
    if (updateSheet) UpdateSheet(model.updater, onDismiss = { updateSheet = false })
    ScreenCommandPalette(paletteShown, { paletteShown = false }, model, onOpen, onSettings, onNewTab = ::newTab)
    sessionToRename?.let { target ->
        RenameDialog("Rename session", target.label, onDismiss = { sessionToRename = null }) { label ->
            sessionToRename = null
            scope.launch { renameSession(context, target.conn, target.sessionId, label) }
        }
    }
    sessionToClose?.let { target ->
        CloseManagementDialog("session", target.conn.config.label, onDismiss = { sessionToClose = null }) {
            sessionToClose = null
            feedback.scope.launch { closeSession(context, model, feedback, target.conn, target.sessionId) }
        }
    }
}

private data class SessionManagementTarget(val conn: HostConnection, val sessionId: String, val label: String)

// Close can remove its own row or screen before Rex answers. Keep the work and its Undo above navigation.
internal class ManagementFeedback(val scope: CoroutineScope) {
    val snackbar = SnackbarHostState()

    fun showClose(context: Context, message: String, undoOn: HostConnection?) {
        scope.launch {
            // Rex undoes the latest close for this client, not the one named in an older snackbar.
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, actionLabel = undoOn?.let { "Undo" }, duration = SnackbarDuration.Short)
            if (undoOn != null && result == SnackbarResult.ActionPerformed) {
                attempt(context, undoOn, "undo the close") { undoOn.undoClose() }
            }
        }
    }
}

internal val LocalManagementFeedback = compositionLocalOf<ManagementFeedback?> { null }

@Composable
internal fun ManagementSnackbarHost(feedback: ManagementFeedback, modifier: Modifier = Modifier) {
    SnackbarHost(feedback.snackbar, modifier) {
        Snackbar(it, containerColor = Rex.surfaceHigh, contentColor = Rex.text, actionColor = Rex.accent)
    }
}

internal suspend fun renameSession(context: Context, conn: HostConnection, sessionId: String, label: String) {
    attempt(context, conn, "rename the session") { conn.setSessionLabel(sessionId, label) }
}

internal suspend fun closeSession(context: Context, model: AppModel, feedback: ManagementFeedback, conn: HostConnection, sessionId: String) {
    val windows = conn.state.value.views[sessionId]?.windows
    if (attempt(context, conn, "close the session") { conn.destroySession(sessionId, undoable = true) } != null) {
        windows.orEmpty().forEach { w -> w.terminalBlocks.forEach { model.dropTerminal(it.blockId) } }
        // Rex can't undo destroying a session with no windows.
        feedback.showClose(context, "Session closed", undoOn = conn.takeUnless { windows?.isEmpty() == true })
    }
}

@Composable
internal fun CloseManagementDialog(kind: String, host: String, onDismiss: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Close this $kind?") },
        text = { Text("Its programs will be ended on $host.") },
        confirmButton = { TextButton(onClick = onClose) { Text("Close", color = Rex.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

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

/**
 * The hosts whose sessions are shown but which aren't online, so what Home shows of them is out of date.
 * A host joins only after [STALE_AFTER_MS] away, so a quick reconnect on coming back to the app doesn't
 * flash it, and leaves the moment it is back online.
 */
@Composable
private fun rememberStaleHosts(hosts: List<Pair<HostConnection, HostState>>): Set<String> {
    val away = hosts.filter { (_, s) -> s.status != ConnStatus.ONLINE && s.sessions.isNotEmpty() }.map { it.first.id }.toSet()
    var stale by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(away) {
        stale = stale intersect away
        if (!stale.containsAll(away)) {
            delay(STALE_AFTER_MS)
            stale = away
        }
    }
    return stale intersect away
}

/** Faded to half, for a host's rows while what they show is out of date. */
@Composable
private fun Modifier.dimmed(on: Boolean): Modifier {
    val alpha by animateFloatAsState(if (on) 0.5f else 1f, Motion.size(), label = "dim")
    return graphicsLayer { this.alpha = alpha }
}

/**
 * Runs [call] against [conn]. When it fails or comes back empty, a toast says so, such as "Couldn't open a
 * tab on Studio: not connected", and the result is null.
 */
internal suspend fun <T : Any> attempt(context: Context, conn: HostConnection, what: String, call: suspend () -> T?): T? {
    val failure: Throwable? = try {
        val result = call()
        if (result != null) return result
        null
    } catch (e: TimeoutCancellationException) {
        e
    } catch (e: CancellationException) {
        // Home went away while waiting: there's no one to tell.
        throw e
    } catch (e: Exception) {
        e
    }
    val reason = failureReason(failure, conn.state.value.status)
    Toast.makeText(context, "Couldn't $what on ${conn.config.label}" + (reason?.let { ": $it" } ?: ""), Toast.LENGTH_SHORT).show()
    return null
}

/** Why a call to a host failed, in a few words, or null when there's nothing more to say. */
internal fun failureReason(e: Throwable?, status: ConnStatus): String? = when {
    // Calls wait for the host to come online, so a host that isn't is the reason whatever the exception.
    status != ConnStatus.ONLINE -> "not connected"
    e is TimeoutCancellationException -> "no answer"
    e is RexCallException -> e.error.message.ifBlank { null }
    else -> e?.message?.ifBlank { null }
}

private data class ShownHost(val conn: HostConnection, val state: HostState, val sessions: List<Pair<SessionSummary, List<WindowView>>>)

/** One agent on the board: a block whose program reports its status (OSC 7501), or has news not yet seen. */
internal data class BoardEntry(
    val hostId: String,
    val hostLabel: String,
    val sessionId: String,
    val sessionLabel: String?,
    val window: WindowView,
    val blockId: String,
    val meta: BlockMeta,
) {
    val key get() = "$hostId/$blockId"
}

/** Blocked agents and unhandled bells or notifications, longest waiting first. */
internal fun agentBoard(hosts: List<Pair<HostConfig, HostState>>): List<BoardEntry> = buildList {
    for ((host, state) in hosts) {
        for (view in state.views.values) {
            for (window in view.windows.orEmpty()) {
                for (block in window.blocks) {
                    val meta = state.blocks[block.blockId] ?: continue
                    val status = meta.status
                    if (status?.state == "blocked" || status == null && meta.unseen) {
                        add(BoardEntry(host.id, host.label, view.sessionId ?: meta.sessionId, view.label, window, block.blockId, meta))
                    }
                }
            }
        }
    }
}.sortedWith(compareBy<BoardEntry> { it.meta.status?.updatedAt.orEmpty() }.thenBy { it.blockId })

/** How long ago [updatedAt] (RFC 3339, the server's clock) was, as "now", "4m", "2h" or "3d"; null if it can't be read. */
internal fun since(updatedAt: String?, now: Long): String? {
    val mins = minutesSince(updatedAt, now) ?: return null
    return when {
        mins < 1 -> "now"
        mins < 60 -> "${mins}m"
        mins < 24 * 60 -> "${mins / 60}h"
        else -> "${mins / (24 * 60)}d"
    }
}

/** [since] as a screen reader says it: "just now", "4 minutes ago", "1 hour ago". */
internal fun spokenSince(updatedAt: String?, now: Long): String? {
    val mins = minutesSince(updatedAt, now) ?: return null
    fun ago(n: Long, unit: String) = "$n $unit${if (n == 1L) "" else "s"} ago"
    return when {
        mins < 1 -> "just now"
        mins < 60 -> ago(mins, "minute")
        mins < 24 * 60 -> ago(mins / 60, "hour")
        else -> ago(mins / (24 * 60), "day")
    }
}

private fun minutesSince(updatedAt: String?, now: Long): Long? {
    val then = updatedAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return null
    // A server clock a little ahead of the phone's reads as now, not as the future.
    return ((now - then) / 60_000).coerceAtLeast(0)
}

private fun matches(w: WindowView, metas: Map<String, BlockMeta>, q: String): Boolean {
    if (q.isBlank()) return true
    val needle = q.trim().lowercase()
    return (w.label?.lowercase()?.contains(needle) == true) || w.blocks.any { b ->
        val m = metas[b.blockId] ?: return@any false
        listOfNotNull(m.title, m.taskTitle, m.process, prettyPath(m.pwd), displayProgram(m)).any { it.lowercase().contains(needle) }
    }
}

/** The search box; it takes the focus (and brings the keyboard up) when [autoFocus] is set, then calls [onFocused]. */
@Composable
private fun SearchField(query: String, autoFocus: Boolean, onFocused: () -> Unit, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            focus.requestFocus()
            onFocused()
        }
    }
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)).background(Rex.surface).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, null, tint = Rex.textDim, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Search tabs, programs, folders", color = Rex.textFaint)
            BasicTextField(
                query, onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Rex.text),
                cursorBrush = SolidColor(Rex.accent),
                // Results filter as you type, so the search key just puts the keyboard away to see them.
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    keyboard?.hide()
                    focusManager.clearFocus()
                }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        // 18dp to see and 48dp to tap: the button spills past the icon's room rather than making the box taller.
        if (query.isNotEmpty()) {
            Box(Modifier.size(18.dp).wrapContentSize(unbounded = true)) {
                IconButton(onClick = { onChange("") }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, "Clear", tint = Rex.textDim, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** In place of a list the search or the agents-only filter has emptied, which looked like nothing was there. */
@Composable
private fun NothingShown(query: String, watchOnly: Boolean, onShowAll: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
            .clip(RoundedCornerShape(16.dp)).background(Rex.surface).padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 6.dp),
    ) {
        val q = query.trim()
        Text(
            if (q.isNotEmpty()) "No tabs match “$q”" else "No agent tabs right now",
            color = Rex.text, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 8.dp),
        )
        if (watchOnly) {
            Text("Only tabs running an agent are shown.", color = Rex.textDim, fontSize = 13.sp, modifier = Modifier.padding(end = 8.dp))
            TextButton(onClick = onShowAll) { Text("Show all tabs", color = Rex.accent) }
        } else {
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** The board's heading and count, read together. */
@Composable
private fun BoardHeader(count: Int, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 4.dp)
            .semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Needs you", color = Rex.blocked, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Spacer(Modifier.width(6.dp))
        Text("$count", color = Rex.textFaint, fontSize = 13.sp)
    }
}

/**
 * A waiting agent: its program, what it needs, and when it asked. A tap opens its exact pane.
 * The cards join into one rounded box, with [first] and [last] rounding its ends.
 *
 * With [prompt], the Claude prompt its pane shows, the card offers its answers too, which [onAnswer] gives;
 * [answering] is the one under way. The rest of the options are a tap away, in the terminal.
 */
@Composable
private fun AgentCard(
    e: BoardEntry,
    showHost: Boolean,
    now: Long,
    first: Boolean,
    last: Boolean,
    onOpen: (Target) -> Unit,
    prompt: PanePrompt? = null,
    answering: PromptOption? = null,
    onAnswer: (PanePrompt, PromptOption) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val status = e.meta.status
    val color = Rex.blocked
    // The tab's own name leads when someone gave it one, as in the tab list; what the agent says it's doing
    // follows. Its subtasks and message are still told apart from the agent's task, not from the tab's name.
    val task = blockTitle(e.meta)
    val title = boardTitle(e)
    val taskLine = task.takeUnless { it.equals(title, ignoreCase = true) }
    val detail = agentDetail(e.meta, task)
    val shape = RoundedCornerShape(
        topStart = if (first) 18.dp else 0.dp, topEnd = if (first) 18.dp else 0.dp,
        bottomStart = if (last) 18.dp else 0.dp, bottomEnd = if (last) 18.dp else 0.dp,
    )
    Box(modifier.padding(start = 16.dp, end = 16.dp, bottom = if (last) 4.dp else 0.dp)) {
        Column(
            Modifier.fillMaxWidth()
                .clip(shape).background(Rex.surface)
                .testTag("agent:${e.blockId}")
                .clickable { onOpen(Target(e.hostId, e.sessionId, e.window.windowId, e.blockId)) }
                .semantics { stateDescription = boardState(e, task, now) },
        ) {
            if (!first) HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 52.dp))
            Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp).animateContentSize(Motion.size())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // The group's colour as a dot on the icon's corner, ringed in the card's colour so it sits apart. It
                    // has nothing to say to a screen reader: the card's state says the group.
                    Box {
                        ProgramIcon(programOf(e.meta), size = 26.dp)
                        Box(
                            Modifier.align(Alignment.BottomEnd).offset(3.dp, 3.dp).size(11.dp)
                                .background(Rex.surface, CircleShape).padding(2.dp).background(color, CircleShape),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        TitleText(title, color = Rex.text, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, workingColor = workingTitleColor(e.meta))
                        AnimatedContent(
                            taskLine, contentKey = { it != null }, transitionSpec = { Motion.crossFade() }, label = "agent task",
                        ) { line ->
                            if (line != null) TitleText(line, color = Rex.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        AnimatedContent(
                            detail, contentKey = { it != null }, transitionSpec = { Motion.crossFade() }, label = "agent detail",
                        ) { line ->
                            if (line != null) Text(line, color = color, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        // Where it runs. The title and message come from the program, so this is what tells a real
                        // agent from a program dressed up as one in another terminal, as OSC 7501 asks.
                        val source = agentSource(e, title, showHost)
                        AnimatedContent(
                            source, contentKey = { it != null }, transitionSpec = { Motion.crossFade() }, label = "agent source",
                        ) { line ->
                            if (line != null) Text(line, color = Rex.textFaint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    // Spoken in the card's state, in words rather than as "4m".
                    since(status?.updatedAt, now)?.let { Text(it, color = Rex.textFaint, fontSize = 13.sp, modifier = Modifier.clearAndSetSemantics {}) }
                }
                Subtasks(e.meta, status, task)
                AnimatedContent(
                    prompt, contentKey = { it?.permission }, transitionSpec = { Motion.crossFade() }, label = "board answers",
                ) { displayed ->
                    if (displayed != null) BoardAnswers(
                        displayed, detail, answering, onAnswer = { if (displayed == prompt) onAnswer(displayed, it) },
                        Modifier.padding(start = 38.dp, top = 10.dp),
                    )
                }
            }
        }
    }
}

/**
 * What a screen reader says of an agent's card after what it reads on it: its group, what it waits for when the
 * card doesn't already say, and how long ago, as in "Needs you, waiting for permission, 4 minutes ago".
 */
internal fun boardState(e: BoardEntry, title: String, now: Long): String {
    val status = e.meta.status
    val waitingFor = kindText(status)
        ?.takeIf { status?.kind in setOf("permission", "question", "auth") && it != agentDetail(e.meta, title) }
    val ago = spokenSince(status?.updatedAt, now)
    val working = tabState(e.meta.statuses.firstOrNull { it.state == "working" }, unseen = false)
    return listOfNotNull("Needs you", waitingFor?.replaceFirstChar { it.lowercase() }, working, ago).joinToString(", ")
}

/**
 * The line under an agent's title: what it last said, else its notification, else what it waits for when that
 * says more than its group does ("Has a question", not "Waiting for you"). Null rather than repeat the title,
 * as a notification often starts with it, or the group's name, as "Finished" would under Done. What it said
 * may come from the record the title came from, which [subtasks] leaves out.
 */
/** A card's main line: the tab's name when someone gave it one, else what the agent is doing. */
internal fun boardTitle(e: BoardEntry): String = windowTitle(e.window, e.meta)

internal fun agentDetail(meta: BlockMeta, title: String): String? {
    val status = meta.status
    val waitingFor = kindText(status).takeIf { status?.state == "blocked" && status.kind in setOf("permission", "question", "auth") }
    val said = status?.msg?.takeIf { it.isNotBlank() }
        ?: meta.statuses.firstOrNull { isTitled(it, title) }?.msg?.takeIf { it.isNotBlank() }
    return (said ?: withoutTitle(meta.notification, title) ?: waitingFor)?.takeUnless { it.equals(title, ignoreCase = true) }
}

/**
 * The other records the agent reports (build, build/test…) that are doing something. A record titled like the
 * card isn't one: Claude Code reports its task as a record of its own beside the bare working one, and the card
 * already shows that title.
 */
internal fun subtasks(meta: BlockMeta, top: ProgramStatus?, title: String): List<ProgramStatus> =
    meta.statuses.filter { it !== top && it.id != null && it.state != "idle" && !isTitled(it, title) }

private fun isTitled(s: ProgramStatus, title: String) = s.title?.trim().equals(title.trim(), ignoreCase = true)

/** A notification ("title · body") without a leading [title] the card already shows; null if that was all of it. */
internal fun withoutTitle(text: String?, title: String): String? {
    val t = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (t.equals(title, ignoreCase = true)) return null
    val prefix = "$title · "
    return if (t.startsWith(prefix, ignoreCase = true)) t.substring(prefix.length).ifBlank { null } else t
}

/**
 * Where an agent runs: its host when there are several, its session and its folder. A session named like the
 * task or the folder (a session "billing" in ~/src/billing) says nothing more, so it's left out.
 */
internal fun agentSource(e: BoardEntry, title: String, showHost: Boolean): String? {
    val path = prettyPath(e.meta.pwd)
    val session = e.sessionLabel?.trim()?.takeIf {
        it.isNotEmpty() && !it.equals(title, ignoreCase = true) && !it.equals(path?.substringAfterLast('/'), ignoreCase = true)
    }
    return listOfNotNull(e.hostLabel.takeIf { showHost }, session, path).joinToString(" · ").ifEmpty { null }
}

/** The agent's [subtasks], a line each, at most three. */
@Composable
private fun Subtasks(meta: BlockMeta, top: ProgramStatus?, title: String) {
    val subs = subtasks(meta, top, title)
    data class SubtaskRow(val status: ProgramStatus?, val more: Int = 0)
    val rows = subs.take(3).map { SubtaskRow(it) } + if (subs.size > 3) listOf(SubtaskRow(null, subs.size - 3)) else emptyList()
    AnimatedHomeRows(rows, rowKey = { it.status?.id }, modifier = Modifier.padding(start = 38.dp)) { row, _, _ ->
            val s = row.status
            if (s == null) {
                Text("+${row.more} more", color = Rex.textFaint, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                return@AnimatedHomeRows
            }
            val depth = s.id!!.count { it == '/' }
            Row(Modifier.padding(start = (depth * 12).dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(statusColor(s.state)))
                Spacer(Modifier.width(8.dp))
                TitleText(
                    s.title?.takeIf { it.isNotBlank() } ?: s.id.substringAfterLast('/'),
                    color = Rex.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                val what = s.msg ?: kindText(s) ?: s.progress?.let { "$it%" }
                if (what != null) Text("  $what", color = Rex.textFaint, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
    }
}

private fun statusColor(state: String) = when (state) {
    "blocked" -> Rex.blocked
    "error" -> Rex.error
    "done" -> Rex.done
    "working" -> Rex.working
    else -> Rex.textFaint
}

private fun kindText(s: ProgramStatus?): String? = when (s?.state) {
    "blocked" -> when (s.kind) {
        "permission" -> "Waiting for permission"
        "question" -> "Has a question"
        "auth" -> "Needs a password"
        else -> "Waiting for you"
    }
    "done" -> "Finished"
    "error" -> "Failed"
    else -> null
}

@Composable
private fun HostHeader(conn: HostConnection, state: HostState, stale: Boolean) {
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
private fun HostStatusCard(conn: HostConnection, state: HostState) {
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionHeader(
    label: String,
    collapsed: Boolean,
    canToggle: Boolean,
    adding: Boolean,
    onToggle: () -> Unit,
    onAdd: () -> Unit,
    onRename: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (collapsed) -90f else 0f, Motion.fade(), label = "session chevron")
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(label, Modifier.weight(1f), transitionSpec = { Motion.crossFade() }, label = "session title") { title ->
            TitleText(title, color = Rex.textDim, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onAdd, enabled = !adding) {
            if (adding) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
            else Icon(Icons.Outlined.AddCircleOutline, "New tab", tint = Rex.textDim, modifier = Modifier.size(20.dp))
        }
        Box {
            Box(
                Modifier.size(48.dp).clip(CircleShape).combinedClickable(
                    role = Role.Button,
                    onClick = if (canToggle) onToggle else ({ menu = true }),
                    onLongClickLabel = "Session menu",
                    onLongClick = { menu = true },
                ),
                contentAlignment = Alignment.Center,
            ) {
                if (canToggle) {
                    Icon(
                        Icons.Outlined.ExpandMore, if (collapsed) "Expand" else "Collapse", tint = Rex.textDim,
                        modifier = Modifier.size(20.dp).rotate(rotation),
                    )
                } else Icon(Icons.Outlined.MoreHoriz, "Session menu", tint = Rex.textDim)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Rename session") }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text("Close session", color = Rex.error) }, onClick = { menu = false; onClose() })
            }
        }
    }
}

private enum class SessionBody { LOADING, EMPTY, TABS }

private data class SessionBodyState(val windows: List<WindowView>, val loaded: Boolean) {
    val kind get() = when {
        windows.isNotEmpty() -> SessionBody.TABS
        loaded -> SessionBody.EMPTY
        else -> SessionBody.LOADING
    }
}

@Composable
private fun HomeRowVisibility(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible, modifier,
        enter = expandVertically(Motion.size(), expandFrom = Alignment.Top) + fadeIn(Motion.fade()),
        exit = shrinkVertically(Motion.size(), shrinkTowards = Alignment.Top) + fadeOut(Motion.fade()),
    ) { content() }
}

/** A session with no tabs, or whose tabs haven't arrived yet. */
@Composable
private fun EmptySession(loaded: Boolean) {
    Text(
        if (loaded) "No tabs" else "Loading…", color = Rex.textFaint, fontSize = 14.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 6.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WindowGroup(
    model: AppModel,
    feedback: ManagementFeedback,
    conn: HostConnection,
    sessionId: String,
    windows: List<WindowView>,
    metas: Map<String, BlockMeta>,
    live: Boolean,
    onOpen: (Target) -> Unit,
) {
    if (windows.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tabToRename by remember { mutableStateOf<WindowView?>(null) }
    var confirmClose by remember { mutableStateOf<WindowView?>(null) }
    // Tabs asked to close: they stay, faded, until the host's event removes them.
    var closing by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(windows) {
        if (closing.isNotEmpty()) closing = closing.filterTo(mutableSetOf()) { id -> windows.any { it.windowId == id } }
    }

    fun confirmCloseTab(w: WindowView) {
        confirmClose = null
        closing = closing + w.windowId
        feedback.scope.launch {
            if (!closeTab(context, model, feedback, conn, sessionId, w)) closing = closing - w.windowId
        }
    }
    val ordered = remember(windows, metas, live) { windows.sortedBy { tabOrder(it, metas, live) } }
    AnimatedHomeRows(
        ordered, rowKey = { it.windowId },
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp).fillMaxWidth()
            .clip(RoundedCornerShape(18.dp)).background(Rex.surface),
    ) { w, active, last ->
        Column {
                var menu by remember { mutableStateOf(false) }
                val isClosing = w.windowId in closing
                Box {
                    WindowRow(
                        w, metas, live = live && active, closing = isClosing,
                        modifier = Modifier.testTag("window:${w.windowId}").combinedClickable(
                            enabled = active && !isClosing,
                            onClick = { onOpen(Target(conn.id, sessionId, w.windowId, null)) },
                            onLongClickLabel = "Tab menu",
                            onLongClick = { menu = true },
                        ),
                    )
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Rename tab") }, onClick = { menu = false; tabToRename = w })
                        DropdownMenuItem(text = { Text("Close tab", color = Rex.error) }, onClick = { menu = false; confirmClose = w })
                    }
                }
            if (!last) HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 52.dp))
        }
    }
    tabToRename?.let { w ->
        val title = windowTitle(w, representativeBlock(w, metas)?.let { metas[it] })
        RenameDialog("Rename tab", title, onDismiss = { tabToRename = null }) { label ->
            tabToRename = null
            scope.launch { renameTab(context, conn, sessionId, w.windowId, label) }
        }
    }
    confirmClose?.let { w ->
        CloseManagementDialog("tab", conn.config.label, onDismiss = { confirmClose = null }) { confirmCloseTab(w) }
    }
}

@OptIn(ExperimentalAnimatableApi::class)
private class HomeRowMotion {
    val offset = DeferredTargetAnimation(Int.VectorConverter)
    var position: Int? = null
}

/** A small, non-scrolling group inside Home's lazy list, with the same keyed placement and fades. */
@OptIn(ExperimentalAnimatableApi::class)
@Composable
internal fun <T> AnimatedHomeRows(
    rows: List<T>,
    rowKey: (T) -> Any?,
    modifier: Modifier = Modifier,
    content: @Composable (T, active: Boolean, last: Boolean) -> Unit,
) {
    val current = rows.associateBy(rowKey)
    val retained = remember { mutableStateMapOf<Any?, T>().apply { putAll(current) } }
    val ids = current.keys + retained.keys
    val scope = rememberCoroutineScope()
    SideEffect { retained.putAll(current) }
    val offsets = ids.map { id -> key(id) { remember { HomeRowMotion() } } }
    Layout(
        modifier = modifier.animateContentSize(Motion.size()),
        content = {
            ids.forEach { id ->
                key(id) {
                    val active = id in current
                    val row = if (active) current.getValue(id) else retained.getValue(id)
                    val visible = remember { MutableTransitionState(id in retained) }
                    SideEffect { visible.targetState = active }
                    LaunchedEffect(active, visible.isIdle) {
                        if (!active && visible.isIdle && !visible.currentState) retained.remove(id)
                    }
                    val isLast = id == current.keys.lastOrNull()
                    // Keep the outgoing row drawn at its last position, but remove it from the target layout.
                    Box(if (active) Modifier else Modifier.clearAndSetSemantics {}) {
                        AnimatedVisibility(visible, enter = fadeIn(Motion.fade()), exit = fadeOut(Motion.fade())) {
                            content(row, active, isLast)
                        }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val height = placeables.take(current.size).sumOf { it.height }
        val width = placeables.maxOfOrNull { it.width } ?: 0
        layout(width.coerceIn(constraints.minWidth, constraints.maxWidth), height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            var next = 0
            placeables.forEachIndexed { i, placeable ->
                val motion = offsets[i]
                val target = if (i < current.size) next else motion.position ?: next
                val y = motion.offset.updateTarget(target, scope, Motion.size())
                motion.position = y
                placeable.placeRelative(0, y)
                if (i < current.size) next += placeable.height
            }
        }
    }
}

/**
 * Where a tab goes in its session's list: the ones that need the user first (asking, then failed), then the
 * working ones, then the rest, and finished ones last. Any pane counts; work isn't claimed on an offline host.
 * The sort is stable, so tabs in the same state keep the host's order.
 */
internal fun tabOrder(w: WindowView, metas: Map<String, BlockMeta>, live: Boolean): Int {
    val states = w.blocks.flatMapTo(mutableSetOf()) { b -> metas[b.blockId]?.statuses.orEmpty().map { it.state } }
    return when {
        "blocked" in states -> 0
        "error" in states -> 1
        live && "working" in states -> 2
        "done" in states -> 4
        else -> 3
    }
}

/** One tab. [live] is false while its host is unreachable, when a working agent may well have stopped. */
@Composable
private fun WindowRow(w: WindowView, metas: Map<String, BlockMeta>, live: Boolean, closing: Boolean, modifier: Modifier = Modifier) {
    val bid = representativeBlock(w, metas)
    val meta = bid?.let { metas[it] }
    val title = windowTitle(w, meta)
    val path = prettyPath(meta?.pwd)
    // A split tab can have work and a result in different panes. Don't claim work on an offline host.
    var unseen = false
    var work: ProgramStatus? = null
    var workingPane: BlockMeta? = null
    var result: ProgramStatus? = null
    for (block in w.blocks) {
        val pane = metas[block.blockId] ?: continue
        unseen = unseen || pane.unseen
        for (s in pane.statuses) {
            when (s.state) {
                "working" -> { work = s; workingPane = pane }
                "error" -> result = s
                "done" -> if (result == null) result = s
            }
        }
    }
    val working = work.takeIf { live && !closing }
    val status = result ?: meta?.status?.takeIf { it.state == "blocked" }
    val rowAlpha by animateFloatAsState(if (closing) 0.5f else 1f, Motion.fade(), label = "closing-alpha")
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 14.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)
            .graphicsLayer { alpha = rowAlpha }
            .semantics {
                val state = if (working != null && status != null) "Working, ${tabState(status, unseen)}"
                else tabState(status ?: working, unseen, closing)
                if (state != null) stateDescription = state
                if (w.blocks.size > 1) contentDescription = "${w.blocks.size} panes"
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            ProgramIcon(programOf(meta), size = 26.dp)
            if (unseen) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).size(10.dp)
                        .clip(CircleShape).background(Rex.surface).padding(1.5.dp).clip(CircleShape).background(Rex.unseen),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(
                title, Modifier.weight(1f, fill = false), contentKey = ::titleAnimationKey,
                transitionSpec = { Motion.crossFade() }, label = "tab title",
            ) { name ->
                TitleText(
                    name, color = if (meta?.exited == true) Rex.textDim else Rex.text, fontSize = 16.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, workingColor = workingTitleColor(workingPane, working),
                )
            }
            if (path != null) {
                Spacer(Modifier.width(6.dp))
                Text(path, color = Rex.textFaint, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            }
        }
        Spacer(Modifier.width(8.dp))
        if (closing) {
            CircularProgressIndicator(Modifier.padding(end = 6.dp).size(14.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
        } else {
            if (result != null) {
                Box(Modifier.clearAndSetSemantics {}) { StatusBadge(result, false) }
            }
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textFaint, modifier = Modifier.size(20.dp))
    }
}

/** What a screen reader says of a tab after its name: "Working", "Needs you", "Failed" or "Done", and "new" if unseen. */
internal fun tabState(status: ProgramStatus?, unseen: Boolean, closing: Boolean = false): String? {
    if (closing) return "Closing"
    val state = when (status?.state) {
        "working" -> "Working"
        "blocked" -> "Needs you"
        "error" -> "Failed"
        "done" -> "Done"
        else -> null
    }
    return listOfNotNull(state, "new".takeIf { unseen }).joinToString(", ").replaceFirstChar { it.uppercase() }.ifEmpty { null }
}

@Composable
fun StatusBadge(status: ProgramStatus?, unseen: Boolean) {
    when (status?.state) {
        "working" -> WorkingDots(Modifier.padding(end = 6.dp))
        "blocked" -> Box(
            Modifier.padding(end = 6.dp).clip(RoundedCornerShape(50)).background(Rex.blocked.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp),
        ) { Text("Needs you", color = Rex.blocked, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
        "done" -> Icon(Icons.Outlined.Check, "Done", tint = Rex.done, modifier = Modifier.padding(end = 6.dp).size(18.dp))
        "error" -> Box(
            Modifier.padding(end = 6.dp).size(18.dp).clip(CircleShape).background(Rex.error.copy(alpha = 0.2f))
                .clearAndSetSemantics { contentDescription = "Failed" },
            contentAlignment = Alignment.Center,
        ) { Text("!", color = Rex.error, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        else -> if (unseen) Box(Modifier.padding(end = 6.dp).size(8.dp).clip(CircleShape).background(Rex.unseen))
    }
}

/**
 * Three dots lit in turn while something works. They step a few times a second instead of fading on every frame,
 * so a screen of working agents lets the display slow its refresh rate between steps, and they stand still with
 * the phone's animations off. A screen reader skips them: what they're on says the state.
 */
@Composable
fun WorkingDots(modifier: Modifier = Modifier, color: Color = Rex.working) {
    val context = LocalContext.current
    val still = remember(context) { animationsOff(context) }
    var lit by remember { mutableIntStateOf(0) }
    if (!still) {
        LaunchedEffect(Unit) {
            while (true) {
                delay(DOTS_STEP_MS)
                lit = (lit + 1) % 3
            }
        }
    }
    Row(modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            // Read in the layer, so each step only redraws the dots rather than recomposing every row with dots.
            Box(Modifier.size(4.dp).graphicsLayer { alpha = if (still) 1f else dotAlpha(i, lit) }.clip(CircleShape).background(color))
        }
    }
}

/** How long each of [WorkingDots]' steps lasts: a little over three a second. */
private const val DOTS_STEP_MS = 300L

/** The lit dot is full, the one it came from fading, the other faint: a wave that runs left to right. */
internal fun dotAlpha(dot: Int, lit: Int) = when ((lit - dot + 3) % 3) {
    0 -> 1f
    1 -> 0.55f
    else -> 0.25f
}

/** Whether the phone's animations are off: the animator duration scale at 0, as "Remove animations" sets it. */
internal fun animationsOff(context: Context) =
    android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

@Composable
private fun EmptyState(onHosts: () -> Unit) {
    Column(
        Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Rex.surface).padding(20.dp),
    ) {
        Text("Connect to a Rex server", style = MaterialTheme.typography.titleMedium, color = Rex.text)
        Spacer(Modifier.height(6.dp))
        Text(
            "Turn on Tailscale serving on your Rex server (rex server tailscale on), then add its address, such as studio-rex.tail1234.ts.net.",
            color = Rex.textDim, fontSize = 14.sp,
        )
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onHosts) { Text("Add a host") }
    }
}

@Composable
private fun BottomBar(
    watchOnly: Boolean,
    searching: Boolean,
    hasUnseen: Boolean,
    updatePending: Boolean,
    onSettings: () -> Unit,
    onWatch: () -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        // Rides above the keyboard while search has it up.
        modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.floatingControl()) {
            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings", tint = Rex.text) }
            if (updatePending) Box(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 9.dp).size(8.dp).background(Rex.accent, CircleShape))
        }
        Spacer(Modifier.weight(1f))
        Box(Modifier.floatingControl().padding(horizontal = 4.dp)) {
            IconButton(onClick = onSearch) {
                Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, "Search", tint = if (searching) Rex.accent else Rex.text)
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.floatingControl()) {
            IconButton(onClick = onWatch) {
                Icon(
                    if (watchOnly) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    if (watchOnly) "Show all tabs" else "Show agents only",
                    tint = if (watchOnly) Rex.accent else Rex.text,
                )
            }
            if (hasUnseen) Box(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 9.dp).size(8.dp).background(Rex.unseen, CircleShape))
        }
    }
}

private fun Modifier.floatingControl() = clip(CircleShape)
    .background(Rex.surfaceHigh.copy(alpha = 0.96f)).border(0.5.dp, Rex.divider, CircleShape)
