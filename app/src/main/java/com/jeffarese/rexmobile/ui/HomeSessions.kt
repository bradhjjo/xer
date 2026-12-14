package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.HomePane
import com.jeffarese.rexmobile.model.HomeTab
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.model.programOf
import com.jeffarese.rexmobile.model.statusRank
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.rex.WindowView
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SessionHeader(
    label: String,
    collapsed: Boolean,
    canToggle: Boolean,
    adding: Boolean,
    onToggle: () -> Unit,
    onAdd: () -> Unit,
    onRename: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (collapsed) -90f else 0f, Motion.fade(), label = "session chevron")
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(label, Modifier.weight(1f), transitionSpec = { Motion.crossFade() }, label = "session title") { title ->
            TitleText(title, color = Rex.textDim, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onAdd, enabled = !adding) {
            if (adding) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
            else Icon(Icons.Outlined.AddCircleOutline, "New tab", tint = Rex.textDim, modifier = Modifier.size(20.dp))
        }
        Box {
            Box(
                Modifier.size(48.dp).clip(CircleShape).combinedClickable(
                    role = Role.Button,
                    onClick = if (canToggle) onToggle else ({ menu = true }),
                    onLongClickLabel = "Session menu",
                    onLongClick = { menu = true },
                ),
                contentAlignment = Alignment.Center,
            ) {
                if (canToggle) {
                    Icon(
                        Icons.Outlined.ExpandMore, if (collapsed) "Expand" else "Collapse", tint = Rex.textDim,
                        modifier = Modifier.size(20.dp).rotate(rotation),
                    )
                } else Icon(Icons.Outlined.MoreHoriz, "Session menu", tint = Rex.textDim)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Rename session") }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text("Close session", color = Rex.error) }, onClick = { menu = false; onClose() })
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
        if (loaded) "No tabs" else "Loading…", color = Rex.textFaint, fontSize = 14.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 6.dp),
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
    onOpen: (Target) -> Unit,
) {
    if (windows.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tabToRename by remember { mutableStateOf<WindowView?>(null) }
    var confirmClose by remember { mutableStateOf<WindowView?>(null) }
    // Tabs asked to close: they stay, faded, until the host's event removes them.
    var closing by remember { mutableStateOf(setOf<String>()) }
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
    val ordered = remember(windows, metas, live) { windows.sortedBy { tabOrder(it, metas, live) } }
    AnimatedHomeRows(
        ordered, rowKey = { it.windowId },
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp).fillMaxWidth()
            .clip(RoundedCornerShape(18.dp)).background(Rex.surface),
    ) { w, active, last ->
        Column {
            var menu by remember { mutableStateOf(false) }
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    HomeWindowRow(
                        w, metas, live = live && active, closing = isClosing, showArrow = !canToggle,
                        modifier = Modifier.testTag("window:${w.windowId}").combinedClickable(
                            enabled = active && !isClosing,
                            onClick = { onOpen(Target(conn.id, sessionId, w.windowId, null)) },
                            onLongClickLabel = "Tab menu",
                            onLongClick = { menu = true },
                        ),
                    )
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (canToggle) DropdownMenuItem(text = { Text(pinLabel) }, onClick = { menu = false; togglePin() })
                        DropdownMenuItem(text = { Text("Rename tab") }, onClick = { menu = false; tabToRename = w })
                        DropdownMenuItem(text = { Text("Close tab", color = Rex.error) }, onClick = { menu = false; confirmClose = w })
                    }
                }
                if (canToggle) {
                    val title = windowTitle(w, representativeBlock(w, metas)?.let { metas[it] })
                    IconButton(onClick = ::togglePin) {
                        Icon(
                            if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            "${if (isPinned) "Unpin" else "Pin"} $title",
                            Modifier.size(18.dp), tint = if (isPinned) Rex.accent else Rex.textDim,
                        )
                    }
                }
            }
            if (!last) HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 52.dp))
        }
    }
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

/**
 * Where a tab goes in its session's list: the ones that need the user first (asking, then failed), then the
 * working ones, then the rest, and finished ones last. Any pane counts; work isn't claimed on an offline host.
 * The sort is stable, so tabs in the same state keep the host's order.
 */
internal fun tabOrder(w: WindowView, metas: Map<String, BlockMeta>, live: Boolean): Int {
    val highest = w.blocks.asSequence()
        .flatMap { metas[it.blockId]?.statuses.orEmpty() }
        .map { it.state }
        .filter { live || it != "working" }
        .maxByOrNull(::statusRank)
    return when (highest) {
        "blocked" -> 0
        "error" -> 1
        "working" -> 2
        "done" -> 4
        else -> 3
    }
}

/** One tab. [live] is false while its host is unreachable, when a working agent may well have stopped. */
@Composable
private fun HomeWindowRow(
    w: WindowView, metas: Map<String, BlockMeta>, live: Boolean, closing: Boolean, showArrow: Boolean, modifier: Modifier = Modifier,
) {
    val bid = representativeBlock(w, metas)
    val meta = bid?.let { metas[it] }
    val title = windowTitle(w, meta)
    val path = prettyPath(meta?.pwd)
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
        modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 14.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)
            .graphicsLayer { alpha = rowAlpha }
            .semantics {
                val state = if (working != null && status != null) "Working, ${tabState(status, unseen)}"
                else tabState(status ?: working, unseen, closing)
                if (state != null) stateDescription = state
                if (w.blocks.size > 1) contentDescription = "${w.blocks.size} panes"
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            ProgramIcon(programOf(meta), size = 26.dp)
            if (unseen) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).size(10.dp)
                        .clip(CircleShape).background(Rex.surface).padding(1.5.dp).clip(CircleShape).background(Rex.unseen),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        val stacked = LocalDensity.current.fontScale >= 1.5f
        if (stacked) {
            Column(Modifier.weight(1f)) {
                WindowTitle(title, meta?.exited == true)
                if (path != null) WindowPath(path)
            }
        } else {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                WindowTitle(title, meta?.exited == true, Modifier.weight(1f, fill = false))
                if (path != null) {
                    Spacer(Modifier.width(6.dp))
                    WindowPath(path, Modifier.weight(1f, fill = false))
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        if (closing) {
            CircularProgressIndicator(Modifier.padding(end = 6.dp).size(14.dp), strokeWidth = 1.5.dp, color = Rex.textDim)
        } else {
            if (result != null) {
                Box(Modifier.clearAndSetSemantics {}) { StatusBadge(result, false) }
            }
        }
        if (showArrow) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textFaint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun WindowTitle(title: String, exited: Boolean, modifier: Modifier = Modifier) {
    AnimatedContent(
        title, modifier, contentKey = ::titleAnimationKey,
        transitionSpec = { Motion.crossFade() }, label = "tab title",
    ) { name ->
        TitleText(name, color = if (exited) Rex.textDim else Rex.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun WindowPath(path: String, modifier: Modifier = Modifier) {
    Text(path, color = Rex.textFaint, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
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
