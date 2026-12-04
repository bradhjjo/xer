package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.chat.ChatFeedStatus
import com.jeffarese.rexmobile.terminal.ScreenPrompt

internal enum class BottomOverlayMode {
    Terminal,
    ChatFloatingWithApprovals,
    ChatFloatingQuestions,
    ChatLowerApproval;

    val showsTerminalExtras: Boolean get() = this == Terminal

    fun showsPrompt(claudeQuestion: Boolean): Boolean = when (this) {
        Terminal, ChatFloatingWithApprovals -> true
        ChatFloatingQuestions -> claudeQuestion
        ChatLowerApproval -> !claudeQuestion
    }
}

internal data class PromptPlacement(
    val floatingOverlay: BottomOverlayMode,
    val floatingLive: Boolean,
    val chatLowerOverlay: BottomOverlayMode?,
    val chatLowerLive: Boolean,
    val transcriptBlocked: Boolean,
) {
    val hasComposerSlot: Boolean get() = chatLowerOverlay != null

    fun composerCovered(prompt: ScreenPrompt?): Boolean =
        chatLowerLive && prompt?.claudeQuestion == false
}

internal fun promptPlacement(
    chatShown: Boolean,
    feedStatus: ChatFeedStatus?,
    live: Boolean,
    syncing: Boolean,
    ready: Boolean,
    acceptsInput: Boolean,
    catchingUp: Boolean,
    statusState: String?,
): PromptPlacement {
    // A missing snapshot still allows the slot, just as a connecting feed does.
    val hasChatSlot = feedStatus != ChatFeedStatus.NotConfigured && feedStatus !is ChatFeedStatus.Unsupported
    val approvalsInChatLower = chatShown && hasChatSlot
    return PromptPlacement(
        floatingOverlay = when {
            approvalsInChatLower -> BottomOverlayMode.ChatFloatingQuestions
            chatShown -> BottomOverlayMode.ChatFloatingWithApprovals
            else -> BottomOverlayMode.Terminal
        },
        floatingLive = live && !syncing && (ready || chatShown && acceptsInput && !catchingUp),
        chatLowerOverlay = BottomOverlayMode.ChatLowerApproval.takeIf { hasChatSlot },
        chatLowerLive = chatShown && live && !syncing && acceptsInput && !catchingUp,
        transcriptBlocked = live && statusState == "blocked",
    )
}
