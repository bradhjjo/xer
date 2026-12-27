package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                Icon(if (onUnfold == null) Icons.Outlined.MoreHoriz else Icons.Outlined.ExpandMore, null, Modifier.size(20.dp), tint = Rex.textDim)
            }
            TitleText(label, Modifier.weight(1f, fill = false), color = Rex.textSub, fontSize = 15.sp, lineHeight = 20.sp,
                fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = Rex.textDim, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1)
        }
        HoldMenu(menuKey, "Session", label, actions)
    }
}

/** Between the rows of a host's box, from where their text starts. */
@Composable
internal fun RowDivider() = HorizontalDivider(Modifier.padding(start = 60.dp), thickness = 1.dp, color = Rex.divider.copy(alpha = 0.7f))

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

/** The words and color a tab's state shows as, with a dot unless it is quiet. */
private data class TabLabel(val text: String, val color: Color, val dot: Boolean, val strong: Boolean)

private fun tabLabel(status: ProgramStatus?, unseen: Boolean, closing: Boolean, live: Boolean): TabLabel = when {
    closing -> TabLabel("Closing", Rex.textDim, dot = false, strong = false)
    status != null -> TabLabel(tabState(status, unseen = false).orEmpty(), statusColor(status.state), dot = true, strong = status.state != "done")
    unseen -> TabLabel("New", Rex.unseen, dot = true, strong = false)
    // What an unreachable host's tab is doing isn't known.
    else -> TabLabel(if (live) "Idle" else "Offline", Rex.textDim, dot = false, strong = false)
}

/** A tab: its title and when it last changed, over its state and where it is, or what its agent asks or failed at. */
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
    val label = tabLabel(status, unseen, closing, live)
    val paneCount = w.terminalBlocks.size
    val place = listOfNotNull(
        session.takeUnless { it.isBlank() || it.equals(title, ignoreCase = true) },
        prettyPath(meta?.pwd)?.substringAfterLast('/')?.takeIf { showFolder && it.isNotEmpty() },
        "$paneCount panes".takeIf { paneCount > 1 },
    ).joinToString(" · ")
    // Told apart from what the agent calls itself, not from the session's name standing in for it.
    val more = tabDetail(shown, windowTitle(w, meta)).takeUnless { closing } ?: place
    val quiet = status == null && !unseen
    val rowAlpha by animateFloatAsState(if (closing) 0.5f else 1f, Motion.fade(), label = "closing-alpha")
    val iconAlpha by animateFloatAsState(if (quiet) 0.6f else 1f, Motion.fade(), label = "tab icon")
    val titleColor by animateColorAsState(if (quiet) Rex.textSub else Rex.text, Motion.fade(), label = "tab title color")
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 10.dp)
            .graphicsLayer { alpha = rowAlpha }
            .semantics {
                val state = if (working && result != null) "Working, ${tabState(result, unseen)}"
                else tabState(result ?: status, unseen, closing)
                stateDescription = state ?: label.text
                if (w.blocks.size > 1 || ago != null) {
                    contentDescription = listOfNotNull("${w.blocks.size} panes".takeIf { w.blocks.size > 1 }, ago).joinToString(", ")
                }
            },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.testTag("row:${w.windowId}")) {
            ProgramIcon(programOf(meta), size = 32.dp, modifier = Modifier.graphicsLayer { alpha = iconAlpha })
            if (unseen) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp).size(9.dp)
                        .clip(CircleShape).background(Rex.surface).padding(1.5.dp).clip(CircleShape).background(Rex.unseen),
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(title, Modifier.weight(1f), contentKey = ::titleAnimationKey,
                    transitionSpec = { Motion.crossFade() }, label = "tab title",
                ) { name ->
                    TitleText(name, Modifier.fillMaxWidth(), color = titleColor, fontSize = 17.sp, lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (closing) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
                else since(status?.updatedAt, now)?.let {
                    Text(it, Modifier.clearAndSetSemantics {}, color = Rex.textDim, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1)
                }
            }
            AnimatedContent(label to more, Modifier.fillMaxWidth(), contentKey = { it.first.text },
                transitionSpec = { Motion.crossFade() }, label = "tab state",
            ) { (state, rest) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // The row's state says it to a screen reader.
                    Row(Modifier.clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
                        if (state.dot) Box(Modifier.padding(end = 6.dp).size(7.dp).background(state.color, CircleShape))
                        Text(state.text, color = if (state.strong) state.color else if (state.dot) Rex.textSub else Rex.textDim,
                            fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1,
                            fontWeight = if (state.strong) FontWeight.Medium else FontWeight.Normal)
                    }
                    if (rest.isNotEmpty()) {
                        Text(" · ", Modifier.clearAndSetSemantics {}, color = Rex.textSub, fontSize = 14.sp, lineHeight = 20.sp)
                        Text(rest, Modifier.weight(1f), color = Rex.textSub, fontSize = 14.sp, lineHeight = 20.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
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
