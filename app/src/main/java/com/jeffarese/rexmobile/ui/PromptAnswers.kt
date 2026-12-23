package com.jeffarese.rexmobile.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.jeffarese.rexmobile.terminal.AnswerDelivery
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay

/** Both overlays use the same pending answer, keyed by the raw screen menu, not its display text. */
internal class PromptAnswers(private val now: () -> Long = SystemClock::uptimeMillis) {
    class Pending(val prompt: ScreenPrompt, val delivery: Deferred<AnswerDelivery>)
    private class Toggle(val checked: Boolean, val expiresAt: Long)
    private var toggleMenu: ScreenPrompt? = null
    private val toggles = mutableMapOf<Int, Toggle>()
    var pending by mutableStateOf<Pending?>(null)
        private set

    fun blocks(prompt: ScreenPrompt): Boolean = pending?.prompt?.sameAnswerMenu(prompt) == true

    fun mark(prompt: ScreenPrompt, delivery: Deferred<AnswerDelivery>) { pending = Pending(prompt, delivery) }

    fun blocksToggle(prompt: ScreenPrompt, option: PromptOption): Boolean {
        if (option.checked == null || toggleMenu?.sameAnswerMenu(prompt, ignoreChecks = true) != true) return false
        val toggle = toggles[prompt.options.indexOf(option)] ?: return false
        return toggle.checked == option.checked && now() < toggle.expiresAt
    }

    fun markChoice(prompt: ScreenPrompt, option: PromptOption, delivery: Deferred<AnswerDelivery>) {
        val checked = option.checked
        if (checked == null) {
            mark(prompt, delivery)
        } else {
            observeToggles(prompt)
            toggleMenu = prompt
            toggles[prompt.options.indexOf(option)] = Toggle(checked, now() + 500L)
        }
    }

    private fun observeToggles(prompt: ScreenPrompt?) {
        if (toggles.isEmpty()) return
        if (prompt == null || toggleMenu?.sameAnswerMenu(prompt, ignoreChecks = true) != true) {
            toggles.clear()
        } else {
            val time = now()
            toggles.entries.removeAll { (index, toggle) ->
                prompt.options[index].checked != toggle.checked || time >= toggle.expiresAt
            }
        }
        if (toggles.isEmpty()) toggleMenu = null
    }

    fun observe(prompt: ScreenPrompt?, live: Boolean) {
        // A reconnect clears the cache, but doesn't prove the previous menu left.
        if ((live || prompt != null) && prompt?.let(::blocks) != true) pending = null
        if (live || prompt != null) observeToggles(prompt)
    }

    suspend fun recheckAfterDelivery(answer: Pending, refresh: (() -> ScreenInfo?)?) {
        when (answer.delivery.await()) {
            AnswerDelivery.NOT_SENT -> {
                if (pending === answer) pending = null
                return
            }
            AnswerDelivery.UNKNOWN -> if (answer.prompt.agentMenu == null) return
            AnswerDelivery.SENT -> Unit
        }
        delay(1500L) // Start the retry delay only once delivery has finished.
        if (refresh != null) {
            // Don't re-arm from the cache or poll indefinitely when the stream stays offline.
            repeat(5) { attempt ->
                if (attempt > 0) delay(120L)
                if (pending !== answer) return
                if (refresh() != null) {
                    if (pending === answer) pending = null
                    return
                }
            }
        }
        if ((refresh == null || answer.prompt.agentMenu != null) && pending === answer) pending = null
    }
}

@Composable
internal fun rememberPromptAnswers(info: State<ScreenInfo>, terminal: RemoteTerminal? = null): PromptAnswers {
    val answers = remember(info, terminal) { PromptAnswers() }
    if (terminal != null) {
        DisposableEffect(terminal, answers) {
            terminal.onLivePromptRead = { answers.observe(it, live = true) }
            onDispose { terminal.onLivePromptRead = null }
        }
    } else {
        LaunchedEffect(info, answers) {
            snapshotFlow { info.value.prompt }.collect { answers.observe(it, live = false) }
        }
    }
    val pending = answers.pending
    LaunchedEffect(pending) {
        if (pending != null) answers.recheckAfterDelivery(pending, terminal?.let { it::refreshPromptInfo })
    }
    return answers
}
