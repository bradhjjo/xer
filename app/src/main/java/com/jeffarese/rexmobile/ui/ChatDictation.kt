package com.jeffarese.rexmobile.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

internal class ChatDictation {
    var pending by mutableStateOf(false)
        private set
    private var closed = false

    fun start(launch: () -> Unit): Boolean {
        if (closed || pending) return true
        pending = true
        return try {
            launch()
            true
        } catch (_: RuntimeException) {
            pending = false
            false
        }
    }

    fun takeResult(): Boolean {
        if (closed || !pending) return false
        pending = false
        return true
    }

    fun close() {
        closed = true
        pending = false
    }
}

@Composable
internal fun rememberChatDictation(pane: PaneChatState, enabled: Boolean): Pair<Boolean, (() -> Unit)?> {
    val shown = pane.shown
    // Changing panes, hiding chat, or covering the composer retires the registry key.
    // A result from that activity must never be delivered to a later request.
    return key(pane, enabled, shown) {
        if (enabled) activeChatDictation(pane, shown) else false to null
    }
}

@Composable
private fun activeChatDictation(pane: PaneChatState, shown: Boolean): Pair<Boolean, (() -> Unit)?> {
    val request = remember { ChatDictation() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (!request.takeResult() || pane.shown != shown || result.resultCode != Activity.RESULT_OK ||
            pane.attachments.uploading || pane.attachments.picking) return@rememberLauncherForActivityResult
        val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull { it.isNotBlank() }?.trim()
        if (heard == null) {
            pane.error = "No speech recognized. Try dictating again."
        } else {
            val draft = pane.draft
            pane.draft = when {
                draft.isEmpty() -> heard
                draft.last().isWhitespace() -> draft + heard
                else -> "$draft $heard"
            }
            pane.error = null
        }
    }
    DisposableEffect(request) { onDispose(request::close) }
    val launch: () -> Unit = {
        if (!request.start {
                launcher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, "Dictate a message draft"))
            }) pane.error = "Dictation isn’t available on this device. You can still type your message."
    }
    return request.pending to launch
}
