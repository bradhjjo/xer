package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.chat.ChatFeedState

@Composable
internal fun ChatBottom(
    pane: PaneChatState,
    input: ChatPaneInput,
    enabled: Boolean,
    working: Boolean,
    screen: ScreenInfo,
    controls: AgentControls?,
    feed: ChatFeedState,
    slashCommands: List<SlashCommand>,
    connectorCommand: String?,
    onReviewTerminal: () -> Unit,
    glass: Boolean,
    sideChat: SideChatState? = null,
) {
    val preview = ChatComposerPreview(enabled, working, input.stopEnabled(screen, working),
        screen.claudeSuggestion.takeIf { !working }, input.isClaude, slashCommands)
    SideEffect { pane.preview.composer = preview }
    Box(Modifier.onSizeChanged { pane.preview.composerHeight = it.height }) {
        ChatComposer(pane, preview.enabled, working, preview.stopEnabled, input::stop, input,
            suggestion = preview.suggestion, controls = controls, feed = feed, connectorCommand = connectorCommand,
            slashCommands = slashCommands,
            onReviewTerminal = onReviewTerminal, glass = glass,
            onSideQuestion = sideChat?.let { chat -> { question -> chat.start(question, input::askSideQuestion) } })
    }
}

@Composable
internal fun ChatApprovalBottomSpace(pane: PaneChatState) {
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(pane) { keyboard?.hide() }
    Spacer(Modifier.chatComposerBottomPadding().onSizeChanged { pane.preview.composerHeight = it.height })
}
