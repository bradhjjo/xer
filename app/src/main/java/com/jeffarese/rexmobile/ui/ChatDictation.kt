package com.jeffarese.rexmobile.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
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

internal class InlineChatDictation(private val pane: PaneChatState) {
    var partial by mutableStateOf("")
        private set
    var level by mutableStateOf(0f)
        private set
    var recording by mutableStateOf(false)
        private set
    var finishing by mutableStateOf(false)
        private set
    var waitingForPermission by mutableStateOf(false)
    var systemPending by mutableStateOf(false)
    val busy get() = recording || waitingForPermission || systemPending
    var start: (() -> Unit)? = null
    private var recognizer: SpeechRecognizer? = null
    private var sendAfter: (() -> Unit)? = null

    fun listen(context: Context, fallback: () -> Unit) {
        if (busy) return
        val recognizer = try {
            SpeechRecognizer.createSpeechRecognizer(context)
        } catch (_: RuntimeException) {
            fallback()
            return
        }
        this.recognizer = recognizer
        recording = true
        try {
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) {
                    if (this@InlineChatDictation.recognizer === recognizer) level = (rmsdB / 12f).coerceIn(0f, 1f)
                }
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    if (this@InlineChatDictation.recognizer === recognizer) {
                        level = 0f
                        finishing = true
                    }
                }
                override fun onError(error: Int) {
                    if (this@InlineChatDictation.recognizer !== recognizer) return
                    if (partial.isBlank() && sendAfter == null && (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ||
                        error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)) {
                        discard()
                        fallback()
                    } else complete(partial)
                }
                override fun onResults(results: Bundle?) {
                    if (this@InlineChatDictation.recognizer === recognizer) complete(partial, finalResult = results.heard())
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    if (this@InlineChatDictation.recognizer === recognizer) partial = partialResults.heard() ?: partial
                }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            recognizer.startListening(dictationIntent().putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
        } catch (_: RuntimeException) {
            discard()
            fallback()
        }
    }

    fun finish(send: (() -> Unit)? = null) {
        val active = recognizer ?: return
        if (finishing) return
        sendAfter = send
        finishing = true
        try {
            active.stopListening()
        } catch (_: RuntimeException) {
            complete(partial)
        }
    }

    fun finishTimedOut() {
        if (recording && finishing) complete(partial)
    }

    private fun complete(partialText: String, finalResult: String? = null) {
        val send = sendAfter
        discard()
        accept(finalResult ?: partialText)
        if (!finalResult.isNullOrBlank()) send?.invoke()
    }

    fun accept(heard: String?) {
        if (heard.isNullOrBlank()) {
            pane.error = "No speech recognized. Try dictating again."
            return
        }
        val draft = pane.draft
        pane.draft = if (draft.isEmpty() || draft.last().isWhitespace()) draft + heard else "$draft $heard"
        pane.error = null
    }

    fun discard() {
        val active = recognizer
        recognizer = null
        sendAfter = null
        partial = ""
        level = 0f
        recording = false
        finishing = false
        active?.destroy()
    }
}

private fun Bundle?.heard(): String? = this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
    ?.firstOrNull { it.isNotBlank() }?.trim()

private fun dictationIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)

@Composable
internal fun rememberChatDictation(pane: PaneChatState, enabled: Boolean): InlineChatDictation? {
    val shown = pane.shown
    return key(pane, enabled, shown) {
        if (enabled) activeChatDictation(pane, shown) else null
    }
}

@Composable
private fun activeChatDictation(pane: PaneChatState, shown: Boolean): InlineChatDictation {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val state = remember { InlineChatDictation(pane) }
    val request = remember { ChatDictation() }
    fun current() = pane.shown == shown && !pane.attachments.uploading && !pane.attachments.picking
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (!request.takeResult()) return@rememberLauncherForActivityResult
        state.systemPending = false
        if (!current() || result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        state.accept(result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull { it.isNotBlank() }?.trim())
    }
    val fallback: () -> Unit = {
        if (current()) {
            if (!request.start {
                    launcher.launch(dictationIntent().putExtra(RecognizerIntent.EXTRA_PROMPT, "Dictate a message draft"))
                }) pane.error = "Dictation isn’t available on this device. You can still type your message."
            state.systemPending = request.pending
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        state.waitingForPermission = false
        if (!current()) return@rememberLauncherForActivityResult
        if (granted) state.listen(context, fallback) else fallback()
    }
    SideEffect {
        state.start = {
            if (!state.busy && current()) when {
                !SpeechRecognizer.isRecognitionAvailable(context) -> fallback()
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED ->
                    state.listen(context, fallback)
                else -> {
                    state.waitingForPermission = true
                    permission.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }
    LaunchedEffect(state.finishing) {
        if (state.finishing) {
            delay(2_000)
            state.finishTimedOut()
        }
    }
    DisposableEffect(request, owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) state.discard() }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            state.discard()
            request.close()
        }
    }
    return state
}

@Composable
internal fun DictationMeter(level: Float) {
    val color = ChatLook.text
    Canvas(Modifier.size(94.dp, 24.dp)) {
        for (index in 0 until 15) {
            val envelope = 1f - kotlin.math.abs(index - 7) / 8f
            val half = 0.05.dp.toPx() + 6.dp.toPx() * level * envelope * (if (index % 2 == 0) 1f else 0.55f)
            val x = 1.dp.toPx() + (size.width - 2.dp.toPx()) * index / 14f
            drawLine(color, Offset(x, center.y - half), Offset(x, center.y + half),
                strokeWidth = (1.5f + 0.5f * level * envelope).dp.toPx(), cap = StrokeCap.Round)
        }
    }
}
