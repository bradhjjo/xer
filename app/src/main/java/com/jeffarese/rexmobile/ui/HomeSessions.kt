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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.HorizontalSplit
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.VerticalSplit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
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
 * A session's one line in its host's box, when it has no tab rows to show: folded, with how many tabs it has, or
 * empty. A tap unfolds it, or opens its menu when there is nothing to unfold.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SessionLine(menuKey: String, label: String, detail: String, onUnfold: (() -> Unit)?, actions: () -> List<HoldAction>) {
    val menus = LocalHoldMenus.current
    Box {
        Row(
            Modifier.fillMaxWidth().background(if (menus.open == menuKey) Rex.keyActive else Color.Transparent).behindHoldMenu(menuKey)
                .combinedClickable(
                    role = Role.Button, onClickLabel = if (onUnfold == null) "Session menu" else "Unfold session",
                    onClick = onUnfold ?: { menus.open = menuKey },
                    onLongClickLabel = "Session menu", onLongClick = { menus.open = menuKey },
                ).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(MARK_SIZE), contentAlignment = Alignment.Center) {
                Icon(if (onUnfold == null) Icons.Outlined.MoreHoriz else Icons.Outlined.ExpandMore, null, Modifier.size(20.dp), tint = Rex.textDim)
            }
            TitleText(label, Modifier.weight(1f, fill = false), color = Rex.textSub, fontSize = 15.sp, lineHeight = 20.sp,
                fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = Rex.textDim, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1)
        }
        HoldMenu(menuKey, "Session", label, actions)
    }
}

/** Between the rows of a host's box. */
@Composable
internal fun RowDivider() = HorizontalDivider(thickness = 1.dp, color = Rex.divider.copy(alpha = 0.7f))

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
                    w, metas, title, sessionLabel, showFolder = namedBySession > 1 && isAgentName(windowTitle(w, meta), meta),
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

/** A tab's state as the mark before its title. A result not looked at yet is lit; one that was is grey. */
private enum class TabMark(val label: String) {
    CLOSING("Closing"), BLOCKED("Needs you"), FAILED("Failed"), WORKING("Working"),
    RESULT("Done"), SEEN("Done"), NEWS("New"), IDLE("Idle"), OFFLINE("Offline"),
}

private fun tabMark(status: ProgramStatus?, unseen: Boolean, closing: Boolean, live: Boolean): TabMark = when {
    closing -> TabMark.CLOSING
    status?.state == "blocked" -> TabMark.BLOCKED
    status?.state == "error" -> TabMark.FAILED
    status?.state == "working" -> TabMark.WORKING
    status != null -> if (unseen) TabMark.RESULT else TabMark.SEEN
    unseen -> TabMark.NEWS
    // What an unreachable host's tab is doing isn't known.
    else -> if (live) TabMark.IDLE else TabMark.OFFLINE
}

/** [mark] drawn: each has a shape of its own, so none depends on its color. The row's state says it to a screen reader. */
@Composable
private fun TabMarkIcon(mark: TabMark, modifier: Modifier = Modifier) {
    when (mark) {
        TabMark.CLOSING -> CircularProgressIndicator(modifier.padding(3.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
        TabMark.WORKING -> WorkingRing(modifier)
        else -> {
            val quiet = Rex.textDim.copy(alpha = 0.7f)
            val color = when (mark) {
                TabMark.BLOCKED -> Rex.blocked
                TabMark.FAILED -> Rex.error
                TabMark.RESULT -> Rex.done
                TabMark.NEWS -> Rex.unseen
                else -> quiet
            }
            val ink = Rex.surface
            Canvas(modifier) {
                // On a 20-unit square, as the marks were drawn.
                val u = size.minDimension / 20f
                fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, c: Color = color) =
                    drawLine(c, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), width * u, StrokeCap.Round)
                fun dot(r: Float, y: Float = 10f, c: Color = color) = drawCircle(c, r * u, Offset(10f * u, y * u))
                when (mark) {
                    TabMark.BLOCKED -> { dot(9f); line(10f, 5.5f, 10f, 10.5f, 2.2f, ink); dot(1.3f, 14.4f, ink) }
                    TabMark.FAILED -> { line(5f, 5f, 15f, 15f, 2.6f); line(15f, 5f, 5f, 15f, 2.6f) }
                    TabMark.RESULT, TabMark.SEEN -> {
                        val width = if (mark == TabMark.RESULT) 2.6f else 2f
                        line(4f, 10.5f, 8f, 14.5f, width); line(8f, 14.5f, 16f, 5.5f, width)
                    }
                    TabMark.NEWS -> dot(4.5f)
                    else -> dot(2.2f)
                }
            }
        }
    }
}

/** A tab, on one line: its state's mark, its title, where it is or what its agent asks or failed at, and when it changed. */
@Composable
private fun HomeWindowRow(
    w: WindowView, metas: Map<String, BlockMeta>, title: String, session: String, showFolder: Boolean,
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
    val ago = spokenSince(status?.updatedAt, now)
    val mark = tabMark(status, unseen, closing, live)
    val paneCount = w.terminalBlocks.size
    val place = listOfNotNull(
        // The mark says only that it works, not that another pane has something new.
        "New".takeIf { unseen && mark == TabMark.WORKING },
        session.takeUnless { it.isBlank() || it.equals(title, ignoreCase = true) },
        prettyPath(meta?.pwd)?.substringAfterLast('/')?.takeIf { showFolder && it.isNotEmpty() },
        "$paneCount panes".takeIf { paneCount > 1 },
    ).joinToString(" · ")
    // Told apart from what the agent calls itself, not from the session's name standing in for it.
    val detail = tabDetail(shown, windowTitle(w, meta)).takeUnless { closing }
    val quiet = mark == TabMark.SEEN || mark == TabMark.IDLE || mark == TabMark.OFFLINE
    val rowAlpha by animateFloatAsState(if (closing) 0.5f else 1f, Motion.fade(), label = "closing-alpha")
    val titleColor by animateColorAsState(if (quiet) Rex.textSub else Rex.text, Motion.fade(), label = "tab title color")
    Row(
        modifier.fillMaxWidth().heightIn(min = 50.dp).padding(horizontal = 14.dp, vertical = 10.dp)
            .graphicsLayer { alpha = rowAlpha }
            .semantics {
                val state = if (working && result != null) "Working, ${tabState(result, unseen)}"
                else tabState(result ?: status, unseen, closing)
                stateDescription = state ?: mark.label
                if (w.blocks.size > 1 || ago != null) {
                    contentDescription = listOfNotNull("${w.blocks.size} panes".takeIf { w.blocks.size > 1 }, ago).joinToString(", ")
                }
            },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(mark, Modifier.testTag("row:${w.windowId}"), transitionSpec = { Motion.crossFade() }, label = "tab state") {
            TabMarkIcon(it, Modifier.size(MARK_SIZE))
        }
        TitleAndPlace(
            Modifier.weight(1f), keepPlace = detail != null,
            title = {
                AnimatedContent(title, contentKey = ::titleAnimationKey, transitionSpec = { Motion.crossFade() }, label = "tab title") { name ->
                    TitleText(name, color = titleColor, fontSize = 17.sp, lineHeight = 22.sp,
                        fontWeight = if (quiet) FontWeight.Normal else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            place = {
                AnimatedContent(mark to (detail ?: place), contentKey = { it.first }, transitionSpec = { Motion.crossFade() }, label = "tab place") { (_, line) ->
                    if (line.isNotEmpty()) Text(line, color = if (detail != null) Rex.textSub else Rex.textDim, fontSize = 14.sp, lineHeight = 20.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
        )
        since(status?.updatedAt, now)?.let {
            Text(it, Modifier.clearAndSetSemantics {}, color = Rex.textDim, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1)
        }
    }
}

/** The room a row's leading mark takes, which lines up the text of all of them. */
private val MARK_SIZE = 20.dp

/**
 * A row's title, then its place in the room left. The place goes when there is next to none, unless [keepPlace]:
 * then the title gives up to two fifths of the row for it.
 */
@Composable
private fun TitleAndPlace(modifier: Modifier, keepPlace: Boolean, title: @Composable () -> Unit, place: @Composable () -> Unit) {
    Layout(content = { Box { title() }; Box { place() } }, modifier = modifier) { (name, rest), constraints ->
        val width = constraints.maxWidth
        val gap = 10.dp.roundToPx()
        val wanted = rest.maxIntrinsicWidth(constraints.maxHeight)
        val kept = if (keepPlace && wanted > 0) minOf(wanted, width * 2 / 5) + gap else 0
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val first = name.measure(loose.copy(maxWidth = (width - kept).coerceAtLeast(0)))
        val left = width - first.width - gap
        val second = if (left >= minOf(wanted, 40.dp.roundToPx())) rest.measure(loose.copy(maxWidth = left.coerceAtLeast(0))) else null
        val height = maxOf(first.height, second?.height ?: 0, constraints.minHeight)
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
