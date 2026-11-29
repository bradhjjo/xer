package com.jeffarese.rexmobile.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.TabThumbnail
import com.jeffarese.rexmobile.model.ThumbnailKey
import com.jeffarese.rexmobile.rex.WindowView
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** An overlay over the live terminal. Removing it cancels its page's reads. */
@Composable
internal fun TabOverview(
    model: AppModel,
    current: Target,
    liveTerminal: RemoteTerminal?,
    onOpen: (Target) -> Unit,
    onDismiss: () -> Unit,
    onMore: () -> Unit,
    onAddHost: () -> Unit,
    modifier: Modifier = Modifier,
    terminalViewport: View? = null,
) {
    val hosts by model.hostStates.collectAsState()
    val screens by model.tabThumbnails.screens.collectAsState()
    var hostId by rememberSaveable(current.hostId) { mutableStateOf(current.hostId) }
    val chosen = hosts.firstOrNull { it.first.id == hostId }
        ?: hosts.firstOrNull { it.first.id == current.hostId } ?: hosts.firstOrNull()
    val (host, state) = chosen ?: (null to null)
    val currentState = hosts.firstOrNull { it.first.id == current.hostId }?.second
    val currentWindow = currentState?.views?.get(current.sessionId)?.windows?.firstOrNull { it.windowId == current.windowId }
    val currentBlock = current.blockId ?: currentWindow?.let(::shownBlock)
    val currentMeta = currentState?.blocks?.get(currentBlock)
    val currentTitle = currentWindow?.let { windowTitle(it, currentMeta) } ?: blockTitle(currentMeta)
    val progress = remember { Animatable(0f) }
    var overlayBounds by remember { mutableStateOf<Rect?>(null) }
    var currentPreview by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var zoom by remember { mutableStateOf<OverviewZoom?>(null) }
    var exit by remember { mutableStateOf<OverviewExit?>(null) }
    var entered by remember { mutableStateOf(false) }
    var currentOnPage by remember { mutableStateOf(false) }
    val open by rememberUpdatedState(onOpen)
    val dismiss by rememberUpdatedState(onDismiss)
    val requestDismiss = { if (exit == null) exit = OverviewExit() }
    LaunchedEffect(exit) {
        val leaving = exit
        val root = snapshotFlow { overlayBounds }.filterNotNull().first()
        if (zoom == null) {
            val selecting = leaving?.target?.let { it != current } == true
            val viewport = terminalViewport?.overviewBounds()
            val preview = if (selecting) leaving.bounds else {
                currentPreview?.takeIf { currentOnPage && it.isAttached }?.boundsInWindow()
            }
            val full = (viewport ?: root).translate(-root.topLeft)
            zoom = OverviewZoom(
                full = full,
                card = preview?.takeUnless { it.isEmpty }?.translate(-root.topLeft),
                snapshot = if (selecting) null else terminalViewport?.overviewSnapshot(),
                thumbnail = if (selecting) leaving.thumbnail else null,
                selecting = selecting,
            )
        }
        progress.animateTo(if (leaving == null) 1f else 0f, tween(280, easing = FastOutSlowInEasing))
        if (leaving == null) {
            zoom = null
            entered = true
        } else {
            val target = leaving.target
            if (target == null) dismiss() else open(target)
        }
    }
    BackHandler(onBack = requestDismiss)

    val onEmptyTap by rememberUpdatedState(requestDismiss)
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { overlayBounds = it.boundsInWindow() }
            .pointerInput(Unit) { detectTapGestures { onEmptyTap() } },
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        Box(Modifier.matchParentSize().graphicsLayer {
            // Cover the underlying terminal while its snapshot or the selected card is in flight.
            alpha = if (zoom?.let { it.snapshot != null || it.selecting } == true) 1f else progress.value
        }.background(Rex.bg))
        key(host?.id) {
            val sessions = state?.sessions.orEmpty()
            val initialPage = sessions.indexOfFirst { host?.id == current.hostId && it.sessionId == current.sessionId }
            val pager = rememberPagerState(initialPage = initialPage.coerceAtLeast(0)) { sessions.size }
            val session = sessions.getOrNull(pager.currentPage)
            // An initially empty host list can load after the overview has already been composed.
            var positioned by rememberSaveable { mutableStateOf(initialPage >= 0) }
            LaunchedEffect(initialPage) {
                if (!positioned && initialPage >= 0) {
                    pager.scrollToPage(initialPage)
                    positioned = true
                }
            }
            val settledSession = sessions.getOrNull(pager.settledPage)?.sessionId
            fun paneFor(sid: String, window: WindowView): String? =
                if (host?.id == current.hostId && sid == current.sessionId && window.windowId == current.windowId) currentBlock
                else shownBlock(window)
            val backgroundPanes = state?.views?.get(settledSession)?.windows.orEmpty().mapNotNull { window ->
                if (host?.id == current.hostId && settledSession == current.sessionId && window.windowId == current.windowId) null
                else shownBlock(window)
            }
            val online = state?.status == ConnStatus.ONLINE
            val leaving = exit != null
            val interactive = entered && !leaving
            SideEffect {
                currentOnPage = host?.id == current.hostId && session?.sessionId == current.sessionId
            }
            val pageReady = initialPage < 0 || positioned
            LaunchedEffect(host, settledSession, backgroundPanes, online, leaving, pageReady) {
                if (host != null && settledSession != null && online && !leaving && pageReady) {
                    model.tabThumbnails.request(host, settledSession, backgroundPanes)
                }
            }
            LaunchedEffect(host, settledSession, currentBlock, liveTerminal, leaving) {
                val live = liveTerminal ?: return@LaunchedEffect
                if (leaving || host !== live.host || host.id != current.hostId || settledSession != current.sessionId ||
                    live.sessionId != current.sessionId || live.blockId != currentBlock
                ) return@LaunchedEffect
                val cacheKey = ThumbnailKey(host.id, live.sessionId, live.blockId)
                live.session.emulator?.let { model.tabThumbnails.captureLive(cacheKey, it) }
                if (live.syncing.value) {
                    live.syncing.first { !it }
                    live.session.emulator?.let { model.tabThumbnails.captureLive(cacheKey, it) }
                }
            }

            var hostMenu by remember { mutableStateOf(false) }
            var sessionMenu by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            Column(Modifier.fillMaxSize().graphicsLayer { alpha = progress.value }.then(modifier)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = requestDismiss, modifier = Modifier.background(Rex.surfaceHigh, CircleShape)) {
                        Icon(Icons.Outlined.Close, "Dismiss tab overview", tint = Rex.text)
                    }
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button, onClickLabel = "Dismiss tab overview", onClick = requestDismiss)
                            .padding(vertical = 4.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProgramIcon(programOf(currentMeta), 32.dp)
                        Column(Modifier.weight(1f, fill = false)) {
                            Text(currentTitle, color = Rex.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(currentState?.sessions?.firstOrNull { it.sessionId == current.sessionId }?.label
                                ?.ifBlank { current.sessionId } ?: current.sessionId,
                                color = Rex.textDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconButton(onClick = onMore, modifier = Modifier.background(Rex.surfaceHigh, CircleShape), enabled = interactive) {
                        Icon(Icons.Outlined.MoreHoriz, "More", tint = Rex.text)
                    }
                }
                if (host == null || state == null || sessions.isEmpty()) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(if (host != null && !online) "Host unavailable" else "No sessions", color = Rex.textDim)
                    }
                } else {
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.fillMaxWidth().weight(1f).testTag("overview-grid"),
                        key = { sessions[it].sessionId },
                        userScrollEnabled = interactive,
                    ) { page ->
                        val sid = sessions[page].sessionId
                        val windows = state.views[sid]?.windows.orEmpty().filter { it.terminalBlocks.isNotEmpty() }
                        if (windows.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No tabs", color = Rex.textDim) }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                userScrollEnabled = interactive,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(20.dp),
                            ) {
                                items(windows, key = { it.windowId }) { window ->
                                    val active = host.id == current.hostId && sid == current.sessionId && window.windowId == current.windowId
                                    val block = paneFor(sid, window)
                                    val target = Target(host.id, sid, window.windowId, block)
                                    val meta = state.blocks[block]
                                    val working = window.terminalBlocks.any { state.blocks[it.blockId]?.status?.state == "working" }
                                    val screen = block?.let { screens[ThumbnailKey(host.id, sid, it)] }
                                    OverviewCard(
                                        windowTitle(window, meta), meta, working, screen, active, interactive,
                                        onPreviewPositioned = { if (active) currentPreview = it },
                                        hidePreview = exit?.target == target && target != current,
                                        onClick = { bounds -> if (exit == null) exit = OverviewExit(target, bounds, screen) },
                                    )
                                }
                            }
                        }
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
                            Text(host?.config?.label ?: "Hosts", color = Rex.text, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            Icon(Icons.Outlined.UnfoldMore, null, Modifier.size(16.dp), tint = Rex.text)
                        }
                        DropdownMenu(hostMenu, { hostMenu = false }) {
                            hosts.forEach { (conn, _) ->
                                val selected = conn.id == host?.id
                                DropdownMenuItem(
                                    text = { Text(conn.config.label) },
                                    leadingIcon = { Icon(Icons.Outlined.Computer, null) },
                                    trailingIcon = { if (selected) Icon(Icons.Outlined.Check, "Current host") },
                                    modifier = Modifier.semantics { this.selected = selected },
                                    onClick = { hostMenu = false; hostId = conn.id },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Add Host") },
                                leadingIcon = { Icon(Icons.Outlined.Add, null) },
                                onClick = { hostMenu = false; onAddHost() },
                            )
                        }
                    }
                    session?.let {
                        Box {
                            Row(
                                Modifier.clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = interactive, role = Role.Button, onClickLabel = "Choose session") { sessionMenu = true }
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(it.label.ifBlank { it.sessionId }, color = Rex.text, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(16.dp), tint = Rex.textDim)
                            }
                            DropdownMenu(sessionMenu, { sessionMenu = false }) {
                                sessions.forEachIndexed { index, item ->
                                    val selected = pager.currentPage == index
                                    DropdownMenuItem(
                                        text = { Text(item.label.ifBlank { item.sessionId }) },
                                        trailingIcon = { if (selected) Icon(Icons.Outlined.Check, "Current page") },
                                        onClick = {
                                            sessionMenu = false
                                            scope.launch { pager.animateScrollToPage(index) }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (sessions.isNotEmpty()) {
                        Row(
                            Modifier.keepTapsOffTerminal().semantics { contentDescription = "Page ${pager.currentPage + 1} of ${sessions.size}" },
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            repeat(sessions.size) { page ->
                                Box(Modifier.size(6.dp).background(if (page == pager.currentPage) Rex.text else Rex.textFaint, CircleShape))
                            }
                        }
                    }
                }
            }
        }
        zoom?.let { OverviewZoomLayer(it) { progress.value } }
    }
}

@Composable
private fun OverviewCard(
    title: String,
    meta: BlockMeta?,
    working: Boolean,
    screen: TabThumbnail?,
    active: Boolean,
    enabled: Boolean,
    onPreviewPositioned: (LayoutCoordinates) -> Unit,
    hidePreview: Boolean,
    onClick: (Rect?) -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    var preview by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Column(
        Modifier.fillMaxWidth().clip(shape).semantics { selected = active }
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
            if (screen != null) TabThumbnailCanvas(screen, Modifier.fillMaxSize())
        }
        Row(
            Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProgramIcon(programOf(meta), 22.dp)
            Text(title, Modifier.weight(1f, fill = false), color = if (active) Rex.text else Rex.textDim,
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (working) WorkingDots()
        }
    }
}

private data class OverviewExit(val target: Target? = null, val bounds: Rect? = null, val thumbnail: TabThumbnail? = null)

private data class OverviewZoom(
    val full: Rect,
    val card: Rect?,
    val snapshot: ImageBitmap?,
    val thumbnail: TabThumbnail?,
    val selecting: Boolean,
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

@Composable
private fun OverviewZoomLayer(zoom: OverviewZoom, progress: () -> Float) {
    // Render the chosen preview at card size so the first frame keeps the same text crop.
    val base = if (zoom.selecting) zoom.card ?: zoom.full else zoom.full
    val small = zoom.card ?: Rect(
        zoom.full.center - Offset(zoom.full.width, zoom.full.height) * 0.35f,
        zoom.full.center + Offset(zoom.full.width, zoom.full.height) * 0.35f,
    )
    val density = LocalDensity.current
    Box(
        Modifier.size(with(density) { base.width.toDp() }, with(density) { base.height.toDp() })
            .graphicsLayer {
                val fraction = progress()
                val bounds = lerp(zoom.full, small, fraction)
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = bounds.left
                translationY = bounds.top
                scaleX = bounds.width / size.width
                scaleY = bounds.height / size.height
                shape = RoundedCornerShape(20.dp * fraction)
                clip = true
                alpha = when {
                    zoom.card == null -> 1f - fraction
                    zoom.selecting -> 1f
                    else -> ((1f - fraction) * 4f).coerceAtMost(1f)
                }
            }
            .testTag("overview-zoom")
            .background(Rex.surface),
    ) {
        zoom.snapshot?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        zoom.thumbnail?.let { TabThumbnailCanvas(it, Modifier.fillMaxSize()) }
    }
}
