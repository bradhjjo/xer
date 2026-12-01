package com.jeffarese.rexmobile.terminal

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

internal class ChatPasteStep(
    val text: String,
    val mayCollapse: Boolean = false,
    val visibleIn: (input: String?, before: String?) -> Boolean,
)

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
    fun unverified(): Nothing = throw IOException("Couldn’t verify the pasted message in Terminal view. Enter wasn’t sent.")
    var before = read(false)
    for (step in steps) {
        onPaste(false)
        paste(step.text)
        onPaste(true)
        val seen = withTimeoutOrNull(confirmationMs) {
            var input = read(true)
            while (!step.visibleIn(input, before)) {
                delay(50)
                input = read(true)
            }
            input
        } ?: unverified()
        val latest = read(true)
        // A different marker with the same count (or a changed prefix) is not the paste we saw.
        if (!step.visibleIn(latest, before) || (step.mayCollapse && latest != seen)) unverified()
        before = latest
    }
    // No dispatcher hop or suspension between the final live read and sending the Enter RPC.
    enter()
}
