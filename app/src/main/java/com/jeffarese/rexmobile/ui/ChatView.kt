package com.jeffarese.rexmobile.ui

import android.content.res.Configuration
import android.os.Build

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ripple
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import android.os.SystemClock
import androidx.compose.ui.semantics.text
import androidx.compose.runtime.key
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.chat.ChatFeed
import com.jeffarese.rexmobile.chat.ChatFeedState
import com.jeffarese.rexmobile.chat.ChatFeedStatus
import com.jeffarese.rexmobile.chat.ChatImage
import com.jeffarese.rexmobile.chat.ChatImageSource
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.chat.ChatSource
import com.jeffarese.rexmobile.chat.answeredQuestions
import com.jeffarese.rexmobile.chat.latestTurnDone
import com.jeffarese.rexmobile.model.agentProgramOf
import com.jeffarese.rexmobile.model.programOf
import com.jeffarese.rexmobile.terminal.AgentScreenReader
import com.jeffarese.rexmobile.terminal.RemoteKey
import com.jeffarese.rexmobile.terminal.SideAsk
import com.jeffarese.rexmobile.terminal.askSideQuestion
import com.jeffarese.rexmobile.tts.ReadAloudController
import com.jeffarese.rexmobile.tts.SpeechAnswer
import com.jeffarese.rexmobile.tts.SpeechState
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import com.jeffarese.rexmobile.terminal.ScreenReader
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.rex.StreamState
import com.jeffarese.rexmobile.rex.TerminalUploadFile
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.R
import com.jeffarese.rexmobile.terminal.ChatSendProgress
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import kotlin.math.roundToInt

/** How long a Stop tap keeps further taps quiet after sending Escape, if the turn hasn't ended first. */
internal const val STOP_GUARD_MS = 3_000L
/** How long a send waits for Claude to close its survey after the chat dismisses it. */
private const val SURVEY_DISMISS_MS = 3_000L

internal fun chatViewCommand(shown: Boolean, unavailable: String?, toggle: () -> Unit) = PaletteCommand(
    "chat-view", if (shown) "Terminal view" else "Chat view", unavailable.takeUnless { shown },
    listOf("chat", "terminal", "toggle"), toggle,
)

@Composable
internal fun observeChatFeed(
    host: HostConfig,
    blockId: String,
    open: (HostConfig, String) -> ChatFeed,
    enabled: Boolean,
    initial: ChatFeedState? = null,
): ChatFeedState {
    var feed by remember(host, blockId) { mutableStateOf<ChatFeed?>(null) }
    var snapshot by remember(host, blockId) { mutableStateOf(initial ?: ChatFeedState()) }
    DisposableEffect(host, blockId, enabled) {
        val opened = if (enabled) open(host, blockId) else null
        feed = opened
        onDispose { opened?.close() }
    }
    LaunchedEffect(feed) {
        val opened = feed ?: return@LaunchedEffect
        // A selected overview card already has the initial history. Don't flash a connecting list
        // or reset its scroll before the new subscription finishes its first sync.
        var waitingForInitialSync = initial?.synced == true
        opened.state.collect {
            if (it.synced || it.status is ChatFeedStatus.Unsupported || it.status is ChatFeedStatus.WaitingForCodex ||
                it.status is ChatFeedStatus.WaitingForClaude || it.status is ChatFeedStatus.WaitingForAntigravity ||
                it.status is ChatFeedStatus.WaitingForOmp ||
                it.status == ChatFeedStatus.NotConfigured || it.status == ChatFeedStatus.UpdateRex || it.status == ChatFeedStatus.NoSession
            ) waitingForInitialSync = false
            if (!waitingForInitialSync) snapshot = it
        }
    }
    return snapshot
}

/** Measure the lower slot first: even a card currently animating out owns its occupied space. */
@Composable
internal fun ChatCardLayout(
    modifier: Modifier,
    transcript: @Composable (cardBelow: Boolean) -> Unit,
    card: @Composable () -> Unit,
    readOnly: Boolean = false,
    preview: ChatPreviewState? = null,
    glass: Boolean = false,
) {
    val bounds = if (preview == null) Modifier else Modifier.onGloballyPositioned { preview.body = it.boundsInWindow() }
    SubcomposeLayout(modifier.then(bounds).then(if (readOnly) Modifier else Modifier.keepTapsOffTerminal())) { constraints ->
        val lower = subcompose("card") {
            // The transcript stops above the card, so continue its panel paint here. In glass
            // mode both slots leave the same blurred backdrop visible instead.
            Box(Modifier.fillMaxWidth().then(if (glass) Modifier else Modifier.background(ChatLook.panel))
                .then(if (preview == null) Modifier else Modifier.onSizeChanged { preview.cardHeight = it.height })) { card() }
        }.single()
            .measure(constraints.copy(minHeight = 0))
        val transcriptHeight = constraints.maxHeight - lower.height
        val upper = subcompose("transcript") { transcript(lower.height != 0) }.single()
            .measure(constraints.copy(minHeight = transcriptHeight, maxHeight = transcriptHeight))
        layout(constraints.maxWidth, constraints.maxHeight) {
            upper.placeRelative(0, 0)
            lower.placeRelative(0, transcriptHeight)
        }
    }
}

@Composable
private fun chatLandscape(): Boolean =
    LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

@Composable
internal fun Modifier.chatComposerBottomPadding(): Modifier {
    val compact = chatLandscape()
    val navigation = WindowInsets.navigationBars.add(WindowInsets(bottom = if (compact) 0.dp else 16.dp))
    val keyboard = WindowInsets.ime.add(WindowInsets(bottom = if (compact) 0.dp else 8.dp))
    return windowInsetsPadding(navigation.union(keyboard).only(WindowInsetsSides.Bottom))
}

@Composable
internal fun ChatView(
    state: ChatFeedState,
    scroll: LazyListState,
    working: Boolean,
    onTerminal: () -> Unit,
    onHostSettings: (() -> Unit)?,
    modifier: Modifier = Modifier,
    screen: State<ScreenInfo>? = null,
    awaitingApproval: Boolean = false,
    composerUnderlay: Boolean = false,
    backgroundTask: String? = null,
    images: ChatImageSource? = null,
    readAloud: ReadAloudController? = null,
    speechOwner: Any? = null,
    openingElapsed: State<Float>? = null,
    readOnly: Boolean = false,
    showReadAloud: Boolean = readAloud != null && speechOwner != null,
    preview: ChatPreviewState? = null,
    previewInputs: ChatPreviewInputs? = null,
    workingPaint: ChatWorkingPaint? = null,
    glass: Boolean = false,
    controls: AgentControls? = null,
    pendingMessages: List<QueuedChatMessage> = emptyList(),
) {
    val queued = previewInputs?.queued ?: unseenChatMessages(pendingMessages, state)
    var previousGeneration by remember(scroll) { mutableStateOf(state.generation) }
    if (!readOnly) DisposableEffect(scroll, state.generation, state.synced) {
        if (!state.synced || state.generation != previousGeneration) scroll.requestScrollToItem(0)
        previousGeneration = state.generation
        onDispose { }
    }
    val speech = previewInputs?.speech ?: readAloud?.state?.collectOnMain()?.value?.takeIf { it.answer.owner == speechOwner }
    val spin = previewInputs?.spin ?: if (working) {
        ClaudeSpin(claudeThinkingLabel(screen?.value?.claudeSpinnerStatus)?.takeIf { it.endsWith("thinking…") })
    } else null
    if (preview != null) {
        val inputs = ChatPreviewInputs(working, backgroundTask, awaitingApproval, spin, showReadAloud, speech, images, controls, queued)
        SideEffect { preview.transcript = inputs }
    }
    val speak: ((ChatItem) -> Unit)? = if (readAloud != null && speechOwner != null) {
        { item -> readAloud.toggle(SpeechAnswer(speechOwner, item.id), item.text) }
    } else null
    // The screen owns the composer slot. Extend only the transcript's paint/layout into it so scrollback
    // can be seen through the bottom fade without changing the slot or the terminal's input layout.
    val hasComposerSlot = state.status != ChatFeedStatus.NotConfigured && state.status !is ChatFeedStatus.Unsupported
    val compact = chatLandscape()
    val underlay = if (composerUnderlay && hasComposerSlot && !compact) 112.dp else 0.dp
    val glassTranscript = glass && !readOnly
    val mounted = remember(state.generation) { System.nanoTime() }
    val thinking = spin?.thinking != null
    val paint = when {
        !working -> null
        !readOnly -> ChatWorkingPaint(rememberClaudeVerb(), rememberSpinnerDots(line = thinking))
        workingPaint != null -> workingPaint
        else -> remember(thinking) { ChatWorkingPaint("Working…", mutableStateOf(spinnerDots(thinking, 0))) }
    }
    if (preview != null) SideEffect { preview.workingPaint = paint }
    var tasksOpen by rememberSaveable { mutableStateOf(false) }
    val onTasks = { tasksOpen = true }
    ChatFontScope {
        Box(modifier.then(if (glassTranscript) Modifier else Modifier.background(ChatLook.outside))
            .then(if (readOnly) Modifier else Modifier.keepTapsOffTerminal())) {
            val panelRadius = 27.dp
            val panelShape = RoundedCornerShape(topStart = panelRadius, topEnd = panelRadius)
            Box(
                // Clipped while drawing, not as a layer: a clipping layer also clips touches to its outline.
                Modifier.fillMaxSize().then(if (glassTranscript) Modifier else Modifier.drawWithContent {
                        val panelSize = Size(size.width, size.height + underlay.toPx())
                        val outline = panelShape.createOutline(panelSize, layoutDirection, this)
                        val path = Path().apply { addOutline(outline) }
                        drawPath(path, ChatLook.panel)
                        clipPath(path) { this@drawWithContent.drawContent() }
                        clipRect(bottom = panelRadius.toPx()) {
                            drawPath(path, ChatLook.panelEdge, style = Stroke(width = 1f))
                        }
                    }),
            ) {
                when (val status = state.status) {
                    ChatFeedStatus.NotConfigured ->
                        if (onHostSettings == null && !readOnly) ChatExplanation(CHAT_LINUX_ONLY)
                        else ChatExplanation("Chat isn’t installed on this host.", "Set up chat", onHostSettings.takeUnless { readOnly })
                    ChatFeedStatus.UpdateRex -> ChatExplanation("Update Rex on this host to use chat.")
                    ChatFeedStatus.NoSession -> ChatExplanation("Open a Rex session to use chat.")
                    is ChatFeedStatus.WaitingForClaude -> ChatExplanation(status.reason)
                    is ChatFeedStatus.WaitingForCodex -> ChatExplanation(status.reason)
                    is ChatFeedStatus.WaitingForAntigravity -> ChatExplanation(status.reason)
                    is ChatFeedStatus.WaitingForOmp -> ChatExplanation(status.reason)
                    is ChatFeedStatus.Unsupported -> ChatExplanation(
                        status.reason.ifBlank { "No supported agent in this pane." }, "Terminal view", onTerminal.takeUnless { readOnly },
                    )
                    else -> {
                        val offline = (status as? ChatFeedStatus.Offline)?.let {
                            if (it.message.isBlank()) "Chat offline" else "Chat offline · ${it.message}"
                        }
                        val emptyFailure = offline != null && (!state.synced || state.items.isEmpty())
                        when {
                            emptyFailure -> ChatExplanation(offline)
                            state.synced && (state.items.isNotEmpty() || queued.isNotEmpty()) -> key(state.generation) {
                                ChatTranscriptOverlay(offline, compact) { bannerHeight ->
                                    ChatTranscript(state, scroll, working, spin, awaitingApproval, underlay,
                                        backgroundTask, onTasks, Modifier.fillMaxSize(), images, speech, speak, openingElapsed,
                                        readOnly, showReadAloud, paint, glassTranscript, mounted, queued, bannerHeight)
                                }
                            }
                            status == ChatFeedStatus.Connecting -> ChatExplanation("Connecting to chat…")
                            working -> Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.TopStart) {
                                ChatWorking(spin, backgroundTask = backgroundTask, onTasks = onTasks,
                                    animated = !readOnly, workingPaint = paint, glass = glassTranscript)
                            }
                            backgroundTask != null -> BackgroundTaskLabel(backgroundTask, onTasks, Modifier.padding(16.dp), readOnly)
                        }
                    }
                }
                if (speech?.active == true) {
                    val stopModifier = Modifier.align(Alignment.TopEnd).background(ChatLook.panel, RoundedCornerShape(16.dp))
                    val label: @Composable () -> Unit = {
                        Icon(Icons.Outlined.Stop, if (readOnly) null else "Stop read aloud", modifier = Modifier.size(18.dp))
                        Text(speech.label, modifier = Modifier.padding(start = 6.dp), fontSize = 12.sp)
                    }
                    if (readOnly) Row(stopModifier.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) { label() }
                    else TextButton(onClick = { readAloud?.stop(speechOwner) }, modifier = stopModifier) { label() }
                }
            }
        }
        if (tasksOpen && !readOnly) {
            val tasks = remember(state.items, backgroundTask) { runningBackgroundTasks(state.items, backgroundTask) }
            BackgroundTaskSheet(tasks, running = backgroundTask != null, onTerminal = {
                tasksOpen = false
                onTerminal()
            }) { tasksOpen = false }
        }
    }
}

@Composable
private fun ChatTranscriptOverlay(
    offline: String?,
    compact: Boolean,
    transcript: @Composable (bannerHeight: Dp) -> Unit,
) {
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        val top = if (compact) 2.dp else 8.dp
        val lineHeight = 18.sp
        // With a landscape keyboard, keep the remaining sliver for the transcript.
        val bannerSpace = constraints.maxHeight - 32.sp.roundToPx()
        val banner = if (offline != null && bannerSpace >= top.roundToPx() + (lineHeight.toDp() * 2).roundToPx()) {
            subcompose("offline") {
                Text(
                    offline, color = ChatLook.error, fontSize = 12.sp, lineHeight = lineHeight,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().background(ChatLook.panel.copy(alpha = 1f))
                        .padding(start = 20.dp, end = 20.dp, top = top),
                )
            }.single().measure(constraints.copy(minHeight = 0, maxHeight = bannerSpace))
        } else null
        val list = subcompose("transcript") { transcript((banner?.height ?: 0).toDp()) }
            .single().measure(constraints)
        layout(list.width, list.height) {
            list.placeRelative(0, 0)
            banner?.placeRelative(0, 0)
        }
    }
}

@Composable
private fun ChatExplanation(message: String, action: String = "", onAction: (() -> Unit)? = null) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp, vertical = if (chatLandscape()) 2.dp else 20.dp),
        Arrangement.Center, Alignment.CenterHorizontally) {
        Text(message, style = ChatLook.body.copy(color = ChatLook.muted))
        if (onAction != null) TextButton(onClick = onAction) { Text(action, color = ChatLook.chipText, fontSize = 16.sp) }
    }
}

/** Claude's side of a working turn: whether it is thinking, as "1m 26s · thinking…", or null when it isn't. */
internal data class ClaudeSpin(val thinking: String?)

private val ELAPSED = Regex("""(?:\d+h )?(?:\d+m )?\d+s""")

/**
 * The Claude app's grey thinking line from Claude Code's spinner status, such as "(1m 26s · ↓ 2.1k tokens · thinking)":
 * the turn's time and "thinking…" or "thought for 3s". Null when the status says neither, as while Claude writes.
 */
internal fun claudeThinkingLabel(status: String?): String? {
    val parts = status?.removePrefix("(")?.substringBefore(")")?.split(" · ")?.map { it.trim() } ?: return null
    // Claude Code can say "thinking with medium effort"; the app says "thinking…".
    val think = parts.firstOrNull { it.startsWith("thought for ") || it.startsWith("thinking") } ?: return null
    val label = if (think.startsWith("thought for ")) think else "thinking…"
    return listOfNotNull(parts.firstOrNull(ELAPSED::matches), label).joinToString(" · ")
}

@Composable
private fun ChatWorking(
    spin: ClaudeSpin?, modifier: Modifier = Modifier, backgroundTask: String? = null,
    onTasks: () -> Unit = {}, animated: Boolean = true, workingPaint: ChatWorkingPaint? = null,
    thinkingTools: List<ChatItem> = emptyList(), images: ChatImageSource? = null, glass: Boolean,
) {
    val thinking = spin?.thinking != null
    val dots = workingPaint?.dots ?: remember(thinking) { mutableStateOf(spinnerDots(thinking, 0)) }
    var sheet by rememberSaveable { mutableStateOf(false) }
    Row(modifier.heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        ChatSpinner(dots, glass)
        val label = Modifier
            .then(if (backgroundTask != null || thinking) Modifier.weight(1f, fill = false) else Modifier)
            .then(if (thinking && animated) {
                Modifier.clickable(role = Role.Button, onClickLabel = "Show tool activity") { sheet = true }
            } else Modifier)
        if (thinking) Text("Thinking…", label, style = ChatLook.toolLine.shimmer(animated),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        else Text(workingPaint?.verb ?: "Working…", label, style = ChatLook.toolLine.copy(color = ChatLook.workingLabel(glass)),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (thinking) ToolChevron()
        if (backgroundTask != null) {
            Text("·", Modifier.padding(horizontal = 4.dp), style = ChatLook.toolLine)
            BackgroundTaskLabel(backgroundTask, onTasks, Modifier, readOnly = !animated)
        }
    }
    if (sheet && animated) {
        ChatToolSheet(thinkingTools.mapNotNull { it.tool }, thinkingTools.map { it.images.firstOrNull() },
            images, thinking) { sheet = false }
    }
}

@Composable
internal fun ChatSpinner(dots: State<List<SpinnerDot>>, glass: Boolean) {
    val color = remember(Rex.palette, glass) { ChatLook.workingDots(glass) }
    Canvas(Modifier.size(width = 28.dp, height = 22.dp)) {
        val center = Offset(SPINNER_X.toPx(), size.height / 2)
        val unit = SPINNER_UNIT.toPx()
        for (dot in dots.value) {
            if (dot.r > 0.02f) drawCircle(color, radius = dot.r * unit, center = center + Offset(dot.x * unit, dot.y * unit))
        }
    }
}

@Composable
private fun rememberClaudeVerb(): String {
    val first = remember { CLAUDE_VERBS.indices.random() }
    var index by remember { mutableStateOf(first) }
    LaunchedEffect(Unit) {
        // Frame time, which doesn't hold a test's clock up the way an endless delay would.
        var start = -1L
        while (true) withInfiniteAnimationFrameMillis { now ->
            if (start < 0) start = now
            index = claudeVerbIndex(first, now - start)
        }
    }
    return CLAUDE_VERBS[index] + "…"
}

/** Which verb shows [elapsedMs] into a turn that started on verb [first]. */
internal fun claudeVerbIndex(first: Int, elapsedMs: Long): Int = ((first + elapsedMs / CLAUDE_VERB_MS) % CLAUDE_VERBS.size).toInt()

internal data class SpinnerDot(val x: Float, val y: Float, val r: Float)

/** The spinner's dots at [ms] into a figure: the square while Claude works, the line while it thinks. */
internal fun spinnerDots(line: Boolean, ms: Long): List<SpinnerDot> =
    if (line) lineDots((ms % (2 * LINE_MS)) / (2f * LINE_MS), 2)
    else squareDots(ms)

/**
 * The dots, frame by frame. A change between square and line folds the dots into one and out into the other over
 * [FOLD_MS], from wherever they are, as the app does when thinking starts and ends.
 */
@Composable
internal fun rememberSpinnerDots(line: Boolean): State<List<SpinnerDot>> {
    val dots = remember { mutableStateOf(spinnerDots(line, 0)) }
    val wanted by rememberUpdatedState(line)
    LaunchedEffect(Unit) {
        var showing = wanted
        var since = -1L
        var fold: Pair<List<SpinnerDot>, Long>? = null
        while (true) withInfiniteAnimationFrameMillis { now ->
            if (since < 0) since = now
            if (fold == null && wanted != showing) fold = spinnerDots(showing, now - since) to now
            val current = fold
            dots.value = when {
                current == null -> spinnerDots(showing, now - since)
                now - current.second >= FOLD_MS -> {
                    showing = !showing
                    since = now
                    fold = null
                    spinnerDots(showing, 0)
                }
                else -> foldDots(current.first, spinnerDots(!showing, 0), (now - current.second) / FOLD_MS.toFloat())
            }
        }
    }
    return dots
}

/**
 * Times from recordings of the Claude app: how often a pair of corners starts to swap and how long that takes, a round
 * of the line, and a fold. A swap outlasts the interval, so one pair is still settling as the other sets off.
 */
private const val SWAP_MS = 625L
private const val SWAP_MOVE_MS = 745f
private val SWAP_EASING = CubicBezierEasing(0.63f, 0.275f, 0.19f, 1f)
private const val LINE_MS = 1830L
private const val FOLD_MS = 470L
/** The square's half side, its dots' radius in those units, and where it sits: measured on the Claude app. */
private val SPINNER_UNIT = 4.92.dp
private const val DOT = 0.40f
private val SPINNER_X = 9.7.dp

/**
 * A move with weight: the dot gathers itself (a slight pull back), speeds up, runs a little past where it is going
 * and settles back, so a change of direction reads as momentum rather than a mechanical turn.
 */
internal fun inertia(t: Float): Float {
    val c = 1.4f
    return if (t < 0.5f) {
        val u = 2 * t
        0.5f * (-c * u * u + (1 + c) * u * u * u)
    } else {
        val v = 2 * t - 2
        0.5f + 0.5f * (1 + (c + 1) * v * v * v + c * v * v)
    }
}

/**
 * Four corners; the diagonal pairs swap in turn, easing out and in without a bounce. The dot going down bows out under
 * the diagonal and the one coming up over it (a cubic fitted to the recording).
 */
private fun squareDots(ms: Long): List<SpinnerDot> = listOf(0L to 1f, SWAP_MS to -1f).flatMap { (start, flip) ->
    val m = SWAP_EASING.transform(((ms + 2 * SWAP_MS - start) % (2 * SWAP_MS) / SWAP_MOVE_MS).coerceAtMost(1f))
    val a = 1 - m
    val fx = a * a * a * -1f + 3 * a * a * m * -0.53f + 3 * a * m * m * -0.02f + m * m * m
    val fy = a * a * a * -1f + 3 * a * a * m * 0.24f + 3 * a * m * m * 1.84f + m * m * m
    listOf(SpinnerDot(fx * flip, fy, DOT), SpinnerDot(-fx * flip, -fy, DOT))   // flip mirrors x for the other diagonal
}

/**
 * Two big dots at the ends of a line and a small one that slides out of one end to the other, then the line turns
 * half over (the small dot swinging out so the three make a triangle), and the small dot runs back across and sinks
 * into the far end. Repeats [count] times, each round starting where the last one left the line.
 */
private fun lineDots(p: Float, count: Int): List<SpinnerDot> {
    val round = (p * count).toInt().coerceAtMost(count - 1)
    val q = p * count - round
    // Ends 6.44dp apart from the middle and dots of 1.73dp and 1.33dp, measured on the Claude app.
    val end = 1.31f
    val k = end / 1.4f
    val small: Float
    val r: Float
    val turn: Float
    val bend: Float
    when {
        q < 0.4f -> { val m = inertia(q / 0.4f); small = 1.1f - 2.1f * m; r = 0.27f * (q / 0.08f).coerceAtMost(1f); turn = 0f; bend = 0f }
        q < 0.7f -> { val m = inertia((q - 0.4f) / 0.3f); small = -1f; r = 0.27f; turn = m; bend = kotlin.math.sin(kotlin.math.PI.toFloat() * m.coerceIn(0f, 1f)) }
        else -> { val m = inertia((q - 0.7f) / 0.3f); small = -1f + 2.1f * m; r = 0.27f * (1f - ((m - 0.8f) / 0.2f).coerceIn(0f, 1f)); turn = 1f; bend = 0f }
    }
    val a = (turn + round) * kotlin.math.PI.toFloat()
    val c = kotlin.math.cos(a); val s = kotlin.math.sin(a)
    fun at(x: Float, off: Float, size: Float) = SpinnerDot(x * c - off * s, x * s + off * c, size)
    return listOf(at(-end, 0f, 0.35f), at(end, 0f, 0.35f), at(small * k, -0.9f * k * bend, r))
}

/**
 * Between figures: the dots of [from] fall into the middle, faster as they go, and merge; the one dot shrinks and
 * swells, then bursts out into [to], overshooting a little before it settles.
 */
private fun foldDots(from: List<SpinnerDot>, to: List<SpinnerDot>, p: Float): List<SpinnerDot> = when {
    p < 0.22f -> {
        val m = (p / 0.22f).let { it * it * it }
        from.map { SpinnerDot(it.x * (1 - m), it.y * (1 - m), it.r + (0.45f - it.r) * m) }
    }
    p < 0.8f -> {
        val m = (p - 0.22f) / 0.58f
        // 0.45 down to 0.18 by the first third, then up to 0.62.
        val r = if (m < 0.35f) 0.45f - 0.27f * (m / 0.35f) else 0.18f + 0.44f * ((m - 0.35f) / 0.65f).let { it * it }
        listOf(SpinnerDot(0f, 0f, r))
    }
    else -> {
        val v = (p - 0.8f) / 0.2f - 1f
        val m = 1f + 2.7f * v * v * v + 1.7f * v * v   // ease out with overshoot
        to.map { SpinnerDot(it.x * m, it.y * m, 0.62f + (it.r - 0.62f) * m.coerceAtMost(1f)) }
    }
}

@Composable
private fun BackgroundTaskLabel(label: String, onTasks: () -> Unit, modifier: Modifier = Modifier, readOnly: Boolean = false) {
    Row(modifier.then(if (readOnly) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Show running tasks", onClick = onTasks)),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f, fill = false), style = ChatLook.toolLine, maxLines = 1, overflow = TextOverflow.Ellipsis)
        ToolChevron()
    }
}

@Composable
private fun ChatDone(label: String, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(width = 28.dp, height = 22.dp)) {
            drawCircle(ChatLook.working, 1.2.dp.toPx(), Offset(SPINNER_X.toPx(), size.height / 2))
        }
        Text(label, style = ChatLook.turnDoneLine)
    }
}

/** Fade transcript pixels at the viewport edges without painting over the terminal. */
private fun Modifier.transcriptFade(): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
        val edge = 10.dp.toPx().coerceAtMost(size.height / 2f)
        val top = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = edge)
        val bottom = Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - edge, endY = size.height)
        onDrawWithContent {
            drawContent()
            if (edge > 0f) {
                clipRect(bottom = edge) { drawRect(top, blendMode = BlendMode.DstIn) }
                clipRect(top = size.height - edge) { drawRect(bottom, blendMode = BlendMode.DstIn) }
            }
        }
    }

/** Room under the conversation for the floating composer, so the last message can scroll clear of it. */
private val COMPOSER_CLEARANCE = 7.8.dp

@Composable
private fun ChatTranscript(
    state: ChatFeedState, scroll: LazyListState, working: Boolean, spin: ClaudeSpin?, awaitingApproval: Boolean,
    underlay: Dp, backgroundTask: String?, onTasks: () -> Unit, modifier: Modifier,
    images: ChatImageSource?, speech: SpeechState?, speak: ((ChatItem) -> Unit)?, openingElapsed: State<Float>?,
    readOnly: Boolean, showReadAloud: Boolean, workingPaint: ChatWorkingPaint?, glass: Boolean, mounted: Long, queued: List<QueuedChatMessage>,
    bannerHeight: Dp,
) {
    val compact = chatLandscape()
    val cramped = compact && WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val scope = rememberCoroutineScope()
    var openImage by remember(images, state.generation) { mutableStateOf<ChatImage?>(null) }
    val atLatest by remember(scroll) { derivedStateOf { !scroll.canScrollBackward } }
    val items = state.items
    val done = remember(items) { latestTurnDone(items) }
    val footerDone = if (working || awaitingApproval) null else done
    val questions = remember(items) {
        buildMap {
            for (item in items) {
                if (item.role == "tool") item.tool?.let(::answeredQuestions)?.let { put(item.id, it) }
            }
        }
    }
    val rows = remember(items) { groupChatRows(items, questions.keys) }
    val runningRow = rows.lastOrNull()?.takeIf { row ->
        working && row.any { it.id !in questions && it.tool?.status == "running" }
    }?.first()?.id
    val thinkingTools = remember(items, spin?.thinking != null) {
        if (spin?.thinking == null) emptyList() else items.asReversed().takeWhile { it.role != "user" }
            .filter { it.role == "tool" && it.tool != null }.asReversed()
    }
    // Reverse layout anchors a growing last message; stable keys anchor the reader when history moves.
    // Before remeasurement, reclaim index 0 only if the user is already following the live edge.
    if (!readOnly) DisposableEffect(scroll, state.items.lastOrNull()?.id, working, backgroundTask, runningRow, queued.size) {
        if (atLatest) scroll.requestScrollToItem(0)
        onDispose { }
    }
    // Top padding is after-content padding in a reverse list. Keep the latest and middle
    // anchors; only a reader already at the oldest edge follows the longer scroll range.
    if (!readOnly) DisposableEffect(scroll, bannerHeight) {
        if (bannerHeight > 0.dp && scroll.canScrollBackward && !scroll.canScrollForward) {
            scroll.requestScrollToItem(scroll.layoutInfo.totalItemsCount - 1)
        }
        onDispose { }
    }
    // Only the rows present when this opening first has a transcript get the entrance.
    // Index by stable key so an arrival mid-transition never changes any row's delay.
    val entranceRows = remember(openingElapsed) {
        if (openingElapsed == null) emptyMap() else rows.asReversed().mapIndexed { index, row -> row.first().id to index }.toMap()
    }
    val turnEnds = remember(items, working) { chatTurnEnds(items, working) }
    val sources = remember(items, working) { chatTurnSources(items, working) }
    var openSources by remember(state.generation) { mutableStateOf<String?>(null) }
    val timeDividers = remember(items) { chatTimeDividers(items) }
    var laidOut by remember { mutableStateOf(false) }
    var writing by rememberChatWriting(items.maxOfOrNull { it.liveArrivalNanos ?: Long.MIN_VALUE }, mounted, readOnly)
    Box(modifier) {
        LazyColumn(
            state = scroll, reverseLayout = true, verticalArrangement = Arrangement.Top, userScrollEnabled = !readOnly,
            modifier = Modifier.fillMaxSize().then(if (glass) Modifier.transcriptFade() else Modifier).layout { measurable, constraints ->
                val viewport = constraints.maxHeight
                val extended = viewport + underlay.roundToPx()
                val list = measurable.measure(constraints.copy(minHeight = extended, maxHeight = extended))
                layout(list.width, viewport) { list.placeRelative(0, 0) }
            }.onGloballyPositioned { laidOut = true }.testTag("chat-transcript"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = (if (compact) 4.dp else 20.dp) + bannerHeight,
                bottom = if (compact) 4.dp else COMPOSER_CLEARANCE + underlay),
        ) {
            items(queued.size, key = { "queued-${queued[queued.lastIndex - it].sequence}" }) { index ->
                val message = queued[queued.lastIndex - index]
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    Text(message.label, Modifier.fillMaxWidth(0.8f)
                        .background(ChatLook.bubble.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .semantics { stateDescription = "Queued" },
                        style = ChatLook.body.copy(color = ChatLook.muted), maxLines = 5, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!cramped && (working && runningRow == null || backgroundTask != null || footerDone != null)) item(key = 0) {
                val footer = Modifier.padding(
                    top = when {
                        !compact && working -> 20.dp
                        !compact && backgroundTask != null -> 36.dp
                        else -> 16.dp
                    },
                    bottom = if (compact || backgroundTask == null) 0.dp else if (working) 16.dp else 31.dp,
                ).then(if (laidOut && !readOnly) Modifier.animateItem(
                    fadeInSpec = null, placementSpec = if (writing) null else Motion.size(), fadeOutSpec = null,
                ) else Modifier).chatRowEntrance(openingElapsed, 0)
                when {
                    working && runningRow == null -> ChatWorking(spin, footer, backgroundTask, onTasks,
                        animated = !readOnly, workingPaint = workingPaint, thinkingTools = thinkingTools, images = images, glass = glass)
                    backgroundTask != null -> BackgroundTaskLabel(backgroundTask, onTasks,
                        // Under a running tool the line starts at that row's label, past the spinner.
                        footer.padding(start = if (working) 32.dp else 4.dp, end = 4.dp), readOnly)
                    footerDone != null -> ChatDone(footerDone, footer)
                }
            }
            items(rows.size, key = { rows[rows.lastIndex - it].first().id }) { index ->
                val position = rows.lastIndex - index
                val row = rows[position]
                val previous = rows.getOrNull(position - 1)?.last()
                val first = row.first()
                val modifier = Modifier.padding(top = if (previous == null) 0.dp else entryGap(previous, first))
                    .then(if (laidOut && !readOnly) {
                        val fade = if (first.role == "tool") null else Motion.fade<Float>()
                        Modifier.animateItem(fade, if (writing) null else Motion.size(), fade)
                    } else Modifier).chatRowEntrance(openingElapsed, entranceRows[first.id])
                val answers = questions[first.id]
                when {
                    answers != null -> ChatQuestionsCard(answers, modifier)
                    first.role == "tool" && first.tool != null -> ChatToolRow(
                        row, modifier, working && position == rows.lastIndex,
                        working && position == rows.lastIndex && runningRow == null && spin?.thinking != null,
                        workingPaint?.dots?.takeIf { first.id == runningRow }, readOnly, images, glass,
                    ) { openImage = it }
                    else -> {
                        val reveal = rememberChatReveal(first.liveArrivalNanos, mounted, readOnly) { writing = false }
                        Column(Modifier.chatRevealRow(reveal).then(modifier)) {
                            timeDividers[first.id]?.let { ChatTimeDivider(it) }
                            ChatEntry(first, !cramped && (first.id in turnEnds || first.id in sources), Modifier, images,
                                speech?.takeIf { it.answer.id == first.id }, speak, readOnly, showReadAloud, glass, reveal,
                                sources[first.id].orEmpty(), { openSources = first.id }) { openImage = it }
                        }
                    }
                }
            }
        }
        if (!atLatest) Box(
            Modifier.align(if (cramped) Alignment.BottomEnd else Alignment.BottomCenter)
                .padding(end = if (cramped) 16.dp else 0.dp, bottom = if (cramped) 2.dp else 12.dp)
                .minimumInteractiveComponentSize().size(if (cramped) 30.dp else 40.dp)
                .background(ChatLook.composerButton, CircleShape).border(1.dp, ChatLook.panelEdge, CircleShape)
                .then(if (readOnly) Modifier else Modifier.roundClickable("Jump to latest") { scope.launch { scroll.scrollToItem(0) } }),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.ArrowDownward, "Jump to latest", tint = ChatLook.text, modifier = Modifier.size(20.dp)) }
        openImage?.let { image -> ChatImageViewer(images, image) { openImage = null } }
        sources[openSources]?.let { ChatSourcesSheet(it) { openSources = null } }
    }
}

private fun groupChatRows(items: List<ChatItem>, ungrouped: Set<String> = emptySet()) = buildList<MutableList<ChatItem>> {
    fun groupedTool(item: ChatItem) = item.role == "tool" && item.tool != null && item.id !in ungrouped
    for (item in items) {
        val last = lastOrNull()
        if (groupedTool(item) && last?.first()?.let(::groupedTool) == true) last.add(item)
        else add(mutableListOf(item))
    }
}

/**
 * Answers that end a turn and get the copy and read-aloud buttons. The turn ends at an answer when the next
 * user or tool entry is the user's, or there is none while idle. Notices in between, such as a compaction
 * divider, don't count.
 */
internal fun chatTurnEnds(items: List<ChatItem>, working: Boolean): Set<String> = buildSet {
    var nextRole: String? = null
    for (item in items.asReversed()) {
        if (item.role == "assistant" && (nextRole == "user" || nextRole == null && !working)) add(item.id)
        if (item.role in TURN_ROLES) nextRole = item.role
    }
}

private val TURN_ROLES = setOf("user", "assistant", "tool")

/** Gaps between entries measured from the Claude app: about 16dp, a little less after a bubble's answer. */
private fun entryGap(previous: ChatItem, item: ChatItem) = when {
    previous.role == "user" && item.role == "assistant" ->
        if (previous.images.isNotEmpty() && userText(previous).isBlank()) 18.dp else 11.dp
    item.role == "tool" -> 21.5.dp
    previous.role == "tool" -> 21.dp
    previous.role == "assistant" && item.role == "user" -> if (item.images.isEmpty()) 11.5.dp else 7.5.dp
    else -> 16.dp
}

@Composable
private fun ChatEntry(
    item: ChatItem, turnEnd: Boolean, modifier: Modifier, images: ChatImageSource?,
    speech: SpeechState?, speak: ((ChatItem) -> Unit)?, readOnly: Boolean, showReadAloud: Boolean, glass: Boolean, reveal: ChatReveal?,
    sources: List<ChatSource>, onSources: () -> Unit, onImage: (ChatImage) -> Unit,
) {
    when (item.role) {
        "user" -> Column(
            modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            if (item.images.isNotEmpty()) ChatImageAttachments(item.images, images, if (readOnly) null else onImage)
            val text = userText(item)
            if (text.isNotBlank() || item.images.isEmpty()) Box(Modifier.fillMaxWidth().layout { measurable, constraints ->
                val width = constraints.maxWidth
                val content = measurable.measure(constraints.copy(minWidth = 0, maxWidth = (width * 0.75f).roundToInt()))
                layout(width, content.height) { content.placeRelative(width - content.width, 0) }
            }) {
                val bubble = Modifier.testTag("chat-user-bubble").clip(RoundedCornerShape(18.dp))
                    .background(if (glass) ChatLook.bubble.copy(alpha = ChatLook.glassBubbleAlpha) else ChatLook.bubble)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                // Prompts preserve what the user typed, including Markdown markers and line breaks.
                val content: @Composable () -> Unit = { Text(text, style = ChatLook.body) }
                if (readOnly) Box(bubble) { content() } else SelectionContainer(bubble, content)
            }
        }
        "assistant" -> Column(modifier.fillMaxWidth()) {
            CompositionLocalProvider(LocalChatRevealLines provides reveal?.lines) {
                ChatMarkdown(item.text, Modifier.fillMaxWidth().padding(horizontal = 4.dp).chatAnswerReveal(reveal),
                    readOnly = readOnly, glass = glass)
            }
            if (turnEnd) ChatActions(item.text, speech, speak?.let { { it(item) } }, readOnly, showReadAloud, sources, onSources)
        }
        "notice" -> ChatNotice(item, modifier)
        else -> Text(item.text, modifier, style = ChatLook.body.copy(color = ChatLook.muted))
    }
}

private val IMAGE_PLACEHOLDER = Regex("""\[Image #[0-9]+][ \t]*""")

/** A prompt's text without Claude Code's "[Image #N]" placeholders when its images are shown above it, as the Claude app does. */
internal fun userText(item: ChatItem): String =
    if (item.images.isEmpty()) item.text else item.text.replace(IMAGE_PLACEHOLDER, "").trim()

@Composable
private fun ChatActions(
    text: String, speech: SpeechState?, speak: (() -> Unit)?, readOnly: Boolean, showReadAloud: Boolean,
    sources: List<ChatSource>, onSources: () -> Unit,
) {
    val context = LocalContext.current
    Row(Modifier.padding(top = 2.6.dp).testTag("chat-turn-actions"),
        verticalAlignment = Alignment.CenterVertically) {
        ChatAction(ChatCopy, "Copy", if (readOnly) null else { { copyText(context, text) } })
        if (showReadAloud) {
            if (speech?.active == true) ChatAction(Icons.Outlined.Stop, "Stop read aloud", speak)
            else ChatAction(OutlinedPlay, "Read aloud", speak)
        }
        if (sources.isNotEmpty()) ChatSourcesButton(sources, onSources)
        if (speech?.active == false) Text(speech.label, color = ChatLook.error, fontSize = 12.sp)
    }
}

@Composable
internal fun ChatAction(icon: ImageVector, label: String, onClick: (() -> Unit)?) {
    Box(Modifier.size(34.dp, 48.dp).then(if (onClick == null) Modifier else Modifier.roundClickable(label, onClick = onClick)), contentAlignment = Alignment.Center) {
        val glyph = when (icon) {
            ChatCopy -> Modifier.offset(x = (-4.8).dp).size(17.dp)
            OutlinedPlay -> Modifier.offset(x = (-6).dp).size(11.5.dp, 12.5.dp)
            else -> Modifier.size(17.dp)
        }
        Icon(icon, if (onClick == null) null else label, tint = ChatLook.turnAction, modifier = glyph)
    }
}

internal fun chatSendProblem(blocked: Boolean, screen: ScreenInfo, input: String? = screen.claudeInput): String? = when {
    // A survey the chat can dismiss doesn't hold a message back: send() closes it first, as the Claude app does.
    blocked || screen.prompt != null || (screen.survey != null && screen.survey.dismiss == null) ->
        "Answer the pending prompt before sending."
    input == null -> "Can’t verify the agent’s input. Use Terminal view to send."
    input.isNotEmpty() -> "Clear the draft in Terminal view before sending."
    else -> null
}

/** The Claude app's composer: a floating pill with a plus button, the field, a mic and a round action. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatComposer(
    pane: PaneChatState,
    enabled: Boolean,
    working: Boolean,
    stopEnabled: Boolean,
    onStop: () -> Unit,
    input: ChatPaneInput? = null,
    /** Claude Code's suggested next prompt, shown grey in the empty field with a › that types it in. */
    suggestion: String? = null,
    controls: AgentControls? = null,
    connectorCommand: String? = null,
    feed: ChatFeedState? = null,
    slashCommands: List<SlashCommand> = emptyList(),
    readOnly: Boolean = false,
    glass: Boolean = false,
    isClaude: Boolean = input?.isClaude == true,
    previewBottomInset: Dp = 0.dp,
    modifier: Modifier = Modifier,
    onReviewTerminal: (() -> Unit)? = null,
    /** Asks Claude a /btw question in the side chat; false while it still answers the last one. */
    onSideQuestion: ((String) -> Boolean)? = null,
) = key(pane) {
    val context = LocalContext.current
    val attachments = if (readOnly) pane.attachments else rememberChatAttachmentDraft(pane)
    val dictation = if (readOnly) null else rememberChatDictation(pane, enabled)
    val dictating = dictation?.busy == true
    var page by remember(controls, enabled) { mutableStateOf<AgentPage?>(null) }
    val scope = rememberCoroutineScope()
    val liveInput by rememberUpdatedState(input)
    val liveEnabled by rememberUpdatedState(enabled)
    val liveFeed by rememberUpdatedState(feed)
    val liveWorking by rememberUpdatedState(working)
    val editable = enabled && !attachments.uploading && !attachments.picking && !dictating
    val canSubmit = editable && !attachments.submissionUnconfirmed
    val messageLabel = stringResource(R.string.chat_message_input)
    val compact = chatLandscape()
    // The row transition uses the destination, while the pill follows only the animated inset.
    val keyboardTarget = WindowInsets.imeAnimationTarget.getBottom(LocalDensity.current) > 0
    val canUseConnectors by rememberUpdatedState(!working && canSubmit && pane.draft.isEmpty() && attachments.files.isEmpty())
    val currentConnector by rememberUpdatedState(connectorCommand)
    val currentControls by rememberUpdatedState(controls)
    var pendingConnector by remember(enabled) { mutableStateOf(false) }
    // Keep the result launchers registered while controls move or picker work disables the plus.
    val movableField = remember {
        movableContentOf { field: @Composable (Modifier) -> Unit, space: Modifier -> field(space) }
    }
    val plus = remember(pane, attachments, readOnly, controls, enabled) {
        movableContentOf { active: Boolean, clickable: Boolean ->
            val count = attachments.files.size
            val label = if (count == 0) "Add attachments" else "Attachments, $count of $MAX_CHAT_ATTACHMENTS added"
            val button: @Composable () -> Unit = {
                ComposerCircle(ChatPlus, label, ChatLook.composerButton, ChatLook.text, clickable,
                    badge = count.takeIf { it > 0 }?.toString(),
                    onClick = if (readOnly) null else ({ attachments.menu = true }))
            }
            if (readOnly) button() else AttachmentMenu(pane, attachments, active,
                connector = currentConnector?.let { { pendingConnector = true } },
                connectorEnabled = canUseConnectors,
                permission = currentControls?.takeIf { it.modes.isNotEmpty() }?.let { { page = AgentPage.MODE } },
                permissionLabel = currentControls?.currentMode?.label,
                permissionWarning = currentControls?.currentMode?.warning == true,
                button = button)
        }
    }
    val fieldSize = 17.3.sp
    val fieldLine = 22.sp
    // One Escape per Stop tap: the button stays dimmed until the interrupted turn ends or the guard
    // lapses, so a second tap can't pull Claude Code's queued message back into the terminal.
    if (!readOnly) LaunchedEffect(pane.stopSentAt, working) {
        if (!pane.stopGuardActive) return@LaunchedEffect
        val sentAt = pane.stopSentAt
        if (!working) {
            pane.clearStopGuardIfCurrent(sentAt)
            return@LaunchedEffect
        }
        delay((sentAt + STOP_GUARD_MS - SystemClock.uptimeMillis()).coerceAtLeast(0))
        pane.clearStopGuardIfCurrent(sentAt)
    }
    fun startSend(command: String? = null, fromDictation: Boolean = false) {
        if (input == null || (!canSubmit && !fromDictation) || !liveEnabled || liveInput?.samePane(input) != true) return
        val aside = if (command == null && isClaude && onSideQuestion != null && attachments.files.isEmpty()) sideQuestion(pane.draft) else null
        if (aside != null) {
            // Its reply shows on a panel over Claude's prompt and never reaches the transcript.
            if (onSideQuestion?.invoke(aside) == true) {
                pane.draft = ""
                pane.error = null
            }
            return
        }
        attachments.launchSend(scope) {
            val text = command ?: pane.draft
            val snapshot = liveFeed?.takeIf { liveWorking && command == null }
            val hasFiles = attachments.files.isNotEmpty()
            attachments.send(pane, check = input::sendProblem, command = command, awaitReady = input::awaitReady,
                onSubmitted = { if (snapshot != null) pane.queueChatMessage(snapshot, text, hasFiles) }) { files, message, progress ->
                input.send(files.map { it.upload(context.contentResolver) }, message, progress) {
                    liveEnabled && liveInput?.samePane(input) == true
                }
            }
        }
    }
    LaunchedEffect(pendingConnector) {
        if (pendingConnector) {
            pendingConnector = false
            if (canUseConnectors) connectorCommand?.let { startSend(it) }
        }
    }
    ChatFontScope {
        BoxWithConstraints(modifier.fillMaxWidth()
            .then(if (readOnly) Modifier.padding(bottom = previewBottomInset)
                else Modifier.chatComposerBottomPadding().onSizeChanged { pane.preview.composerContentHeight = it.height })
            .padding(horizontal = 16.dp)
            .then(if (readOnly) Modifier else Modifier.keepTapsOffTerminal())) {
            val narrow = maxWidth < if (LocalDensity.current.fontScale > 1.4f) 430.dp else 340.dp
            val inlineLandscape = compact && keyboardTarget && !narrow
            val shortKeyboard = keyboardTarget && (compact || maxHeight < 250.dp)
            val useCommandDialog = compact || shortKeyboard
            val keyboard = LocalSoftwareKeyboardController.current
            var showCommands by remember(enabled) { mutableStateOf(false) }
            val commands = if (attachments.files.isNotEmpty()) null else if (isClaude) slashSuggestions(pane.draft)
                else agentSlashSuggestions(pane.draft, slashCommands, controls?.efforts.orEmpty())
            val commandsTitle = if (isClaude) "Claude slash commands" else "Slash commands"
            val showCommandsLabel = if (isClaude) "Show Claude slash commands" else "Show slash commands"
            val pickCommand: (Suggestion) -> Unit = { s ->
                pane.draft = s.text
                pane.error = null
                showCommands = false
            }
            val maxPaneHeight = maxHeight
            val modelWidth = (maxWidth * 0.30f).coerceIn(100.dp, 210.dp)
            val iconStatus = maxWidth < 520.dp
            Column(Modifier.fillMaxWidth()) {
                if (!readOnly && !inlineLandscape && !shortKeyboard) ChatSendFeedback(pane, enabled, onReviewTerminal)
                if (commands != null && !useCommandDialog) ChatSlashMenu(commands, compact = false, editable, readOnly,
                    // Leaves the field its room on a short pane.
                    maxMenuHeight = if (keyboardTarget) (maxPaneHeight - 140.dp).coerceIn(132.dp, 270.dp) else 300.dp, onPick = pickCommand)
                if (!shortKeyboard && !compact) AttachmentChips(attachments, enabled, readOnly = readOnly)
                val field: @Composable (Modifier) -> Unit = { modifier ->
                    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
                        val suggested = suggestion?.takeIf { pane.draft.isEmpty() && attachments.files.isEmpty() }
                        if (commands != null && useCommandDialog) {
                            ComposerCircle(Icons.Outlined.Code, showCommandsLabel, Color.Transparent, ChatLook.muted,
                                editable, onClick = if (readOnly) null else ({ keyboard?.hide(); showCommands = true }))
                        } else if (suggested != null) {
                            Box(Modifier.size(48.dp)
                                .then(if (readOnly) Modifier else Modifier.roundClickable("Use suggestion: $suggested", editable) {
                                    pane.draft = suggested; pane.error = null
                                }), contentAlignment = Alignment.Center) {
                                Box(Modifier.size(28.dp).background(ChatLook.activityLink.copy(alpha = 0.16f), CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                        if (readOnly) null else "Use suggestion: $suggested", tint = ChatLook.activityLink,
                                        modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                        val fieldModifier = Modifier.weight(1f).padding(horizontal = if (inlineLandscape) 6.dp else if (compact) 12.dp else 8.dp)
                        val hint = suggested ?: if (working) "Queue a message" else "Reply"
                        // A suggestion is a whole sentence: at the transcript's size more of it fits the line.
                        val hintSize = if (suggested != null) ChatLook.body.fontSize else fieldSize
                        if (dictation?.recording == true) Text(
                            dictation.partial.ifBlank { pane.draft.ifEmpty { hint } },
                            modifier = fieldModifier, style = ChatLook.body.copy(fontSize = if (dictation.partial.isBlank() && pane.draft.isEmpty()) hintSize else fieldSize, color = if (dictation.partial.isBlank() && pane.draft.isEmpty()) ChatLook.composerHint else ChatLook.text),
                            maxLines = 3, overflow = TextOverflow.Ellipsis,
                        ) else if (readOnly) Text(
                            pane.draft.ifEmpty { hint },
                            modifier = fieldModifier,
                            style = ChatLook.body.copy(fontSize = if (pane.draft.isEmpty()) hintSize else fieldSize, lineHeight = fieldLine,
                                color = if (pane.draft.isEmpty()) ChatLook.composerHint else ChatLook.text),
                            maxLines = if (compact || pane.draft.isEmpty()) 1 else 5, overflow = TextOverflow.Ellipsis,
                        ) else BasicTextField(
                            value = pane.draft,
                            onValueChange = { if (!attachments.uploading) { pane.draft = it; pane.error = null } },
                            enabled = enabled, readOnly = attachments.uploading || dictating,
                            maxLines = if (compact) 1 else if (keyboardTarget) 3 else 5,
                            textStyle = ChatLook.body.copy(fontSize = fieldSize, lineHeight = fieldLine),
                            cursorBrush = SolidColor(ChatLook.text),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                            modifier = fieldModifier.semantics { contentDescription = messageLabel },
                            decorationBox = { field ->
                                Box {
                                    if (pane.draft.isEmpty()) Text(hint,
                                        style = ChatLook.body.copy(fontSize = hintSize,
                                        lineHeight = fieldLine, color = ChatLook.composerHint), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    field()
                                }
                            },
                        )
                    }
                }
                Column(
                    Modifier.fillMaxWidth().heightIn(min = if (compact) 48.dp else 52.dp)
                        .glassComposerPill(glass && !readOnly).testTag("chat-composer-pill")
                        .padding(horizontal = if (compact) 2.dp else 4.dp)
                        .padding(top = if (compact) 0.dp else 2.3.dp, bottom = if (compact) 0.dp else 4.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    val modelPill: @Composable (Modifier) -> Unit = { space ->
                        if (controls != null && dictation?.recording != true) {
                            AgentPickerButtons(controls, { page = it }, space, readOnly)
                        }
                    }
                    val actions: @Composable () -> Unit = {
                        if (!readOnly && !inlineLandscape && shortKeyboard) ChatSendFeedback(pane, enabled, onReviewTerminal,
                            compactStatus = Modifier, concise = true)
                        if (dictation?.recording == true) {
                            DictationMeter(dictation.level)
                            ComposerCircle(Icons.Filled.Stop, "Stop dictation", ChatLook.composerButton, ChatLook.text,
                                !dictation.finishing, onClick = { dictation.finish() })
                            ComposerCircle(ChatSend, "Send dictation", ChatLook.actionFill, ChatLook.actionInk,
                                !dictation.finishing && !attachments.submissionUnconfirmed, onClick = {
                                    dictation.finish { startSend(fromDictation = true) }
                                })
                        } else {
                            ComposerCircle(ChatMic, "Dictate message", ChatLook.composerButton, ChatLook.mic, editable,
                                onClick = if (readOnly) null else ({ keyboard?.hide(); dictation?.start?.invoke() }))
                            if (working && pane.draft.isBlank() && attachments.files.isEmpty()) {
                                ComposerCircle(OutlinedStop, "Stop", ChatLook.composerButton, ChatLook.text,
                                    editable && stopEnabled, dimWhenDisabled = true, onClick = onStop.takeUnless { readOnly })
                            } else {
                                val canSend = canSubmit && (pane.draft.isNotBlank() || attachments.files.isNotEmpty())
                                val fill by animateColorAsState(if (canSend) ChatLook.actionFill else ChatLook.disabledFill, tween(120), label = "Send fill")
                                val tint by animateColorAsState(if (canSend) ChatLook.actionInk else ChatLook.sendDisabled, tween(120), label = "Send arrow")
                                ComposerCircle(ChatSend, "Send chat message",
                                    fill, tint, canSend, onClick = if (readOnly) null else ({ startSend() }))
                            }
                        }
                    }
                    val add: @Composable () -> Unit = {
                        if (dictation?.recording == true) {
                            ComposerCircle(ChatClose, "Discard dictation", ChatLook.composerButton, ChatLook.text,
                                true, onClick = dictation::discard)
                        } else plus(enabled, editable)
                    }
                    if (inlineLandscape) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            add()
                            modelPill(Modifier.widthIn(max = modelWidth))
                            movableField(field, Modifier.weight(1f))
                            if (!readOnly) ChatSendFeedback(pane, enabled, onReviewTerminal,
                                compactStatus = if (iconStatus) Modifier else Modifier.widthIn(max = 168.dp), concise = iconStatus)
                            actions()
                        }
                    } else {
                        Column(Modifier.fillMaxWidth()) {
                            Box(Modifier.fillMaxWidth().heightIn(min = if (compact) 32.dp else 50.dp).padding(top = if (compact) 4.dp else 2.dp),
                                contentAlignment = Alignment.CenterStart) { movableField(field, Modifier.fillMaxWidth()) }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                add()
                                Box(Modifier.weight(1f)) { modelPill(Modifier) }
                                actions()
                            }
                        }
                    }
                }
            }
            if (!readOnly && enabled && controls != null) page?.let { current ->
                AgentPickerSheet(controls, current, canSubmit && !working && pane.draft.isEmpty(), { page = it }, { page = null })
            }
            if (showCommands && commands != null && editable && !readOnly) AlertDialog(
                onDismissRequest = { showCommands = false },
                title = { Text(commandsTitle) },
                text = { ChatSlashMenu(commands, compact = true, enabled = true, readOnly = false,
                    maxMenuHeight = 260.dp, onPick = pickCommand) },
                confirmButton = { TextButton(onClick = { showCommands = false }) { Text("Close") } },
            )
        }
    }
}

@Composable
private fun ChatSendFeedback(
    pane: PaneChatState, enabled: Boolean, onReviewTerminal: (() -> Unit)?, compactStatus: Modifier? = null,
    concise: Boolean = false,
) {
    val draft = pane.attachments
    val message = when {
        draft.submissionUnconfirmed -> stringResource(R.string.chat_send_unconfirmed)
        draft.uploading -> stringResource(R.string.chat_sending)
        else -> pane.error ?: return
    }
    val color = if (draft.uploading) ChatLook.text else ChatLook.error
    val announce = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    val allowSending = {
        draft.allowSendingAgain()
        pane.error = null
    }
    if (compactStatus != null) {
        val uncertain = draft.submissionUnconfirmed
        var showDetails by remember(pane, enabled, message) { mutableStateOf(false) }
        val title = if (uncertain) stringResource(R.string.chat_delivery_unconfirmed) else "Chat status"
        if (concise) {
            val label = if (uncertain) title else message
            Box(compactStatus.then(announce)) {
                ComposerCircle(if (uncertain) Icons.Outlined.Warning else Icons.Outlined.Info,
                    label, Color.Transparent, color, enabled,
                    onClick = { showDetails = true })
            }
        } else {
            Text(if (uncertain) title else message, compactStatus.then(announce)
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Show status details") { showDetails = true }
                .heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically).padding(horizontal = 4.dp),
                color = color, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (enabled && showDetails) AlertDialog(
            onDismissRequest = { showDetails = false },
            title = { Text(title) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { showDetails = false; if (uncertain) allowSending() }) {
                Text(if (uncertain) stringResource(R.string.chat_allow_sending_again) else "Close")
            } },
            dismissButton = { if (uncertain && onReviewTerminal != null) TextButton(onClick = {
                showDetails = false
                onReviewTerminal()
            }) { Text(stringResource(R.string.chat_review_terminal)) } },
        )
        return
    }
    Column(Modifier.padding(bottom = 6.dp).background(ChatLook.panel, RoundedCornerShape(8.dp))
        .padding(horizontal = 8.dp)) {
        Text(message, color = color, fontSize = 13.sp, modifier = Modifier.padding(vertical = 4.dp).then(announce))
        if (draft.submissionUnconfirmed) {
            if (onReviewTerminal != null) TextButton(enabled = enabled, onClick = onReviewTerminal) {
                Text(stringResource(R.string.chat_review_terminal))
            }
            TextButton(enabled = enabled, onClick = allowSending) { Text(stringResource(R.string.chat_allow_sending_again)) }
        }
    }
}

@Composable
private fun Modifier.glassComposerPill(glass: Boolean): Modifier {
    val radius = 24.dp
    val shape = RoundedCornerShape(radius)
    val surface = if (glass) ChatLook.composer.copy(alpha = ChatLook.glassComposerAlpha) else ChatLook.composer
    return clip(shape).background(surface).border(0.5.dp, ChatLook.hairlineEdge, shape)
}

/**
 * Claude Code's commands matching what's typed after "/", as the Claude app lists them over its
 * composer: the name in blue mono with its description under it. A tap puts the command in the
 * field, with a space after one that takes arguments; Send runs it.
 */
@Composable
private fun ChatSlashMenu(
    commands: List<Suggestion>, compact: Boolean, enabled: Boolean, readOnly: Boolean,
    maxMenuHeight: Dp, onPick: (Suggestion) -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 2.dp).heightIn(max = maxMenuHeight)
            .clip(shape).background(ChatLook.menu).border(1.dp, ChatLook.composerEdge, shape)
            .verticalScroll(rememberScrollState(), enabled = !readOnly).padding(vertical = 8.dp),
    ) {
        commands.forEach { s ->
            Column(
                Modifier.fillMaxWidth().then(if (readOnly) Modifier else Modifier.clickable(enabled = enabled,
                    onClickLabel = "Use ${s.label}") { onPick(s) }).heightIn(min = 48.dp)
                    .padding(horizontal = 20.dp, vertical = if (compact) 6.dp else 10.dp),
            ) {
                Text(s.label, color = ChatLook.chipText, fontSize = if (compact) 14.sp else 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s.description.isNotEmpty() && !compact) {
                    Text(s.description, color = ChatLook.muted, fontSize = 14.sp, lineHeight = 19.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

@Composable
internal fun ComposerCircle(
    icon: ImageVector, label: String, fill: Color, tint: Color, enabled: Boolean,
    dimWhenDisabled: Boolean = false, badge: String? = null, onClick: (() -> Unit)?,
) {
    val circleAlpha = if (dimWhenDisabled && !enabled) 0.4f else 1f
    Box(Modifier.size(48.dp).then(if (onClick == null) Modifier else Modifier.roundClickable(label, enabled, onClick)),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(36.dp).alpha(circleAlpha).background(fill, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, if (onClick == null) null else label, tint = tint, modifier = Modifier.size(if (icon == OutlinedStop) 12.dp else 20.dp))
            if (badge != null) Text(badge, Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-2).dp)
                .background(ChatLook.actionFill, CircleShape).padding(horizontal = 4.dp),
                color = ChatLook.actionInk, fontSize = 10.sp, maxLines = 1)
        }
    }
}

private fun chatSupportKey(host: HostConfig) = host.chatFeedUrl ?: "rex:${host.url}"

/** Remembers that the feed found no supported agent for this host's feed and program, so the palette says so. */
internal fun noteChatSupport(pane: PaneChatState?, chat: ChatFeedState?, host: HostConfig, program: String) {
    if (pane == null) return
    when (chat?.status) {
        is ChatFeedStatus.Unsupported -> pane.unsupportedFor = (chat.supportKey ?: chatSupportKey(host)) to program
        ChatFeedStatus.Live, is ChatFeedStatus.WaitingForClaude, is ChatFeedStatus.WaitingForCodex,
        is ChatFeedStatus.WaitingForAntigravity,
        is ChatFeedStatus.WaitingForOmp -> pane.unsupportedFor = null
        else -> Unit
    }
}

internal fun canOfferChat(program: String, isClaude: Boolean): Boolean =
    isClaude || program.isEmpty() || agentProgramOf(program) != null

/** Why the palette's Chat view can't help in this pane, or null when it can. */
internal fun chatUnavailable(
    pane: PaneChatState, host: HostConfig, program: String, isClaude: Boolean, supportKey: String? = null,
): String? = when {
    pane.unsupportedFor == ((supportKey ?: chatSupportKey(host)) to program) -> "No supported agent in this pane"
    // The feed is authoritative; a shell or a wrapper can still host a supported agent.
    !canOfferChat(program, isClaude) -> "No supported agent detected"
    else -> null
}

internal fun shouldObserveChatFeed(
    active: Boolean, pane: PaneChatState?, host: HostConfig, program: String, isClaude: Boolean, supportKey: String? = null,
): Boolean {
    if (!active || pane == null) return false
    if (pane.shown) return true
    // An unknown program is allowed for manual chat, but don't pre-open before pane metadata arrives.
    return (program.isNotEmpty() || isClaude) && chatUnavailable(pane, host, program, isClaude, supportKey) == null
}

private const val READY_WAIT_MS = 8_000L

private fun RemoteTerminal.chatInputReady() =
    streamState.value == StreamState.LIVE && !syncing.value && !catchingUp.value && !session.isUpdateHeld

internal fun chatPaneAgent(program: String?): String? = agentProgramOf(program)?.usageId

internal class ChatPaneInput(
    private val terminal: RemoteTerminal?,
    private val conn: HostConnection,
    private val pane: PaneChatState?,
    private val acceptsInput: Boolean,
    private val paneSwitch: PaneSwitchState,
    private val agent: String?,
    private val interrupt: () -> Unit,
) {
    fun samePane(other: ChatPaneInput): Boolean = terminal === other.terminal && pane === other.pane &&
        conn === other.conn && agent == other.agent && acceptsInput

    fun sendProblem(): String? = currentInput().problem

    /**
     * Waits out moments the screen can't be read: Claude partway through drawing a frame, which it does all the
     * time while working, or the stream reconnecting and catching up after the app was in the background.
     */
    suspend fun awaitReady() {
        val remote = terminal ?: return
        fun ready() = conn.state.value.status == ConnStatus.ONLINE && remote.chatInputReady()
        withTimeoutOrNull(READY_WAIT_MS) {
            while (!ready() && pane?.shown == true && acceptsInput && !paneSwitch.inputBlocked) delay(20)
        }
    }

    /** Whether the pane runs Claude Code, whose commands the composer suggests after "/". */
    val isClaude: Boolean get() = terminal?.let { paneAgent(it.blockId) == "claude" } == true

    private data class ReadInput(val text: String? = null, val problem: String? = null)

    private fun paneAgent(blockId: String): String? =
        chatPaneAgent(agent ?: programOf(conn.state.value.blocks[blockId]))

    private fun currentInput(allowPasted: Boolean = false, needsBracketedPaste: Boolean = false): ReadInput {
        val remote = terminal ?: return ReadInput(problem = "The pane isn’t ready.")
        val now = conn.state.value
        if (pane?.shown != true || !acceptsInput || paneSwitch.inputBlocked ||
            now.status != ConnStatus.ONLINE || !remote.chatInputReady()
        ) return ReadInput(problem = "The pane isn’t ready.")
        val blocked = now.blocks[remote.blockId]?.status?.state == "blocked"
        val target = paneAgent(remote.blockId)
        val known = remote.screenInfo.value
        if (known.survey != null && target != "claude") return ReadInput(problem = "Answer the pending prompt before sending.")
        chatSendProblem(blocked, known, "")?.let { return ReadInput(problem = it) }
        val emulator = remote.session.emulator ?: return ReadInput(problem = "The pane isn’t ready.")
        if (needsBracketedPaste && !emulator.isBracketedPasteMode) {
            return ReadInput(problem = "The agent isn’t ready for a multiline paste.")
        }
        val screen = ScreenReader.read(emulator, target)
        if (screen.survey != null && target != "claude") return ReadInput(problem = "Answer the pending prompt before sending.")
        val text = when (target) {
            "codex" -> if (AgentScreenReader.editor(emulator, target) != null) screen.agentInput
                else ScreenReader.codexChatInput(emulator, allowMultiline = true)
            "omp", "antigravity" -> screen.agentInput
            "pi" -> attachmentPiInput(emulator)
            "claude" -> screen.claudeInput
            else -> null
        }
        return ReadInput(text, chatSendProblem(false, screen, if (allowPasted) "" else text))
    }

    suspend fun send(
        files: List<TerminalUploadFile>, text: String, onProgress: (ChatSendProgress) -> Unit, stillActive: () -> Boolean,
    ) {
        val remote = terminal ?: throw IOException("The pane isn’t ready.")
        val targetAgent = paneAgent(remote.blockId) ?: throw IOException("No supported agent detected.")
        val sender = currentCoroutineContext()
        suspend fun checked(allowPasted: Boolean, needsBracketedPaste: Boolean = false): String? {
            awaitReady()
            // Nothing suspends from here, so the screen read is the one the next key goes to.
            sender.ensureActive()
            if (!stillActive() || paneAgent(remote.blockId) != targetAgent) throw IOException("The pane isn’t ready.")
            val latest = currentInput(allowPasted, needsBracketedPaste)
            latest.problem?.let { throw IOException(it) }
            return latest.text
        }
        checked(false)
        dismissSurvey(remote)
        checked(false)
        val paths = if (files.isEmpty()) emptyList() else conn.uploadChatFiles(remote.sessionId, files)
        val steps = chatPasteSteps(paths, text, targetAgent)
        val needsBracketedPaste = steps.any { step -> step.mayCollapse || step.text.any { it == '\n' || it == '\t' } }
        remote.sendChat(steps, { checked(it, needsBracketedPaste) }, onProgress)
    }

    suspend fun askSideQuestion(ask: SideAsk): Result<String> {
        val remote = terminal ?: return Result.failure(IOException("The pane isn’t ready."))
        return remote.askSideQuestion(ask.prompt, ask.fresh) { command -> send(emptyList(), command, {}) { true } }
    }

    /** Confirm the model sheet's own dialog with the same single key Claude accepts in Terminal. */
    suspend fun confirmClaudeModelSwitch(prompt: ScreenPrompt, stillActive: () -> Boolean): Boolean {
        val remote = terminal ?: return false
        if (prompt.agentMenu != ScreenPrompt.AgentMenu.CLAUDE_MODEL_SWITCH) return false
        val sent = remote.guardedKey(RemoteKey.digit(1)) {
            stillActive() && pane?.shown == true && acceptsInput && !paneSwitch.inputBlocked &&
                conn.state.value.status == ConnStatus.ONLINE && paneAgent(remote.blockId) == "claude" &&
                remote.chatInputReady() && remote.refreshPromptInfo()?.prompt?.sameAnswerMenu(prompt) == true
        } ?: return false
        return try { sent.await() } finally { sent.cancel() }
    }

    /** Explicit clear, never part of Send. Ctrl+C can exit Codex and Antigravity. */
    suspend fun clearTerminalDraft(): Boolean {
        val remote = terminal ?: return false
        val target = paneAgent(remote.blockId)?.takeIf { it in setOf("codex", "omp", "antigravity") } ?: return false
        fun read() = currentInput(allowPasted = true).let { if (it.problem == null) it.text else null }
        fun editor() = remote.session.emulator?.let { AgentScreenReader.editor(it, target) }
        suspend fun press(key: RemoteKey, guard: () -> Boolean): Boolean {
            val result = remote.guardedKey(key) {
                paneAgent(remote.blockId) == target && remote.refreshPromptInfo() != null && editor()?.working == false && guard()
            } ?: return false
            return try { result.await() } finally { result.cancel() }
        }
        var before = read() ?: return false
        if (before.startsWith("[Agy media #")) return false // Removing media via keys is not verified.
        repeat(remote.session.emulator?.mRows ?: return false) {
            if (before.isEmpty()) return true
            // End of the current logical line, then kill backward. If already on an empty
            // continuation, Backspace joins it to the line above without submitting anything.
            if (!press(RemoteKey.ctrl('e')) { read() == before }) return false
            val emulator = remote.session.emulator ?: return false
            val state = editor() ?: return false
            val join = emulator.cursorRow > state.top + 1 && emulator.cursorCol == 2 &&
                ScreenReader.visibleLines(emulator)[emulator.cursorRow].isBlank()
            val key = if (join) RemoteKey("backspace", codepoint = 127) else RemoteKey.ctrl('u')
            if (!press(key) { read() == before }) return false
            before = withTimeoutOrNull(1_000) {
                var next = read()
                while (next == before) {
                    kotlinx.coroutines.delay(40)
                    next = read()
                }
                next
            } ?: return false
        }
        return before.isEmpty()
    }

    /** Close a survey over Claude's input box with its Dismiss answer and wait for it to go. */
    private suspend fun dismissSurvey(remote: RemoteTerminal) {
        val survey = remote.screenInfo.value.survey ?: return
        val dismiss = survey.dismiss ?: throw IOException("Answer the pending prompt before sending.")
        withContext(Dispatchers.Main) { remote.answerSurvey(survey, dismiss) }
        val gone = withTimeoutOrNull(SURVEY_DISMISS_MS) { remote.screenInfo.first { it.survey == null } }
        if (gone == null) throw IOException("Couldn’t close Claude’s survey. Dismiss it in Terminal view.")
    }

    /** Whether Stop can send now: the pane can take an interrupt and no Escape is still settling. */
    fun stopEnabled(screen: ScreenInfo, working: Boolean): Boolean =
        working && pane?.stopGuardActive == false && canStop(screen) && terminal?.let {
            chatCanInterrupt(paneAgent(it.blockId), conn.state.value.blocks[it.blockId]?.status?.state, screen)
        } == true

    fun canStop(screen: ScreenInfo): Boolean {
        if (!acceptsInput || paneSwitch.inputBlocked || pane?.shown != true ||
            terminal == null || !terminal.chatInputReady()
        ) return false
        val now = conn.state.value
        return now.status == ConnStatus.ONLINE && now.blocks[terminal.blockId]?.status?.state != "blocked" &&
            screen.prompt == null && screen.survey == null
    }

    /** Check live state and the current frame again at the tap, including during the chat exit animation. */
    fun stop() {
        val remote = terminal ?: return
        val chat = pane ?: return
        // A tap already in flight when the first Escape went out must not send another.
        if (chat.stopGuardActive) return
        if (!canStop(remote.screenInfo.value)) return
        val target = paneAgent(remote.blockId)
        if (!canInterruptCurrentFrame(remote, target)) return
        if (usesLegacyChatStop(target)) interrupt()
        else remote.guardedKey(RemoteKey.ESCAPE) {
            paneAgent(remote.blockId) == target &&
                remote.refreshPromptInfo()?.let(::canStop) == true && canInterruptCurrentFrame(remote, target)
        } ?: return
        chat.markStopSent(SystemClock.uptimeMillis())
    }

    private fun canInterruptCurrentFrame(remote: RemoteTerminal, target: String?): Boolean {
        val emulator = remote.session.emulator ?: return false
        val screen = ScreenReader.read(emulator, target)
        return chatCanInterrupt(target, conn.state.value.blocks[remote.blockId]?.status?.state, screen)
    }
}

private fun usesLegacyChatStop(agent: String?) = agent == "claude" || agent == "pi"

internal fun chatCanInterrupt(agent: String?, status: String?, screen: ScreenInfo): Boolean =
    screen.prompt == null && screen.survey == null && when {
        usesLegacyChatStop(agent) -> agentWorking(true, status, screen.interruptible)
        agent == "codex" || agent == "omp" || agent == "antigravity" -> screen.interruptible
        else -> false
    }

/** A circular touch target with a round ripple, without a clipping layer (which would also clip touches). */
internal fun Modifier.roundClickable(label: String, enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    clickable(
        interactionSource = remember { MutableInteractionSource() }, indication = ripple(bounded = false),
        enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick,
    )
}
