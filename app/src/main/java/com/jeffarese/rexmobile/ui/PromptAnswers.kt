package com.jeffarese.rexmobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay

/** Both overlays use the same pending answer, keyed by the raw screen menu, not its display text. */
internal class PromptAnswers {
    class Pending(val prompt: ScreenPrompt, val delivery: Deferred<Boolean>)
    var pending by mutableStateOf<Pending?>(null)
        private set

    fun blocks(prompt: ScreenPrompt): Boolean = pending?.prompt?.sameAnswerMenu(prompt) == true

    fun mark(prompt: ScreenPrompt, delivery: Deferred<Boolean>) { pending = Pending(prompt, delivery) }

    fun observe(prompt: ScreenPrompt?) {
        // A reconnect clears the cache, but doesn't prove the previous menu left.
        if (prompt != null && !blocks(prompt)) pending = null
    }

    fun expire(answer: Pending) {
        if (pending === answer) pending = null
    }
}

@Composable
internal fun rememberPromptAnswers(info: State<ScreenInfo>, terminal: RemoteTerminal? = null): PromptAnswers {
    val answers = remember(info, terminal) { PromptAnswers() }
    LaunchedEffect(info, answers) {
        snapshotFlow { info.value.prompt }.collect(answers::observe)
    }
    val pending = answers.pending
    LaunchedEffect(pending) {
        if (pending != null && pending.delivery.await()) {
            delay(1500L) // Start the existing retry delay only once delivery has finished.
            if (terminal != null) {
                // Don't re-arm from the debounced cache or in the middle of a redraw.
                var live = terminal.refreshPromptInfo()
                while (live == null) {
                    delay(120L)
                    live = terminal.refreshPromptInfo()
                }
                if (live.prompt?.sameAnswerMenu(pending.prompt) != true) {
                    // refreshPromptInfo has already removed/replaced the old card.
                    answers.expire(pending)
                    return@LaunchedEffect
                }
            }
            answers.expire(pending)
        }
    }
    return answers
}
