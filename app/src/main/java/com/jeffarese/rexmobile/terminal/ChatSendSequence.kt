package com.jeffarese.rexmobile.terminal

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

internal class ChatPasteStep(val text: String, val visibleIn: (String?) -> Boolean)

/** Run on the emulator thread, inside one ordered input queue item. The read throws if unsafe. */
internal suspend fun sendChatSequence(
    steps: List<ChatPasteStep>,
    read: (allowPasted: Boolean) -> String?,
    onPaste: (acknowledged: Boolean) -> Unit,
    paste: suspend (String) -> Unit,
    enter: suspend () -> Unit,
    confirmationMs: Long = 7_000,
) {
    check(steps.isNotEmpty())
    fun requireVisible(step: ChatPasteStep) {
        if (!step.visibleIn(read(true))) throw IOException("Couldn’t verify the pasted message in Terminal view. Enter wasn’t sent.")
    }
    for ((index, step) in steps.withIndex()) {
        if (index == 0) read(false) else requireVisible(steps[index - 1])
        onPaste(false)
        paste(step.text)
        onPaste(true)
        val seen = withTimeoutOrNull(confirmationMs) {
            while (!step.visibleIn(read(true))) delay(50)
            true
        } ?: false
        if (!seen) throw IOException("Couldn’t verify the pasted message in Terminal view. Enter wasn’t sent.")
    }
    requireVisible(steps.last())
    // No dispatcher hop or suspension between the final live read and sending the Enter RPC.
    enter()
}
