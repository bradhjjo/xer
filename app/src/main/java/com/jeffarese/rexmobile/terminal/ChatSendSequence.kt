package com.jeffarese.rexmobile.terminal

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.math.BigInteger

internal class ChatPasteStep(
    val text: String,
    val mayCollapse: Boolean = false,
    val verifyBeforeUncountedPaste: ((String?) -> Boolean)? = null,
    val settleBeforeEnterMs: Long = 0,
    private val matches: (input: String?, before: String?, markerFloor: BigInteger?) -> Boolean,
) {
    fun visibleIn(input: String?, before: String?, markerFloor: BigInteger? = null): Boolean =
        matches(input, before, markerFloor)
}

internal enum class ChatSendProgress { PASTING, PASTED, SUBMITTING, SUBMITTED }

/** Run on the emulator thread, inside one ordered input queue item. The read throws if unsafe. */
internal suspend fun sendChatSequence(
    steps: List<ChatPasteStep>,
    read: suspend (allowPasted: Boolean) -> String?,
    onProgress: (ChatSendProgress) -> Unit,
    paste: suspend (String) -> Unit,
    enter: suspend () -> Unit,
    confirmationMs: Long = 7_000,
    visibleMarkerFloor: () -> BigInteger? = { null },
) {
    check(steps.isNotEmpty())
    fun unverified(): Nothing = throw IOException("Couldn’t verify the pasted message in Terminal view. Enter wasn’t sent.")
    var before = read(false)
    for ((index, step) in steps.withIndex()) {
        val markerFloor = step.verifyBeforeUncountedPaste?.let { verify ->
            val live = read(index != 0)
            if (live != before || !verify(live)) unverified()
            visibleMarkerFloor() ?: unverified()
        }
        onProgress(ChatSendProgress.PASTING)
        paste(step.text)
        onProgress(ChatSendProgress.PASTED)
        val seen = withTimeoutOrNull(confirmationMs) {
            var input = read(true)
            while (!step.visibleIn(input, before, markerFloor)) {
                delay(50)
                input = read(true)
            }
            input
        } ?: unverified()
        if (index == steps.lastIndex && step.settleBeforeEnterMs > 0) delay(step.settleBeforeEnterMs)
        val latest = read(true)
        // A different marker with the same count (or a changed prefix) is not the paste we saw.
        if (!step.visibleIn(latest, before, markerFloor) || (step.mayCollapse && latest != seen)) unverified()
        before = latest
    }
    // No dispatcher hop or suspension between the final live read and sending the Enter RPC.
    onProgress(ChatSendProgress.SUBMITTING)
    enter()
    onProgress(ChatSendProgress.SUBMITTED)
}
