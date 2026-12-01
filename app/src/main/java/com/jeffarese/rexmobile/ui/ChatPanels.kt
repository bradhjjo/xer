package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.jeffarese.rexmobile.terminal.ScreenInfo

@Composable
internal fun ChatBottom(
    pane: PaneChatState,
    input: ChatPaneInput,
    enabled: Boolean,
    awaitingApproval: Boolean,
    working: Boolean,
    screen: ScreenInfo,
) {
    // The approval card overlays the transcript. Holding the composer's space avoids resizing a
    // phone-sized terminal and reflowing the very prompt that is being answered.
    Box(if (awaitingApproval) Modifier.alpha(0f).clearAndSetSemantics { } else Modifier) {
        ChatComposer(pane, input::send, enabled && !awaitingApproval, working,
            input.stopEnabled(screen, working), input::stop)
    }
}
