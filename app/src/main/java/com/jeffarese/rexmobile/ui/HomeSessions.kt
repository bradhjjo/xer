package com.jeffarese.rexmobile.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.HorizontalSplit
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.VerticalSplit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.HomePane
import com.jeffarese.rexmobile.model.HomeTab
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.programOf
import com.jeffarese.rexmobile.model.statusRank
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.rex.WindowView
import kotlinx.coroutines.launch

/**
 * A session's name over the card of its tabs, with [detail] when it has no card to show: folded, with how many tabs
 * it has, or empty. A tap folds or unfolds it, or opens its menu when [onFold] is null, as there is nothing to fold.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SessionHeader(
    menuKey: String, label: String, detail: String?, folded: Boolean, onFold: (() -> Unit)?, onNewTab: () -> Unit,
    actions: () -> List<HoldAction>,
) {
    val menus = LocalHoldMenus.current
    val foldLabel = if (folded) "Unfold" else "Fold"
    val turn by animateFloatAsState(if (folded) -90f else 0f, Motion.size(), label = "session chevron")
    Row(Modifier.padding(horizontal = HOME_SIDE).fillMaxWidth().behindHoldMenu(menuKey), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = HEADER_BUTTON).clip(RoundedCornerShape(12.dp))
                    .background(if (menus.open == menuKey) Rex.keyActive else Color.Transparent)
                    .combinedClickable(
                        role = Role.Button, onClickLabel = if (onFold == null) "Session menu" else "$foldLabel session",
                        onClick = onFold ?: { menus.open = menuKey },
                        onLongClickLabel = "Session menu", onLongClick = { menus.open = menuKey },
                    ).padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TitleText(label, Modifier.weight(1f, fill = false), color = Rex.textSub, fontSize = HomeType.small, lineHeight = HomeType.smallLine,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail != null) Text(detail, color = Rex.textDim, fontSize = HomeType.small, lineHeight = HomeType.smallLine, maxLines = 1)
            }
            HoldMenu(menuKey, "Session", label, actions)
        }
        IconButton(onClick = onNewTab, modifier = Modifier.size(HEADER_BUTTON)) {
            Icon(Icons.Outlined.AddCircleOutline, "New tab in $label", Modifier.size(16.dp), tint = Rex.textSub)
        }
        if (onFold != null) IconButton(onClick = onFold, modifier = Modifier.size(HEADER_BUTTON)) {
            Icon(Icons.Outlined.ExpandMore, "$foldLabel $label", Modifier.size(16.dp).graphicsLayer { rotationZ = turn }, tint = Rex.textSub)
        }
    }
}

/** How tall a session's header is, and how wide each of its buttons. */
private val HEADER_BUTTON = 36.dp

/** The sizes of Home's text: names and titles, and everything under or beside them. */
internal object HomeType {
    val title = 13.6.sp
    val titleLine = 18.sp
    val small = 11.2.sp
    val smallLine = 15.sp
}

/** Between the rows of a session's card, from where their text starts. */
@Composable
private fun RowDivider() = HorizontalDivider(Modifier.padding(start = 48.dp), thickness = 1.dp, color = Rex.divider.copy(alpha = 0.7f))

@Composable
internal fun HomeRowVisibility(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible, modifier,
        enter = expandVertically(Motion.size(), expandFrom = Alignment.Top) + fadeIn(Motion.fade()),
        exit = shrinkVertically(Motion.size(), shrinkTowards = Alignment.Top) + fadeOut(Motion.fade()),
    ) { content() }
}

/** A session's tabs, a row each. [sessionActions] are the session's own, a page of each tab's menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WindowGroup(
    model: AppModel,
    feedback: ManagementFeedback,
    conn: HostConnection,
    sessionId: String,
    sessionLabel: String,
    windows: List<WindowView>,
    metas: Map<String, BlockMeta>,
    live: Boolean,
    canPin: Boolean,
    pinned: Set<HomeTab>,
    now: Long,
    sessionActions: () -> List<HoldAction>,
    onOpen: (Target) -> Unit,
) {
    if (windows.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tabToRename by remember { mutableStateOf<WindowView?>(null) }
    var confirmClose by remember { mutableStateOf<WindowView?>(null) }
    // Tabs asked to close: they stay, faded, until the host's event removes them.
    var closing by remember { mutableStateOf(setOf<String>()) }
    var paneToClose by remember { mutableStateOf<String?>(null) }
    var closingPanes by remember { mutableStateOf(setOf<String>()) }
    // A split on its way: one at a time, so a second tap doesn't make two.
    var splitting by remember { mutableStateOf(false) }
    val menus = LocalHoldMenus.current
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

    fun confirmClosePane(bid: String) {
        paneToClose = null
        closingPanes = closingPanes + bid
        feedback.scope.launch {
            // Undo can bring the pane back under the same id, so it isn't left marked either way.
            try {
                closePane(context, model, feedback, conn, sessionId, bid)
            } finally {
                closingPanes = closingPanes - bid
            }
        }
    }

    fun split(bid: String, direction: String) {
        if (splitting) return
        splitting = true
        scope.launch {
            try {
                attempt(context, conn, "split the pane") { conn.splitBlock(sessionId, bid, direction) }
            } finally {
                splitting = false
            }
        }
    }

    fun splitActions(bid: String) = listOf(
        HoldAction("Split right", Icons.Outlined.VerticalSplit) { split(bid, "horizontal") },
        HoldAction("Split down", Icons.Outlined.HorizontalSplit) { split(bid, "vertical") },
    )
    // Idle tabs go under the ones with something to say.
    val tabs = windows.sortedWith(compareBy({ !tabIsActive(it, metas, live, it.windowId in closing) }, { tabOrder(it, metas, live) }))
    // Tabs that all took the session's name are told apart by their folders.
    val namedBySession = tabs.count { w -> isAgentName(windowTitle(w, tabMeta(w, metas)), tabMeta(w, metas)) }
    AnimatedHomeRows(tabs, rowKey = { it.windowId }) { w, active, last ->
        // One on its way out keeps the look it had: its panes are gone from the host, and would fade as "Terminal".
        val seen = remember { arrayOf(TabLook(metas, live, false)) }
        if (active) seen[0] = TabLook(metas, live, w.windowId in closing)
        val (metas, live, isClosing) = seen[0]
        val menuKey = "tab/${conn.id}/$sessionId/${w.windowId}"
        val meta = tabMeta(w, metas)
        val title = homeTitle(w, meta, sessionLabel)
        val open = { onOpen(Target(conn.id, sessionId, w.windowId, null)) }
        val tab = HomeTab(conn.id, sessionId, w.windowId)
        val isPinned = tab in pinned
        val canToggle = active && !isClosing && (isPinned || canPin && shownBlock(w) != null)
        fun togglePin() {
            if (isPinned) model.homeShortcuts.unpin(tab)
            else {
                // Resolve against current focus and layout, not the rendered row's snapshot.
                val window = conn.state.value.views[sessionId]?.windows?.firstOrNull { it.windowId == tab.windowId }
                window?.let(::shownBlock)?.let { bid -> model.pinOnHome(conn, HomePane(tab, bid)) }
            }
        }
        Column {
            Box {
                HomeWindowRow(
                    w, metas, title, showFolder = namedBySession > 1 && isAgentName(windowTitle(w, meta), meta),
                    live = live, closing = isClosing, now = now,
                    modifier = Modifier.testTag("window:${w.windowId}").behindHoldMenu(menuKey)
                        .combinedClickable(
                            enabled = active && !isClosing,
                            onClick = open,
                            onLongClickLabel = "Tab menu",
                            onLongClick = { menus.open = menuKey },
                        ).background(if (menus.open == menuKey) Rex.keyActive else Color.Transparent),
                )
                HoldMenu(menuKey, "Tab", title) {
                    buildList {
                        add(HoldAction("Open", Icons.AutoMirrored.Outlined.OpenInNew, run = open))
                        val panes = w.terminalBlocks
                        if (panes.size > 1) panes.forEach { pane ->
                            val bid = pane.blockId
                            if (bid !in closingPanes) add(HoldAction(
                                paneName(metas[bid]), program = programOf(metas[bid]), id = "pane/$bid",
                                more = {
                                    splitActions(bid) + HoldAction("Close pane", Icons.Outlined.Close, destructive = true) { paneToClose = bid }
                                },
                            ) { onOpen(Target(conn.id, sessionId, w.windowId, bid)) })
                        }
                        if (canToggle) add(HoldAction(if (isPinned) "Unpin tab" else "Pin tab", Icons.Outlined.PushPin, run = ::togglePin))
                        // A split tab's panes each have their own.
                        if (panes.size <= 1) shownBlock(w)?.let { addAll(splitActions(it)) }
                        add(HoldAction("Rename tab", Icons.Outlined.Edit) { tabToRename = w })
                        add(HoldAction("Session · $sessionLabel", Icons.Outlined.Layers, id = "session", more = sessionActions, run = null))
                        add(HoldAction("Close tab", Icons.Outlined.Close, destructive = true) { confirmClose = w })
                    }
                }
            }
            if (!last) RowDivider()
        }
    }
    paneToClose?.let { bid -> ClosePaneDialog(onDismiss = { paneToClose = null }) { confirmClosePane(bid) } }
    tabToRename?.let { w ->
        val title = windowTitle(w, tabMeta(w, metas))
        RenameDialog("Rename tab", title, onDismiss = { tabToRename = null }) { label ->
            tabToRename = null
            scope.launch { renameTab(context, conn, sessionId, w.windowId, label) }
        }
    }
    confirmClose?.let { w ->
        CloseManagementDialog("tab", conn.config.label, onDismiss = { confirmClose = null }) { confirmCloseTab(w) }
    }
}

private data class TabLook(val metas: Map<String, BlockMeta>, val live: Boolean, val closing: Boolean)

internal fun tabMeta(w: WindowView, metas: Map<String, BlockMeta>): BlockMeta? = representativeBlock(w, metas)?.let(metas::get)

internal fun paneName(meta: BlockMeta?): String = displayProgram(meta).ifBlank { "Terminal" }

/**
 * Where a tab goes in its session's list: the ones that need the user first (asking, then failed), then the
 * working ones, then the rest, and finished ones last. Any pane counts; work isn't claimed on an offline host.
 * The sort is stable, so tabs in the same state keep the host's order.
 */
internal fun tabOrder(w: WindowView, metas: Map<String, BlockMeta>, live: Boolean): Int =
    when (tabStatus(w, metas, live)?.second?.state) {
        "blocked" -> 0
        "error" -> 1
        "working" -> 2
        "done" -> 4
        else -> 3
    }

/** The status a tab shows, the most urgent of its panes', with the pane it's from; null if none has anything to say. */
internal fun tabStatus(w: WindowView, metas: Map<String, BlockMeta>, live: Boolean): Pair<BlockMeta, ProgramStatus>? =
    w.blocks.asSequence()
        .mapNotNull { metas[it.blockId] }
        .flatMap { meta -> meta.statuses.asSequence().map { meta to it } }
        .filter { (_, s) -> statusRank(s.state) > 0 && (live || s.state != "working") }
        .maxByOrNull { (_, s) -> statusRank(s.state) }

/** Whether a tab has something to say: a status, news not yet seen, or that it is closing. */
internal fun tabIsActive(w: WindowView, metas: Map<String, BlockMeta>, live: Boolean, closing: Boolean): Boolean =
    closing || tabStatus(w, metas, live) != null || w.blocks.any { metas[it.blockId]?.unseen == true }

/** The line under a blocked or failed tab, when its agent has more to say. */
internal fun tabDetail(shown: Pair<BlockMeta, ProgramStatus>?, title: String): String? {
    val (meta, status) = shown ?: return null
    if (status.state != "blocked" && status.state != "error") return null
    return (if (status == meta.status) agentDetail(meta, title) else status.msg)
        ?.takeIf { it.isNotBlank() && !it.equals(title, ignoreCase = true) }
}

/** The line under a tab's title: what its agent asks, does or did, else its state in a word. Null if it is only idle. */
internal fun tabLine(shown: Pair<BlockMeta, ProgramStatus>?, meta: BlockMeta?, title: String, unseen: Boolean, closing: Boolean): String? {
    if (closing) return "Closing"
    val status = shown?.second
        ?: return if (unseen) withoutTitle(meta?.notification, title) ?: "New" else null
    val said = tabDetail(shown, title) ?: status.msg?.takeIf { it.isNotBlank() && !it.equals(title, ignoreCase = true) }
    return said ?: tabState(status, unseen = false)
}

/** A tab: its program's icon, its title over what it is doing, and when that changed. */
@Composable
private fun HomeWindowRow(
    w: WindowView, metas: Map<String, BlockMeta>, title: String, showFolder: Boolean,
    live: Boolean, closing: Boolean, now: Long, modifier: Modifier = Modifier,
) {
    val meta = tabMeta(w, metas)
    val shown = tabStatus(w, metas, live)
    val panes = w.blocks.mapNotNull { metas[it.blockId] }
    val unseen = panes.any { it.unseen }
    val statuses = panes.flatMap { it.statuses }
    // Announce both when different panes have work and a result.
    val working = live && !closing && statuses.any { it.state == "working" }
    val result = statuses.lastOrNull { it.state == "error" } ?: statuses.firstOrNull { it.state == "done" }
        ?: meta?.status?.takeIf { it.state == "blocked" }
    val status = shown?.second
    val state = if (closing) "closing" else status?.state
    val ago = spokenSince(status?.updatedAt, now)
    val paneCount = w.terminalBlocks.size
    val place = listOfNotNull(
        prettyPath(meta?.pwd)?.substringAfterLast('/')?.takeIf { showFolder && it.isNotEmpty() },
        "$paneCount panes".takeIf { paneCount > 1 },
    ).joinToString(" · ")
    // Told apart from what the agent calls itself, not from the session's name standing in for it.
    val line = tabLine(shown, meta, windowTitle(w, meta), unseen, closing)
    val quiet = !unseen && (state == null || state == "done")
    val rowAlpha by animateFloatAsState(if (closing) 0.5f else 1f, Motion.fade(), label = "closing-alpha")
    val titleColor by animateColorAsState(if (quiet) Rex.textSub else Rex.text, Motion.fade(), label = "tab title color")
    Row(
        modifier.fillMaxWidth().heightIn(min = 50.dp).padding(start = 14.dp, end = 10.dp, top = 7.dp, bottom = 7.dp)
            .graphicsLayer { alpha = rowAlpha }
            .semantics {
                val spoken = if (working && result != null) "Working, ${tabState(result, unseen)}"
                else tabState(result ?: status, unseen, closing)
                // What an unreachable host's tab is doing isn't known.
                stateDescription = spoken ?: if (live) "Idle" else "Offline"
                if (w.blocks.size > 1 || ago != null) {
                    contentDescription = listOfNotNull("${w.blocks.size} panes".takeIf { w.blocks.size > 1 }, ago).joinToString(", ")
                }
            },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.testTag("row:${w.windowId}")) {
            AnimatedContent(programOf(meta), transitionSpec = { Motion.crossFade() }, label = "tab program") { ProgramIcon(it, size = 24.dp) }
            if (unseen) Box(
                Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).size(9.dp)
                    .background(Rex.surface, CircleShape).padding(1.5.dp).background(Rex.unseen, CircleShape),
            )
        }
        Column(Modifier.weight(1f)) {
            TitleAndPlace(
                title = {
                    AnimatedContent(title, contentKey = ::titleAnimationKey, transitionSpec = { Motion.crossFade() }, label = "tab title") { name ->
                        TitleText(name, color = titleColor, fontSize = HomeType.title, lineHeight = HomeType.titleLine,
                            fontWeight = if (quiet) FontWeight.Normal else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                place = {
                    if (place.isNotEmpty()) Text(place, color = Rex.textDim, fontSize = HomeType.small, lineHeight = HomeType.smallLine,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
            )
            AnimatedContent(state to line, contentKey = { it.first to (it.second != null) }, transitionSpec = { Motion.crossFade() }, label = "tab line") { (of, text) ->
                if (text != null) Text(
                    text, fontSize = HomeType.small, lineHeight = HomeType.smallLine, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = when (of) {
                        "blocked" -> Rex.palette.readable(Rex.blocked)
                        "error" -> Rex.palette.readable(Rex.error)
                        else -> Rex.textDim
                    },
                )
            }
        }
        // The row's state says these to a screen reader.
        Column(horizontalAlignment = Alignment.End) {
            when {
                closing -> CircularProgressIndicator(Modifier.clearAndSetSemantics {}.size(12.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
                state == "blocked" -> Text(
                    "Needs you",
                    Modifier.clearAndSetSemantics {}.background(Rex.blocked.copy(alpha = 0.15f), CircleShape).padding(horizontal = 6.dp),
                    color = Rex.palette.readable(Rex.blocked), fontSize = 9.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                )
                working -> WorkingDots(Modifier.padding(vertical = 4.dp))
            }
            if (!closing) since(status?.updatedAt, now)?.let {
                Text(it, Modifier.clearAndSetSemantics {}, color = Rex.textDim, fontSize = HomeType.small, lineHeight = HomeType.smallLine, maxLines = 1)
            }
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(14.dp), tint = Rex.textFaint)
    }
}

/** A row's title, then its place in the room left, which goes when there is next to none. */
@Composable
private fun TitleAndPlace(title: @Composable () -> Unit, place: @Composable () -> Unit) {
    Layout(content = { Box { title() }; Box { place() } }) { (name, rest), constraints ->
        val width = constraints.maxWidth
        val gap = 8.dp.roundToPx()
        val wanted = rest.maxIntrinsicWidth(constraints.maxHeight)
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val first = name.measure(loose)
        val left = width - first.width - gap
        val second = if (left >= minOf(wanted, 40.dp.roundToPx())) rest.measure(loose.copy(maxWidth = left.coerceAtLeast(0))) else null
        val height = maxOf(first.height, second?.height ?: 0)
        layout(width, height) {
            first.placeRelative(0, (height - first.height) / 2)
            second?.placeRelative(first.width + gap, (height - second.height) / 2)
        }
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
