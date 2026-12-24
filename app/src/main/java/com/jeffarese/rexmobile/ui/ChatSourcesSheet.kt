package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.chat.ChatSiteIcons
import com.jeffarese.rexmobile.chat.ChatSource
import com.jeffarese.rexmobile.chat.httpUrl
import com.jeffarese.rexmobile.chat.sourceSiteName

@Composable
internal fun ChatSourcesButton(sources: List<ChatSource>, onClick: () -> Unit) {
    val hosts = remember(sources) { sources.asSequence().mapNotNull { it.httpUrl()?.host }.distinct().take(3).toList() }
    val label = if (sources.size == 1) "1 source" else "${sources.size} sources"
    Row(Modifier.height(48.dp).roundClickable(label, onClick = onClick).padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
            for (host in hosts) key(host) {
                Box(Modifier.size(22.dp).background(ChatLook.panel, CircleShape).padding(1.5.dp)) {
                    ChatSiteIcon(host, chip = true)
                }
            }
        }
        Text(label, color = ChatLook.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatSourcesSheet(sources: List<ChatSource>, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState()
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { keyboard?.hide() }
    val uriHandler = LocalUriHandler.current
    val defaultDark = Rex.palette === Palette.Default
    ChatModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        modifier = Modifier.padding(top = (LocalConfiguration.current.screenHeightDp * 0.055f).dp),
        shape = RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp),
        containerColor = if (defaultDark) Color(0xFF191919) else ChatLook.panel,
        contentColor = ChatLook.text,
        scrimColor = Color.Black.copy(alpha = 0.5f),
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = {
            Box(Modifier.fillMaxWidth().height(16.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp, 5.dp)
                    .background(if (defaultDark) Color(0xFF363636) else ChatLook.hairlineEdge, CircleShape))
            }
        },
    ) {
        Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
            Text("Sources", style = TextStyle(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium))
            IconButton(onDismiss, Modifier.align(Alignment.CenterStart).padding(start = 14.dp)) {
                Icon(Icons.Outlined.Close, "Close sources", Modifier.size(24.dp))
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(top = 15.dp)) {
            itemsIndexed(sources, key = { _, source -> source.url }) { index, source ->
                val url = remember(source) { source.httpUrl() } ?: return@itemsIndexed
                Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Open source") {
                    runCatching { uriHandler.openUri(url.toString()) }
                }.padding(horizontal = 24.dp, vertical = 17.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(source.title, style = TextStyle(fontSize = 16.sp, lineHeight = 21.sp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(20.dp)) { ChatSiteIcon(url.host) }
                        Text(sourceSiteName(url.host), style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, color = ChatLook.muted),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (index != sources.lastIndex) HorizontalDivider(
                    Modifier.padding(horizontal = 24.dp), thickness = Dp.Hairline,
                    color = if (defaultDark) Color(0xFF262626) else ChatLook.panelEdge,
                )
            }
        }
        Box(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    }
}

@Composable
private fun ChatSiteIcon(host: String, chip: Boolean = false) {
    // Key the state to the host so a recycled list slot never shows the previous site's image.
    val bitmap by key(host) {
        produceState<ImageBitmap?>(null) { value = ChatSiteIcons.load(host)?.asImageBitmap() }
    }
    val shape = if (chip) CircleShape else RoundedCornerShape(5.dp)
    Box(Modifier.fillMaxSize().clip(shape)
        .background(if (chip && bitmap != null) Color.White else if (bitmap == null) ChatLook.chip else Color.Transparent)
        .padding(if (chip) 2.dp else 0.dp), contentAlignment = Alignment.Center) {
        val icon = bitmap
        if (icon == null) Icon(Icons.Outlined.Language, null, Modifier.size(13.dp), tint = ChatLook.muted)
        else Image(icon, null, Modifier.fillMaxSize())
    }
}
