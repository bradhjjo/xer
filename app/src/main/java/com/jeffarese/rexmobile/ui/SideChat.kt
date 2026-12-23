package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.ScreenReader
import com.jeffarese.rexmobile.terminal.TerminalViewport
import com.jeffarese.rexmobile.terminal.askSideQuestion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

@Stable
internal class SideChatState(private val scope: CoroutineScope) {
    var progress by mutableFloatStateOf(0f)
    var open by mutableStateOf(false)
    var draft by mutableStateOf("")
    var pending by mutableStateOf(false)
        private set
    var messages by mutableStateOf(emptyList<Message>())
        private set

    data class Message(val question: String, val reply: Result<String>? = null)

    fun send(ask: suspend (String) -> Result<String>) {
        val question = draft.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim()
        if (pending || question.isBlank()) return
        draft = ""
        pending = true
        messages += Message(question)
        scope.launch {
            val reply = ask(question)
            messages = messages.dropLast(1) + Message(question, reply)
            pending = false
        }
    }
}

internal fun claudePullBlocked(lines: List<String>): Boolean =
    lines.any { it.contains("Jump to bottom", ignoreCase = true) }

@Composable
internal fun rememberSideChat(viewport: TerminalViewport, terminal: RemoteTerminal?, enabled: Boolean): SideChatState {
    val haptic = LocalHapticFeedback.current
    val viewHaptics = rememberViewHaptics()
    val state = key(terminal) {
        val scope = rememberCoroutineScope()
        remember { SideChatState(scope) }
    }
    DisposableEffect(viewport, state, enabled, haptic, viewHaptics) {
        var highestStep = 0
        viewport.canPullAtBottom = { programScroll ->
            val emulator = terminal?.session?.emulator
            enabled && !state.open && emulator != null &&
                (!programScroll || !claudePullBlocked(ScreenReader.visibleLines(emulator)))
        }
        viewport.onBottomPull = { distance ->
            val progress = pullUpProgress(enabled, viewport.scrollbackRows, distance)
            val step = pullUpStep(progress, highestStep)
            if (step > highestStep) {
                // A fast move can skip steps; play one cue, with a stronger one at full.
                if (step == PULL_UP_STEPS) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                else viewHaptics.pullTick()
                highestStep = step
            }
            state.progress = progress
        }
        viewport.onBottomPullEnd = { cancelled ->
            if (enabled && opensSideChat(state.progress, cancelled)) {
                viewport.hideKeyboard()
                state.open = true
            }
            state.progress = 0f
            highestStep = 0
        }
        onDispose {
            viewport.canPullAtBottom = { false }
            viewport.onBottomPull = null
            viewport.onBottomPullEnd = {}
            state.progress = 0f
        }
    }
    return state
}

@Composable
internal fun SideChatSheet(state: SideChatState, terminal: RemoteTerminal, enabled: Boolean) {
    var shown by remember { mutableStateOf<Pair<SideChatState, RemoteTerminal>?>(null) }
    LaunchedEffect(state, terminal, state.open, shown) {
        if (state.open && shown == null) shown = state to terminal
    }
    shown?.let { (chat, remote) ->
        val current = chat === state && remote === terminal
        SideChatSheet(chat, enabled && current, dismissing = !current || !chat.open, onClosed = {
            chat.open = false
            shown = null
        }) { chat.send(remote::askSideQuestion) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SideChatSheet(
    state: SideChatState,
    enabled: Boolean,
    dismissing: Boolean = false,
    onClosed: () -> Unit = { state.open = false },
    onSend: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val canSend = enabled && !state.pending && state.draft.isNotBlank()
    fun send() {
        if (!canSend) return
        keyboard?.hide()
        onSend()
    }
    LaunchedEffect(dismissing) {
        if (dismissing) {
            sheet.hide()
            if (!sheet.isVisible) onClosed()
        }
    }
    ModalBottomSheet(
        onDismissRequest = onClosed, sheetState = sheet,
        containerColor = Rex.surface, contentColor = Rex.text,
    ) {
        ChatSheetNavigation(Rex.surface)
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { scope.launch { sheet.hide(); if (!sheet.isVisible) onClosed() } }) {
                Icon(Icons.Outlined.Close, "Close side chat", tint = Rex.text)
            }
            Text("Side chat", style = MaterialTheme.typography.titleLarge)
        }
        val scroll = rememberScrollState()
        val messages = state.messages
        val lastReply = replyKind(messages.lastOrNull()?.reply)
        var following by remember { mutableStateOf(false) }
        val followChange = remember(messages.size, lastReply) {
            // Read the old scroll extent before the new message or reply is measured.
            Snapshot.withoutReadObservation { (following && scroll.isScrollInProgress) || !scroll.canScrollForward }
        }
        LaunchedEffect(scroll) {
            scroll.interactionSource.interactions.collect {
                if (it is DragInteraction.Start) following = false
            }
        }
        LaunchedEffect(messages.size, lastReply) {
            if (!followChange) return@LaunchedEffect
            following = true
            try {
                // Let the first layout publish its extent, then retarget if the reply grows.
                withFrameNanos { }
                snapshotFlow { if (!following) null else scroll.maxValue }
                    .takeWhile { it != null }
                    .collectLatest { end ->
                        if (end != null && end != Int.MAX_VALUE) scroll.animateScrollTo(end, Motion.size())
                    }
            } finally {
                following = false
            }
        }
        AnimatedContent(
            messages, contentKey = { it.isEmpty() },
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 80.dp, max = 300.dp),
            transitionSpec = { Motion.crossFade() }, label = "side chat conversation",
        ) { conversation ->
            Column(
                Modifier.fillMaxWidth().animateContentSize(Motion.size())
                    .then(if (conversation.isEmpty()) Modifier else Modifier.verticalScroll(scroll))
                    .testTag("side-chat-conversation").padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (conversation.isEmpty()) {
                    Text("Ask about this without adding to the session.", color = Rex.textDim)
                }
                conversation.forEachIndexed { index, (question, reply) ->
                    key(index) {
                        Box(Modifier.align(Alignment.End).testTag("side-chat-user-bubble")
                            .background(Rex.surfaceHigh, RoundedCornerShape(12.dp)).padding(10.dp)) {
                            Text(question)
                        }
                        AnimatedContent(
                            reply, contentKey = ::replyKind,
                            transitionSpec = { Motion.crossFade() }, label = "side chat reply",
                        ) { response ->
                            when {
                                response == null -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(Modifier.size(14.dp), color = Rex.accent, strokeWidth = 2.dp)
                                    Text("Waiting for Claude…", color = Rex.textDim)
                                }
                                response.isSuccess -> SelectionContainer { Text(response.getOrThrow()) }
                                else -> Text(response.exceptionOrNull()?.message.orEmpty(), color = Rex.error)
                            }
                        }
                    }
                }
            }
        }
        Row(
            Modifier.padding(start = 16.dp, end = 12.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = state.draft, onValueChange = { state.draft = it }, modifier = Modifier.weight(1f), singleLine = true,
                placeholder = { Text("Type or hold to talk", color = Rex.textDim) },
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Rex.accent, cursorColor = Rex.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
            )
            IconButton(onClick = { send() }, enabled = canSend) {
                Icon(Icons.AutoMirrored.Filled.Send, "Send side question", tint = if (canSend) Rex.accent else Rex.textDim)
            }
        }
    }
}

private enum class ReplyKind { WAITING, ANSWER, ERROR }

private fun replyKind(reply: Result<String>?): ReplyKind = when {
    reply == null -> ReplyKind.WAITING
    reply.isSuccess -> ReplyKind.ANSWER
    else -> ReplyKind.ERROR
}
