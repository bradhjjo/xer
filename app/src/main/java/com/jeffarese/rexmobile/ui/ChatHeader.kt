package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val CHAT_HEADER_HEIGHT = 70.dp

@Composable
internal fun ChatHeader(
    title: String,
    session: String,
    onBack: () -> Unit,
    onOverview: () -> Unit,
    onPalette: (() -> Unit)?,
    onMore: () -> Unit,
    modifier: Modifier,
    workingColor: Color?,
    menu: @Composable () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().height(CHAT_HEADER_HEIGHT).background(ChatLook.outside)
            .then(if (onPalette == null) Modifier else Modifier.pullForPalette(onOpen = onPalette))
            .padding(start = 16.dp, end = 16.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChatHeaderButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", CircleShape, onBack)
        Box(
            Modifier.weight(1f).height(48.dp).padding(start = 12.dp, end = 8.dp)
                .clickable(role = Role.Button, onClickLabel = "Open tab overview", onClick = onOverview)
                .semantics { if (workingColor != null) stateDescription = "Working" },
            contentAlignment = Alignment.CenterStart,
        ) {
            Column {
                TitleText(title, color = ChatLook.text, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, workingColor = workingColor)
                TitleText(session, color = ChatLook.icon, fontSize = 14.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        ChatHeaderButton(Icons.Outlined.ViewAgenda, "Tabs", RoundedCornerShape(topStart = 24.dp,
            bottomStart = 24.dp, topEnd = 8.dp, bottomEnd = 8.dp), onOverview)
        Box(Modifier.padding(start = 2.dp)) {
            ChatHeaderButton(Icons.Outlined.MoreVert, "More", RoundedCornerShape(topEnd = 24.dp,
                bottomEnd = 24.dp, topStart = 8.dp, bottomStart = 8.dp), onMore)
            menu()
        }
    }
}

@Composable
private fun ChatHeaderButton(icon: ImageVector, label: String, shape: Shape, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp)) {
        Box(Modifier.size(44.dp).background(ChatLook.composerButton, shape), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = ChatLook.text, modifier = Modifier.size(22.dp))
        }
    }
}
