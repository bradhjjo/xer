package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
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
import kotlinx.coroutines.launch

/** A session line. A tap folds its tabs away; a long press opens the session's menu. */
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
    divider: Boolean,
    stale: Boolean,
    modifier: Modifier = Modifier,
) {
    val menus = LocalHoldMenus.current
    val rotation by animateFloatAsState(if (collapsed) -90f else 0f, Motion.fade(), label = "session chevron")
    Column(modifier) {
        if (divider) HorizontalDivider(Modifier.padding(start = 12.dp), thickness = 0.5.dp, color = Rex.divider)
        Box(Modifier.dimmed(stale)) {
            Row(
                Modifier.fillMaxWidth().background(if (menus.open == menuKey) Rex.keyActive else Color.Transparent).behindHoldMenu(menuKey),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).heightIn(min = 44.dp).combinedClickable(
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
                            modifier = Modifier.size(14.dp).rotate(rotation),
                        )
                    } else Icon(Icons.Outlined.MoreHoriz, "Session menu", Modifier.size(14.dp), tint = Rex.textDim)
                    Spacer(Modifier.width(6.dp))
                    AnimatedContent(label, Modifier.weight(1f, fill = false), transitionSpec = { Motion.crossFade() }, label = "session title") { title ->
                        TitleText(title, color = Rex.textDim, fontWeight = FontWeight.Medium, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (collapsed && tabs > 0) Text("$tabs", color = Rex.textDim, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
                }
                IconButton(onClick = onAdd, enabled = !adding, modifier = Modifier.size(44.dp)) {
                    if (adding) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
                    else Icon(Icons.Outlined.Add, "New tab", tint = Rex.textDim, modifier = Modifier.size(15.dp))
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
        modifier = Modifier.behindHoldMenu().padding(start = 32.dp, end = 12.dp, top = 2.dp),
    )
}

private data class SessionTab(val window: WindowView, val chip: Boolean)

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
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
    val (rows, chips) = windows.partition { tabUsesRow(it, metas, live, it.windowId in closing) }
    val tabs = rows.sortedBy { tabOrder(it, metas, live) }.map { SessionTab(it, false) } +
        chips.map { SessionTab(it, true) }
    AnimatedHomeRows(
        tabs, rowKey = { it.window.windowId }, wrap = { it.chip },
    ) { (w, chip), active, _ ->
        // A tab that turns from chip to row, or back, fades in where it now belongs, once the others have made room.
        val shownBefore = remember { booleanArrayOf(false) }
        val modeAlpha = remember(chip) { Animatable(if (shownBefore[0]) 0f else 1f).also { shownBefore[0] = true } }
        LaunchedEffect(modeAlpha) { modeAlpha.animateTo(1f, tween(Motion.FADE_MS, delayMillis = Motion.SIZE_MS / 2)) }
        Column(Modifier.graphicsLayer { alpha = modeAlpha.value }) {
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
                val target = Modifier.testTag("window:${w.windowId}").behindHoldMenu(menuKey)
                    .combinedClickable(
                        enabled = active && !isClosing,
                        onClick = open,
                        onLongClickLabel = "Tab menu",
                        onLongClick = { menus.open = menuKey },
                    )
                if (chip) {
                    IdleTabChip(w, metas, menus.open == menuKey, target)
                } else {
                    HomeWindowRow(
                        w, metas, live = live && active, closing = isClosing, now = now,
                        modifier = target.background(if (menus.open == menuKey) Rex.keyActive else Color.Transparent),
                    )
                }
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
                FlowRow(
                    if (chip) Modifier else Modifier.padding(start = 48.dp, end = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (chip) 0.dp else 6.dp),
                ) {
                    panes.forEach { pane ->
                        val bid = pane.blockId
                        val paneKey = "pane/${conn.id}/$sessionId/$bid"
                        val openPane = { onOpen(Target(conn.id, sessionId, w.windowId, bid)) }
                        val name = displayProgram(metas[bid]).ifBlank { "Terminal" }
                        Box {
                            if (!chip) PaneChip(
                                name, metas[bid], live = live && active, enabled = active && !isClosing && bid !in closingPanes,
                                held = menus.open == paneKey,
                                modifier = Modifier.testTag("pane:$bid").behindHoldMenu(paneKey),
                                onClick = openPane, onHold = { menus.open = paneKey },
                            )
                            // Keep the popup anchored here if the tab becomes an idle chip with this menu open.
                            HoldMenu(paneKey, "Pane", name) {
                                listOf(HoldAction("Open", Icons.AutoMirrored.Outlined.OpenInNew, run = openPane)) + splitActions(bid) +
                                    HoldAction("Close pane", Icons.Outlined.Close, destructive = true) { paneToClose = bid }
                            }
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
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.heightIn(min = 44.dp).widthIn(min = 44.dp).graphicsLayer { alpha = if (enabled) 1f else 0.5f }
            .combinedClickable(enabled = enabled, role = Role.Button, onClick = onClick, onLongClickLabel = "Pane menu", onLongClick = onHold)
            .semantics { tabState(status, unseen = meta?.unseen == true)?.let { stateDescription = it } }
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.heightIn(min = 30.dp).background(if (held) Rex.keyActive else Rex.bg, shape)
                .border(1.dp, Rex.divider, shape).padding(horizontal = 10.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).background(statusColor(status?.state.orEmpty()), CircleShape))
            Text(name, color = Rex.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun IdleTabChip(w: WindowView, metas: Map<String, BlockMeta>, held: Boolean, modifier: Modifier) {
    val meta = representativeBlock(w, metas)?.let(metas::get)
    val panes = w.terminalBlocks.size
    Box(
        modifier.heightIn(min = 44.dp).widthIn(max = 232.dp)
            .semantics { if (panes > 1) contentDescription = "$panes panes" }
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.testTag("idle:${w.windowId}").heightIn(min = 36.dp)
                .background(if (held) Rex.keyActive else Rex.surfaceHigh, RoundedCornerShape(10.dp))
                .padding(horizontal = 11.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProgramIcon(programOf(meta), size = 16.dp, modifier = Modifier.graphicsLayer { alpha = if (meta?.exited == true) 0.55f else 1f })
            TitleText(
                windowTitle(w, meta), modifier = Modifier.weight(1f, fill = false),
                color = if (meta?.exited == true) Rex.textFaint else Rex.textDim,
                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (panes > 1) Text(
                "$panes panes", Modifier.clearAndSetSemantics {}, color = Rex.textFaint,
                fontSize = 12.sp, lineHeight = 16.sp,
            )
        }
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

internal fun tabUsesRow(w: WindowView, metas: Map<String, BlockMeta>, live: Boolean, closing: Boolean): Boolean =
    closing || tabStatus(w, metas, live) != null || w.blocks.any { metas[it.blockId]?.unseen == true }

/** The line under a blocked or failed tab, when its agent has more to say. */
internal fun tabDetail(shown: Pair<BlockMeta, ProgramStatus>?, title: String): String? {
    val (meta, status) = shown ?: return null
    if (status.state != "blocked" && status.state != "error") return null
    return (if (status == meta.status) agentDetail(meta, title) else status.msg)
        ?.takeIf { it.isNotBlank() && !it.equals(title, ignoreCase = true) }
}

@Composable
private fun HomeWindowRow(
    w: WindowView, metas: Map<String, BlockMeta>, live: Boolean, closing: Boolean, now: Long, modifier: Modifier = Modifier,
) {
    val meta = representativeBlock(w, metas)?.let(metas::get)
    val title = windowTitle(w, meta)
    val shown = tabStatus(w, metas, live)
    val detail = tabDetail(shown, title)
    val panes = w.blocks.mapNotNull { metas[it.blockId] }
    val unseen = panes.any { it.unseen }
    val statuses = panes.flatMap { it.statuses }
    // Announce both when different panes have work and a result.
    val working = live && !closing && statuses.any { it.state == "working" }
    val result = statuses.lastOrNull { it.state == "error" } ?: statuses.firstOrNull { it.state == "done" }
        ?: meta?.status?.takeIf { it.state == "blocked" }
    val status = shown?.second
    val ago = spokenSince(status?.updatedAt, now)
    val rowAlpha by animateFloatAsState(if (closing) 0.5f else 1f, Motion.fade(), label = "closing-alpha")
    Row(
        modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 4.dp)
            .graphicsLayer { alpha = rowAlpha }
            .semantics {
                val state = if (working && result != null) "Working, ${tabState(result, unseen)}"
                else tabState(result ?: status, unseen, closing)
                if (state != null) stateDescription = state
                if (w.blocks.size > 1 || ago != null) {
                    contentDescription = listOfNotNull("${w.blocks.size} panes".takeIf { w.blocks.size > 1 }, ago).joinToString(", ")
                }
            },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.testTag("row:${w.windowId}")) {
            ProgramIcon(programOf(meta), size = 24.dp)
            if (unseen) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp).size(9.dp)
                        .clip(CircleShape).background(Rex.surface).padding(1.5.dp).clip(CircleShape).background(Rex.unseen),
                )
            }
        }
        Column(Modifier.weight(1f)) {
            AnimatedContent(title, contentKey = ::titleAnimationKey,
                transitionSpec = { Motion.crossFade() }, label = "tab title",
            ) { name ->
                TitleText(
                    name, color = if (meta?.exited == true) Rex.textDim else Rex.text,
                    fontSize = 14.sp,
                    fontWeight = if (status?.state in setOf("working", "blocked", "error")) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (detail != null) {
                Text(detail, color = Rex.textDim, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (status != null) {
            val color = statusColor(status.state)
            Row(
                Modifier.widthIn(max = 120.dp).clearAndSetSemantics {},
                horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(6.dp).background(color, CircleShape))
                val done = status.state == "done"
                val text = if (done) since(status.updatedAt, now) else tabState(status, unseen = false)
                if (text != null) Text(text, color = if (done) Rex.textDim else color, fontSize = 12.sp,
                    lineHeight = 16.sp, fontWeight = if (done) FontWeight.Normal else FontWeight.Medium)
            }
        }
        if (closing) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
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
