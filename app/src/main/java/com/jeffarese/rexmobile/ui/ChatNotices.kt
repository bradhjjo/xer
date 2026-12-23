package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.chat.isSessionNotice

@Composable
internal fun ChatNotice(item: ChatItem, modifier: Modifier) {
    if (!item.isSessionNotice) {
        Text(item.text, modifier, style = ChatLook.body.copy(color = ChatLook.muted))
        return
    }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(Modifier.weight(1f), thickness = Dp.Hairline, color = ChatLook.panelEdge)
        Text(
            if (item.noticeKind == null) "Turn interrupted" else item.text,
            style = ChatLook.body.copy(fontSize = 11.8.sp, lineHeight = 16.sp, letterSpacing = (-0.03).sp, color = ChatLook.icon),
            textAlign = TextAlign.Center,
        )
        HorizontalDivider(Modifier.weight(1f), thickness = Dp.Hairline, color = ChatLook.panelEdge)
    }
}
