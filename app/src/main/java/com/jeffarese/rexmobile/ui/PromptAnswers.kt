package com.jeffarese.rexmobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import kotlinx.coroutines.delay

/** Both overlays use the same pending answer, keyed by the raw screen menu, not its display text. */
internal class PromptAnswers {
    class Pending(val prompt: ScreenPrompt)
    var pending by mutableStateOf<Pending?>(null)
        private set

    fun blocks(prompt: ScreenPrompt): Boolean = pending?.prompt?.sameAs(prompt) == true

    fun mark(prompt: ScreenPrompt) { pending = Pending(prompt) }

    fun observe(prompt: ScreenPrompt?) {
        if (prompt == null || !blocks(prompt)) pending = null
    }

    fun expire(answer: Pending) {
        if (pending === answer) pending = null
    }
}

@Composable
internal fun rememberPromptAnswers(info: State<ScreenInfo>, pane: Any? = null): PromptAnswers {
    val answers = remember(info, pane) { PromptAnswers() }
    LaunchedEffect(info, answers) {
        snapshotFlow { info.value.prompt }.collect(answers::observe)
    }
    val pending = answers.pending
    LaunchedEffect(pending) {
        if (pending != null) {
            delay(1500L) // The existing Terminal retry window for an answer lost in transit.
            answers.expire(pending)
        }
    }
    return answers
}

/** Moving the highlight (and changing its preview) doesn't make this a different menu. */
private fun ScreenPrompt.sameAs(other: ScreenPrompt): Boolean =
    this == other || unhighlighted() == other.unhighlighted()

private fun ScreenPrompt.unhighlighted() = copy(
    options = options.map { it.copy(selected = false) }, preview = preview?.let { emptyList() },
    contextHasTopRule = true,
)
