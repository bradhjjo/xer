package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val TERMINAL_BAR_HEIGHT = 56.dp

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
