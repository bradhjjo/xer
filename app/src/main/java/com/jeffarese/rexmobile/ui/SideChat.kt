package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.ScreenReader
import com.jeffarese.rexmobile.terminal.SideAsk
import com.jeffarese.rexmobile.terminal.TerminalViewport
import com.jeffarese.rexmobile.terminal.askSideQuestion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/** One side chat: a run of questions Claude answers with the ones before in mind. */
@Stable
internal class SideChat {
    var messages by mutableStateOf(emptyList<Message>())

    data class Message(val question: String, val reply: Result<String>? = null)
}

/** A pane's side chats, oldest first, kept while the app runs. An unused one isn't listed. */
@Stable
internal class SideChats {
    var all by mutableStateOf(emptyList<SideChat>())
    var current by mutableStateOf(SideChat())
    /** The chat whose questions Claude still has: it keeps one run of them, whatever chat they came from. */
    var known: SideChat? = null
}

@Stable
internal class SideChatState(private val scope: CoroutineScope, val chats: SideChats = SideChats()) {
    var progress by mutableFloatStateOf(0f)
    var open by mutableStateOf(false)
    var draft by mutableStateOf("")
    var pending by mutableStateOf(false)
        private set
    val messages get() = chats.current.messages
    private var asking: Job? = null
    private var askingIn: SideChat? = null

    fun send(ask: suspend (SideAsk) -> Result<String>) {
        if (submit(draft, ask)) draft = ""
    }

    /** Opens the sheet from chat's composer, asking [question] unless it is blank or the last one is still open. */
    fun start(question: String, ask: suspend (SideAsk) -> Result<String>): Boolean {
        open = true
        return question.isBlank() || submit(question, ask)
    }

    private fun submit(text: String, ask: suspend (SideAsk) -> Result<String>): Boolean {
        val question = text.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim()
        if (pending || question.isBlank()) return false
        val chat = chats.current
        val before = chat.messages
        val fresh = chats.known !== chat
        val earlier = if (fresh) before.mapNotNull { m -> m.reply?.getOrNull()?.let { m.question to it } } else emptyList()
        pending = true
        askingIn = chat
        if (chat !in chats.all) chats.all += chat
        chat.messages = before + SideChat.Message(question)
        asking = scope.launch {
            var reply: Result<String> = Result.failure(IllegalStateException("Stopped."))
            try {
                reply = ask(SideAsk(question, earlier, fresh))
                if (reply.isSuccess) chats.known = chat
            } finally {
                chat.messages = before + SideChat.Message(question, reply)
                pending = false
                askingIn = null
            }
        }
        return true
    }

    /** Gives up on the reply. The question stays pending until Claude's panel is closed. */
    fun stop() {
        asking?.cancel()
    }

    fun show(chat: SideChat) {
        chats.current = chat
    }

    fun new() = show(SideChat())

    /** Deletes the chat on screen and shows the latest one left. */
    fun delete() {
        val chat = chats.current
        if (askingIn === chat) stop()
        chats.all -= chat
        show(chats.all.lastOrNull() ?: SideChat())
    }
}

private val btwCommand = Regex("""^/btw(?:\s+(.*))?$""", RegexOption.DOT_MATCHES_ALL)

/** The question in a /btw message, blank for the command alone, or null for any other message. */
internal fun sideQuestion(draft: String): String? =
    btwCommand.matchEntire(draft.trim())?.let { it.groupValues[1].trim() }

internal fun claudePullBlocked(lines: List<String>): Boolean =
    lines.any { it.contains("Jump to bottom", ignoreCase = true) }

@Composable
internal fun rememberSideChat(viewport: TerminalViewport, terminal: RemoteTerminal?, enabled: Boolean, chats: SideChats? = null): SideChatState {
    val haptic = LocalHapticFeedback.current
    val viewHaptics = rememberViewHaptics()
    val state = key(terminal, chats) {
        val scope = rememberCoroutineScope()
        remember { SideChatState(scope, chats ?: SideChats()) }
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
internal fun SideChatSheet(state: SideChatState, terminal: RemoteTerminal, enabled: Boolean, chatInput: ChatPaneInput?) {
    var shown by remember { mutableStateOf<Pair<SideChatState, RemoteTerminal>?>(null) }
    LaunchedEffect(state, terminal, state.open, shown) {
        if (state.open && shown == null) shown = state to terminal
    }
    shown?.let { (chat, remote) ->
        val current = chat === state && remote === terminal
        SideChatSheet(chat, enabled && current, dismissing = !current || !chat.open, onClosed = {
            chat.open = false
            shown = null
            // Claude's panel would keep covering its prompt, and hold back the chat's messages.
            chat.stop()
        }) { chat.send(chatInput?.let { it::askSideQuestion } ?: { remote.askSideQuestion(it.prompt, it.fresh) }) }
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
) = ChatFontScope {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val screenHeight = LocalConfiguration.current.screenHeightDp
    val canSend = enabled && !state.pending && state.draft.isNotBlank()
    fun send() {
        if (!canSend) return
        keyboard?.hide()
        onSend()
    }
    LaunchedEffect(Unit) { if (state.messages.isNotEmpty()) keyboard?.hide() }
    LaunchedEffect(dismissing) {
        if (dismissing) {
            sheet.hide()
            if (!sheet.isVisible) onClosed()
        }
    }
    ChatModalBottomSheet(
        onDismissRequest = onClosed, sheetState = sheet,
        shape = RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp),
        containerColor = ChatLook.panel, contentColor = ChatLook.text,
        dragHandle = {
            Box(Modifier.fillMaxWidth().height(16.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp, 5.dp).background(ChatLook.panelEdge, CircleShape))
            }
        },
    ) {
        // The sheet starts at about half the screen and grows with the replies.
        Column(Modifier.fillMaxWidth().heightIn(max = (screenHeight * 0.9f).dp)) {
            Box(Modifier.fillMaxWidth().height(48.dp)) {
                IconButton(onClick = { scope.launch { sheet.hide(); if (!sheet.isVisible) onClosed() } },
                    Modifier.align(Alignment.CenterStart).padding(start = 14.dp)) {
                    Icon(ChatClose, "Close side chat", Modifier.size(15.dp), tint = ChatLook.text)
                }
                SideChatMenu(state, Modifier.align(Alignment.CenterEnd).padding(end = 14.dp))
                Text("Side chat", Modifier.align(Alignment.Center), style = ChatLook.body.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium))
            }
            val scroll = key(state.chats.current) { rememberScrollState(Int.MAX_VALUE) }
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
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = (screenHeight * 0.28f).dp.coerceIn(80.dp, 260.dp)),
                transitionSpec = { Motion.crossFade() }, label = "side chat conversation",
            ) { conversation ->
                Column(
                    Modifier.fillMaxWidth().animateContentSize(Motion.size())
                        .then(if (conversation.isEmpty()) Modifier else Modifier.verticalScroll(scroll))
                        .testTag("side-chat-conversation").padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (conversation.isEmpty()) {
                        Text("Ask about this without adding to the session.", style = ChatLook.body.copy(color = ChatLook.muted))
                    }
                    conversation.forEachIndexed { index, (question, reply) ->
                        key(state.chats.current, index) {
                            Box(Modifier.align(Alignment.End).widthIn(max = 300.dp).testTag("side-chat-user-bubble")
                                .background(ChatLook.bubble, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Text(question, style = ChatLook.body)
                            }
                            AnimatedContent(
                                reply, contentKey = ::replyKind,
                                transitionSpec = { Motion.crossFade() }, label = "side chat reply",
                            ) { response ->
                                when {
                                    response == null -> Box(Modifier.semantics { contentDescription = "Waiting for Claude…" }) {
                                        ChatSpinner(rememberSpinnerDots(line = false), glass = false)
                                    }
                                    response.isSuccess -> SideChatReply(response.getOrThrow())
                                    else -> Text(response.exceptionOrNull()?.message.orEmpty(), style = ChatLook.body.copy(color = ChatLook.error))
                                }
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp).fillMaxWidth()
                    .background(ChatLook.composer, RoundedCornerShape(26.dp)).padding(start = 18.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = state.draft, onValueChange = { state.draft = it },
                    modifier = Modifier.weight(1f).padding(vertical = 14.dp).semantics { contentDescription = "Side question" },
                    maxLines = 4, textStyle = ChatLook.body, cursorBrush = SolidColor(ChatLook.text),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
                    decorationBox = { field ->
                        Box {
                            if (state.draft.isEmpty()) Text("Ask a quick question", style = ChatLook.body.copy(color = ChatLook.composerHint))
                            field()
                        }
                    },
                )
                if (state.pending) ComposerCircle(OutlinedStop, "Stop side question", ChatLook.composerButton, ChatLook.text, true, onClick = state::stop)
                else ComposerCircle(ChatSend, "Send side question", if (canSend) ChatLook.actionFill else ChatLook.disabledFill,
                    if (canSend) ChatLook.actionInk else ChatLook.sendDisabled, canSend, onClick = { send() })
            }
        }
    }
}

/** The pane's side chats, and starting or deleting one. */
@Composable
private fun SideChatMenu(state: SideChatState, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    fun pick(action: () -> Unit) {
        open = false
        action()
    }
    Box(modifier) {
        IconButton(onClick = { open = true }) { Icon(ChatMore, "Side chat menu", Modifier.size(20.dp), tint = ChatLook.text) }
        DropdownMenu(
            open, onDismissRequest = { open = false }, modifier = Modifier.width(300.dp).padding(horizontal = 6.dp),
            shape = RoundedCornerShape(28.dp), containerColor = ChatLook.menu, border = BorderStroke(1.dp, ChatLook.composerEdge),
        ) {
            state.chats.all.forEach { chat ->
                val shown = chat === state.chats.current
                val color = if (shown) ChatLook.chipText else ChatLook.text
                SideChatMenuItem(
                    chat.messages.first().question, ChatBubble, color,
                    Modifier.clip(RoundedCornerShape(24.dp)).background(if (shown) ChatLook.chipText.copy(alpha = 0.16f) else Color.Transparent)
                        .semantics { selected = shown },
                    trailing = if (shown) ({ Icon(ChatCheck, null, Modifier.size(16.dp), tint = color) }) else null,
                ) { pick { state.show(chat) } }
            }
            SideChatMenuItem("New side chat", ChatPlus, ChatLook.text) { pick(state::new) }
            if (state.messages.isNotEmpty()) SideChatMenuItem("Delete side chat", ChatTrash, ChatLook.error) { pick(state::delete) }
        }
    }
}

@Composable
private fun SideChatMenuItem(
    label: String, icon: ImageVector, color: Color, modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit,
) = DropdownMenuItem(
    text = { Text(label, style = ChatLook.body.copy(color = color), maxLines = 2, overflow = TextOverflow.Ellipsis) },
    onClick = onClick, modifier = modifier,
    leadingIcon = { Icon(icon, null, Modifier.size(18.dp), tint = color) }, trailingIcon = trailing,
    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
)

@Composable
private fun SideChatReply(markdown: String) {
    val context = LocalContext.current
    Column {
        ChatMarkdown(markdown, Modifier.fillMaxWidth())
        ChatAction(ChatCopy, "Copy side reply") { copyText(context, markdown.replace(markdownEscape, "$1")) }
    }
}

/** The backslashes [com.jeffarese.rexmobile.terminal.sideChatMarkup] adds only so the reply renders as drawn. */
private val markdownEscape = Regex("""\\([\\*_~`\[#>|])""")

private enum class ReplyKind { WAITING, ANSWER, ERROR }

private fun replyKind(reply: Result<String>?): ReplyKind = when {
    reply == null -> ReplyKind.WAITING
    reply.isSuccess -> ReplyKind.ANSWER
    else -> ReplyKind.ERROR
}
