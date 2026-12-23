package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.chat.ChatFeedState

@Composable
internal fun ChatBottom(
    pane: PaneChatState,
    input: ChatPaneInput,
    enabled: Boolean,
    composerCovered: Boolean,
    working: Boolean,
    screen: ScreenInfo,
    controls: AgentControls?,
    feed: ChatFeedState,
    slashCommands: List<SlashCommand>,
    connectorCommand: String?,
    onReviewTerminal: () -> Unit,
    glass: Boolean,
) {
    val preview = ChatComposerPreview(enabled && !composerCovered, working, input.stopEnabled(screen, working),
        composerCovered = composerCovered, screen.claudeSuggestion.takeIf { !working }, input.isClaude, slashCommands)
    SideEffect { pane.preview.composer = preview }
    // Keep the covered terminal's rows stable: resizing it would redraw the live menu we answer.
    Box(Modifier.onSizeChanged { pane.preview.composerHeight = it.height }) {
        Box(if (composerCovered) Modifier.alpha(0f).clearAndSetSemantics { } else Modifier) {
            ChatComposer(pane, preview.enabled, working, preview.stopEnabled, input::stop, input,
                suggestion = preview.suggestion, controls = controls, feed = feed, connectorCommand = connectorCommand,
                slashCommands = slashCommands,
                onReviewTerminal = onReviewTerminal, glass = glass)
        }
    }
}
