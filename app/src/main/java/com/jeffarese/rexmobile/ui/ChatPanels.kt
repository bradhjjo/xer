package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.rex.WindowView
import com.jeffarese.rexmobile.terminal.ScreenInfo

@Composable
internal fun ChatBottom(
    pane: PaneChatState,
    input: ChatPaneInput,
    enabled: Boolean,
    composerCovered: Boolean,
    working: Boolean,
    screen: ScreenInfo,
    picker: ClaudePickerState?,
    pickerEnabled: Boolean,
    tabs: List<ChatDockTab>,
    selectedTab: Target,
    onSelectTab: (Target) -> Unit,
) {
    val preview = ChatComposerPreview(enabled && !composerCovered, working, input.stopEnabled(screen, working),
        composerCovered = composerCovered, screen.claudeSuggestion.takeIf { !working }, picker, pickerEnabled, input.isClaude,
        tabs, selectedTab)
    SideEffect { pane.preview.composer = preview }
    // Keep the covered terminal's rows stable: resizing it would redraw the live menu we answer.
    Box(Modifier.onSizeChanged { pane.preview.composerHeight = it.height }
        .then(if (composerCovered) Modifier.background(ChatLook.panel) else Modifier)) {
        Box(if (composerCovered) Modifier.alpha(0f).clearAndSetSemantics { } else Modifier) {
            ChatComposer(pane, preview.enabled, working, preview.stopEnabled, input::stop, input,
                suggestion = preview.suggestion, picker = picker, pickerEnabled = pickerEnabled,
                tabs = tabs, selectedTab = selectedTab, onSelectTab = onSelectTab.takeIf { enabled && !composerCovered })
        }
    }
}

internal data class ChatDockTab(val target: Target, val label: String, val working: Boolean)

internal fun chatDockTabs(
    windows: List<WindowView>, blocks: Map<String, BlockMeta>, host: String, session: String,
): List<ChatDockTab> = buildList {
    for (window in windows) {
        val ids = window.terminalBlocks.map { it.blockId }
        val placed = window.placedBlocks.filter { it.first in ids }
        val ordered = paneOrder(placed) + ids.filter { id -> placed.none { it.first == id } }
        for ((index, id) in ordered.withIndex()) {
            val meta = blocks[id]
            val title = windowTitle(window, meta)
            val program = displayProgram(meta)
            val label = if (program.isNotEmpty() && !title.equals(program, ignoreCase = true)) "$title · $program" else title
            val paneLabel = if (ordered.size > 1) "$label · ${index + 1}" else label
            add(ChatDockTab(Target(host, session, window.windowId, id), paneLabel, meta?.status?.state == "working"))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChatDockTabs(tabs: List<ChatDockTab>, selected: Target?, onSelect: ((Target) -> Unit)?) {
    Row(Modifier.horizontalScroll(rememberScrollState(), enabled = onSelect != null).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (tab in tabs) key(tab.target) {
            val active = tab.target == selected
            val bringIntoView = remember { BringIntoViewRequester() }
            if (active) LaunchedEffect(bringIntoView) { bringIntoView.bringIntoView() }
            Box(Modifier.bringIntoViewRequester(bringIntoView).heightIn(min = 48.dp)
                .then(if (onSelect == null) Modifier else Modifier.selectable(
                    selected = active, role = Role.Tab, onClick = { if (!active) onSelect(tab.target) },
                )).semantics { if (tab.working && !active) stateDescription = "Working" },
                contentAlignment = Alignment.Center) {
                Row(Modifier.heightIn(min = 36.dp)
                    .background(if (active) Rex.accent.copy(alpha = 0.16f) else Color.Transparent, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (tab.working && !active) Box(Modifier.size(6.dp).background(Rex.working, CircleShape))
                    Text(tab.label, color = if (active) Rex.accent else Rex.textDim,
                        fontSize = 13.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
