package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.rex.StreamState
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

internal suspend fun RemoteTerminal.askSideQuestion(question: String): Result<String> {
    val emulator = session.emulator
    if (emulator == null || !canReadSideChat()) return sideChatError("The pane isn't ready.")
    val prompt = ScreenReader.read(emulator)
    if (prompt.claudeInput != "" || prompt.prompt != null || prompt.survey != null) {
        return sideChatError("Clear Claude's input or close its overlay before sending.")
    }
    paste("/btw $question")
    sendKey(RemoteKey.ENTER)

    return withTimeoutOrNull(60_000) {
        var screen = readSideChat(question)
        while (screen == null) {
            delay(150)
            screen = readSideChat(question)
        }
        var current: SideChatScreen = screen
        val rows = current.rows.toMutableList()
        while (current.scrollable) {
            val before = current
            sendKey(RemoteKey.DOWN)
            // The scroll hint stays at the bottom too. No change after ↓ means Claude is at the end.
            val after = withTimeoutOrNull(1_500) {
                var next: SideChatScreen?
                do {
                    delay(150)
                    next = readSideChat(question)
                } while (next == null || next == before)
                next
            } ?: break
            rows += sideChatNewRows(before.rows, after.rows)
                ?: return@withTimeoutOrNull sideChatError("Couldn't follow Claude's side reply. Check the terminal.")
            current = after
        }
        if (readSideChat(question) != current) {
            return@withTimeoutOrNull sideChatError("Claude's side reply moved off screen. Check the terminal.")
        }
        sendKey(RemoteKey.ESCAPE)
        Result.success(rows.joinToString("\n").trimEnd())
    } ?: sideChatError("Timed out reading Claude's side reply. Check the terminal.")
}

private fun RemoteTerminal.canReadSideChat() = streamState.value == StreamState.LIVE &&
    !syncing.value && !catchingUp.value && !session.isUpdateHeld

private fun RemoteTerminal.readSideChat(question: String): SideChatScreen? {
    if (!canReadSideChat()) return null
    val emulator = session.emulator ?: return null
    return readSideChatScreen(ScreenReader.visibleLines(emulator), question)
}

private fun sideChatError(message: String): Result<String> = Result.failure(IllegalStateException(message))
