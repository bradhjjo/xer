package com.jeffarese.rexmobile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.chat.ChatFeed
import com.jeffarese.rexmobile.chat.ChatFeedStatus
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.model.hasHomePane
import com.jeffarese.rexmobile.model.programOf
import com.jeffarese.rexmobile.model.runsClaude
import com.jeffarese.rexmobile.rex.StreamState
import com.jeffarese.rexmobile.rex.WindowView
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.RemoteKey
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import com.jeffarese.rexmobile.terminal.TerminalViewport
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private val NO_INFO = MutableStateFlow(ScreenInfo())
private val NOT_LAGGED = MutableStateFlow(false)

// The overview zoom already put this cover on screen before the route changed.
private val overviewHandoffs = java.util.WeakHashMap<AppModel, OverviewCover>()

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TerminalScreen(
    model: AppModel,
    target: Target,
    onBack: () -> Unit,
    onOpen: (Target) -> Unit = {},
    onSettings: () -> Unit = {},
    onUsage: () -> Unit = {},
    registerPaletteShortcut: (((() -> Unit)?) -> Unit)? = null,
    onOverview: () -> Unit = {},
    onHosts: (() -> Unit)? = null,
    routeActive: Boolean = true,
    inputHistory: PaneInputHistory = remember { PaneInputHistory() },
    // Null means the app's feeds. A default that reads [model] fails ART's verifier in this composable.
    openChatFeed: ((HostConfig, String) -> ChatFeed)? = null,
) {
    val conn = model.connections.collectOnMain().value.firstOrNull { it.id == target.hostId }
    if (conn == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val state by conn.state.collectOnMain()
    val sid = target.sessionId
    val view = state.views[sid]
    val handoff = remember(model, target) {
        overviewHandoffs[model]?.takeIf { it.target == target && overviewHandoffFresh(it.openedAt) }
    }
    val paneSwitch = remember(model, target, inputHistory) { PaneSwitchState(handoff, inputHistory) }
    SideEffect {
        if (handoff != null && overviewHandoffs[model] === handoff) overviewHandoffs.remove(model)
    }
    var windowId by rememberSaveable { mutableStateOf(target.windowId) }
    var chosenBlock by rememberSaveable { mutableStateOf(target.blockId) }
    var pendingTarget by remember { mutableStateOf<Target?>(null) }
    var orderedTab by remember { mutableStateOf(false) }
    var lastWindow by remember { mutableStateOf<WindowView?>(null) }
    var resolvedWindow by rememberSaveable { mutableStateOf(false) }
    var closingTab by remember { mutableStateOf<WindowView?>(null) }
    val windows = view?.windows.orEmpty()
    val routeGone = if (!resolvedWindow && target.blockId != null) initialHomePaneGone(target, state)
        else view == null && state.status == ConnStatus.ONLINE && state.sessions.none { it.sessionId == sid }
    val requested = pendingTarget?.takeIf { it.hostId == conn.id && it.sessionId == sid }
    val external = pendingTarget?.takeUnless { it == requested }
    val externalState = external?.let { model.connection(it.hostId)?.state?.collectOnMain()?.value }
    val externalReady = external != null && externalState?.views?.get(external.sessionId)
        ?.windows?.any { it.windowId == external.windowId } == true
    LaunchedEffect(external, externalReady, routeActive) {
        if (routeActive && external != null && externalReady) {
            pendingTarget = null
            onOpen(external)
        }
    }
    val nextWindow = requested?.let { next ->
        windows.firstOrNull { it.windowId == next.windowId &&
            (next.blockId == null || it.terminalBlocks.any { block -> block.blockId == next.blockId }) }
    }
    val currentWindow = windows.firstOrNull { it.windowId == windowId }
    val waitingForTab = requested != null && nextWindow == null && currentWindow == null
    val win = when {
        // Before the first successful open, an explicit pane must never land on a sibling.
        !resolvedWindow && target.blockId != null && nextWindow == null ->
            currentWindow?.takeIf { state.status == ConnStatus.ONLINE && it.hasHomePane(target.blockId) }
        else -> closingTab ?: nextWindow ?: currentWindow ?: when {
            view?.windows == null || waitingForTab -> lastWindow
            windowId.isEmpty() -> windows.firstOrNull { it.windowId == view.activeWindowId } ?: windows.firstOrNull()
            resolvedWindow -> windows.firstOrNull()
            else -> null
        }
    }
    val selectedBlock = if (nextWindow != null) requested.blockId else chosenBlock.takeIf { win?.windowId == windowId }
    SideEffect {
        if (routeActive && closingTab == null && !routeGone && win != null && !waitingForTab) {
            lastWindow = win
            resolvedWindow = true
            windowId = win.windowId
            chosenBlock = selectedBlock
            if (nextWindow != null) pendingTarget = null
        }
    }
    val blockIds = win?.terminalBlocks?.map { it.blockId }.orEmpty()
    val blockId = selectedBlock?.takeIf { it in blockIds } ?: win?.let(::shownBlock)
    val placedPanes = win?.placedBlocks.orEmpty().filter { it.first in blockIds }
    val paneIds = paneOrder(placedPanes) + blockIds.filter { id -> placedPanes.none { it.first == id } }
    val paneIndex = paneIds.indexOf(blockId)
    val swipePrevious = paneIds.getOrNull(paneIndex - 1)
    val swipeNext = paneIds.getOrNull(paneIndex + 1).takeIf { paneIndex >= 0 }
    val selectPane: (String) -> Unit = { id ->
        if (id != blockId) {
            paneSwitch.overviewCover = null
            pendingTarget = null
            chosenBlock = id
        }
    }

    var closingPane by remember { mutableStateOf<String?>(null) }
    val paneClosing = closingPane != null && closingPane == blockId
    LaunchedEffect(blockId) { if (closingPane != blockId) closingPane = null }
    val active = routeActive && !routeGone && closingTab == null && !paneClosing && !waitingForTab
    LaunchedEffect(routeActive, routeGone, closingTab) {
        if (routeActive && routeGone && closingTab == null) onBack()
    }

    val settings = model.settings
    val blurredChat by settings.blurredChatBackground.flow.collectOnMain()
    val chatPane = blockId?.let { remember(model, conn, it) { model.paneChat(conn, it) } }
    val chatShown = chatPane?.shown == true
    val phoneMode by settings.phoneMode.flow.collectOnMain()
    var directTyping by rememberSaveable { mutableStateOf(false) }
    var paletteShown by remember { mutableStateOf(false) }
    var overviewShown by remember { mutableStateOf(false) }
    DisposableEffect(registerPaletteShortcut) {
        registerPaletteShortcut?.invoke { paletteShown = true }
        onDispose { registerPaletteShortcut?.invoke(null) }
    }
    var menu by remember { mutableStateOf(false) }
    var menuLinks by remember { mutableStateOf(emptyList<String>()) }
    var linksDialog by remember { mutableStateOf<List<String>?>(null) }
    var paneToClose by remember { mutableStateOf<String?>(null) }
    var tabToRename by remember { mutableStateOf<WindowView?>(null) }
    var tabToClose by remember { mutableStateOf<WindowView?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rootFeedback = LocalManagementFeedback.current
    val feedback = rootFeedback ?: remember(scope) { ManagementFeedback(scope) }

    fun requestRenameTab() { tabToRename = win }
    // Where the tab overview goes back to when it returns to this host.
    LaunchedEffect(conn.id, sid) { model.lastSessions[conn.id] = sid }
    fun requestCloseTab() { tabToClose = win }

    fun confirmCloseTab(tab: WindowView) {
        tabToClose = null
        closingTab = tab
        feedback.scope.launch {
            if (!closeTab(context, model, feedback, conn, sid, tab, onClosed = onBack)) closingTab = null
        }
    }

    fun confirmClosePane(bid: String) {
        paneToClose = null
        closingPane = bid
        feedback.scope.launch {
            if (!closePane(context, model, feedback, conn, sid, bid) && closingPane == bid) closingPane = null
        }
    }
    // A new tab or split on its way, as the pill says it: one at a time, so a second tap doesn't make two.
    var opening by remember { mutableStateOf<String?>(null) }
    /** Asks the host for a tab or a split, saying what is on its way, and why if it didn't come. */
    fun <T : Any> open(
        working: String, what: String, call: suspend () -> T?, host: HostConnection = conn, then: (T) -> Unit = {},
    ) {
        if (opening != null) return
        opening = working
        scope.launch {
            val made = try {
                attempt(context, host, what, call)
            } finally {
                opening = null
            }
            made?.let(then)
        }
    }
    fun openTarget(next: Target, inTabOrder: Boolean = false) {
        if (next.hostId == conn.id && next.sessionId == sid) {
            if (paneSwitch.overviewCover?.target != next) paneSwitch.overviewCover = null
            orderedTab = inTabOrder
            pendingTarget = next
        } else {
            pendingTarget = null
            onOpen(next)
        }
    }

    fun newTab(host: HostConnection, sessionId: String) =
        open("Opening a tab…", "open a tab", { host.newWindow(sessionId) }, host) {
            val next = Target(host.id, sessionId, it, null)
            if (host.id == conn.id && sessionId == sid) openTarget(next) else pendingTarget = next
        }

    fun newTab() = newTab(conn, sid)

    val viewport = remember {
        val typefaces = RexFonts.terminal(context, settings.terminalFont.value)
        TerminalViewport(context, typefaces.regular, typefaces.bold).apply {
            phoneTextSize = settings.textSizePx.value
            mode = if (phoneMode) TerminalViewport.Mode.PHONE else TerminalViewport.Mode.MIRROR
            onPhoneTextSizeChanged = { settings.textSizePx.value = it }
        }
    }

    val terminal = remember(conn, sid, blockId, active) {
        blockId?.let { if (active) model.terminal(conn, sid, it) else model.cachedTerminal(conn, sid, it) }
    }
    DisposableEffect(terminal, active) {
        if (active && terminal != null) {
            viewport.attach(terminal.session)
            terminal.view = viewport.terminalView
            terminal.displayAcceptsInput = { !paneSwitch.inputBlocked }
            terminal.beforeFrameReplacement = {
                if (paneSwitch.revealed === terminal) {
                    val frame = viewport.freezeFrame()
                    viewport.holdUntilCovered(frame)
                    paneSwitch.refresh = PaneRefresh(terminal, frame)
                    paneSwitch.revealed = null
                }
            }
            model.visibleTerminal = terminal
            terminal.host.markSeen(terminal.blockId)
        }
        onDispose {
            if (active && terminal != null) {
                if (terminal.view === viewport.terminalView) {
                    terminal.beforeFrameReplacement = null
                    terminal.displayAcceptsInput = null
                    terminal.view = null
                    terminal.setPhoneSized(false)
                    if (model.visibleTerminal === terminal) model.visibleTerminal = null
                }
                viewport.detach()
            }
        }
    }
    LaunchedEffect(terminal, active, phoneMode) {
        viewport.mode = if (phoneMode) TerminalViewport.Mode.PHONE else TerminalViewport.Mode.MIRROR
        if (active) terminal?.setPhoneSized(phoneMode)
        viewport.invalidate()
    }
    val remoteSize = terminal?.remoteSize?.collectOnMain()?.value
        ?: (paneSwitch.overviewCover?.preview ?: paneSwitch.cover)?.takeIf { it.id == blockId }?.remoteSize
    LaunchedEffect(remoteSize) {
        viewport.remoteSize = remoteSize
        viewport.invalidate()
    }
    val streamState = terminal?.streamState?.collectOnMain()?.value
    val syncing = terminal?.syncing?.collectOnMain()?.value ?: true
    val catchingUp = terminal?.catchingUp?.collectOnMain()?.value ?: false
    key(conn, sid, win?.windowId) {
        PrefetchPaneNeighbours(model, conn, sid, swipePrevious, swipeNext, state.status == ConnStatus.ONLINE)
    }
    // On a server that compresses streams, the tabs either side start streaming once this one is
    // drawn, so swiping or tapping to them shows them at once. Uncompressed, they'd cost too much.
    val compressed by conn.dataCompressed.collectOnMain()
    val neighbours = windows.indexOfFirst { it.windowId == win?.windowId }.let { i ->
        if (i < 0) emptyList() else listOfNotNull(windows.getOrNull(i - 1), windows.getOrNull(i + 1)).mapNotNull(::shownBlock)
    }
    LaunchedEffect(neighbours, compressed, syncing) {
        if (compressed == true && !syncing) neighbours.forEach { model.prewarm(conn, sid, it) }
    }
    LaunchedEffect(blockId, state.blocks[blockId]?.unseen) { blockId?.let { conn.markSeen(it) } }

    val modifiers = remember { StickyModifiers() }
    viewport.onModifiersConsumed = { modifiers.clear() }
    viewport.onTap = { if (active && directTyping && !chatShown) viewport.showKeyboard() }
    // Esc from a hardware keyboard goes to the server as a key, encoded for the program's keyboard mode.
    viewport.onRemoteKey = terminal?.let { t ->
        { key: RemoteKey -> if (active && !chatShown && !paneSwitch.inputBlocked) t.sendKey(key) }
    }
    LaunchedEffect(modifiers) {
        snapshotFlow { Triple(modifiers.shift, modifiers.ctrl, modifiers.alt) }.collect { (s, c, a) ->
            viewport.stickyShift = s
            viewport.stickyCtrl = c
            viewport.stickyAlt = a
        }
    }
    val composerFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    // Whether direct typing was on the last time it changed, so turning it off can be told from opening a tab.
    val typingBefore = remember { booleanArrayOf(false) }
    SideEffect {
        viewport.descendantFocusability = if (chatShown) ViewGroup.FOCUS_BLOCK_DESCENDANTS else ViewGroup.FOCUS_BEFORE_DESCENDANTS
        viewport.importantForAccessibility = if (chatShown) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }
    LaunchedEffect(directTyping, terminal, active, chatShown) {
        if (!active) return@LaunchedEffect
        if (chatShown) {
            viewport.hideKeyboard()
            return@LaunchedEffect
        }
        val leaving = typingBefore[0] && !directTyping
        typingBefore[0] = directTyping
        when {
            directTyping -> {
                delay(50)
                viewport.showKeyboard()
            }
            // Back to the message box, which takes the keyboard over rather than closing it.
            leaving -> {
                viewport.terminalView.clearFocus()
                delay(50)
                runCatching { composerFocus.requestFocus() }
                keyboard?.show()
            }
            else -> viewport.hideKeyboard()
        }
    }
    // Only whether the view is back in history matters here, not by how much.
    var scrolledBack by remember { mutableStateOf(false) }
    viewport.onScrollbackChanged = { scrolledBack = it > 0 }
    LaunchedEffect(terminal) { scrolledBack = false }

    val ready = active && terminal != null && paneSwitch.revealed === terminal
    val acceptsInput = active && !paneSwitch.inputBlocked
    val commandsOverlay = remember { CommandsOverlay() }
    // Read the screen narrowly: this composable already redraws for every host state change.
    val info = (terminal?.screenInfo ?: NO_INFO).collectOnMain()
    val controls = rememberScreenControls(info, viewport, terminal, acceptsInput, modifiers)
    val claudeFooter by remember(info) { derivedStateOf { info.value.claudeMode != null || info.value.claudeEffort != null } }
    val interruptible by remember(info) { derivedStateOf { info.value.interruptible } }
    val fullscreen by remember(info) { derivedStateOf { info.value.fullscreen } }
    // After "Chat in main session", Claude's input box holds the note, waiting for a question.
    val noteInBox by remember(info) { derivedStateOf { info.value.claudeInput?.startsWith(NOTE_FOR_CLAUDE) == true } }
    // Waved away for this block, here or before the terminal was dropped from the cache or the app restarted.
    val dismissedBlocks by settings.lagNoteDismissed.flow.collectOnMain()
    val lagNoteDismissed = blockId in dismissedBlocks
    val scrollLagged by (terminal?.scrollLagged ?: NOT_LAGGED).collectOnMain()
    val lagNoteOn by settings.scrollLagNote.flow.collectOnMain()

    // Once Claude's footer has shown, keep its strip: hiding it whenever the footer scrolls away
    // would resize a phone-sized terminal, and the redraw could bring the footer straight back.
    var footerSeen by remember(blockId) { mutableStateOf(false) }
    LaunchedEffect(blockId, claudeFooter) { if (claudeFooter) footerSeen = true }

    val meta = blockId?.let { state.blocks[it] }
    val claudeProgram = meta.runsClaude()
    val isClaude = claudeProgram || claudeFooter || footerSeen
    // Only while connected is the status and screen read current: a dropped connection leaves them as they were.
    val live = state.status == ConnStatus.ONLINE && streamState == StreamState.LIVE
    val sideChatAvailable = ready && live && !syncing && !catchingUp && (claudeProgram || claudeFooter || chatShown && isClaude)
    val sideChat = rememberSideChat(viewport, terminal, sideChatAvailable && !chatShown, chatPane?.sideChats)
    val working = foregroundTurn(live, isClaude, info.value, meta?.status, agentWorking(live, meta?.status?.state, interruptible))
    // Stop's one-Escape guard ends with the turn, even while the chat view is closed.
    LaunchedEffect(working) { if (!working) chatPane?.stopSentAt = 0L }
    val touched = rememberKeepScreenOnTouch(viewport, settings, working)
    // Compose's haptics follow the setting app-wide; the terminal view's own (a long press to select) follow it here.
    val haptics by settings.haptics.flow.collectOnMain()
    LaunchedEffect(haptics) { viewport.terminalView.isHapticFeedbackEnabled = haptics }
    // Keep the composer's stream checks; the cover only blocks input during a switch to another pane.
    val waiting = when {
        blockId == null && (win != null || view != null && lastWindow != null) -> "This tab has no terminal"
        streamState == StreamState.ENDED -> "This pane has closed"
        streamState == StreamState.FAILED -> "Can't stream this pane"
        !live || syncing -> "Waiting for the connection…"
        !acceptsInput -> "Loading…"
        else -> null
    }
    val agentPane = meta.runsClaude() || meta?.statuses?.isNotEmpty() == true
    // The chat's decisions live outside this composable: it is at the size where one more local
    // makes the compiler hand ART code its verifier rejects.
    val switchChat = {
        if (chatPane != null) {
            focus.clearFocus()
            keyboard?.hide()
            modifiers.clear()
            chatPane.toggleMode()
        }
    }
    val chatControls = terminalChatControls(model, conn, chatPane, active, programOf(meta), isClaude, switchChat)
    val chat = blockId?.let {
        observeChatFeed(chatControls.host, it, openChatFeed ?: model.chatFeeds::open,
            shouldObserveChatFeed(active, chatPane, chatControls.host, programOf(meta), isClaude),
            initial = paneSwitch.overviewCover?.preview?.takeIf { preview -> preview.id == it }?.chat?.state)
    }
    if (chatPane != null && chat != null && chatPane.queuedMessages.isNotEmpty()) {
        LaunchedEffect(chatPane, chat, working, chatPane.queuedMessages) {
            chatPane.reconcileQueue(chat)
            if (!working && chat.status == ChatFeedStatus.Live && chat.synced) {
                delay(CHAT_QUEUE_SETTLE_MS)
                chatPane.reconcileQueue(chat, settled = true)
            }
        }
    }
    val speechOwner = remember(conn.id, sid, win?.windowId, blockId, chat?.generation) { Any() }
    val speechEnabled = active && chatShown && chat != null &&
        chat.status != ChatFeedStatus.NotConfigured && chat.status !is ChatFeedStatus.Unsupported
    DisposableEffect(model, speechOwner, speechEnabled) {
        onDispose { if (speechEnabled) model.readAloud.stop(speechOwner) }
    }
    if (chatShown) SideEffect { noteChatSupport(chatPane, chat?.status, chatControls.host, programOf(meta)) }
    val chatInput = ChatPaneInput(terminal, conn, chatPane, acceptsInput, paneSwitch, chat?.agent, controls::interrupt)

    fun copy(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("terminal", text))
        // Android 13 and later confirm a copy themselves.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }

    val sessionLabel = view?.label ?: state.sessions.firstOrNull { it.sessionId == sid }?.label
    val tabMeta = win?.let { state.blocks[representativeBlock(it, state.blocks)] }
    val addTab = PaletteCommand("new-tab-current", "New tab", "Current session", listOfNotNull(sessionLabel, conn.config.label)) {
        newTab()
    }
    val splitRight = blockId?.let {
        PaletteCommand("split-right", "Split right", keywords = listOf("horizontal", "pane")) {
            open("Splitting the pane…", "split the pane", { conn.splitBlock(sid, it, "horizontal") })
        }
    }
    val splitDown = blockId?.let {
        PaletteCommand("split-down", "Split down", keywords = listOf("vertical", "pane")) {
            open("Splitting the pane…", "split the pane", { conn.splitBlock(sid, it, "vertical") })
        }
    }
    val fit = PaletteCommand("fit", "Fit to this phone", if (phoneMode) "On" else "Off", listOf("resize")) {
        settings.phoneMode.value = !phoneMode
    }
    val copyScreen = PaletteCommand("copy-screen", "Copy screen", keywords = listOf("clipboard")) {
        copy(terminal?.let { visibleText(it, viewport.terminalView.topRow) }.orEmpty())
    }
    val copyAll = PaletteCommand("copy-all", "Copy all text", keywords = listOf("clipboard", "history")) {
        copy(terminal?.session?.emulator?.screen?.transcriptTextWithFullLinesJoined.orEmpty())
    }
    val reconnect = PaletteCommand("reconnect", "Reconnect", "Current terminal") {
        conn.ensureAlive(force = true)
        terminal?.reconnectNow()
    }
    val closePane = PaletteCommand("close-pane", "Close pane") { paneToClose = blockId }
    val renameTabCommand = PaletteCommand("rename-tab", "Rename tab", keywords = listOf("label", "name")) { requestRenameTab() }
    val closeTabCommand = PaletteCommand("close-tab", "Close tab", keywords = listOf("window")) { requestCloseTab() }

    var agentModel by remember { mutableStateOf<String?>(null) }
    Column(
        // Any touch on the screen counts, the terminal's included: seen on its way down, and left for what it lands on.
        Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) touched()
            }
        }
            .fillMaxSize().background(Rex.bg).statusBarsPadding()
            // A cutout or a navigation bar at the side, as in landscape, keeps off the terminal's columns and the back button.
            .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal)),
    ) {
        val placement = promptPlacement(
            chatShown, chat?.status, live, syncing, ready, acceptsInput, catchingUp, meta?.status?.state,
        )
        // In landscape the rows matter more than the handle; the palette still switches panes.
        val handleShown = paneIds.isNotEmpty() &&
            LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
        val handleVisible by rememberUpdatedState(handleShown && !chatShown)
        val handleHeight by animateDpAsState(if (handleShown) PANE_HANDLE_HEIGHT else 0.dp, Motion.size(), label = "pane handle")
        val workers = remember(state.views[sid]?.windows, state.blocks, conn.id, sid, win?.windowId) {
            selectPaneWorkers(state, conn.id, sid, win?.windowId)
        }
        val showTabOverview = {
            keyboard?.hide()
            overviewShown = true
            onOverview()
        }
        val claudePicker = rememberClaudePicker(chatPane, info,
            chat?.agent?.takeIf { chatShown }?.let { it == "claude" } ?: isClaude,
            chat?.items?.takeIf { chatShown })
        val claudeAgentControls = rememberClaudeAgentControls(claudePicker, info, chatPane, chatInput,
            chatShown && waiting == null && !catchingUp && !working, controls::cycleMode)
        val composerProgram = programOf(meta)
        val useClaudeControls = chatPaneAgent(composerProgram)?.let { it == "claude" } ?: (chat?.agent == "claude" || isClaude)
        val agentControls = rememberAgentControls(composerProgram, terminal, chat?.items.orEmpty(),
            chatShown && acceptsInput && live && ready && waiting == null && !syncing && !catchingUp, working,
            chatPane?.let { it.draft.isNotEmpty() || it.attachments.files.isNotEmpty() || it.attachments.uploading ||
                it.attachments.picking || it.attachments.menu || it.attachments.submissionUnconfirmed } == true)
        SideEffect { agentModel = agentControls?.currentModel?.label }
        val composerControls = if (useClaudeControls) claudeAgentControls else agentControls
        val composerCommands = rememberAgentSlashCommands(composerProgram)
        // A newly selected pane or overview handoff already owns its mode. Only toggles in the same pane pull focus.
        val chatMotion = rememberChatModeMotion(chatShown, startSettled = true, bounds = chatPane?.modeBounds)
        ChatCurtainLayout(chatShown, Modifier.weight(1f).fillMaxWidth(), mode = chatMotion, blurredChat = blurredChat, terminal = {
            // Keep the first and last terminal rows clear of the floating controls.
            PaneSwipe(
                viewport = viewport, windowId = win?.windowId, blockId = blockId,
                previous = swipePrevious, next = swipeNext, metas = state.blocks,
                model = model, host = conn, sessionId = sid,
                terminal = terminal, switch = paneSwitch, selectPane = selectPane,
                active = active, paneOrder = paneIds, tabOrder = windows.map { it.windowId }, orderedTab = orderedTab && nextWindow != null,
                modifier = Modifier.fillMaxSize().padding(top = terminalBarHeight(), bottom = handleHeight)
                    .terminalCurtain(chatShown, chatPane?.modeBounds, viewport::imePaneOffset),
            )
            // The last screen stays while it reconnects, faded so it doesn't pass for current. Not at
            // once: a stream resumed on return reconnects in a few dozen milliseconds, which would flicker.
            val faded = terminal != null && screenFaded(state.status, streamState)
            LaunchedEffect(faded) {
                if (faded) delay(FADE_AFTER_MS)
                viewport.animate().alpha(if (faded) FADED_ALPHA else 1f).setDuration(FADE_MS)
            }
            val noTerminal = blockId == null && (win != null || view != null && lastWindow != null)
            val overlay = when {
                closingTab != null -> "Closing tab…"
                paneClosing -> "Closing pane…"
                waitingForTab -> "Opening a tab…"
                noTerminal -> "This tab has no terminal"
                streamState == StreamState.ENDED -> "This pane has closed"
                streamState == StreamState.FAILED -> "Can't stream this pane"
                // Retries go through connecting and offline in turn: the same words for both keep the pill still.
                state.status != ConnStatus.ONLINE -> "Reconnecting to ${conn.config.label}…"
                streamState == StreamState.RECONNECTING -> "Reconnecting…"
                paneSwitch.loading -> "Loading…"
                !ready -> null
                // Shown ahead of a long snapshot, and usable: new output follows once it is in.
                catchingUp -> "Catching up…"
                else -> opening ?: pendingTarget?.let { "Opening a tab…" }
            }
            StatusOverlay(
                overlay,
                // Only something on its way gets the dots: nothing will come of a closed pane, or a tab with no terminal.
                spinning = !noTerminal && streamState != StreamState.ENDED && streamState != StreamState.FAILED,
                action = if (streamState == StreamState.FAILED) "Retry" to {
                    conn.ensureAlive(force = true)
                    terminal.reconnectNow()
                } else null,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = terminalBarHeight())
                    .terminalControlsFade(chatMotion.progress),
            )
            // Claude in fullscreen keeps no history here to scroll, so once scrolling it lags, say why.
            if (terminal != null && overlay == null && live && !syncing && isClaude && fullscreen && scrollLagged && lagNoteOn && !lagNoteDismissed) {
                ScrollLagNote(
                    onDismiss = { settings.dismissLagNote(terminal.blockId) },
                    onNever = { settings.scrollLagNote.value = false },
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = terminalBarHeight())
                        .terminalControlsFade(chatMotion.progress),
                )
            }
            Box(Modifier.matchParentSize().terminalControlsFade(chatMotion.progress)) {
                if (handleShown) Box(Modifier.align(Alignment.BottomCenter).height(handleHeight).clipToBounds()) {
                    PaneHandle(
                        panes = paneIds,
                        selected = blockId,
                        metas = state.blocks,
                        onSelect = selectPane,
                        onSplit = { splitRight?.run() },
                        canSplit = active && opening == null && splitRight != null,
                        windowId = win?.windowId,
                        workers = workers,
                        workersEnabled = { handleVisible },
                        animateWorkers = { handleVisible && !overviewShown },
                        onWorkers = {
                            val blocked = workers.firstOrNull { it.blocked }
                            if (blocked != null) openTarget(blocked.target) else showTabOverview()
                        },
                    )
                }
                if (!chatShown) PullUpGauge(sideChat.progress, Modifier.align(Alignment.BottomCenter).padding(bottom = handleHeight + 12.dp))
                key(win?.windowId) {
                    PaneMap(
                        panes = placedPanes,
                        selected = blockId,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = terminalBarHeight(), end = 12.dp),
                    )
                }
            }
        }, input = {
            InputPanel(
                pane = chatPane,
                model = model,
                controls = controls,
                info = info,
                claudePicker = claudePicker,
                isClaude = isClaude,
                working = working,
                directTyping = directTyping,
                hint = when {
                    noteInBox -> "Ask Claude about the note…"
                    agentPane -> "Message ${displayProgram(meta).ifBlank { "the agent" }}…"
                    else -> "Run a command…"
                },
                onPaste = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.let(controls::paste)
                },
                onToggleTyping = { directTyping = !directTyping },
                overlay = commandsOverlay,
                waiting = waiting,
                shell = !agentPane && !isClaude,
                composerFocus = composerFocus,
                onTyped = touched,
                covered = chatShown,
                modeBounds = chatPane?.modeBounds,
            )
        }, curtain = {
            if (chatPane != null && chat != null) key(chatPane) {
                val approvalInComposerSlot = placement.hasComposerSlot && placement.composerCovered(info.value.prompt)
                ChatModeLayer(
                    chatShown, chatPane.modeBounds, mode = chatMotion, blurredChat = blurredChat,
                    composer = {
                        if (approvalInComposerSlot) {
                            ChatApprovalBottomSpace(chatPane)
                        } else if (placement.hasComposerSlot) {
                            ChatBottom(chatPane, chatInput, chatShown && acceptsInput,
                                working = working, screen = info.value,
                                controls = composerControls, feed = chat, slashCommands = composerCommands,
                                connectorCommand = "/mcp".takeIf { useClaudeControls || agentControls != null },
                                onReviewTerminal = switchChat, glass = blurredChat, sideChat = sideChat)
                        } else {
                            Spacer(Modifier.navigationBarsPadding().onSizeChanged { chatPane.preview.composerHeight = it.height })
                        }
                    },
                ) { openingElapsed ->
                    ChatCardLayout(Modifier.fillMaxSize(), preview = chatPane.preview, glass = blurredChat, transcript = { cardBelow ->
                        ChatView(
                            chat, chatPane.scroll, working = working,
                            backgroundTask = backgroundTaskLabel(live, isClaude, info.value, meta?.status),
                            onTerminal = { if (chatPane.shown) switchChat() }, onHostSettings = chatControls.editFeed,
                            modifier = Modifier.fillMaxSize(),
                            screen = info,
                            awaitingApproval = placement.transcriptBlocked,
                            composerUnderlay = !cardBelow,
                            images = model.chatFeeds.imagesFor(chatControls.host, blockId),
                            readAloud = model.readAloud.takeIf { speechEnabled }, speechOwner = speechOwner,
                            openingElapsed = openingElapsed,
                            preview = chatPane.preview, glass = blurredChat,
                            controls = composerControls,
                            pendingMessages = visibleQueuedMessages(
                                chatPane.queuedMessages, chat, chatPane.draft, info.value.claudeInput.orEmpty(),
                            ),
                        )
                    }, card = {
                        if (placement.chatLowerOverlay != null) {
                            BottomOverlay(
                                info = info,
                                live = placement.chatLowerLive,
                                blocked = null, scrolledBack = { false }, onJump = {}, onChoose = controls::choose,
                                modifier = if (approvalInComposerSlot) Modifier else Modifier.padding(bottom = 8.dp),
                                mode = placement.chatLowerOverlay,
                                answers = controls.promptAnswers, onReviewInTerminal = switchChat,
                                claudeApprovals = useClaudeControls,
                                chatToolName = chat.takeIf { it.status == ChatFeedStatus.Live }?.items
                                    ?.lastOrNull { it.tool?.status == "running" }?.tool?.name,
                                chatContext = { p -> p.context.ifEmpty { p.recoveredContext } },
                                chatCanChoose = { p -> chatPane.shown && terminal?.streamState?.value == StreamState.LIVE &&
                                    terminal.screenInfo.value.prompt == p },
                                chatPreview = chatPane.preview,
                                chatWorkingDirectory = meta?.pwd,
                            )
                        }
                    })
                }
            }
        }, foreground = {
            BottomOverlay(
                info = info,
                // Chat uses the current stream even when the covered viewport hasn't drawn yet.
                live = placement.floatingLive,
                blocked = meta?.status?.takeIf { it.state == "blocked" && !chatShown }?.let { it.msg ?: "Waiting for you" },
                scrolledBack = { !chatShown && scrolledBack },
                onJump = viewport::scrollToBottom,
                onChoose = controls::choose,
                onHighlight = controls::highlight,
                onTab = controls::goToTab,
                onOwn = controls::answerOwn,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = handleHeight),
                onFyi = { note, action ->
                    terminal?.pressFyi(note, action)
                    viewport.scrollToBottom()
                },
                onReadFyi = { terminal?.readFyi() },
                onSurvey = { survey, answer ->
                    terminal?.answerSurvey(survey, answer)
                    viewport.scrollToBottom()
                },
                mode = placement.floatingOverlay,
                answers = controls.promptAnswers,
                onReviewInTerminal = switchChat.takeIf { chatShown },
                claudeApprovals = chatShown && useClaudeControls,
                chatCanChoose = { (chatPane?.shown == true) == chatShown &&
                    (!chatShown || useClaudeControls || it.agentMenu != null) },
                chatWorkingDirectory = meta?.pwd,
            )
            commandsOverlay.content?.takeUnless { chatShown }?.let { panel ->
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = handleHeight).keepTapsOffTerminal()) { panel() }
            }
        }, topBar = {
            KeepUsageFresh(model, routeActive)
            val program = programOf(meta ?: tabMeta)
            val gauge = rememberAgentGauge(model, target.hostId, program, agentModel)
            TerminalTopBar(
                title = win?.let { windowTitle(it, meta ?: tabMeta) } ?: "Terminal",
                session = chatControls.sessionLabel(sessionLabel?.takeIf { it.isNotBlank() } ?: sid),
                program = program,
                paneCount = blockIds.size,
                workingColor = workingTitleColor(meta.takeIf {
                    live && active && !overviewShown &&
                        (!chatShown || working || backgroundTaskLabel(live, isClaude, info.value, meta?.status) == null)
                }),
                gauge = gauge,
                onUsage = onUsage,
                onBack = onBack,
                onOverview = showTabOverview,
                onPalette = { paletteShown = true },
                onMore = {
                    menuLinks = terminal?.let(::screenLinks).orEmpty()
                    menu = true
                },
                chat = chatShown,
                chatToggle = chatControls.toggle,
                chatProgress = chatMotion.progress.asState(),
            ) {
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    chatControls.toggle?.let { command ->
                        DropdownMenuItem(text = {
                            Column {
                                Text(command.title)
                                command.subtitle?.let { Text(it, color = Rex.textDim, fontSize = 12.sp) }
                            }
                        }, onClick = { menu = false; command.run() })
                    }
                    if (chatShown && !chatControls.host.chatFeedUrl.isNullOrBlank()) {
                        DropdownMenuItem(text = { Text("Edit chat feed") }, onClick = {
                            menu = false
                            chatControls.editFeed()
                        })
                    }
                    DropdownMenuItem(text = { Text(addTab.title) }, enabled = opening == null, onClick = {
                        menu = false
                        addTab.run()
                    })
                    DropdownMenuItem(text = { Text(renameTabCommand.title) }, enabled = win != null, onClick = {
                        menu = false
                        renameTabCommand.run()
                    })
                    DropdownMenuItem(
                        text = { Text(fit.title) },
                        trailingIcon = { if (phoneMode) Icon(Icons.Outlined.Check, "On", tint = Rex.accent) },
                        onClick = { menu = false; fit.run() },
                    )
                    if (!phoneMode) DropdownMenuItem(text = { Text("Reset zoom") }, onClick = { menu = false; viewport.resetZoom() })
                    if (menuLinks.isNotEmpty()) DropdownMenuItem(text = { Text("Open link…") }, onClick = {
                        menu = false
                        linksDialog = menuLinks
                    })
                    listOf(copyScreen, copyAll, reconnect).forEach { command ->
                        DropdownMenuItem(text = { Text(command.title) }, onClick = {
                            menu = false
                            command.run()
                        })
                    }
                    val otherTabs = windows.filter { it.windowId != win?.windowId }
                    if (otherTabs.isNotEmpty()) {
                        HorizontalDivider(color = Rex.divider)
                        otherTabs.forEach { tab ->
                            val otherMeta = state.blocks[representativeBlock(tab, state.blocks)]
                            DropdownMenuItem(
                                text = { TitleText(windowTitle(tab, otherMeta), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = { ProgramIcon(programOf(otherMeta), size = 20.dp) },
                                onClick = {
                                    menu = false
                                    openTarget(Target(conn.id, sid, tab.windowId, null), inTabOrder = true)
                                },
                            )
                        }
                    }
                    HorizontalDivider(color = Rex.divider)
                    DropdownMenuItem(text = { Text(closePane.title, color = Rex.error) }, enabled = blockId != null, onClick = {
                        menu = false
                        closePane.run()
                    })
                    DropdownMenuItem(text = { Text(closeTabCommand.title, color = Rex.error) }, enabled = win != null, onClick = {
                        menu = false
                        closeTabCommand.run()
                    })
                }
            }
        })
        if (rootFeedback == null) ManagementSnackbarHost(feedback)
    }

    ChatOverviewCover(paneSwitch.overviewCover?.preview?.chat)
    if (terminal != null) SideChatSheet(sideChat, terminal, sideChatAvailable, chatInput.takeIf { chatShown })

    LaunchedEffect(paletteShown) { if (paletteShown) touched() }
    ScreenCommandPalette(
        paletteShown, { paletteShown = false }, model, { openTarget(it) }, onSettings, ::newTab,
        current = Target(conn.id, sid, win?.windowId ?: target.windowId, blockId),
        actions = if (paletteShown) buildList {
            if (opening == null) addAll(listOfNotNull(addTab, splitRight, splitDown))
            chatControls.toggle?.let { add(it) }
            addAll(listOf(fit, copyScreen, copyAll, reconnect))
            if (win != null) add(renameTabCommand)
            if (blockId != null) add(closePane)
            if (win != null) add(closeTabCommand)
        } else emptyList(),
    )

    if (overviewShown) {
        TabOverview(
            model, current = Target(conn.id, sid, win?.windowId ?: target.windowId, blockId), liveTerminal = terminal,
            modelName = agentModel,
            onOpen = { next, preview ->
                val cover = preview?.let { OverviewCover(next, it) }
                // Keep the same preview on both sides of a screen replacement.
                paneSwitch.overviewCover = cover
                if (cover != null && (next.hostId != conn.id || next.sessionId != sid)) overviewHandoffs[model] = cover
                overviewShown = false
                openTarget(next)
            },
            onDismiss = { overviewShown = false },
            onUsage = onUsage,
            onMore = {
                overviewShown = false
                menuLinks = terminal?.let(::screenLinks).orEmpty()
                menu = true
            },
            onAddHost = {
                overviewShown = false
                onHosts?.invoke()
            },
            modifier = Modifier.statusBarsPadding().navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
            terminalViewport = viewport,
            currentChat = chat,
            openChatFeed = openChatFeed,
        )
    }

    linksDialog?.let { links -> LinksDialog(links, context, onDismiss = { linksDialog = null }) }

    tabToRename?.let { tab ->
        val name = tab.label?.takeIf { it.isNotBlank() } ?: windowTitle(tab, meta)
        RenameDialog("Rename tab", name, onDismiss = { tabToRename = null }) { label ->
            tabToRename = null
            scope.launch { renameTab(context, conn, sid, tab.windowId, label) }
        }
    }
    tabToClose?.let { tab ->
        CloseManagementDialog("tab", conn.config.label, onDismiss = { tabToClose = null }) { confirmCloseTab(tab) }
    }
    paneToClose?.let { bid -> ClosePaneDialog(onDismiss = { paneToClose = null }) { confirmClosePane(bid) } }
}

internal suspend fun renameTab(context: Context, conn: HostConnection, sessionId: String, windowId: String, label: String) {
    attempt(context, conn, "rename the tab") { conn.setWindowLabel(sessionId, windowId, label) }
}

internal suspend fun closePane(
    context: Context, model: AppModel, feedback: ManagementFeedback, conn: HostConnection, sessionId: String, blockId: String,
): Boolean {
    if (attempt(context, conn, "close the pane") { conn.closeBlock(sessionId, blockId, undoable = true) } == null) return false
    model.dropTerminal(conn, blockId)
    feedback.showClose(context, "Pane closed", undoOn = conn)
    return true
}

@Composable
internal fun ClosePaneDialog(onDismiss: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Close this pane?") },
        text = { Text("The program running in it will be ended.") },
        confirmButton = { TextButton(onClick = onClose) { Text("Close", color = Rex.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

internal suspend fun closeTab(
    context: Context,
    model: AppModel,
    feedback: ManagementFeedback,
    conn: HostConnection,
    sessionId: String,
    tab: WindowView,
    onClosed: () -> Unit = {},
): Boolean {
    if (attempt(context, conn, "close the tab") { conn.closeWindow(sessionId, tab.windowId, undoable = true) } == null) return false
    tab.terminalBlocks.forEach { model.dropTerminal(conn, it.blockId) }
    onClosed()
    feedback.showClose(context, "Tab closed", undoOn = conn)
    return true
}

@Composable
private fun rememberScreenControls(
    info: State<ScreenInfo>, viewport: TerminalViewport, terminal: RemoteTerminal?,
    acceptsInput: Boolean, modifiers: StickyModifiers,
): TerminalControls {
    val answers = rememberPromptAnswers(info, terminal)
    return remember(terminal, acceptsInput, answers) {
        TerminalControls(ScreenSink(viewport, terminal.takeIf { acceptsInput }), modifiers, answers)
    }
}

/** Input from the screen's controls goes to the terminal, which then shows its live screen again. */
private class ScreenSink(private val viewport: TerminalViewport, private val terminal: RemoteTerminal?) : TerminalSink {
    override fun key(code: Int, ctrl: Boolean, alt: Boolean, shift: Boolean) = sent {
        val remote = terminal?.let { remoteKey(code, ctrl, alt, shift) }
        if (remote != null) terminal.sendKey(remote) else viewport.sendKey(code, ctrl, alt, shift)
    }
    override fun bytes(bytes: ByteArray) = sent { terminal?.typeBytes(bytes) }
    override fun typeHeld(text: String, ctrl: Boolean, alt: Boolean, shift: Boolean) = sent {
        terminal?.typeBytes(viewport.encodeTyped(text, ctrl, alt, shift) ?: typedBytes(text, ctrl = ctrl, alt = alt))
    }
    override fun paste(text: String) = sent { terminal?.paste(text) }
    override fun choose(prompt: ScreenPrompt, option: PromptOption) =
        terminal?.choose(prompt, option).also { viewport.scrollToBottom() }
    override fun highlight(prompt: ScreenPrompt, option: PromptOption) = sent { terminal?.highlight(prompt, option) }
    override fun goToTab(prompt: ScreenPrompt, index: Int) = sent { terminal?.goToTab(prompt, index) }
    override fun answerOwn(prompt: ScreenPrompt, text: String) =
        terminal?.answerOwn(prompt, text).also { viewport.scrollToBottom() }

    private inline fun sent(send: () -> Unit) {
        send()
        viewport.scrollToBottom()
    }
}

private const val FADED_ALPHA = 0.45f
private const val FADE_MS = 250L
private const val FADE_AFTER_MS = 700L
