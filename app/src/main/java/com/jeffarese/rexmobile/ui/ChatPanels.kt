package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.background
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
    picker: ClaudePickerState?,
    pickerEnabled: Boolean,
) {
    // Keep the covered terminal's rows stable: resizing it would redraw the live menu we answer.
    Box(if (awaitingApproval) Modifier.background(ChatLook.panel) else Modifier) {
        Box(if (awaitingApproval) Modifier.alpha(0f).clearAndSetSemantics { } else Modifier) {
            ChatComposer(pane, enabled && !awaitingApproval, working,
                input.stopEnabled(screen, working), input::stop, input,
                suggestion = screen.claudeSuggestion.takeIf { !working },
                picker = picker, pickerEnabled = pickerEnabled)
        }
    }
}
