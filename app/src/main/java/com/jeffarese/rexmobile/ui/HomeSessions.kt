package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.HorizontalSplit
import androidx.compose.material.icons.outlined.MoreHoriz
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
import androidx.compose.ui.draw.rotate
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The corner of a session's card: its header and its tabs are two rows of Home's list that join into one box. */
private val SESSION_CORNER = 18.dp

/** The part of a session's card under its header. */
@Composable
private fun Modifier.sessionBody() = padding(horizontal = 16.dp).fillMaxWidth()
    .clip(RoundedCornerShape(bottomStart = SESSION_CORNER, bottomEnd = SESSION_CORNER)).background(Rex.surface)

/** The top of a session's card. A tap folds its [tabs] away; a long press opens the session's menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SessionHeader(
    menuKey: String,
    label: String,
    tabs: Int,
    collapsed: Boolean,
    canToggle: Boolean,
    adding: Boolean,
    onToggle: () -> Unit,
    onOpen: (() -> Unit)?,
    onAdd: () -> Unit,
    onRename: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val menus = LocalHoldMenus.current
    val rotation by animateFloatAsState(if (collapsed) -90f else 0f, Motion.fade(), label = "session chevron")
    val bottom by animateDpAsState(if (collapsed) SESSION_CORNER else 0.dp, Motion.size(), label = "session corner")
    Box(
        modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp).fillMaxWidth()
            .clip(RoundedCornerShape(SESSION_CORNER, SESSION_CORNER, bottom, bottom)).background(Rex.surface),
    ) {
        Row(
            Modifier.fillMaxWidth().background(if (menus.open == menuKey) Rex.keyActive else Color.Transparent).behindHoldMenu(menuKey),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp).combinedClickable(
                    role = Role.Button,
                    onClick = if (canToggle) onToggle else ({ menus.open = menuKey }),
                    onLongClickLabel = "Session menu",
                    onLongClick = { menus.open = menuKey },
                ).padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (canToggle) {
                    Icon(
                        Icons.Outlined.ExpandMore, if (collapsed) "Expand" else "Collapse", tint = Rex.textDim,
                        modifier = Modifier.size(20.dp).rotate(rotation),
                    )
                } else Icon(Icons.Outlined.MoreHoriz, "Session menu", Modifier.size(20.dp), tint = Rex.textDim)
                Spacer(Modifier.width(8.dp))
                AnimatedContent(label, Modifier.weight(1f, fill = false), transitionSpec = { Motion.crossFade() }, label = "session title") { title ->
                    TitleText(title, color = Rex.text.copy(alpha = .88f), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (collapsed && tabs > 0) Text("$tabs", color = Rex.textDim, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
            }
            IconButton(onClick = onAdd, enabled = !adding) {
                if (adding) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
                else Icon(Icons.Outlined.Add, "New tab", tint = Rex.textDim, modifier = Modifier.size(20.dp))
            }
        }
        HoldMenu(menuKey, "Session", label) {
            buildList {
                onOpen?.let { add(HoldAction("Open", Icons.AutoMirrored.Outlined.OpenInNew, run = it)) }
                add(HoldAction("New tab", Icons.Outlined.Add, run = onAdd))
                add(HoldAction("Rename session", Icons.Outlined.Edit, run = onRename))
                add(HoldAction("Close session", Icons.Outlined.Close, destructive = true, run = onClose))
            }
        }
    }
}

@Composable
internal fun HomeRowVisibility(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible, modifier,
        enter = expandVertically(Motion.size(), expandFrom = Alignment.Top) + fadeIn(Motion.fade()),
        exit = shrinkVertically(Motion.size(), shrinkTowards = Alignment.Top) + fadeOut(Motion.fade()),
    ) { content() }
}

/** A session with no tabs, or whose tabs haven't arrived yet. */
@Composable
internal fun EmptySession(loaded: Boolean) {
    Text(
        if (loaded) "No tabs" else "Loading…", color = Rex.textDim, fontSize = 14.sp,
        modifier = Modifier.sessionBody().behindHoldMenu().padding(start = 40.dp, end = 20.dp, top = 2.dp, bottom = 14.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WindowGroup(
    model: AppModel,
    feedback: ManagementFeedback,
    conn: HostConnection,
    sessionId: String,
    windows: List<WindowView>,
    metas: Map<String, BlockMeta>,
    live: Boolean,
    canPin: Boolean,
    pinned: Set<HomeTab>,
    now: Long,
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
    val ordered = remember(windows, metas, live) { windows.sortedBy { tabOrder(it, metas, live) } }
    AnimatedHomeRows(
        ordered, rowKey = { it.windowId },
        modifier = Modifier.sessionBody(),
    ) { w, active, _ ->
        Column {
            HorizontalDivider(color = Rex.divider, thickness = 0.5.dp)
            val menuKey = "tab/${conn.id}/$sessionId/${w.windowId}"
            val open = { onOpen(Target(conn.id, sessionId, w.windowId, null)) }
            val isClosing = w.windowId in closing
            val tab = HomeTab(conn.id, sessionId, w.windowId)
            val isPinned = tab in pinned
            val canToggle = active && !isClosing && (isPinned || canPin && shownBlock(w) != null)
            val pinLabel = if (isPinned) "Unpin tab" else "Pin tab"
            fun togglePin() {
                if (isPinned) model.homeShortcuts.unpin(tab)
                else {
                    // Resolve against current focus and layout, not the rendered row's snapshot.
                    val window = conn.state.value.views[sessionId]?.windows?.firstOrNull { it.windowId == tab.windowId }
                    window?.let(::shownBlock)?.let { bid -> model.pinOnHome(conn, HomePane(tab, bid)) }
                }
            }
            Box {
                HomeWindowRow(
                    w, metas, live = live && active, closing = isClosing, now = now,
                    modifier = Modifier.testTag("window:${w.windowId}")
                        .background(if (menus.open == menuKey) Rex.keyActive else Color.Transparent)
                        .behindHoldMenu(menuKey).combinedClickable(
                            enabled = active && !isClosing,
                            onClick = open,
                            onLongClickLabel = "Tab menu",
                            onLongClick = { menus.open = menuKey },
                        ),
                )
                HoldMenu(menuKey, "Tab", windowTitle(w, representativeBlock(w, metas)?.let { metas[it] })) {
                    buildList {
                        add(HoldAction("Open", Icons.AutoMirrored.Outlined.OpenInNew, run = open))
                        if (canToggle) add(HoldAction(pinLabel, Icons.Outlined.PushPin, run = ::togglePin))
                        shownBlock(w)?.let { addAll(splitActions(it)) }
                        add(HoldAction("Rename tab", Icons.Outlined.Edit) { tabToRename = w })
                        add(HoldAction("Close tab", Icons.Outlined.Close, destructive = true) { confirmClose = w })
                    }
                }
            }
            val panes = w.terminalBlocks
            if (panes.size > 1) {
                Column(
                    Modifier.padding(start = 60.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    panes.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { pane ->
                                val bid = pane.blockId
                                val paneKey = "pane/${conn.id}/$sessionId/$bid"
                                val openPane = { onOpen(Target(conn.id, sessionId, w.windowId, bid)) }
                                val name = displayProgram(metas[bid]).ifBlank { "Terminal" }
                                Box(Modifier.weight(1f)) {
                                    PaneChip(
                                        name, metas[bid], live = live && active, enabled = active && !isClosing && bid !in closingPanes,
                                        held = menus.open == paneKey,
                                        modifier = Modifier.testTag("pane:$bid").behindHoldMenu(paneKey),
                                        onClick = openPane, onHold = { menus.open = paneKey },
                                    )
                                    HoldMenu(paneKey, "Pane", name) {
                                        listOf(HoldAction("Open", Icons.AutoMirrored.Outlined.OpenInNew, run = openPane)) + splitActions(bid) +
                                            HoldAction("Close pane", Icons.Outlined.Close, destructive = true) { paneToClose = bid }
                                    }
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
    paneToClose?.let { bid -> ClosePaneDialog(onDismiss = { paneToClose = null }) { confirmClosePane(bid) } }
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

/** One pane of a split tab, under the tab: its program, and a dot for its state. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PaneChip(
    name: String, meta: BlockMeta?, live: Boolean, enabled: Boolean, held: Boolean,
    modifier: Modifier, onClick: () -> Unit, onHold: () -> Unit,
) {
    val status = meta?.statuses?.filter { statusRank(it.state) > 0 && (live || it.state != "working") }?.maxByOrNull { statusRank(it.state) }
    val shape = RoundedCornerShape(11.dp)
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).graphicsLayer { alpha = if (enabled) 1f else 0.5f }
            .clip(shape).background(if (held) Rex.keyActive else Rex.bg).border(1.dp, Rex.divider, shape)
            .combinedClickable(enabled = enabled, role = Role.Button, onClick = onClick, onLongClickLabel = "Pane menu", onLongClick = onHold)
            .semantics { tabState(status, unseen = meta?.unseen == true)?.let { stateDescription = it } }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).background(statusColor(status?.state.orEmpty()), CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(name, color = Rex.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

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

/** What a tab's second line says after its state: what the agent last said, or else the folder, unless that's the title. */
internal fun tabDetail(shown: Pair<BlockMeta, ProgramStatus>?, title: String, path: String?): String? {
    val said = shown?.let { (meta, status) ->
        if (status == meta.status) agentDetail(meta, title) else status.msg?.takeIf { it.isNotBlank() }
    }
    return (said ?: path)?.takeUnless { it.equals(title, ignoreCase = true) }
}

/** One tab: its name, then its state, what it last said and when. [live] is false while its host is unreachable, when a working agent may well have stopped. */
@Composable
private fun HomeWindowRow(
    w: WindowView, metas: Map<String, BlockMeta>, live: Boolean, closing: Boolean, now: Long, modifier: Modifier = Modifier,
) {
    val bid = representativeBlock(w, metas)
    val meta = bid?.let { metas[it] }
    val title = windowTitle(w, meta)
    val shown = tabStatus(w, metas, live)
    val detail = tabDetail(shown, title, prettyPath(meta?.pwd))
    // A split tab can have work and a result in different panes. Don't claim work on an offline host.
    var unseen = false
    var work: ProgramStatus? = null
    var result: ProgramStatus? = null
    for (block in w.blocks) {
        val pane = metas[block.blockId] ?: continue
        unseen = unseen || pane.unseen
        for (s in pane.statuses) {
            when (s.state) {
                "working" -> work = s
                "error" -> result = s
                "done" -> if (result == null) result = s
            }
        }
    }
    val working = work.takeIf { live && !closing }
    val status = result ?: meta?.status?.takeIf { it.state == "blocked" }
    val rowAlpha by animateFloatAsState(if (closing) 0.5f else 1f, Motion.fade(), label = "closing-alpha")
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 12.dp)
            .graphicsLayer { alpha = rowAlpha }
            .semantics {
                val state = if (working != null && status != null) "Working, ${tabState(status, unseen)}"
                else tabState(status ?: working, unseen, closing)
                if (state != null) stateDescription = state
                if (w.blocks.size > 1) contentDescription = "${w.blocks.size} panes"
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.align(Alignment.Top)) {
            ProgramIcon(programOf(meta), size = 34.dp)
            if (unseen) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).size(10.dp)
                        .clip(CircleShape).background(Rex.surface).padding(1.5.dp).clip(CircleShape).background(Rex.unseen),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            WindowTitle(title, meta?.exited == true)
            if (shown != null) {
                val color = statusColor(shown.second.state)
                Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).background(color, CircleShape))
                    Spacer(Modifier.width(6.dp))
                    // The row's state description says this, with "new" when it is.
                    Text(
                        tabState(shown.second, unseen = false).orEmpty(), color = color,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                    since(shown.second.updatedAt, now)?.let { ago ->
                        val spoken = spokenSince(shown.second.updatedAt, now).orEmpty()
                        Text(
                            ago, color = Rex.textDim, fontSize = 13.sp, maxLines = 1,
                            modifier = Modifier.padding(start = 6.dp).clearAndSetSemantics { contentDescription = spoken },
                        )
                    }
                }
            }
            if (detail != null) {
                Text(detail, Modifier.padding(top = 3.dp), color = Rex.textDim, fontSize = 14.sp, lineHeight = 19.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (closing) {
            CircularProgressIndicator(Modifier.padding(start = 10.dp).size(14.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
        }
    }
}

@Composable
private fun WindowTitle(title: String, exited: Boolean, modifier: Modifier = Modifier) {
    AnimatedContent(
        title, modifier, contentKey = ::titleAnimationKey,
        transitionSpec = { Motion.crossFade() }, label = "tab title",
    ) { name ->
        TitleText(name, color = if (exited) Rex.textDim else Rex.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
