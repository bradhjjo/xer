package com.jeffarese.rexmobile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.VerticalAlignmentLine
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.jeffarese.rexmobile.chat.ChatFeed
import com.jeffarese.rexmobile.chat.ChatFeedStatus
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.KeepScreenOn
import com.jeffarese.rexmobile.model.programOf
import com.jeffarese.rexmobile.model.runsClaude
import com.jeffarese.rexmobile.rex.StreamState
import com.jeffarese.rexmobile.rex.WindowView
import com.jeffarese.rexmobile.terminal.AnswerDelivery
import com.jeffarese.rexmobile.terminal.ClaudeSurvey
import com.jeffarese.rexmobile.terminal.FyiAction
import com.jeffarese.rexmobile.terminal.FyiNote
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.RemoteKey
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import com.jeffarese.rexmobile.terminal.SurveyAnswer
import com.jeffarese.rexmobile.terminal.TerminalViewport
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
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
    val conn = model.connection(target.hostId)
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
    val sessionGone = view == null && state.status == ConnStatus.ONLINE && state.sessions.none { it.sessionId == sid }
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
    val win = closingTab ?: nextWindow ?: currentWindow ?: when {
        view?.windows == null || waitingForTab -> lastWindow
        windowId.isEmpty() -> windows.firstOrNull { it.windowId == view.activeWindowId } ?: windows.firstOrNull()
        resolvedWindow -> windows.firstOrNull()
        else -> null
    }
    val selectedBlock = if (nextWindow != null) requested.blockId else chosenBlock.takeIf { win?.windowId == windowId }
    SideEffect {
        if (routeActive && closingTab == null && !sessionGone && win != null && !waitingForTab) {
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
    val active = routeActive && !sessionGone && closingTab == null && !paneClosing && !waitingForTab
    LaunchedEffect(routeActive, sessionGone, closingTab) {
        if (routeActive && sessionGone && closingTab == null) onBack()
    }

    val settings = model.settings
    val chatPane = blockId?.let { remember(model, conn.id, it) { model.paneChats.getOrCreate(conn.id, it) } }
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
            if (attempt(context, conn, "close the pane") { conn.closeBlock(sid, bid, undoable = true) } != null) {
                model.dropTerminal(bid)
                feedback.showClose(context, "Pane closed", undoOn = conn)
            } else if (closingPane == bid) closingPane = null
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

    val terminal = remember(blockId, active) {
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
            model.visibleBlockId = terminal.blockId
            conn.markSeen(terminal.blockId)
        }
        onDispose {
            if (active && terminal != null) {
                if (terminal.view === viewport.terminalView) {
                    terminal.beforeFrameReplacement = null
                    terminal.displayAcceptsInput = null
                    terminal.view = null
                    terminal.setPhoneSized(false)
                    if (model.visibleBlockId == terminal.blockId) model.visibleBlockId = null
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
    val status = meta?.status
    val claudeProgram = meta.runsClaude()
    val isClaude = claudeProgram || claudeFooter || footerSeen
    // Only while connected is the status and screen read current: a dropped connection leaves them as they were.
    val live = state.status == ConnStatus.ONLINE && streamState == StreamState.LIVE
    val sideChatAvailable = !chatShown && ready && live && !syncing && !catchingUp && (claudeProgram || claudeFooter)
    val sideChat = rememberSideChat(viewport, terminal, sideChatAvailable)
    val working = foregroundTurn(live, isClaude, info.value, status, agentWorking(live, status?.state, interruptible))
    // Stop's one-Escape guard ends with the turn, even while the chat view is closed.
    LaunchedEffect(working) { if (!working) chatPane?.stopSentAt = 0L }
    val keepScreenOn by settings.keepScreenOn.flow.collectOnMain()
    // A touch or a key restarts the time an agent's work keeps the screen on. Read only by the effect,
    // so a touch doesn't redraw the screen.
    val lastTouch = remember { MutableStateFlow(SystemClock.uptimeMillis()) }
    val touched = { lastTouch.value = SystemClock.uptimeMillis() }
    viewport.onTyped = touched
    LaunchedEffect(working, keepScreenOn) {
        lastTouch.collectLatest { t ->
            val left = keepScreenOnFor(keepScreenOn, working, SystemClock.uptimeMillis() - t)
            viewport.keepScreenOn = left > 0
            if (left in 1 until Long.MAX_VALUE) {
                delay(left)
                viewport.keepScreenOn = false
            }
        }
    }
    // Compose's haptics follow the setting app-wide; the terminal view's own (a long press to select) follow it here.
    val haptics by settings.haptics.flow.collectOnMain()
    LaunchedEffect(haptics) { viewport.terminalView.isHapticFeedbackEnabled = haptics }
    DisposableEffect(viewport) { onDispose { viewport.keepScreenOn = false } }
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
    val chat = blockId?.let {
        observeChatFeed(conn.config, it, openChatFeed ?: model.chatFeeds::open,
            shouldObserveChatFeed(active, chatPane, conn.config, programOf(meta), isClaude),
            initial = paneSwitch.overviewCover?.preview?.takeIf { preview -> preview.id == it }?.chat?.state)
    }
    val speechOwner = remember(conn.id, sid, win?.windowId, blockId, chat?.generation) { Any() }
    val speechEnabled = active && chatShown && chat != null &&
        chat.status != ChatFeedStatus.NotConfigured && chat.status !is ChatFeedStatus.Unsupported
    DisposableEffect(model, speechOwner, speechEnabled) {
        onDispose { if (speechEnabled) model.readAloud.stop(speechOwner) }
    }
    if (chatShown) SideEffect { noteChatSupport(chatPane, chat?.status, conn.config, programOf(meta)) }
    val switchChat = {
        if (chatPane != null) {
            focus.clearFocus()
            keyboard?.hide()
            modifiers.clear()
            chatPane.toggleMode()
        }
    }
    val chatToggle = chatPane?.let {
        chatViewCommand(chatShown, chatUnavailable(it, conn.config, programOf(meta), isClaude), switchChat)
    }
    val chatInput = ChatPaneInput(terminal, conn, chatPane, acceptsInput, paneSwitch, chat?.agent, controls)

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
        // Terminal
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // In landscape the rows matter more than the handle; the palette still switches panes.
            val handleShown = paneIds.isNotEmpty() &&
                LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
            val handleHeight by animateDpAsState(if (handleShown) PANE_HANDLE_HEIGHT else 0.dp, Motion.size(), label = "pane handle")
            // Keep the first and last terminal rows clear of the floating controls.
            PaneSwipe(
                viewport = viewport, windowId = win?.windowId, blockId = blockId,
                previous = swipePrevious, next = swipeNext, metas = state.blocks,
                model = model, host = conn, sessionId = sid,
                terminal = terminal, switch = paneSwitch, selectPane = selectPane,
                active = active, paneOrder = paneIds, tabOrder = windows.map { it.windowId }, orderedTab = orderedTab && nextWindow != null,
                modifier = Modifier.fillMaxSize().padding(top = TERMINAL_BAR_HEIGHT, bottom = handleHeight)
                    .then(if (chatShown) Modifier.clearAndSetSemantics { } else Modifier),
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
                action = if (streamState == StreamState.FAILED && terminal != null) "Retry" to {
                    conn.ensureAlive(force = true)
                    terminal.reconnectNow()
                } else null,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = TERMINAL_BAR_HEIGHT),
            )
            // Claude in fullscreen keeps no history here to scroll, so once scrolling it lags, say why.
            if (terminal != null && overlay == null && live && !syncing && isClaude && fullscreen && scrollLagged && lagNoteOn && !lagNoteDismissed) {
                ScrollLagNote(
                    onDismiss = { settings.dismissLagNote(terminal.blockId) },
                    onNever = { settings.scrollLagNote.value = false },
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = TERMINAL_BAR_HEIGHT),
                )
            }
            // Over the live viewport and pane handle, without changing the viewport owner.
            if (chatPane != null && chat != null) key(chatPane) {
                ChatModeLayer(chatShown, chatPane.modeBounds, fromOverview = paneSwitch.overviewCover?.preview?.chat != null) { openingElapsed ->
                    ChatCardLayout(Modifier.fillMaxSize(), preview = chatPane.preview, transcript = { cardBelow ->
                        ChatView(
                            chat, chatPane.scroll, working = if (backgroundTaskLabel(live, isClaude, info.value, status) != null)
                                working else status?.state == "working" && live,
                            backgroundTask = backgroundTaskLabel(live, isClaude, info.value, status),
                            onTerminal = { if (chatPane.shown) switchChat() }, onHostSettings = onHosts,
                            modifier = Modifier.fillMaxSize(),
                            screen = info,
                            awaitingApproval = live && status?.state == "blocked",
                            composerUnderlay = !cardBelow,
                            images = model.chatFeeds.imagesFor(conn.config, blockId),
                            readAloud = model.readAloud.takeIf { speechEnabled }, speechOwner = speechOwner,
                            openingElapsed = openingElapsed,
                            preview = chatPane.preview,
                        )
                    }, card = {
                        if (chat.status != ChatFeedStatus.NotConfigured && chat.status !is ChatFeedStatus.Unsupported) {
                            BottomOverlay(
                                info = info,
                                live = chatShown && live && !syncing && acceptsInput && !catchingUp,
                                blocked = null, scrolledBack = { false }, onJump = {}, onChoose = controls::choose,
                                modifier = Modifier.background(ChatLook.panel),
                                promptsOnly = true, chatApprovalsOnly = true,
                                answers = controls.promptAnswers, onReviewInTerminal = switchChat,
                                claudeApprovals = isClaude || chat.agent == "claude",
                                chatToolName = chat.takeIf { it.status == ChatFeedStatus.Live }?.items
                                    ?.lastOrNull { it.tool?.status == "running" }?.tool?.name,
                                chatContext = { p -> p.context.ifEmpty { p.recoveredContext } },
                                chatCanChoose = { p -> chatPane.shown && terminal?.streamState?.value == StreamState.LIVE &&
                                    terminal.screenInfo.value.prompt == p },
                                chatPreview = chatPane.preview,
                            )
                        }
                    })
                }
            }
            BottomOverlay(
                info = info,
                // Chat uses the current stream even when the covered viewport hasn't drawn yet.
                live = live && !syncing && (ready || chatShown && acceptsInput && !catchingUp),
                blocked = status?.takeIf { it.state == "blocked" && !chatShown }?.let { it.msg ?: "Waiting for you" },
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
                promptsOnly = chatShown,
                answers = controls.promptAnswers,
                onReviewInTerminal = switchChat.takeIf { chatShown },
                chatCanChoose = { (chatPane?.shown == true) == chatShown },
                approvalsInChatBottom = chatShown && chat?.status != ChatFeedStatus.NotConfigured &&
                    chat?.status !is ChatFeedStatus.Unsupported,
            )
            commandsOverlay.content?.takeUnless { chatShown }?.let { panel ->
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = handleHeight).keepTapsOffTerminal()) { panel() }
            }
            androidx.compose.animation.AnimatedVisibility(
                // The chat covers the handle's strip; switching panes waits for Terminal view.
                handleShown && !chatShown, Modifier.align(Alignment.BottomCenter).height(handleHeight).clipToBounds(),
                enter = fadeIn(Motion.fade()), exit = fadeOut(Motion.fade()),
            ) {
                key(win?.windowId) {
                    PaneHandle(
                        panes = paneIds,
                        selected = blockId,
                        metas = state.blocks,
                        onSelect = selectPane,
                        onSplit = { splitRight?.run() },
                        canSplit = active && opening == null && splitRight != null,
                    )
                }
            }
            if (!chatShown) PullUpGauge(sideChat.progress, Modifier.align(Alignment.BottomCenter).padding(bottom = handleHeight + 12.dp))
            key(win?.windowId) {
                PaneMap(
                    panes = placedPanes,
                    selected = blockId,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = TERMINAL_BAR_HEIGHT, end = 12.dp),
                )
            }
            KeepUsageFresh(model, routeActive)
            val gauge = rememberAgentGauge(model, target.hostId, programOf(meta ?: tabMeta))
            TerminalTopBar(
                title = win?.let { windowTitle(it, tabMeta) } ?: "Terminal",
                session = sessionLabel?.takeIf { it.isNotBlank() } ?: sid,
                program = programOf(tabMeta),
                paneCount = blockIds.size,
                workingColor = workingTitleColor(meta.takeIf {
                    live && active && !overviewShown &&
                        (!chatShown || working || backgroundTaskLabel(live, isClaude, info.value, status) == null)
                }),
                gauge = gauge,
                onUsage = onUsage,
                onBack = onBack,
                onOverview = {
                    keyboard?.hide()
                    overviewShown = true
                    onOverview()
                },
                onPalette = { paletteShown = true },
                onMore = {
                    menuLinks = terminal?.let(::screenLinks).orEmpty()
                    menu = true
                },
                modifier = Modifier.align(Alignment.TopCenter),
                chat = chatShown,
                chatToggle = chatToggle,
                chatModeBounds = chatPane?.modeBounds,
            ) {
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    chatToggle?.let { command ->
                        DropdownMenuItem(text = {
                            Column {
                                Text(command.title)
                                command.subtitle?.let { Text(it, color = Rex.textDim, fontSize = 12.sp) }
                            }
                        }, onClick = { menu = false; command.run() })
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
        }

        val claudePicker = rememberClaudePicker(model, blockId, info,
            chat?.agent?.takeIf { chatShown }?.let { it == "claude" } ?: isClaude,
            chat?.items?.takeIf { chatShown })
        AnimatedContent(chatShown, transitionSpec = chatInputTransition(fromOverview = paneSwitch.overviewCover?.preview?.chat != null),
            label = "pane input") { showChat ->
            if (showChat && chatPane != null) {
                when (chat?.status) {
                    ChatFeedStatus.NotConfigured, is ChatFeedStatus.Unsupported ->
                        Spacer(Modifier.navigationBarsPadding().onSizeChanged { chatPane.preview.composerHeight = it.height })
                    else -> ChatBottom(chatPane, chatInput, chatShown && active,
                        awaitingApproval = chatShown && live && !syncing && acceptsInput && !catchingUp &&
                            info.value.prompt?.claudeQuestion == false,
                        working = working, screen = info.value,
                        picker = claudePicker.takeIf { chat?.agent?.let { it == "claude" } ?: isClaude },
                        pickerEnabled = waiting == null && !catchingUp && chatInput.canStop(info.value))

                }
            } else InputPanel(
                blockId = blockId,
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
                waiting = if (chatShown) "Chat view is open" else waiting,
                shell = !agentPane && !isClaude,
                composerFocus = composerFocus,
                onTyped = touched,
            )
        }
        if (rootFeedback == null) ManagementSnackbarHost(feedback)
    }

    ChatOverviewCover(paneSwitch.overviewCover?.preview?.chat)
    if (terminal != null) SideChatSheet(sideChat, terminal, sideChatAvailable)

    LaunchedEffect(paletteShown) { if (paletteShown) touched() }
    ScreenCommandPalette(
        paletteShown, { paletteShown = false }, model, { openTarget(it) }, onSettings, ::newTab,
        current = Target(conn.id, sid, win?.windowId ?: target.windowId, blockId),
        actions = if (paletteShown) buildList {
            if (opening == null) addAll(listOfNotNull(addTab, splitRight, splitDown))
            chatToggle?.let { add(it) }
            addAll(listOf(fit, copyScreen, copyAll, reconnect))
            if (win != null) add(renameTabCommand)
            if (blockId != null) add(closePane)
            if (win != null) add(closeTabCommand)
        } else emptyList(),
    )

    if (overviewShown) {
        TabOverview(
            model, current = Target(conn.id, sid, win?.windowId ?: target.windowId, blockId), liveTerminal = terminal,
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
    paneToClose?.let { bid ->
        AlertDialog(
            onDismissRequest = { paneToClose = null },
            title = { Text("Close this pane?") },
            text = { Text("The program running in it will be ended.") },
            confirmButton = { TextButton(onClick = { confirmClosePane(bid) }) { Text("Close", color = Rex.error) } },
            dismissButton = { TextButton(onClick = { paneToClose = null }) { Text("Cancel") } },
        )
    }
}

private val TERMINAL_BAR_HEIGHT = 56.dp

/**
 * The terminal's top bar. The tab overview shows the same bar, with ✕ in place of ‹, so its title
 * and ⋯ stay exactly where they were when it opens.
 */
@Composable
internal fun TerminalTopBar(
    title: String,
    session: String,
    program: String,
    onBack: () -> Unit,
    onOverview: () -> Unit,
    onPalette: (() -> Unit)?,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    backIcon: ImageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
    backLabel: String = "Back",
    titleLabel: String = "Open tab overview",
    moreEnabled: Boolean = true,
    workingColor: Color? = null,
    chat: Boolean = false,
    gauge: AgentGauge? = null,
    onUsage: () -> Unit = {},
    paneCount: Int = 1,
    chatToggle: PaletteCommand? = null,
    chatModeBounds: ChatModeBounds? = null,
    menu: @Composable () -> Unit = {},
) {
    // Keep one icon animation alive when switching from one header to the other.
    val icon = if (chatToggle != null) chatModeIconProgress(chat) else null
    if (chat) {
        ChatHeader(title, session, program, onBack, onOverview, onPalette, onMore, modifier, workingColor,
            gauge, onUsage, paneCount, modeButton = { size ->
                if (chatToggle != null && icon != null) ChatModeButton(chatToggle, true, chatModeBounds, icon,
                    size, size, ChatLook.composerButton, ChatLook.text, workingColor)
            }, menu = menu)
        return
    }
    Row(
        modifier.fillMaxWidth().height(TERMINAL_BAR_HEIGHT)
            .then(if (onPalette != null) Modifier.pullForPalette(onOpen = onPalette) else Modifier)
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Box(Modifier.size(40.dp).background(Rex.surfaceHigh, CircleShape), contentAlignment = Alignment.Center) {
                Icon(backIcon, backLabel, tint = Rex.text)
            }
        }
        Row(
            Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(12.dp)).background(Rex.bg)
                .clickable(role = Role.Button, onClickLabel = titleLabel, onClick = onOverview)
                .semantics {
                    if (paneCount > 1) {
                        stateDescription = if (workingColor != null) "Working, $paneCount panes" else "$paneCount panes"
                    } else if (workingColor != null) {
                        stateDescription = "Working"
                    }
                }
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TopBarProgramIcon(program, paneCount)
            Column(Modifier.weight(1f)) {
                TitleText(
                    title, color = Rex.text, fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TitleText(
                        session, color = Rex.textDim, fontSize = 12.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(Icons.Outlined.ExpandMore, null, tint = Rex.textDim, modifier = Modifier.size(16.dp))
                }
            }
        }
        gauge?.let { UsageGaugeButton(it, onUsage) }
        if (chatToggle != null && icon != null) ChatModeButton(chatToggle, false, chatModeBounds, icon,
            48.dp, 40.dp, Rex.surfaceHigh, Rex.text, workingColor)
        Box {
            IconButton(onClick = onMore, enabled = moreEnabled) {
                Box(Modifier.size(40.dp).background(Rex.surfaceHigh, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.MoreHoriz, "More", tint = Rex.text)
                }
            }
            menu()
        }
    }
}

/** The backing cards peek into the row's existing spacing without moving the title. */
@Composable
internal fun TopBarProgramIcon(program: String, paneCount: Int) {
    val size = 28.dp
    val layers = stackLayers(paneCount)
    if (layers == 0) {
        ProgramIcon(program, size = size)
    } else {
        val shape = RoundedCornerShape(size * 0.27f)
        Box(Modifier.size(size)) {
            for (layer in layers downTo 1) {
                val offset = 3.dp * layer
                Box(
                    Modifier.offset(x = offset, y = -offset).size(size)
                        .background(Rex.surfaceHigh.copy(alpha = 0.7f), shape)
                        .border(1.dp, Rex.divider.copy(alpha = 0.6f), shape),
                )
            }
            ProgramIcon(program, size = size)
        }
    }
}

/** A tab with multiple panes shows up to two backing cards. */
internal fun stackLayers(paneCount: Int): Int = when {
    paneCount <= 1 -> 0
    paneCount == 2 -> 1
    else -> 2
}

internal suspend fun renameTab(context: Context, conn: HostConnection, sessionId: String, windowId: String, label: String) {
    attempt(context, conn, "rename the tab") { conn.setWindowLabel(sessionId, windowId, label) }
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
    tab.terminalBlocks.forEach { model.dropTerminal(it.blockId) }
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

/** True when the menu's highlighted option takes a typed answer, as Claude's "Type something." does: the message box fills it. */
internal fun ScreenPrompt.awaitsText(): Boolean =
    options.firstOrNull { it.selected }?.let { it.role == PromptOption.Role.OWN || it.label.startsWith("Type something", ignoreCase = true) } == true

/**
 * Esc and Shift+Tab go to the server as key events, which it encodes for the program's keyboard
 * mode (Claude Code turns on the Kitty protocol). As typed bytes, an Esc could also run into the
 * next bytes typed and be read as Alt plus that key. Other keys stay as bytes, which batch better.
 */
internal fun remoteKey(code: Int, ctrl: Boolean, alt: Boolean, shift: Boolean): RemoteKey? {
    val base = when {
        code == KeyEvent.KEYCODE_ESCAPE -> RemoteKey.ESCAPE
        code == KeyEvent.KEYCODE_TAB && shift -> RemoteKey.TAB
        else -> return null
    }
    val mods = listOfNotNull("shift".takeIf { shift }, "ctrl".takeIf { ctrl }, "alt".takeIf { alt }).joinToString("+")
    return base.copy(mods = mods, text = if (mods.isEmpty()) base.text else "")
}

/** Links in the terminal's text and history, newest first. */
private fun screenLinks(terminal: RemoteTerminal): List<String> {
    val emu = terminal.session.emulator ?: return emptyList()
    val screen = emu.screen
    val text = screen.getSelectedText(0, -screen.activeTranscriptRows, emu.mColumns, emu.mRows, true, false)
    return findLinks(text.lines(), emu.mColumns)
}

/**
 * Whether the pane's program is busy, which keeps the screen on and turns Send into Stop: it says
 * it is working, or the screen offers to interrupt it. Only while [live] (host online, stream live):
 * after a drop the last status and screen read stay, and would keep the screen on until the user left.
 */
internal fun agentWorking(live: Boolean, state: String?, interruptible: Boolean): Boolean =
    live && (state == "working" || interruptible)

/** How long an agent's work keeps the screen on after the last touch or key: a phone left on a long run still goes dark. */
internal const val WORKING_AWAKE_MS = 10 * 60_000L

/**
 * How much longer the terminal keeps the screen on, [sinceTouch] ms after the user last touched it or
 * typed: [Long.MAX_VALUE] for as long as it shows, 0 for not at all. While an agent is [working] it is
 * until [WORKING_AWAKE_MS] after that touch; then the system's own timeout applies.
 */
internal fun keepScreenOnFor(setting: KeepScreenOn, working: Boolean, sinceTouch: Long): Long = when (setting) {
    KeepScreenOn.ALWAYS -> Long.MAX_VALUE
    KeepScreenOn.NEVER -> 0
    KeepScreenOn.WORKING -> if (working) (WORKING_AWAKE_MS - sinceTouch).coerceAtLeast(0) else 0
}

/**
 * What the Claude strip shows for its mode or effort: the value [read] from the screen, else the
 * [last] known one. While a prompt [covered] Claude's footer the last known one comes first, as the
 * only effort left on screen then may be the welcome banner's, from before any change.
 */
internal fun stripValue(read: String?, last: String?, covered: Boolean): String? =
    if (covered) last ?: read else read ?: last

private const val FADED_ALPHA = 0.45f
private const val FADE_MS = 250L
private const val FADE_AFTER_MS = 700L

/** Whether the screen on show is out of date because its host or stream is reconnecting. */
internal fun screenFaded(host: ConnStatus, stream: StreamState?): Boolean =
    host != ConnStatus.ONLINE || stream == StreamState.RECONNECTING

/** The terminal a tab opens to: its zoomed one, else its focused one, else its first. */
internal fun shownBlock(w: WindowView): String? {
    val ids = w.terminalBlocks.map { it.blockId }
    return w.zoomedBlockId?.takeIf { it in ids } ?: w.focusedBlockId?.takeIf { it in ids } ?: ids.firstOrNull()
}

/**
 * Where the input panel puts its panel of every command: over the bottom of the terminal, which
 * keeps its size, rather than in the panel, which would push the terminal up and resize it.
 */
internal class CommandsOverlay {
    var content by mutableStateOf<(@Composable () -> Unit)?>(null)
}

/**
 * The controls under the terminal: Claude's strip or command suggestions, the key bar, and the
 * message box. With an [overlay] to show it in, the strip can open every command at once, and
 * suggestions for a command being typed show there while the strip is hidden.
 *
 * @param waiting why input waits, such as the screen not being known to be current: what would be
 *   sent could land on a menu that turned up meanwhile, or be lost. Send and the keys are then
 *   dimmed and inert, and the message box keeps its text. Null when input goes through.
 * @param shell the pane runs a shell, so the keyboard leaves case and spelling alone.
 * @param composerFocus focuses the message box, as when leaving direct typing.
 * @param onTyped is told of each change to the message box, as the user being there.
 */
@Composable
internal fun InputPanel(
    blockId: String?,
    model: AppModel,
    controls: TerminalControls,
    info: State<ScreenInfo>,
    isClaude: Boolean,
    working: Boolean,
    directTyping: Boolean,
    hint: String,
    onPaste: () -> Unit,
    onToggleTyping: () -> Unit,
    overlay: CommandsOverlay? = null,
    waiting: String? = null,
    shell: Boolean = false,
    composerFocus: FocusRequester? = null,
    onTyped: () -> Unit = {},
    claudePicker: ClaudePickerState = rememberClaudePicker(model, blockId, info, isClaude),
) {
    var draft by remember(blockId) {
        val saved = blockId?.let { model.drafts[it] }.orEmpty()
        mutableStateOf(TextFieldValue(saved, TextRange(saved.length)))
    }
    fun updateDraft(v: TextFieldValue) {
        if (v.text != draft.text) onTyped()
        draft = v
        if (blockId != null) {
            if (v.text.isEmpty()) model.drafts.remove(blockId) else model.drafts[blockId] = v.text
        }
    }
    // While a menu is on screen its Enter (and Shift+Tab) answers it, so what would send them waits,
    // except when the highlighted option is one the user answers in words, such as "Type something.".
    val menuOpen by remember(info) {
        derivedStateOf { info.value.prompt?.let { it.kind == ScreenPrompt.Kind.MENU && !it.awaitsText() } == true }
    }
    // Keep Claude’s last permission mode while a dialog hides its footer.
    var lastMode by remember(blockId) { mutableStateOf(blockId?.let { model.modes[it] }) }
    LaunchedEffect(blockId, info) {
        snapshotFlow { info.value }.collect { i ->
            if (i.prompt != null) return@collect
            i.claudeMode?.let { m ->
                lastMode = m
                if (blockId != null) model.modes[blockId] = m
            }
        }
    }
    val ready = waiting == null
    /** Paste [text] and press Enter, unless a menu would take that Enter as its answer. True if it was sent. */
    fun send(text: String): Boolean {
        if (!ready || (text.isNotEmpty() && menuOpen)) return false
        controls.submit(text)
        if (isClaude) claudePicker.sent(text)
        return true
    }
    // A command that ends the conversation, or Claude itself, waiting for the user to confirm it, and
    // whether it was picked from what the box suggested, which empties the box once it is sent. One
    // picked from every command leaves a message being written where it is.
    var confirming by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val stripShown by model.settings.claudeStripShown.flow.collectOnMain()
    val stripItems by model.settings.stripItems.flow.collectOnMain()
    val strip = remember(stripItems) { stripItems?.filter { it in STRIP_IDS } ?: DEFAULT_STRIP }
    var allCommands by remember(blockId) { mutableStateOf(false) }
    val suggestions = if (isClaude && !directTyping) slashSuggestions(draft.text) else null
    // A command being typed brings its suggestions up even while the strip is hidden.
    val commandsShown = allCommands && isClaude && !directTyping && (stripShown || suggestions != null)
    BackHandler(commandsShown) { allCommands = false }
    val sendEnabled = !menuOpen && ready
    fun command(text: String) {
        if (text in CONFIRMED_COMMANDS) confirming = text to false else send(text)
    }
    fun pick(s: Suggestion) {
        val typed = suggestions != null
        if (!s.send) updateDraft(TextFieldValue(s.text, TextRange(s.text.length)))
        else if (s.text in CONFIRMED_COMMANDS) confirming = s.text to typed
        else if (send(s.text) && typed) updateDraft(TextFieldValue())
    }
    val toggleCommands = if (overlay == null) null else ({ allCommands = !allCommands })
    // With the strip hidden, suggestions show over the terminal: a row turning up in this panel would
    // shrink a terminal sized to the phone, and make the program redraw for every "/" typed.
    val suggestionsOver = suggestions != null && !stripShown && overlay != null

    if (overlay != null) {
        val panel: (@Composable () -> Unit)? = if (!commandsShown && !suggestionsOver) null else {
            {
                Column {
                    if (commandsShown) CommandPanel(suggestions ?: ALL_COMMANDS, sendEnabled = sendEnabled, onPick = { s ->
                        allCommands = false
                        pick(s)
                    })
                    if (suggestionsOver && suggestions != null) {
                        Column(Modifier.fillMaxWidth().background(Rex.surface)) {
                            HorizontalDivider(thickness = 0.5.dp, color = Rex.divider)
                            SlashSuggestions(suggestions, sendEnabled = sendEnabled, expanded = commandsShown, onExpand = toggleCommands, onPick = ::pick)
                        }
                    }
                }
            }
        }
        SideEffect { overlay.content = panel }
        DisposableEffect(overlay) { onDispose { overlay.content = null } }
    }

    Column(Modifier.fillMaxWidth().background(Rex.surface).imePadding().navigationBarsPadding()) {
        HorizontalDivider(thickness = 0.5.dp, color = Rex.divider)
        if (suggestions != null && !suggestionsOver) {
            SlashSuggestions(suggestions, sendEnabled = sendEnabled, expanded = commandsShown, onExpand = toggleCommands, onPick = ::pick)
        } else if (isClaude && stripShown) {
            val covered = info.value.prompt != null
            ClaudeBar(
                mode = stripValue(info.value.claudeMode, lastMode, covered),
                effort = claudePicker.effort,
                onCycleMode = { if (sendEnabled) controls.cycleMode() },
                onEffort = { send("/effort $it") },
                onCommand = ::command,
                enabled = sendEnabled,
                disabledReason = waiting,
                expanded = commandsShown,
                onExpand = toggleCommands,
                items = strip,
            )
        }
        // The strip's mode chip sends Shift+Tab for Claude, so while it shows the bar keeps its room for other keys.
        // Taken off the strip, the mode is back to the bar's Shift+Tab.
        val hiddenKeys by model.settings.hiddenKeys.flow.collectOnMain()
        val keyOrder by model.settings.keyOrder.flow.collectOnMain()
        val keys = remember(hiddenKeys, keyOrder) { model.settings.shownKeys(KEY_BAR_IDS) }
        KeyBar(
            controls, directTyping, onPaste, onToggleTyping, shiftTab = !(isClaude && stripShown && STRIP_MODE in strip), keys = keys,
            stripShown = stripShown,
            onToggleStrip = if (isClaude) ({ model.settings.claudeStripShown.value = !stripShown }) else null,
            enabled = ready,
        )
        if (!directTyping) {
            Composer(
                draft, ::updateDraft,
                when {
                    waiting != null -> waiting
                    menuOpen -> "Pick an option above"
                    else -> hint
                },
                working, controls,
                onSend = { text -> if (send(text)) updateDraft(TextFieldValue()) },
                menuOpen = menuOpen,
                enabled = ready,
                shell = shell,
                focusRequester = composerFocus,
            )
        }
    }

    confirming?.let { (cmd, picked) ->
        val (title, body, action) = when (cmd) {
            "/exit" -> Triple("Quit Claude?", "Claude ends here. If it wasn't started from a shell, the pane closes.", "Quit")
            else -> Triple("Clear the conversation?", "Claude starts a new conversation. /resume can bring this one back.", "Clear")
        }
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = {
                TextButton(enabled = sendEnabled, onClick = {
                    confirming = null
                    if (send(cmd) && picked) updateDraft(TextFieldValue())
                }) { Text(action, color = if (sendEnabled) Rex.error else Rex.textDim) }
            },
            dismissButton = { TextButton(onClick = { confirming = null }) { Text("Cancel") } },
        )
    }
}

/** Commands that end the conversation, or Claude itself, so a stray tap asks first. */
private val CONFIRMED_COMMANDS = setOf("/clear", "/exit")

/** How long a card that just appeared ignores taps: the enter animation, and then some. */
private const val CARD_ARM_MS = 500L

/** Claude Code ignores a note's digits for 600 ms after its buttons show, and a survey's keys after it does. */
private const val FYI_ARM_MS = 700L

/**
 * How long a pressed note button waits for the note to change before it can be pressed again: past
 * the time the press may take to scroll Claude's panel to the button and wait for its digits.
 */
private const val FYI_PRESSED_MS = 3500L

/**
 * What sits over the bottom of the terminal: the answers to a prompt on screen (or the blocked
 * notice), else Claude's survey and its "You should know" note, and the jump back to the live
 * screen while reading history. The cards show only while the screen is [live]. Touches on any of
 * it stay off the terminal, which would pass them to the program as mouse clicks.
 *
 * @param onHighlight moves the highlight of one of Claude's questions with previews, to show another option's.
 * @param onTab moves one of Claude's questions to another of its tabs.
 * @param onOwn answers one of Claude's questions in the user's own words.
 * @param onFyi presses a button of the note.
 * @param onReadFyi has the rest of a note that doesn't fit Claude's panel read.
 * @param onSurvey answers Claude's survey.
 */
@Composable
internal fun BottomOverlay(
    info: State<ScreenInfo>,
    live: Boolean,
    blocked: String?,
    scrolledBack: () -> Boolean,
    onJump: () -> Unit,
    onChoose: (ScreenPrompt, PromptOption) -> Deferred<AnswerDelivery>?,
    modifier: Modifier = Modifier,
    onHighlight: (ScreenPrompt, PromptOption) -> Unit = { _, _ -> },
    onTab: (ScreenPrompt, Int) -> Unit = { _, _ -> },
    onOwn: (ScreenPrompt, String) -> Deferred<AnswerDelivery>? = { _, _ -> null },
    onFyi: (FyiNote, FyiAction) -> Unit = { _, _ -> },
    onReadFyi: () -> Unit = {},
    onSurvey: (ClaudeSurvey, SurveyAnswer) -> Unit = { _, _ -> },
    promptsOnly: Boolean = false,
    approvalsInChatBottom: Boolean = false,
    chatApprovalsOnly: Boolean = false,
    claudeApprovals: Boolean = false,
    chatToolName: String? = null,
    chatContext: (ScreenPrompt) -> List<String> = { it.context },
    chatCanChoose: (ScreenPrompt) -> Boolean = { true },
    answers: PromptAnswers = rememberPromptAnswers(info),
    onReviewInTerminal: (() -> Unit)? = null,
    chatPreview: ChatPreviewState? = null,
) {
    val current = info.value.prompt?.takeUnless {
        (approvalsInChatBottom && !it.claudeQuestion) || (chatApprovalsOnly && it.claudeQuestion)
    }
    val prompt = current?.takeIf { live }
    val latestLive by rememberUpdatedState(live)
    val latestCanChoose by rememberUpdatedState(chatCanChoose)
    val latestToolName by rememberUpdatedState(chatToolName)
    val latestContext by rememberUpdatedState(chatContext)
    val chatContextNow = if (claudeApprovals) current?.let(chatContext) else null
    val haptics = rememberViewHaptics()
    // Claude's note shows when no prompt does. The same note opened or scrolled is the same card; a
    // new one opens again, and new buttons wait a moment, as Claude ignores their digits at first.
    val fyi = info.value.fyi?.takeIf { !promptsOnly && live && prompt == null }
    var fyiCollapsed by remember(fyi?.headline) { mutableStateOf(false) }
    val fyiButtons = fyi?.let { it.headline to it.actions }
    var fyiReady by remember(fyiButtons) { mutableStateOf(false) }
    LaunchedEffect(fyiButtons) {
        delay(FYI_ARM_MS)
        fyiReady = true
    }
    // The button pressed, until the note changes, or for a while if it doesn't, as when the press was lost.
    var fyiPressed by remember { mutableStateOf<Pair<FyiNote, FyiAction>?>(null) }
    LaunchedEffect(fyi) { if (fyiPressed?.let { (n, a) -> fyi != null && fyi.sameNote(n) && a in fyi.actions } != true) fyiPressed = null }
    LaunchedEffect(fyiPressed) {
        if (fyiPressed != null) {
            delay(FYI_PRESSED_MS)
            fyiPressed = null
        }
    }
    // Claude's survey shows when no prompt does, over any note, which has no buttons meanwhile. Its
    // answers wait a moment too, and one tapped holds the rest until the survey changes, or for a
    // while if it doesn't.
    val survey = info.value.survey?.takeIf { !promptsOnly && live && prompt == null }
    var surveyReady by remember(survey) { mutableStateOf(false) }
    LaunchedEffect(survey) {
        delay(FYI_ARM_MS)
        surveyReady = true
    }
    var surveyPressed by remember { mutableStateOf<Pair<ClaudeSurvey, SurveyAnswer>?>(null) }
    LaunchedEffect(survey) { if (surveyPressed?.first != survey) surveyPressed = null }
    LaunchedEffect(surveyPressed) {
        if (surveyPressed != null) {
            delay(FYI_PRESSED_MS)
            surveyPressed = null
        }
    }
    val surveyBlocked = "Claude's message box has text. Send or clear it to answer.".takeIf {
        survey != null && surveyPressed == null && !info.value.claudeInput.isNullOrEmpty()
    }
    val lastSurvey = remember { arrayOfNulls<ClaudeSurvey>(1) }
    if (survey != null) lastSurvey[0] = survey
    // Claude's classic panel is only scrolled while Claude is idle, where an Esc that missed it
    // interrupts nothing: until then, buttons out of its sight can't be read or pressed.
    val fyiOutOfReach = fyi != null && !info.value.fullscreen && info.value.interruptible &&
        fyi.actions.none { fyi.shows(it) } && !(fyi.complete && fyi.actions.isEmpty())
    val fyiBlocked = when {
        fyi == null || fyiPressed != null -> null
        !info.value.claudeInput.isNullOrEmpty() -> "Claude's message box has text. Send or clear it to use these buttons."
        survey != null && fyi.actions.isEmpty() -> "Claude brings back the note's buttons once its survey is answered or dismissed."
        fyiOutOfReach && !fyi.complete -> "Claude is working. The rest of the note and its buttons come once it stops."
        fyiOutOfReach -> "Claude is working, so its panel can't scroll to these buttons. They work once it stops."
        else -> null
    }
    val lastFyi = remember { arrayOfNulls<FyiNote>(1) }
    if (fyi != null) lastFyi[0] = fyi
    // A note longer than Claude's panel has the rest read, by scrolling the panel; again once Claude
    // stops working, as the classic panel isn't scrolled while it works.
    LaunchedEffect(fyi?.headline, fyi?.rows?.size, fyi?.complete, fyiCollapsed, info.value.interruptible) {
        if (fyi != null && !fyi.complete && !fyiCollapsed) onReadFyi()
    }
    // A new question opens the card again; the highlight or ticks changing within the same one don't.
    // However the question wrapped, or whether Rex filled in its top, as the keyboard shrinks the screen and back.
    val key = prompt?.let { p -> Triple(p.question?.filterNot { it.isWhitespace() }, p.options.map { it.label }, chatContextNow ?: p.context) }
    val inChat = onReviewInTerminal != null
    val armKey = if (inChat) Triple(key, prompt?.options?.map { it.copy(selected = false) }, chatToolName) else key
    // Cancel an in-progress tap when the approval is replaced, even if the same labels return later.
    val cardToken = remember(armKey) { Any() }.takeIf { inChat }
    val latestCardToken by rememberUpdatedState(cardToken)
    var collapsed by remember(key) { mutableStateOf(false) }
    // Nor can the second tap answer a prompt that appeared right after the first.
    var ready by remember(armKey) { mutableStateOf(false) }
    LaunchedEffect(armKey) {
        delay(CARD_ARM_MS)
        ready = true
    }
    val shown = prompt?.takeIf { p -> (onReviewInTerminal != null && !p.claudeQuestion) || !answers.blocks(p) }
    val lastShown = remember { arrayOfNulls<ScreenPrompt>(1) }
    if (shown != null) lastShown[0] = shown
    if (chatPreview != null) SideEffect {
        chatPreview.approval = shown?.takeUnless { collapsed }?.let { p ->
            val display = p.copy(context = chatContextNow ?: p.context)
            ChatApprovalPreview(if (claudeApprovals) chatApproval(display, chatToolName) else null,
                unreadableChatApproval(display))
        }
    }

    Column(
        modifier.fillMaxWidth().then(if (onReviewInTerminal != null) Modifier.keepTapsOffTerminal() else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedVisibility(
            scrolledBack(), enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut(),
            modifier = Modifier.align(Alignment.End),
        ) {
            val interaction = remember { MutableInteractionSource() }
            Box(
                Modifier.keepTapsOffTerminal().padding(end = 12.dp, bottom = 8.dp)
                    .reaching(Modifier.clickable(interaction, indication = null, role = Role.Button, onClick = onJump))
                    .size(42.dp).shadow(6.dp, CircleShape).clip(CircleShape)
                    .background(Rex.surfaceHigh).border(0.5.dp, Rex.divider, CircleShape).indication(interaction, ripple()),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.ArrowDownward, "Jump to the bottom", tint = Rex.text, modifier = Modifier.size(20.dp)) }
        }
        key(cardToken) {
            AnimatedVisibility(shown != null && !collapsed, enter = slideInVertically { it / 3 } + fadeIn(), exit = fadeOut()) {
                lastShown[0]?.let { p ->
                    // Only the card the screen still shows, once settled, and not after it was answered.
                    val context = chatContextNow ?: p.context
                    val displayPrompt = p.copy(context = context)
                    val approval = if (claudeApprovals) chatApproval(displayPrompt, chatToolName) else null
                    fun live() = ready && !answers.blocks(p) && info.value.prompt == p && latestLive && latestCanChoose(p) &&
                        (!inChat || !collapsed && latestCardToken === cardToken &&
                            (!claudeApprovals || latestContext(p) == context && chatApproval(displayPrompt, latestToolName) == approval))
                    val choose: (PromptOption) -> Unit = choose@{ option ->
                        if (!live() || answers.blocksToggle(p, option)) return@choose
                        val delivery = onChoose(p, option) ?: return@choose
                        haptics.confirm()
                        answers.markChoice(p, option, delivery)
                    }
                    when {
                        p.claudeQuestion -> QuestionCard(
                            p,
                            onChoose = choose,
                            // Shows another option's preview: no answer, so the card stays.
                            onHighlight = highlight@{ option ->
                                if (!live() || option.selected) return@highlight
                                haptics.keyTap()
                                onHighlight(p, option)
                            },
                            onTab = tab@{ i ->
                                if (!live()) return@tab
                                onTab(p, i)
                            },
                            // A single choice is answered with it; in a multi-select question it is one more tick.
                            onOwn = own@{ text ->
                                if (!live()) return@own
                                val delivery = onOwn(p, text) ?: return@own
                                haptics.confirm()
                                if (!p.multiSelect) answers.mark(p, delivery)
                            },
                            onCollapse = { collapsed = true },
                            modifier = Modifier.keepTapsOffTerminal(),
                        )
                        onReviewInTerminal != null -> ChatApprovalCard(
                            approval, fallback = unreadableChatApproval(displayPrompt), onChoose = choose,
                            modifier = Modifier.keepTapsOffTerminal(), enabled = ready && !answers.blocks(p),
                            onReviewInTerminal = onReviewInTerminal,
                            onCollapse = { collapsed = true },
                        )
                        else -> PromptCard(
                            displayPrompt, onChoose = choose, onCollapse = { collapsed = true }, modifier = Modifier.keepTapsOffTerminal(),
                        )
                    }
                }
            }
        }
        AnimatedVisibility(survey != null, enter = slideInVertically { it / 3 } + fadeIn(), exit = fadeOut()) {
            lastSurvey[0]?.let { s ->
                SurveyCard(
                    s,
                    pressed = surveyPressed?.second,
                    blocked = surveyBlocked,
                    onAnswer = answer@{ answer ->
                        // Only the survey the screen still shows, once Claude takes its keys, one answer at a time.
                        if (!surveyReady || surveyPressed != null || surveyBlocked != null || info.value.survey != s) return@answer
                        haptics.confirm()
                        surveyPressed = s to answer
                        onSurvey(s, answer)
                    },
                    modifier = Modifier.keepTapsOffTerminal(),
                )
            }
        }
        AnimatedVisibility(fyi != null && !fyiCollapsed, enter = slideInVertically { it / 3 } + fadeIn(), exit = fadeOut()) {
            lastFyi[0]?.let { n ->
                FyiCard(
                    n,
                    pressed = fyiPressed?.second,
                    blocked = fyiBlocked,
                    onPress = press@{ action ->
                        // Only the note the screen still shows, once Claude takes its digits, one press at a time.
                        val now = info.value.fyi ?: return@press
                        if (!fyiReady || fyiPressed != null || fyiBlocked != null || !now.sameNote(n)) return@press
                        haptics.confirm()
                        fyiPressed = now to action
                        onFyi(now, action)
                    },
                    onCollapse = { fyiCollapsed = true },
                    modifier = Modifier.keepTapsOffTerminal(),
                )
            }
        }
        when {
            shown != null && collapsed -> CollapsedPrompt(shown, onExpand = { collapsed = false })
            fyi != null && fyiCollapsed -> CollapsedFyi(fyi, onExpand = { fyiCollapsed = false })
            prompt == null && blocked != null -> Text(
                blocked,
                color = Rex.onBlocked, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2,
                modifier = Modifier.keepTapsOffTerminal().padding(10.dp).clip(RoundedCornerShape(12.dp))
                    .background(Rex.blocked).padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * Says why scrolling lags once it does with Claude Code in fullscreen: every scroll goes to Claude and waits for it
 * to redraw. Only says so: changing Claude's renderer is the user's call. [onNever] stops it everywhere.
 */
@Composable
internal fun ScrollLagNote(onDismiss: () -> Unit, onNever: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.keepTapsOffTerminal().fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp).shadow(6.dp, shape).clip(shape)
            .background(Rex.surfaceHigh).border(0.5.dp, Rex.divider, shape).padding(start = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                "Scrolling lags because Claude is in fullscreen: every scroll waits for Claude to redraw over the network. " +
                    "In Claude's classic mode, the conversation scrolls on the phone.",
                color = Rex.text, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(top = 12.dp),
            )
            IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Dismiss", tint = Rex.textDim) }
        }
        Row(Modifier.fillMaxWidth().padding(end = 4.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onNever) { Text("Don't show again", color = Rex.textDim) }
        }
    }
}

/** Takes taps that land here, so they don't reach the terminal under it as mouse clicks for the program. */
internal fun Modifier.keepTapsOffTerminal(): Modifier = pointerInput(Unit) { detectTapGestures { } }

/** A pill saying why the terminal isn't live, with dots while something is on its way, and an [action] such as Retry. */
@Composable
private fun StatusOverlay(text: String?, spinning: Boolean, modifier: Modifier = Modifier, action: Pair<String, () -> Unit>? = null) {
    val status = text?.let { Triple(it, spinning, action?.first) }
    AnimatedContent(status, modifier.padding(top = 12.dp), transitionSpec = { Motion.crossFade() }, label = "terminal status") { shown ->
        if (shown != null) {
            Row(
                Modifier.keepTapsOffTerminal().clip(RoundedCornerShape(50)).background(Rex.surfaceHigh)
                    .padding(start = 14.dp, end = if (shown.third != null) 4.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (shown.second) {
                    WorkingDots(color = Rex.textDim)
                    Spacer(Modifier.width(8.dp))
                }
                Text(shown.first, color = Rex.text, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
                shown.third?.let { label ->
                    TextButton(enabled = shown == status, onClick = { action?.second?.invoke() }) {
                        Text(label, color = Rex.accent, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** The size a touch target should have at least, each way, as Android's accessibility guidelines ask. */
internal val TOUCH_MIN = 48.dp

/**
 * Takes touches over at least [TOUCH_MIN] each way, centred on what is drawn, without taking more room:
 * [touch], such as a click and its semantics, gets the larger area, and the reach is put over the
 * neighbours. What follows in the chain is what is drawn, where a press should show.
 */
internal fun Modifier.reaching(touch: Modifier): Modifier =
    zIndex(1f)
        .layout { measurable, constraints ->
            val p = measurable.measure(constraints.loosenedBy(TOUCH_MIN.roundToPx()))
            // The drawn size, which the touch area passes out, so this takes only that room.
            val w = p[DrawnWidth].takeIf { it != AlignmentLine.Unspecified } ?: p.width
            val h = p[DrawnHeight].takeIf { it != AlignmentLine.Unspecified } ?: p.height
            layout(w, h) { p.place((w - p.width) / 2, (h - p.height) / 2) }
        }
        .then(touch)
        .layout { measurable, constraints ->
            val reach = TOUCH_MIN.roundToPx()
            val p = measurable.measure(constraints.loosenedBy(-reach))
            val w = max(p.width, reach)
            val h = max(p.height, reach)
            layout(w, h, mapOf(DrawnWidth to p.width, DrawnHeight to p.height)) { p.place((w - p.width) / 2, (h - p.height) / 2) }
        }

/** What [reaching] draws, passed out of its touch area as alignment lines: they carry a size, not a position. */
private val DrawnWidth = VerticalAlignmentLine { a, b -> min(a, b) }
private val DrawnHeight = HorizontalAlignmentLine { a, b -> min(a, b) }

/** These constraints with [by] more room at most, each way, where they have a limit. */
private fun Constraints.loosenedBy(by: Int) = copy(
    maxWidth = if (hasBoundedWidth) maxWidth + by else maxWidth,
    maxHeight = if (hasBoundedHeight) maxHeight + by else maxHeight,
)

/** The text of the rows shown from [topRow], as the screen has them. */
private fun visibleText(terminal: RemoteTerminal, topRow: Int): String {
    val emu = terminal.session.emulator ?: return ""
    return emu.screen.getSelectedText(0, topRow, emu.mColumns, topRow + emu.mRows - 1, true, true).trimEnd()
}
