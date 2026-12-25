package com.jeffarese.rexmobile.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.chat.ChatFeed
import com.jeffarese.rexmobile.chat.ChatFeedState
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.programOf
import com.jeffarese.rexmobile.model.TabThumbnail
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.model.ThumbnailKey
import com.jeffarese.rexmobile.rex.WindowView
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.TerminalGrid
import com.jeffarese.rexmobile.terminal.TerminalViewport
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val COVER_IN_MS = 60

/** An overlay over the live terminal. Removing it cancels its page's reads. */
@Composable
internal fun TabOverview(
    model: AppModel,
    current: Target,
    liveTerminal: RemoteTerminal?,
    onOpen: (Target, PanePreview?) -> Unit,
    onDismiss: () -> Unit,
    onMore: () -> Unit,
    onAddHost: () -> Unit,
    modifier: Modifier = Modifier,
    terminalViewport: TerminalViewport,
    onUsage: () -> Unit = {},
    /** The model of the current pane's agent, when known. */
    modelName: String? = null,
    currentChat: ChatFeedState? = null,
    openChatFeed: ((HostConfig, String) -> ChatFeed)? = null,
) {
    val hosts by model.hostStates.collectOnMain()
    val screens by model.tabThumbnails.screens.collectOnMain()
    val cardGrid = remember(terminalViewport, terminalViewport.phoneTextSize) { terminalViewport.previewGrid(null) }
    val pages = remember(hosts) { overviewPages(hosts) }
    val currentState = hosts.firstOrNull { it.first.id == current.hostId }?.second
    val currentWindow = currentState?.views?.get(current.sessionId)?.windows?.firstOrNull { it.windowId == current.windowId }
    val currentBlock = current.blockId ?: currentWindow?.let(::shownBlock)
    val currentMeta = currentState?.blocks?.get(currentBlock)
    val terminalBounds = terminalViewport.overviewBounds()
    val currentChatPreview = if (currentChat != null && currentBlock != null) {
        model.paneChats.find(current.hostId, currentBlock)?.takeIf { it.shown }?.overviewChat(currentChat,
            overviewChatWorking(currentState?.status == ConnStatus.ONLINE, currentMeta), terminalBounds)
    } else null
    val currentTitle = currentWindow?.let { windowTitle(it, currentMeta) } ?: blockTitle(currentMeta)
    val blurredChat by model.settings.blurredChatBackground.flow.collectOnMain()
    val progress = remember { Animatable(0f) }
    // The opaque chat preview fades over the live glass only while both are in the same place, so no text doubles.
    val cover = remember { Animatable(0f) }
    var overlayBounds by remember { mutableStateOf<Rect?>(null) }
    var currentPreview by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var zoom by remember { mutableStateOf<OverviewZoom?>(null) }
    var exit by remember { mutableStateOf<OverviewExit?>(null) }
    val selecting = exit?.selecting == true
    var entered by remember { mutableStateOf(false) }
    var currentOnPage by remember { mutableStateOf(false) }
    val open by rememberUpdatedState(onOpen)
    val dismiss by rememberUpdatedState(onDismiss)
    val requestDismiss = { if (exit == null) exit = OverviewExit() }
    LaunchedEffect(exit) {
        val leaving = exit
        val root = snapshotFlow { overlayBounds }.filterNotNull().first()
        if (zoom == null) {
            val selecting = leaving != null && leaving.selecting
            val chat = if (selecting) leaving.chat else currentChatPreview
            val viewport = terminalViewport.overviewBounds()
            val preview = if (selecting) leaving.bounds else {
                currentPreview?.takeIf { currentOnPage && it.isAttached }?.boundsInWindow()
            }
            val full = (chat?.bounds ?: viewport ?: root).translate(-root.topLeft)
            zoom = OverviewZoom(
                full = full,
                card = preview?.takeUnless { it.isEmpty }?.translate(-root.topLeft),
                snapshot = if (selecting || chat != null) null else terminalViewport.overviewSnapshot(),
                thumbnail = if (selecting) leaving.thumbnail else null,
                preview = if (selecting) leaving.preview else null,
                selecting = selecting,
                chat = chat,
                activeCard = !selecting || leaving.target == current,
            )
        }
        val overGlass = blurredChat && zoom?.let { it.chat != null && it.activeCard && !it.selecting } == true
        if (overGlass) launch { cover.animateTo(1f, tween(COVER_IN_MS)) } else cover.snapTo(1f)
        progress.animateTo(if (leaving == null) 1f else 0f, tween(280,
            delayMillis = if (overGlass && leaving == null) COVER_IN_MS else 0, easing = FastOutSlowInEasing))
        if (overGlass && leaving != null) cover.animateTo(0f, Motion.fade())
        if (leaving == null) {
            zoom = null
            entered = true
        } else {
            val target = leaving.target
            if (target == null) dismiss() else open(target, leaving.preview?.let { preview ->
                if (preview.chat == null) preview
                else preview.copy(chat = preview.chat.copy(bounds = zoom?.full?.translate(root.topLeft)))
            })
        }
    }
    BackHandler(onBack = requestDismiss)

    val onEmptyTap by rememberUpdatedState(requestDismiss)
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { overlayBounds = it.boundsInWindow() }
            .pointerInput(Unit) { detectTapGestures { onEmptyTap() } },
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        Box(Modifier.matchParentSize().drawBehind {
            val flight = zoom
            val fraction = progress.value
            if (flight?.chat != null && flight.activeCard) {
                // Chat zoom excludes the header. Leave the live header visible at the full endpoint.
                drawRect(Rex.bg, alpha = fraction)
                drawRect(Rex.bg, flight.full.topLeft, flight.full.size, alpha = cover.value)
            } else {
                drawRect(Rex.bg, alpha = if (selecting || flight?.snapshot != null || flight?.chat != null) 1f else fraction)
            }
        })
        run {
            // Set once the current session's page is there: its host's sessions can load after the overview has opened.
            val initialPage = pages.indexOfFirst { it.host.id == current.hostId && it.session?.sessionId == current.sessionId }
            val pager = rememberPagerState(
                initialPage = overviewPageOf(pages, current.hostId, current.sessionId).coerceAtLeast(0),
            ) { pages.size }
            val pull = remember { HostPull() }
            val settled = pages.getOrNull(pager.settledPage)
            val host = settled?.host
            val state = settled?.state
            var positioned by rememberSaveable { mutableStateOf(initialPage >= 0) }
            LaunchedEffect(initialPage) {
                if (!positioned && initialPage >= 0) {
                    pager.scrollToPage(initialPage)
                    positioned = true
                }
            }
            // Someone who goes to another page before then stays there.
            LaunchedEffect(pager) {
                pager.interactionSource.interactions.first { it is DragInteraction.Start }
                positioned = true
            }
            val settledSession = settled?.session?.sessionId
            LaunchedEffect(settled?.key, positioned) {
                // The pager finds its page again a frame after pages come or go, and until then this can be another's.
                withFrameNanos {}
                withFrameNanos {}
                if (positioned && host != null && settledSession != null) model.lastSessions[host.id] = settledSession
            }
            fun paneFor(sid: String, window: WindowView): String? =
                if (host?.id == current.hostId && sid == current.sessionId && window.windowId == current.windowId) currentBlock
                else shownBlock(window)
            val settledPanes = settledSession?.let { sid ->
                state?.views?.get(sid)?.windows.orEmpty()
                    .filter { it.terminalBlocks.isNotEmpty() }
                    .mapNotNull { paneFor(sid, it) }
                    .filterNot { host != null && model.paneChats.find(host.id, it)?.shown == true }
            }.orEmpty()
            val online = state?.status == ConnStatus.ONLINE
            val leaving = exit != null
            val interactive = entered && !leaving
            SideEffect {
                currentOnPage = pages.getOrNull(pager.currentPage)?.let {
                    it.host.id == current.hostId && it.session?.sessionId == current.sessionId
                } == true
            }
            val pageReady = initialPage < 0 || positioned
            if (host != null && settledSession != null) {
                KeepTabScreensLive(
                    model, host, settledSession, settledPanes, active = online && !leaving && pageReady,
                    live = liveTerminal?.takeIf { host.id == current.hostId && it.blockId == currentBlock },
                )
            }

            var hostMenu by remember { mutableStateOf(false) }
            var sessionMenu by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            val haptics = rememberViewHaptics()
            val density = LocalDensity.current
            var area by remember { mutableStateOf(IntSize.Zero) }
            // The tabs' scroll on each page in place, to tell a pull from a scroll.
            val grids = remember { HashMap<String, LazyGridState>() }
            val hostIds = remember(pages) { pages.map { it.host.id }.distinct() }
            fun pageOfHost(hostId: String): Int = overviewPageOf(pages, hostId, model.lastSessions[hostId])
            val latestPages by rememberUpdatedState(pages)
            fun hostStep(step: Int): Int = hostIds.getOrNull(hostIds.indexOf(pages.getOrNull(pager.settledPage)?.host?.id) + step)?.let(::pageOfHost) ?: -1
            // Where letting go now would land, which the switcher under the tabs names already.
            val aimed by remember(pages, hostIds) {
                derivedStateOf {
                    val from = pager.settledPage
                    val moved = pager.currentPage + pager.currentPageOffsetFraction - from
                    val pulledOver = abs(pull.offset) > area.height * (if (pull.settling) 0.5f else HOST_SWIPE)
                    when {
                        pull.step != 0 && pulledOver -> hostStep(pull.step).takeIf { it >= 0 } ?: from
                        abs(moved) > 1f || !pager.isScrollInProgress -> pager.currentPage
                        moved > SESSION_SWIPE -> from + 1
                        moved < -SESSION_SWIPE -> from - 1
                        else -> from
                    }
                }
            }
            val shown = pages.getOrNull(aimed) ?: settled
            val shownHost = shown?.host
            val hostSessions = shown?.state?.sessions.orEmpty()
            // A tick as a swipe comes to change the host, for one that isn't looking at the name.
            LaunchedEffect(shownHost?.id) {
                if (interactive && shownHost != null && shownHost.id != host?.id) haptics.pullTick()
            }
            /** A session's tabs. The one coming in under a pull isn't [inPlace] yet: it only shows what it last had. */
            @Composable
            fun SessionTabs(page: OverviewPage, inPlace: Boolean) {
                val host = page.host
                val online = page.state.status == ConnStatus.ONLINE
                val sid = page.session?.sessionId
                if (sid == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(if (online) "No sessions" else "Host unavailable", color = Rex.textDim)
                    }
                    return
                }
                val grid = rememberLazyGridState()
                if (inPlace) DisposableEffect(page.key, grid) {
                    grids[page.key] = grid
                    onDispose { grids.remove(page.key, grid) }
                }
                val windows = page.state.views[sid]?.windows.orEmpty().filter { it.terminalBlocks.isNotEmpty() }
                if (windows.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No tabs", color = Rex.textDim) }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        state = grid,
                        userScrollEnabled = interactive && inPlace,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        items(windows, key = { it.windowId }) { window ->
                            val active = host.id == current.hostId && sid == current.sessionId && window.windowId == current.windowId
                            val block = if (active) currentBlock else shownBlock(window)
                            val target = Target(host.id, sid, window.windowId, block)
                            val meta = page.state.blocks[block]
                            val workingPane = if (online) window.terminalBlocks.firstNotNullOfOrNull { pane ->
                                page.state.blocks[pane.blockId]?.takeIf { it.statuses.any { s -> s.state == "working" } }
                            } else null
                            val chat = rememberOverviewCardChat(
                                model, host, block, active, currentChatPreview, openChatFeed,
                                feedEnabled = inPlace && page.key == settled?.key && online && !leaving && pageReady,
                                online = online,
                                meta = meta,
                                fallback = { terminalBounds ?: overlayBounds },
                            )
                            val screen = if (chat == null && block != null) screens[ThumbnailKey(host.id, sid, block)] else null
                            OverviewCard(
                                windowTitle(window, meta), meta, workingTitleColor(workingPane),
                                screen.takeUnless { active && selecting }, chat, cardGrid, active, interactive,
                                onPreviewPositioned = { if (active && inPlace) currentPreview = it },
                                hidePreview = zoom?.let {
                                    if (it.selecting) exit?.target == target
                                    else it.chat != null && it.card != null && active
                                } == true,
                                onClick = { bounds ->
                                    if (exit == null) {
                                        val preview = when {
                                            target == current || block == null -> null
                                            chat != null -> PanePreview(block, null, cardGrid, programOf(meta), ChatLook.panel.toArgb(), chat = chat)
                                            else -> {
                                                val theme = RemoteTerminal.themeColors ?: RemoteTerminal.DEFAULT_COLORS
                                                terminalViewport.panePreview(block, model.cachedTerminal(host, sid, block),
                                                    screen, programOf(meta), screen?.background ?: theme[TextStyle.COLOR_INDEX_BACKGROUND])
                                            }
                                        }
                                        exit = OverviewExit(target, bounds, screen, preview, chat)
                                    }
                                },
                            )
                        }
                    }
                }
            }
            Column(Modifier.fillMaxSize().graphicsLayer { alpha = progress.value }.then(modifier)) {
                // The terminal's own bar with ✕ for ‹, so the title and ⋯ don't move when the overview opens.
                TerminalTopBar(
                    title = currentTitle,
                    session = currentState?.sessions?.firstOrNull { it.sessionId == current.sessionId }?.label
                        ?.ifBlank { current.sessionId } ?: current.sessionId,
                    program = programOf(currentMeta),
                    onBack = requestDismiss,
                    onOverview = requestDismiss,
                    onPalette = null,
                    onMore = onMore,
                    backIcon = Icons.Outlined.Close,
                    backLabel = "Dismiss tab overview",
                    titleLabel = "Dismiss tab overview",
                    moreEnabled = interactive,
                    chat = currentChatPreview != null,
                    // The terminal's gauge too, so the title keeps its width.
                    gauge = rememberAgentGauge(model, current.hostId, programOf(currentMeta), modelName),
                    onUsage = onUsage,
                )
                if (pages.isEmpty()) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { Text("No sessions", color = Rex.textDim) }
                } else {
                    val gap = with(density) { HOST_GAP.toPx() }
                    Box(
                        Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged { area = it }.pullForHost(
                            enabled = { interactive && !pull.settling && !pager.isScrollInProgress },
                            canScroll = { forward ->
                                settled?.let { grids[it.key] }?.let { if (forward) it.canScrollForward else it.canScrollBackward } == true
                            },
                            onDrag = { pull.drag(it, hasNext = hostStep(1) >= 0, hasPrevious = hostStep(-1) >= 0) },
                            onRelease = { velocity ->
                                val step = hostSwipeStep(pull.offset, velocity, area.height.toFloat(), with(density) { 400.dp.toPx() })
                                val to = if (step == 0) -1 else hostStep(step)
                                val key = pages.getOrNull(to)?.key
                                if (key != null) positioned = true
                                scope.launch {
                                    pull.settle(if (key == null) 0f else -step * (area.height + gap)) {
                                        // Hosts can come and go while the page moves.
                                        latestPages.indexOfFirst { it.key == key }.takeIf { it >= 0 }?.let(pager::requestScrollToPage)
                                    }
                                }
                            },
                        ),
                    ) {
                        HorizontalPager(
                            state = pager,
                            modifier = Modifier.fillMaxSize().graphicsLayer { translationY = pull.offset }.testTag("overview-grid"),
                            key = { pages[it].key },
                            flingBehavior = PagerDefaults.flingBehavior(pager, snapPositionalThreshold = SESSION_SWIPE),
                            userScrollEnabled = interactive && pull.step == 0,
                        ) { index ->
                            Box(Modifier.fillMaxSize().graphicsLayer {
                                // Two hosts' pages part around the name between them, and close up as either lands.
                                val at = pager.currentPage + pager.currentPageOffsetFraction
                                val left = floor(at).toInt()
                                val between = left + 1 < pages.size && pages.getOrNull(left)?.host?.id != pages[left + 1].host.id
                                val open = if (between) hostGapOpen(at - left) * gap / 2 else 0f
                                translationX = if (index <= left) -open else open
                            }) { pages.getOrNull(index)?.let { SessionTabs(it, inPlace = true) } }
                        }
                        // Between two hosts' pages, sideways.
                        val seam by remember(pages) {
                            derivedStateOf {
                                val at = pager.currentPage + pager.currentPageOffsetFraction
                                val left = floor(at).toInt()
                                val a = pages.getOrNull(left)
                                val b = pages.getOrNull(left + 1)
                                if (!pager.isScrollInProgress || a == null || b == null || at == left.toFloat() || a.host.id == b.host.id) null
                                else left to (if (pager.settledPage > left) a else b).host
                            }
                        }
                        seam?.let { (left, next) ->
                            HostSeam(next.config.label, ready = shownHost?.id == next.id, upright = true, Modifier.align(Alignment.Center).graphicsLayer {
                                val fraction = pager.currentPage + pager.currentPageOffsetFraction - left
                                translationX = (0.5f - fraction) * area.width
                                alpha = hostGapOpen(fraction)
                            })
                        }
                        pages.getOrNull(hostStep(pull.step))?.takeIf { pull.step != 0 }?.let { next ->
                            val step = pull.step
                            val span = area.height + gap
                            key(next.key) {
                                Box(Modifier.fillMaxSize().graphicsLayer { translationY = pull.offset + step * span }
                                    .clearAndSetSemantics {}) { SessionTabs(next, inPlace = false) }
                            }
                            HostSeam(next.host.config.label, ready = shownHost?.id == next.host.id, upright = false,
                                Modifier.align(Alignment.Center).graphicsLayer { translationY = pull.offset + step * span / 2 })
                        }
                        if (hostIds.size > 1) HostRail(hostIds.size, hostIds.indexOf(shownHost?.id),
                            Modifier.align(Alignment.CenterEnd).padding(end = 5.dp))
                    }
                }
                Column(
                    Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box {
                        Row(
                            Modifier.clip(CircleShape).background(Rex.surfaceHigh)
                                .semantics { contentDescription = "Choose host" }
                                .clickable(enabled = interactive, role = Role.Button) { hostMenu = true }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.Computer, null, Modifier.size(20.dp), tint = Rex.text)
                            Text(shownHost?.config?.label ?: "Hosts", color = Rex.text, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            Icon(Icons.Outlined.UnfoldMore, null, Modifier.size(16.dp), tint = Rex.text)
                        }
                        DropdownMenu(hostMenu, { hostMenu = false }) {
                            hosts.forEach { (conn, _) ->
                                val selected = conn.id == shownHost?.id
                                DropdownMenuItem(
                                    text = { Text(conn.config.label) },
                                    leadingIcon = { Icon(Icons.Outlined.Computer, null) },
                                    trailingIcon = { if (selected) Icon(Icons.Outlined.Check, "Current host") },
                                    modifier = Modifier.semantics { this.selected = selected },
                                    onClick = {
                                        hostMenu = false
                                        positioned = true
                                        if (conn.id != shownHost?.id) pageOfHost(conn.id).takeIf { it >= 0 }?.let(pager::requestScrollToPage)
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Add Host") },
                                leadingIcon = { Icon(Icons.Outlined.Add, null) },
                                onClick = { hostMenu = false; onAddHost() },
                            )
                        }
                    }
                    shown?.session?.let {
                        Box {
                            Row(
                                Modifier.clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = interactive, role = Role.Button, onClickLabel = "Choose session") { sessionMenu = true }
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TitleText(it.label.ifBlank { it.sessionId }, color = Rex.text, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(16.dp), tint = Rex.textDim)
                            }
                            DropdownMenu(sessionMenu, { sessionMenu = false }) {
                                hostSessions.forEach { item ->
                                    val selected = item.sessionId == shown.session.sessionId
                                    DropdownMenuItem(
                                        text = { TitleText(item.label.ifBlank { item.sessionId }) },
                                        trailingIcon = { if (selected) Icon(Icons.Outlined.Check, "Current page") },
                                        onClick = {
                                            sessionMenu = false
                                            val to = pages.indexOfFirst { page -> page.host.id == shown.host.id && page.session?.sessionId == item.sessionId }
                                            if (to >= 0) scope.launch { pager.animateScrollToPage(to) }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (shown?.session != null) {
                        OverviewDots(pages, shown, Modifier.keepTapsOffTerminal().semantics {
                            contentDescription = "Page ${hostSessions.indexOf(shown.session) + 1} of ${hostSessions.size}"
                        })
                    }
                }
            }
        }
        zoom?.let { OverviewZoomLayer(it, cardGrid, cover = { cover.value }) { progress.value } }
    }
}

@Composable
private fun OverviewCard(
    title: String,
    meta: BlockMeta?,
    workingColor: Color?,
    screen: TabThumbnail?,
    chat: OverviewChat?,
    grid: TerminalGrid,
    active: Boolean,
    enabled: Boolean,
    onPreviewPositioned: (LayoutCoordinates) -> Unit,
    hidePreview: Boolean,
    onClick: (Rect?) -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    var preview by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Column(
        Modifier.fillMaxWidth().clip(shape).semantics {
            selected = active
            if (workingColor != null) stateDescription = "Working"
        }
            .clickable(enabled = enabled, role = Role.Button) {
                onClick(preview?.takeIf { it.isAttached }?.boundsInWindow())
            },
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.78f)
                .onGloballyPositioned {
                    preview = it
                    onPreviewPositioned(it)
                }
                .testTag("overview-card-preview")
                .graphicsLayer { alpha = if (hidePreview) 0f else 1f }
                .then(if (active) Modifier.border(2.dp, Color.White, shape) else Modifier)
                .clip(shape).background(Rex.surface),
        ) {
            if (chat != null) OverviewChatCanvas(chat)
            else if (screen != null) TabThumbnailCanvas(screen, Modifier.fillMaxSize().testTag("overview-terminal-thumbnail"), grid, fitToCard = true)
        }
        Row(
            Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProgramIcon(programOf(meta), 22.dp)
            TitleText(title, Modifier.weight(1f, fill = false), color = if (active) Rex.text else Rex.textDim,
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private data class OverviewExit(
    val target: Target? = null, val bounds: Rect? = null, val thumbnail: TabThumbnail? = null,
    val preview: PanePreview? = null, val chat: OverviewChat? = null,
) {
    val selecting get() = preview != null || chat != null
}

internal data class OverviewZoom(
    val full: Rect,
    val card: Rect?,
    val snapshot: ImageBitmap?,
    val thumbnail: TabThumbnail?,
    val preview: PanePreview?,
    val selecting: Boolean,
    val chat: OverviewChat?,
    val activeCard: Boolean = false,
)

private fun View.overviewBounds(): Rect? {
    if (!isLaidOut || width <= 0 || height <= 0) return null
    val position = IntArray(2)
    getLocationInWindow(position)
    val left = position[0].toFloat()
    val top = position[1].toFloat()
    return Rect(left, top, left + width, top + height)
}

private fun View.overviewSnapshot(): ImageBitmap? {
    if (!isLaidOut || width <= 0 || height <= 0) return null
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    draw(Canvas(bitmap))
    return bitmap.asImageBitmap()
}

internal fun overviewZoomScale(source: Size, frame: Size): Float =
    maxOf(frame.width / source.width, frame.height / source.height)

@Composable
internal fun OverviewZoomLayer(zoom: OverviewZoom, grid: TerminalGrid, cover: () -> Float = { 1f }, progress: () -> Float) {
    val base = if (zoom.selecting) zoom.card ?: zoom.full else zoom.full
    val small = zoom.card ?: Rect(
        zoom.full.center - Offset(zoom.full.width, zoom.full.height) * 0.35f,
        zoom.full.center + Offset(zoom.full.width, zoom.full.height) * 0.35f,
    )
    fun bounds() = lerp(zoom.full, small, progress())
    Layout(
        modifier = Modifier.absoluteOffset {
            val bounds = bounds()
            IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt())
        }.layout { measurable, _ ->
            val bounds = bounds()
            val frame = measurable.measure(Constraints.fixed(
                bounds.width.roundToInt().coerceAtLeast(1), bounds.height.roundToInt().coerceAtLeast(1),
            ))
            layout(frame.width, frame.height) { frame.place(0, 0) }
        }.testTag("overview-zoom").graphicsLayer {
            clip = true
            shape = RoundedCornerShape(20.dp * progress())
            alpha = (if (!zoom.selecting && zoom.card == null) 1f - progress() else 1f) * cover()
        }.background(Rex.surface),
        content = {
            if (zoom.chat != null) Box {
                OverviewChatCanvas(zoom.chat)
                if (zoom.activeCard && zoom.card != null) Box(Modifier.matchParentSize().drawWithCache {
                    onDrawBehind {
                        val fraction = progress()
                        if (fraction > 0f) {
                            val width = 2.dp.toPx() * fraction
                            val radius = (20.dp.toPx() * fraction - width / 2).coerceAtLeast(0f)
                            drawRoundRect(Color.White, Offset(width / 2, width / 2), Size(size.width - width, size.height - width),
                                CornerRadius(radius), alpha = fraction, style = Stroke(width))
                        }
                    }
                })
            } else {
                Box {
                    zoom.snapshot?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    zoom.thumbnail?.let { TabThumbnailCanvas(it, Modifier.fillMaxSize(), grid, fitToCard = true) }
                }
                zoom.preview?.let { PanePreviewScreen(it, Modifier.fillMaxSize()) }
            }
        },
    ) { measurables, constraints ->
        if (zoom.chat != null) {
            val chat = measurables.single().measure(constraints)
            return@Layout layout(chat.width, chat.height) { chat.place(0, 0) }
        }
        val frame = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val layers = measurables.mapIndexed { index, measurable ->
            val source = if (index == 0) base else zoom.full
            measurable.measure(Constraints.fixed(
                source.width.roundToInt().coerceAtLeast(1), source.height.roundToInt().coerceAtLeast(1),
            ))
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            // Keep the top-left of the grid in view and crop whichever axis overflows.
            layers.forEachIndexed { index, layer ->
                val scale = overviewZoomScale(Size(layer.width.toFloat(), layer.height.toFloat()), frame)
                layer.placeWithLayer(0, 0) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                    val fraction = progress()
                    alpha = when {
                        // Leave the desktop thumbnail behind early when the destination is neutral.
                        index == 1 && zoom.preview?.screen == null -> ((1f - fraction) * 3f).coerceIn(0f, 1f)
                        index == 1 -> (1f - fraction * 3f).coerceIn(0f, 1f)
                        zoom.selecting || zoom.card == null -> 1f
                        else -> ((1f - fraction) * 4f).coerceAtMost(1f)
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberOverviewCardChat(
    model: AppModel,
    host: HostConnection,
    block: String?,
    active: Boolean,
    currentChatPreview: OverviewChat?,
    openChatFeed: ((HostConfig, String) -> ChatFeed)?,
    feedEnabled: Boolean,
    online: Boolean,
    meta: BlockMeta?,
    fallback: () -> Rect?,
): OverviewChat? =
    if (active && currentChatPreview != null) currentChatPreview
    else if (block != null) {
        model.paneChats.find(host.id, block)?.takeIf { it.shown }?.overviewChat(
            observeChatFeed(host.config, block, openChatFeed ?: model.chatFeeds::open, enabled = feedEnabled),
            working = overviewChatWorking(online, meta),
            fallback = fallback(),
        )
    } else null

private fun overviewChatWorking(online: Boolean, meta: BlockMeta?): Boolean =
    online && meta?.status?.state == "working"
