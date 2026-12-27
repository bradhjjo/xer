package com.jeffarese.rexmobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HomePane
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.model.PanePrompt
import com.jeffarese.rexmobile.model.PanePrompts
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.model.programOf
import com.jeffarese.rexmobile.rex.ControlConnection
import com.jeffarese.rexmobile.rex.SessionSummary
import com.jeffarese.rexmobile.rex.WindowView
import com.jeffarese.rexmobile.terminal.PromptOption
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** How long a host with sessions may be away before Home shows them as out of date. */
private const val STALE_AFTER_MS = 1000L

/** How wide Home's content grows: on a tablet, an unfolded phone or in landscape, a column in the middle. */
private val MAX_CONTENT_WIDTH = 640.dp

@Composable
private fun rememberHomeHostEditor(model: AppModel): (String) -> Unit {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    editing?.let { id -> EditHostDialog(model, id) { editing = null } }
    return { editing = it }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    model: AppModel,
    onOpen: (Target) -> Unit,
    onHosts: () -> Unit,
    onSettings: () -> Unit = onHosts,
    onEditHost: (String) -> Unit = rememberHomeHostEditor(model),
) {
    // Current from the first frame, so a restored scroll position isn't lost to an empty list.
    val hosts by model.hostStates.collectOnMain()
    // Label and icon edits can reuse a connection without emitting a new HostState.
    val configs by model.hostStore.hosts.collectOnMain()
    val addresses = remember(configs) { homeHostAddresses(configs) }
    val configured = remember(configs) { configs.associateBy { it.id } }
    val shortcuts by model.homeShortcuts.state.collectOnMain()
    val pinned = remember(shortcuts.favorites) { shortcuts.favorites.mapTo(HashSet()) { it.tab } }
    // A preference, not just screen state: it stays as the user left it across launches.
    val watchOnly by model.settings.watchOnly.flow.collectOnMain()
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

    fun sessionActions(conn: HostConnection, sessionId: String, label: String, tabs: Int): List<HoldAction> = buildList {
        val key = "${conn.id}/$sessionId"
        val target = SessionManagementTarget(conn, sessionId, label)
        add(HoldAction("New tab", Icons.Outlined.Add) { newTab(conn, sessionId) })
        // A search shows folded sessions' tabs too.
        if (query.isBlank()) {
            if (key in collapsed) add(HoldAction("Unfold session", Icons.Outlined.UnfoldMore) { collapsed = collapsed - key })
            else if (tabs > 0) add(HoldAction("Fold session", Icons.Outlined.UnfoldLess) { collapsed = collapsed + key })
        }
        add(HoldAction("Rename session", Icons.Outlined.Edit) { requestRenameSession(target) })
        add(HoldAction("Close session", Icons.Outlined.Close, destructive = true) { requestCloseSession(target) })
    }

    /** A session in its host's menu: a page with its panes, each a tap away, then what can be done with the session. */
    fun sessionMenu(conn: HostConnection, state: HostState, s: SessionSummary): HoldAction {
        val view = state.views[s.sessionId]
        val label = view?.label ?: s.label
        val windows = view?.windows.orEmpty()
        return HoldAction(label, Icons.Outlined.Layers, id = "session/${s.sessionId}", run = null, more = {
            windows.flatMap { w ->
                val title = homeTitle(w, tabMeta(w, state.blocks), label)
                val panes = w.terminalBlocks
                if (panes.size <= 1) listOf(HoldAction(title, program = programOf(tabMeta(w, state.blocks)), id = "tab/${w.windowId}") {
                    onOpen(Target(conn.id, s.sessionId, w.windowId, null))
                }) else panes.map { pane ->
                    val meta = state.blocks[pane.blockId]
                    HoldAction("${paneName(meta)} · $title", program = programOf(meta), id = "pane/${pane.blockId}") {
                        onOpen(Target(conn.id, s.sessionId, w.windowId, pane.blockId))
                    }
                }
            } + sessionActions(conn, s.sessionId, label, windows.size)
        })
    }

    fun setWatchOnly(on: Boolean) {
        model.settings.watchOnly.value = on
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
    val snapshots = remember(hosts, configured) {
        hosts.mapNotNull { (c, st) ->
            configured[c.id]?.takeIf { c.matchesHomeAddress(it.url) }?.let { it to st }
        }
    }
    val board = remember(snapshots, stale, addresses) {
        agentBoard(snapshots.filter { it.first.id !in stale }, addresses)
    }
    val favorites = remember(snapshots, shortcuts, addresses, query, watchOnly) {
        homeFavorites(shortcuts, snapshots, addresses) { window, metas -> homeTabMatches(window, metas, query, watchOnly) }
    }

    fun openWork(pane: HomePane) {
        // A shortcut can still be on screen when the host or layout has changed.
        val conn = model.connection(pane.tab.hostId)
        val config = model.hostStore.hosts.value.firstOrNull { it.id == pane.tab.hostId }
        if (conn != null && config != null && conn.matchesHomeAddress(config.url) && pane.liveWindow(conn.state.value) != null) {
            onOpen(pane.target())
        } else {
            scope.launch { snackbar.showSnackbar("This pane is no longer available.", duration = SnackbarDuration.Short) }
        }
    }
    var allCards by rememberSaveable { mutableStateOf(false) }
    val cards = if (allCards) board else board.take(BOARD_CARDS)
    // A search hides the board, and with it the answers.
    if (query.isBlank()) {
        prompts.ReadScreens(model, cards, online = hosts.filter { it.second.status == ConnStatus.ONLINE }.map { it.first.id }.toSet())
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
                    homeTabMatches(w, state.blocks, query, watchOnly)
                }
            })
        }
    }
    val nothingShown = filtering && (board.isEmpty() || query.isNotBlank()) && shown.any { it.state.sessions.isNotEmpty() } &&
        shown.all { h -> h.sessions.all { it.second.isEmpty() } }

    val menus = remember { HoldMenus() }
    CompositionLocalProvider(LocalHoldMenus provides menus) { BoxWithConstraints(Modifier.fillMaxSize().background(Rex.bg)) {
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
                    val multiHost = configs.size > 1
                    items(cards, key = { e -> "agent-${e.key}" }) { e ->
                        AgentCard(
                            e, multiHost, now, onOpen,
                            prompt = prompts.promptOf(e), answering = prompts.answering[e.key],
                            onAnswer = { p, o -> answer(e, p, o) }, modifier = Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()).behindHoldMenu(),
                        )
                    }
                    if (board.size > BOARD_CARDS) item("board-more") {
                        TextButton(
                            onClick = { allCards = !allCards },
                            modifier = Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()).behindHoldMenu().padding(start = HOME_SIDE),
                        ) { Text(if (allCards) "Show fewer" else "Show all waiting (${board.size})", color = Rex.accent) }
                    }
                }
                if (favorites.isNotEmpty()) {
                    item("home-work") {
                        Box(Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()).behindHoldMenu()) {
                            HomeFavorites(favorites, ::openWork, model.homeShortcuts::unpin)
                        }
                    }
                }
                item("empty") { HomeRowVisibility(shown.isEmpty()) { EmptyState(onHosts) } }
                item("no-match") {
                    HomeRowVisibility(nothingShown) { NothingShown(query, watchOnly, onShowAll = { setWatchOnly(false) }) }
                }
                shown.forEach { (conn, state, sessions) ->
                    val isStale = conn.id in stale
                    val config = configured[conn.id] ?: conn.config
                    item("host-${conn.id}") {
                        Box(Modifier.padding(top = 4.dp)) {
                            HostHeader(conn, config, state, isStale, addresses[conn.id], onEditHost) {
                                state.sessions.map { s -> sessionMenu(conn, state, s) }
                            }
                        }
                    }
                    if (state.sessions.isEmpty()) {
                        item("host-status-${conn.id}") {
                            Box(Modifier.padding(bottom = 10.dp).machineSegment(top = true, bottom = true)) {
                                HostStatusCard(conn, config, state, onEditHost)
                            }
                        }
                    }
                    val visibleSessions = if (filtering) sessions.filter { it.second.isNotEmpty() } else sessions
                    visibleSessions.forEachIndexed { index, (s, windows) ->
                        val view = state.views[s.sessionId]
                        val key = "${conn.id}/${s.sessionId}"
                        val isLast = index == visibleSessions.lastIndex
                        item("session-$key") {
                            val label = view?.label ?: s.label
                            val actions = { sessionActions(conn, s.sessionId, label, windows.size) }
                            val body = SessionBodyState(windows, loaded = view != null, folded = key in collapsed && query.isBlank())
                            Box(Modifier.padding(bottom = if (isLast) 10.dp else 0.dp).machineSegment(top = index == 0, bottom = isLast)) {
                                Column(Modifier.dimmed(isStale)) {
                                    if (index > 0) RowDivider()
                                    AnimatedContent(
                                        body, contentKey = { it.kind }, transitionSpec = { Motion.crossFade() }, label = "session tabs",
                                    ) { shownBody ->
                                        val menuKey = "session/$key"
                                        when (shownBody.kind) {
                                            SessionBody.FOLDED -> SessionLine(
                                                menuKey, label, if (shownBody.windows.size == 1) "1 tab" else "${shownBody.windows.size} tabs",
                                                onUnfold = { collapsed = collapsed - key }, actions,
                                            )
                                            SessionBody.EMPTY -> SessionLine(menuKey, label, "No tabs", onUnfold = null, actions)
                                            SessionBody.LOADING -> SessionLine(menuKey, label, "Loading…", onUnfold = null, actions)
                                            SessionBody.TABS -> WindowGroup(
                                                model, feedback, conn, s.sessionId, label, shownBody.windows, state.blocks,
                                                live = !isStale, canPin = state.status == ConnStatus.ONLINE,
                                                pinned = pinned, now = now, sessionActions = actions, onOpen = onOpen,
                                            )
                                        }
                                    }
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
            onWatch = ::setWatchOnly,
            onSearch = {
                searching = !searching
                if (searching) {
                    focusSearch = true
                    // The box goes at the top of the list, which may be scrolled away; it takes the focus once it shows.
                    scope.launch { list.animateScrollToItem(0) }
                } else query = ""
            },
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        // Just above the bottom bar, which is 80dp tall.
        if (rootFeedback == null) {
            ManagementSnackbarHost(
                feedback,
                Modifier.align(Alignment.BottomCenter).widthIn(max = MAX_CONTENT_WIDTH)
                    .navigationBarsPadding().imePadding().padding(start = 16.dp, end = 16.dp, bottom = 80.dp),
            )
        }
    } }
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

/** Also accept the alternate port AppModel keeps on the same connection. */
private fun HostConnection.matchesHomeAddress(saved: String): Boolean {
    val url = config.url
    return url.equals(saved, ignoreCase = true) || ControlConnection.urlsToTry(url).any { it.equals(saved, ignoreCase = true) }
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
internal fun Modifier.dimmed(on: Boolean): Modifier {
    val alpha by animateFloatAsState(if (on) 0.5f else 1f, Motion.size(), label = "dim")
    return graphicsLayer { this.alpha = alpha }
}

private data class ShownHost(val conn: HostConnection, val state: HostState, val sessions: List<Pair<SessionSummary, List<WindowView>>>)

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
        Modifier.padding(horizontal = HOME_SIDE, vertical = 8.dp).fillMaxWidth()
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
        Modifier.padding(horizontal = HOME_SIDE, vertical = 8.dp).fillMaxWidth()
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

private enum class SessionBody { LOADING, EMPTY, FOLDED, TABS }

private data class SessionBodyState(val windows: List<WindowView>, val loaded: Boolean, val folded: Boolean) {
    val kind get() = when {
        folded && windows.isNotEmpty() -> SessionBody.FOLDED
        windows.isNotEmpty() -> SessionBody.TABS
        loaded -> SessionBody.EMPTY
        else -> SessionBody.LOADING
    }
}

@Composable
private fun EmptyState(onHosts: () -> Unit) {
    Column(
        Modifier.padding(horizontal = HOME_SIDE, vertical = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Rex.surface).padding(20.dp),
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
    onWatch: (Boolean) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Solid to the screen's edges, so the list doesn't show between the controls.
    Box(modifier.fillMaxWidth().background(Rex.bg).drawBehind { drawLine(Rex.divider, Offset.Zero, Offset(size.width, 0f), 0.5.dp.toPx()) },
        contentAlignment = Alignment.Center) { Row(
        // Rides above the keyboard while search has it up.
        Modifier.widthIn(max = MAX_CONTENT_WIDTH).fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.floatingControl()) {
            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings", tint = Rex.text) }
            if (updatePending) Box(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 9.dp).size(8.dp).background(Rex.accent, CircleShape))
        }
        Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Row(Modifier.floatingControl().selectableGroup()) {
                FilterSegment("All", selected = !watchOnly) { onWatch(false) }
                FilterSegment("Agents", selected = watchOnly, unseen = hasUnseen) { onWatch(true) }
            }
        }
        Box(Modifier.floatingControl()) {
            IconButton(onClick = onSearch) {
                Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, "Search", tint = if (searching) Rex.accent else Rex.text)
            }
        }
    } }
}

/** One side of the bottom bar's filter, a finger tall; [unseen] marks it with a dot. */
@Composable
private fun FilterSegment(label: String, selected: Boolean, unseen: Boolean = false, onClick: () -> Unit) {
    val fill by animateColorAsState(if (selected) Rex.divider else Color.Transparent, Motion.fade(), label = "filter fill")
    val color by animateColorAsState(if (selected) Rex.text else Rex.textDim, Motion.fade(), label = "filter text")
    Box(Modifier.height(48.dp).clip(CircleShape).selectable(selected, role = Role.RadioButton, onClick = onClick)) {
        Box(Modifier.fillMaxHeight().padding(4.dp).clip(CircleShape).background(fill).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text(label, color = color, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
        if (unseen) Box(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp).size(8.dp).background(Rex.unseen, CircleShape))
    }
}

private fun Modifier.floatingControl() = clip(CircleShape)
    .background(Rex.surfaceHigh.copy(alpha = 0.96f)).border(0.5.dp, Rex.divider, CircleShape)
