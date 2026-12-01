package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.chat.ChatTool

@Composable
internal fun ChatBottom(
    pane: PaneChatState,
    input: ChatPaneInput,
    enabled: Boolean,
    awaitingApproval: Boolean,
    working: Boolean,
    screen: ScreenInfo,
) {
    // Keep the covered terminal's rows stable: resizing it would redraw the live menu we answer.
    Box(if (awaitingApproval) Modifier.background(ChatLook.panel) else Modifier) {
        Box(if (awaitingApproval) Modifier.alpha(0f).clearAndSetSemantics { } else Modifier) {
            ChatComposer(pane, input::send, enabled && !awaitingApproval, working,
                input.stopEnabled(screen, working), input::stop)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatToolSheet(tools: List<ChatTool>, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Rex.surface, contentColor = Rex.text) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Tool activity", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Close tool activity") }
        }
        HorizontalDivider(color = Rex.divider)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            for (tool in tools) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tool.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Text(
                            toolStatusLabel(tool.status),
                            color = when (tool.status) {
                                "running" -> Rex.working
                                "denied", "error" -> Rex.error
                                else -> Rex.textDim
                            },
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    tool.input?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MonoSmall, color = Rex.textDim)
                    }
                    tool.output?.takeIf { it.isNotBlank() }?.let { ChatCodeBlock("Output", it) }
                }
            }
        }
    }
}

internal fun toolStatusLabel(status: String) = when (status) {
    "running" -> "Running"
    "denied" -> "Denied"
    "error" -> "Error"
    "completed" -> "Completed"
    else -> status.replaceFirstChar { it.uppercase() }
}
