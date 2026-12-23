package com.jeffarese.rexmobile.ui

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.runtime.State
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val TERMINAL_BAR_HEIGHT = 56.dp
private val BarVerticalPadding = 4.dp
private val BarTitleSize = 15.5.sp
internal val HeaderCellWidth = 45.dp
internal val HeaderCellHeight = 44.dp
private val BarSessionSize = 12.sp
private val ProgramIconSize = 28.dp
private val ProgramIconGap = 8.dp
private val OverviewChevronSize = 16.dp

// A landscape keyboard may leave little more than the height of the header and the composer.
@Composable
private fun inlineBarLabels(): Boolean =
    LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE && LocalDensity.current.fontScale > 1.2f

@Composable
internal fun terminalBarHeight(): Dp = with(LocalDensity.current) {
    // Cover RexTheme's 1.38em line metrics, rounding each line separately.
    val titleLine = (BarTitleSize.toDp() * 1.4f).roundToPx().toDp()
    val sessionLine = (BarSessionSize.toDp() * 1.4f).roundToPx().toDp()
    val labels = if (inlineBarLabels()) titleLine else titleLine + maxOf(sessionLine, OverviewChevronSize)
    maxOf(if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) TERMINAL_BAR_HEIGHT else TERMINAL_BAR_HEIGHT + 8.dp, labels + BarVerticalPadding * 2)
}

/**
 * Shared by the terminal, chat, and tab overview. The overview uses ✕ in place of ‹.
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
    backIcon: ImageVector = ChatBack,
    backLabel: String = "Back",
    titleLabel: String = "Open tab overview",
    moreEnabled: Boolean = true,
    workingColor: Color? = null,
    chat: Boolean = false,
    gauge: AgentGauge? = null,
    onUsage: () -> Unit = {},
    paneCount: Int = 1,
    chatToggle: PaletteCommand? = null,
    chatProgress: State<Float>? = null,
    menu: @Composable () -> Unit = {},
) {
    val barHeight = terminalBarHeight()
    val progress = chatProgress ?: chatModeIconProgress(chat)
    val bg = Rex.bg
    val chatOutside = ChatLook.outside
    Row(
        modifier.fillMaxWidth().height(barHeight).drawBehind {
            drawRect(androidx.compose.ui.graphics.lerp(bg, chatOutside, progress.value))
        }.testTag("terminal-top-bar")
            .then(if (onPalette != null) Modifier.pullForPalette(onOpen = onPalette) else Modifier)
            .padding(start = 13.7.dp, end = 14.2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Box(Modifier.size(44.dp).background(ChatLook.headerCell, CircleShape), contentAlignment = Alignment.Center) {
                Icon(backIcon, backLabel, tint = Rex.text)
            }
        }
        BoxWithConstraints(
            Modifier.weight(1f).height(barHeight - BarVerticalPadding * 2).clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClickLabel = titleLabel, onClick = onOverview)
                .semantics {
                    if (paneCount > 1) {
                        stateDescription = if (workingColor != null) "Working, $paneCount panes" else "$paneCount panes"
                    } else if (workingColor != null) {
                        stateDescription = "Working"
                    }
                }
                .padding(start = 3.7.dp, end = 4.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            // Keep room for label glyphs and an ellipsis before spending width on decoration.
            val inline = inlineBarLabels()
            val labelWidth = with(LocalDensity.current) { BarTitleSize.toDp() * (if (inline) 6 else 3) }
            val showChevron = maxWidth >= labelWidth + OverviewChevronSize
            val reserveProgramIcon = maxWidth >= labelWidth + OverviewChevronSize + ProgramIconSize + ProgramIconGap
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (reserveProgramIcon) {
                    val iconWidth = (ProgramIconSize + ProgramIconGap) * (1f - progress.value)
                    if (iconWidth > 0.dp) Box(Modifier.width(iconWidth).graphicsLayer {
                        alpha = 1f - progress.value
                        clip = true
                    }) { TopBarProgramIcon(program, paneCount) }
                }
                val titleText: @Composable (Modifier) -> Unit = { space ->
                    TitleText(
                        title, space, color = if (chat) ChatLook.text else Rex.text, fontWeight = FontWeight.SemiBold,
                        fontSize = BarTitleSize, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                val sessionText: @Composable (Modifier) -> Unit = { space ->
                    Row(space, verticalAlignment = Alignment.CenterVertically) {
                        TitleText(
                            session, color = if (chat) ChatLook.muted else Rex.textDim, fontSize = BarSessionSize, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        if (showChevron && progress.value < 1f) {
                            Icon(Icons.Outlined.ExpandMore, null, tint = Rex.textDim, modifier = Modifier.size(OverviewChevronSize).graphicsLayer { alpha = 1f - progress.value })
                        }
                    }
                }
                if (inline) {
                    titleText(Modifier.weight(1f, fill = false))
                    sessionText(Modifier.weight(0.8f, fill = false))
                } else {
                    Column(Modifier.weight(1f)) {
                        titleText(Modifier)
                        sessionText(Modifier)
                    }
                }
            }
        }
        // Offset the paint inside the 48dp targets rather than shrinking the targets.
        Row(verticalAlignment = Alignment.CenterVertically) {
            gauge?.let {
                UsageGaugeButton(it, onUsage, size = HeaderCellWidth, background = ChatLook.headerCell,
                    shape = headerCellShape(first = true, last = false), segmented = true,
                    cellOffset = if (chatToggle == null) 1.dp else 2.dp)
            }
            if (chatToggle != null) ChatModeButton(chatToggle, chat,
                if (chat && workingColor != null) ChatLook.working else workingColor,
                shape = headerCellShape(first = gauge == null, last = false), segmented = true)
            Box {
                Box(Modifier.size(48.dp).roundClickable("More", moreEnabled, onMore),
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(HeaderCellWidth, HeaderCellHeight).background(ChatLook.headerCell,
                        headerCellShape(first = gauge == null && chatToggle == null, last = true)),
                        contentAlignment = Alignment.Center) {
                        val ink = ChatLook.text
                        Canvas(Modifier.size(24.dp).semantics { contentDescription = "More" }) {
                            for (dot in -1..1) {
                                drawCircle(ink, radius = 1.6.dp.toPx(),
                                    center = center + Offset(-1.6.dp.toPx(), dot * 6.6.dp.toPx()))
                            }
                        }
                    }
                }
                menu()
            }
        }
    }
}

/** The backing cards peek into the row's existing spacing without moving the title. */
@Composable
internal fun TopBarProgramIcon(program: String, paneCount: Int) {
    val size = ProgramIconSize
    val layers = stackLayers(paneCount)
    val icon = Modifier.testTag("top-bar-program-$program")
    if (layers == 0) {
        ProgramIcon(program, size = size, modifier = icon)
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
            ProgramIcon(program, size = size, modifier = icon)
        }
    }
}

/** A tab with multiple panes shows up to two backing cards. */
internal fun stackLayers(paneCount: Int): Int = when {
    paneCount <= 1 -> 0
    paneCount == 2 -> 1
    else -> 2
}

internal val HeaderControlShape = RoundedCornerShape(14.dp)

private fun headerCellShape(first: Boolean, last: Boolean): RoundedCornerShape {
    val start = if (first) 24.dp else 8.dp
    val end = if (last) 24.dp else 8.dp
    return RoundedCornerShape(start, end, end, start)
}
