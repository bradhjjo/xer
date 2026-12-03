package com.jeffarese.rexmobile.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun chatLandscape(): Boolean =
    LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

@Composable
internal fun chatHeaderHeight() = with(LocalDensity.current) {
    if (chatLandscape()) maxOf(40.dp, 21.sp.toDp()) else maxOf(70.dp, 22.sp.toDp() + 20.sp.toDp() + 12.dp)
}

@Composable
internal fun ChatHeader(
    title: String,
    session: String,
    program: String,
    onBack: () -> Unit,
    onOverview: () -> Unit,
    onPalette: (() -> Unit)?,
    onMore: () -> Unit,
    modifier: Modifier,
    workingColor: Color?,
    backgroundTask: String? = null,
    gauge: AgentGauge? = null,
    onUsage: () -> Unit = {},
    paneCount: Int = 1,
    menu: @Composable () -> Unit,
) {
    val compact = chatLandscape()
    Row(
        modifier.fillMaxWidth().height(chatHeaderHeight()).background(ChatLook.outside)
            .then(if (onPalette == null) Modifier else Modifier.pullForPalette(onOpen = onPalette))
            .padding(start = 16.dp, end = 16.dp, top = if (compact) 0.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChatHeaderButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", CircleShape, onBack)
        Box(
            Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)
                .clickable(role = Role.Button, onClickLabel = "Open tab overview", onClick = onOverview)
                .semantics {
                    if (paneCount > 1) {
                        stateDescription = if (workingColor != null) "Working, $paneCount panes" else "$paneCount panes"
                    } else if (workingColor != null) {
                        stateDescription = "Working"
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (paneCount > 1) {
                    TopBarProgramIcon(program, paneCount)
                    Box(Modifier.width(8.dp))
                }
                if (compact) {
                    ChatTitle(title, Modifier.weight(2f, fill = false))
                    Box(Modifier.width(12.dp))
                    ChatSession(session, Modifier.weight(1f, fill = false))
                } else {
                    Column {
                        ChatTitle(title)
                        ChatSession(session)
                    }
                }
            }
        }
        gauge?.let {
            UsageGaugeButton(it, onUsage, size = if (compact) 36.dp else 44.dp, background = ChatLook.composerButton)
        }
        ChatHeaderButton(Icons.Outlined.ViewAgenda, "Tabs", RoundedCornerShape(topStart = 24.dp,
            bottomStart = 24.dp, topEnd = 8.dp, bottomEnd = 8.dp), onOverview, backgroundTask)
        Box(Modifier.padding(start = 2.dp)) {
            ChatHeaderButton(Icons.Outlined.MoreVert, "More", RoundedCornerShape(topEnd = 24.dp,
                bottomEnd = 24.dp, topStart = 8.dp, bottomStart = 8.dp), onMore)
            menu()
        }
    }
}

@Composable
private fun ChatTitle(title: String, modifier: Modifier = Modifier) {
    TitleText(title, color = ChatLook.text, fontSize = 16.sp, fontWeight = FontWeight.Medium,
        modifier = modifier, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ChatSession(session: String, modifier: Modifier = Modifier) {
    TitleText(session, color = ChatLook.icon, fontSize = 14.sp, maxLines = 1,
        modifier = modifier, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ChatHeaderButton(icon: ImageVector, label: String, shape: Shape, onClick: () -> Unit, backgroundTask: String? = null) {
    val size = if (chatLandscape()) 36.dp else 44.dp
    IconButton(onClick = onClick, modifier = Modifier.size(size)) {
        Box(Modifier.size(size).background(ChatLook.composerButton, shape), contentAlignment = Alignment.Center) {
            if (backgroundTask == null) {
                Icon(icon, label, tint = ChatLook.text, modifier = Modifier.size(22.dp))
            } else {
                Box(Modifier.semantics { contentDescription = label; stateDescription = backgroundTask }) {
                    BackgroundTaskRing()
                }
            }
        }
    }
}
