package com.jeffarese.rexmobile.ui

import android.content.res.Configuration
import android.graphics.Paint
import android.os.Build

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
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
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.chat.ChatFeed
import com.jeffarese.rexmobile.chat.ChatFeedState
import com.jeffarese.rexmobile.chat.ChatFeedStatus
import com.jeffarese.rexmobile.chat.ChatImage
import com.jeffarese.rexmobile.chat.ChatImageSource
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.chat.ChatTool
import com.jeffarese.rexmobile.chat.answeredQuestions
import com.jeffarese.rexmobile.chat.latestTurnDone
import com.jeffarese.rexmobile.model.AgentProgram
import com.jeffarese.rexmobile.model.agentProgramOf
import com.jeffarese.rexmobile.tts.ReadAloudController
import com.jeffarese.rexmobile.tts.SpeechAnswer
import com.jeffarese.rexmobile.tts.SpeechState
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.terminal.ScreenInfo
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
        val opened = if (enabled && !host.chatFeedUrl.isNullOrBlank()) open(host, blockId) else null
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
                it.status == ChatFeedStatus.NotConfigured
            ) waitingForInitialSync = false
            if (!waitingForInitialSync) snapshot = it
        }
    }
    return if (host.chatFeedUrl.isNullOrBlank()) ChatFeedState(ChatFeedStatus.NotConfigured) else snapshot
}

/** Measure the lower slot first: even a card currently animating out owns its occupied space. */
@Composable
internal fun ChatCardLayout(
    modifier: Modifier,
    transcript: @Composable (cardBelow: Boolean) -> Unit,
    card: @Composable () -> Unit,
    readOnly: Boolean = false,
    preview: ChatPreviewState? = null,
) {
    val bounds = if (preview == null) Modifier else Modifier.onGloballyPositioned { preview.body = it.boundsInWindow() }
    SubcomposeLayout(modifier.then(bounds).then(if (readOnly) Modifier else Modifier.keepTapsOffTerminal())) { constraints ->
        val lower = subcompose("card") {
            Box(if (preview == null) Modifier else Modifier.onSizeChanged { preview.cardHeight = it.height }) { card() }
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
) {
    var previousGeneration by remember(scroll) { mutableStateOf(state.generation) }
    if (!readOnly) DisposableEffect(scroll, state.generation, state.synced) {
        if (!state.synced || state.generation != previousGeneration) scroll.requestScrollToItem(0)
        previousGeneration = state.generation
        onDispose { }
    }
    val speech = previewInputs?.speech ?: readAloud?.state?.collectOnMain()?.value?.takeIf { it.answer.owner == speechOwner }
    val spin = previewInputs?.spin ?: if (working && state.agent == "claude") {
        ClaudeSpin(claudeThinkingLabel(screen?.value?.claudeSpinnerStatus))
    } else null
    if (preview != null) {
        val inputs = ChatPreviewInputs(working, backgroundTask, awaitingApproval, spin, showReadAloud, speech, images)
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
    ChatFontScope {
        Box(modifier.then(if (glassTranscript) Modifier else Modifier.background(ChatLook.outside))
            .then(if (readOnly) Modifier else Modifier.keepTapsOffTerminal())) {
            val panelShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
            Box(
                // Clipped while drawing, not as a layer: a clipping layer also clips touches to its outline.
                Modifier.fillMaxSize().then(if (glassTranscript) Modifier else Modifier.drawWithContent {
                        val panelSize = Size(size.width, size.height + underlay.toPx())
                        val outline = panelShape.createOutline(panelSize, layoutDirection, this)
                        val path = Path().apply { addOutline(outline) }
                        drawPath(path, ChatLook.panel)
                        clipPath(path) { this@drawWithContent.drawContent() }
                        clipRect(bottom = 26.dp.toPx()) {
                            drawPath(path, ChatLook.panelEdge, style = Stroke(width = 1.dp.toPx()))
                        }
                    }),
            ) {
                when (val status = state.status) {
                    ChatFeedStatus.NotConfigured -> ChatExplanation("Chat isn’t configured for this host.", "Set up chat", onHostSettings.takeUnless { readOnly })
                    is ChatFeedStatus.WaitingForCodex -> ChatExplanation(status.reason)
                    is ChatFeedStatus.Unsupported -> ChatExplanation(
                        status.reason.ifBlank { "No supported agent in this pane." }, "Terminal view", onTerminal.takeUnless { readOnly },
                    )
                    else -> {
                        val offline = (status as? ChatFeedStatus.Offline)?.let {
                            if (it.message.isBlank()) "Chat offline" else "Chat offline · ${it.message}"
                        }
                        val emptyFailure = offline != null && (!state.synced || state.items.isEmpty())
                        when {
                            emptyFailure -> ChatExplanation(offline, "Edit chat feed", onHostSettings.takeUnless { readOnly })
                            state.synced && state.items.isNotEmpty() -> key(state.generation) {
                                ChatTranscript(state, scroll, working, spin, awaitingApproval, underlay,
                                    backgroundTask, onTerminal, Modifier.fillMaxSize(), images, speech, speak, openingElapsed,
                                    readOnly, showReadAloud, preview, workingPaint, glassTranscript)
                            }
                            status == ChatFeedStatus.Connecting -> ChatExplanation("Connecting to chat…")
                            working -> Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.TopStart) {
                                ChatWorking(spin, backgroundTask = backgroundTask, onTerminal = onTerminal,
                                    animated = !readOnly, preview = preview, workingPaint = workingPaint)
                            }
                            backgroundTask != null -> BackgroundTaskLabel(backgroundTask, onTerminal, Modifier.padding(16.dp), readOnly)
                        }
                        if (offline != null && !emptyFailure) Text(
                            offline,
                            color = ChatLook.error, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().padding(top = if (compact) 2.dp else 8.dp, start = 20.dp, end = 20.dp),
                        )
                    }
                }
                // Shade content as it scrolls behind the lip without covering it with a touch target.
                if (!glassTranscript) Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(10.dp)
                    .background(Brush.verticalGradient(listOf(ChatLook.panel, ChatLook.panel.copy(alpha = 0f)))))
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

/**
 * The Claude app's working line, matched to a recording of it: four dots trading corners and a verb that changes
 * every [CLAUDE_VERB_MS] while Claude works; three dots on a line and a grey "1m 26s · thinking…" while it thinks.
 * Other agents keep the dots with "Working…". Nothing shimmers: the app's text holds still.
 */
@Composable
private fun ChatWorking(
    spin: ClaudeSpin?, modifier: Modifier = Modifier, backgroundTask: String? = null,
    onTerminal: () -> Unit = {}, animated: Boolean = true,
    preview: ChatPreviewState? = null, workingPaint: ChatWorkingPaint? = null,
) {
    val verb = if (spin != null && animated) rememberClaudeVerb() else workingPaint?.verb ?: "Working…"
    val thinking = spin?.thinking
    val dots = if (animated) rememberSpinnerDots(line = thinking != null) else workingPaint?.dots
        ?: remember(thinking != null) { mutableStateOf(spinnerDots(thinking != null, 0)) }
    if (preview != null) SideEffect { preview.workingPaint = ChatWorkingPaint(verb, dots) }
    val above = with(LocalDensity.current) { SPINNER_ABOVE_BASELINE.roundToPx() }
    Row(modifier) {
        Canvas(Modifier.size(width = 28.dp, height = 22.dp).alignBy { it.measuredHeight / 2 + above }) {
            val center = Offset(SPINNER_X.toPx(), size.height / 2)
            val unit = SPINNER_UNIT.toPx()
            for (dot in dots.value) {
                if (dot.r > 0.02f) drawCircle(ChatLook.working, radius = dot.r * unit, center = center + Offset(dot.x * unit, dot.y * unit))
            }
        }
        val label = Modifier.alignByBaseline().then(if (backgroundTask == null) Modifier else Modifier.weight(1f, fill = false))
        if (thinking != null) RollingText(thinking, ChatLook.workingLine.copy(color = ChatLook.turnDone), label)
        else Text(if (spin != null) verb else "Working…", label, style = ChatLook.workingLine, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (backgroundTask != null) {
            Text("·", Modifier.alignByBaseline(), style = ChatLook.workingLine.copy(color = ChatLook.muted))
            BackgroundTaskLabel(backgroundTask, onTerminal, Modifier.alignByBaseline(), readOnly = !animated)
        }
    }
}

/** The verb on show: a random one when the turn starts, then the next every [CLAUDE_VERB_MS]. */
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

/** Text whose digits roll up to their new value, as the Claude app's turn timer does. */
@Composable
private fun RollingText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val metrics = rememberTextMeasurer().measure("0", style, softWrap = false, maxLines = 1)
    Row(modifier.clearAndSetSemantics { this.text = AnnotatedString(text) }.layout { measurable, constraints ->
        // AnimatedContent's exiting digit carries its baseline upwards. Align the row to the
        // stationary text line instead, and confine the rolling slots to that line's height.
        val height = constraints.constrainHeight(metrics.size.height)
        val line = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
        layout(line.width, height, mapOf(
            FirstBaseline to metrics.firstBaseline.roundToInt(),
            LastBaseline to metrics.lastBaseline.roundToInt(),
        )) { line.placeRelative(0, 0) }
    }) {
        text.forEachIndexed { i, c ->
            key(i) {
                AnimatedContent(c, modifier = Modifier.fillMaxHeight(), transitionSpec = {
                    if (initialState.isDigit() && targetState.isDigit()) {
                        ((slideInVertically(tween(ROLL_MS)) { it } + fadeIn(tween(ROLL_MS))) togetherWith
                            (slideOutVertically(tween(ROLL_MS)) { -it } + fadeOut(tween(ROLL_MS))))
                            .using(SizeTransform(clip = true))
                    } else EnterTransition.None togetherWith ExitTransition.None
                }, label = "Roll") { Text(it.toString(), style = style, softWrap = false, maxLines = 1) }
            }
        }
    }
}

/** One dot of the spinner: centre and radius in units where the square's corners sit at -1 and 1 (y down). */
internal data class SpinnerDot(val x: Float, val y: Float, val r: Float)

/** The spinner's dots at [ms] into a figure: the square while Claude works, the line while it thinks. */
internal fun spinnerDots(line: Boolean, ms: Long): List<SpinnerDot> =
    if (line) lineDots((ms % (2 * LINE_MS)) / (2f * LINE_MS), 2)
    else squareDots((ms % (2 * SWAP_MS)) / (2f * SWAP_MS), 2)

/**
 * The dots, frame by frame. A change between square and line folds the dots into one and out into the other over
 * [FOLD_MS], from wherever they are, as the app does when thinking starts and ends.
 */
@Composable
private fun rememberSpinnerDots(line: Boolean): State<List<SpinnerDot>> {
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

/** Times from a 30 fps recording of the Claude app: a corner swap, a round of the line, and a fold. */
private const val SWAP_MS = 630L
private const val LINE_MS = 1830L
private const val FOLD_MS = 470L
private const val ROLL_MS = 260
/** The square's half side, its dots' radius in those units, and where it sits: measured on the Claude app. */
private val SPINNER_UNIT = 4.92.dp
private const val DOT = 0.40f
private val SPINNER_X = 9.7.dp
private val SPINNER_ABOVE_BASELINE = 5.17.dp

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
 * Four corners; the diagonal pairs swap in turn, [count] times. The dot going down bows out under the diagonal and
 * the one coming up over it (a cubic fitted to the recording).
 */
private fun squareDots(p: Float, count: Int): List<SpinnerDot> {
    val step = (p * count).toInt().coerceAtMost(count - 1)
    val m = inertia(p * count - step)
    val flip = if (step % 2 == 0) 1f else -1f   // mirror x for the other diagonal
    val a = 1 - m
    val fx = a * a * a * -1f + 3 * a * a * m * -0.64f + 3 * a * m * m * 0.07f + m * m * m
    val fy = a * a * a * -1f + 3 * a * a * m * 0.06f + 3 * a * m * m * 1.86f + m * m * m
    return listOf(
        SpinnerDot(flip, -1f, DOT), SpinnerDot(-flip, 1f, DOT),
        SpinnerDot(fx * flip, fy, DOT), SpinnerDot(-fx * flip, -fy, DOT),
    )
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
private fun BackgroundTaskLabel(label: String, onTerminal: () -> Unit, modifier: Modifier = Modifier, readOnly: Boolean = false) {
    Text(label, modifier.then(if (readOnly) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Terminal view", onClick = onTerminal)),
        style = ChatLook.workingLine.copy(fontSize = 14.6.sp),
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ChatDone(label: String, modifier: Modifier) {
    val above = with(LocalDensity.current) { SPINNER_ABOVE_BASELINE.roundToPx() }
    Row(modifier) {
        Canvas(Modifier.size(width = 28.dp, height = 22.dp).alignBy { it.measuredHeight / 2 + above }) {
            drawCircle(ChatLook.working, 1.2.dp.toPx(), Offset(SPINNER_X.toPx(), size.height / 2))
        }
        Text(label, Modifier.alignByBaseline(), style = ChatLook.turnDoneLine)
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
private val COMPOSER_CLEARANCE = 11.dp

@Composable
private fun ChatTranscript(
    state: ChatFeedState, scroll: LazyListState, working: Boolean, spin: ClaudeSpin?, awaitingApproval: Boolean,
    underlay: Dp, backgroundTask: String?, onTerminal: () -> Unit, modifier: Modifier,
    images: ChatImageSource?, speech: SpeechState?, speak: ((ChatItem) -> Unit)?, openingElapsed: State<Float>?,
    readOnly: Boolean, showReadAloud: Boolean, preview: ChatPreviewState?, workingPaint: ChatWorkingPaint?, glass: Boolean,
) {
    val compact = chatLandscape()
    val cramped = compact && WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val scope = rememberCoroutineScope()
    var openImage by remember(images, state.generation) { mutableStateOf<ChatImage?>(null) }
    val atLatest by remember(scroll) { derivedStateOf { !scroll.canScrollBackward } }
    // Reverse layout anchors a growing last message; stable keys anchor the reader when history moves.
    // Before remeasurement, reclaim index 0 only if the user is already following the live edge.
    if (!readOnly) DisposableEffect(scroll, state.items.lastOrNull()?.id, working, backgroundTask) {
        if (atLatest) scroll.requestScrollToItem(0)
        onDispose { }
    }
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
    // Only the rows present when this opening first has a transcript get the entrance.
    // Index by stable key so an arrival mid-transition never changes any row's delay.
    val entranceRows = remember(openingElapsed) {
        if (openingElapsed == null) emptyMap() else rows.asReversed().mapIndexed { index, row -> row.first().id to index }.toMap()
    }
    val turnEnds = remember(items, working) { chatTurnEnds(items, working) }
    var laidOut by remember { mutableStateOf(false) }
    Box(modifier) {
        LazyColumn(
            state = scroll, reverseLayout = true, verticalArrangement = Arrangement.Top, userScrollEnabled = !readOnly,
            modifier = Modifier.fillMaxSize().then(if (glass) Modifier.transcriptFade() else Modifier).layout { measurable, constraints ->
                val viewport = constraints.maxHeight
                val extended = viewport + underlay.roundToPx()
                val list = measurable.measure(constraints.copy(minHeight = extended, maxHeight = extended))
                layout(list.width, viewport) { list.placeRelative(0, 0) }
            }.onGloballyPositioned { laidOut = true }.testTag("chat-transcript"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = if (compact) 4.dp else 20.dp,
                bottom = if (compact) 4.dp else COMPOSER_CLEARANCE + underlay),
        ) {
            if (!cramped && (working || backgroundTask != null || footerDone != null)) item(key = 0) {
                val footer = Modifier.padding(
                    top = if (!compact && !working && backgroundTask != null) 36.dp else 16.dp,
                    bottom = if (compact || backgroundTask == null) 0.dp else if (working) 16.dp else 31.dp,
                ).then(if (laidOut && !readOnly) Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()) else Modifier)
                    .chatRowEntrance(openingElapsed, 0)
                when {
                    working -> ChatWorking(spin, footer, backgroundTask, onTerminal,
                        animated = !readOnly, preview = preview, workingPaint = workingPaint)
                    backgroundTask != null -> BackgroundTaskLabel(backgroundTask, onTerminal, footer, readOnly)
                    footerDone != null -> ChatDone(footerDone, footer)
                }
            }
            items(rows.size, key = { rows[rows.lastIndex - it].first().id }) { index ->
                val position = rows.lastIndex - index
                val row = rows[position]
                val previous = rows.getOrNull(position - 1)?.last()
                val first = row.first()
                val modifier = Modifier.padding(top = if (previous == null) 0.dp else entryGap(previous, first))
                    .then(if (laidOut && !readOnly) Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()) else Modifier)
                    .chatRowEntrance(openingElapsed, entranceRows[first.id])
                val answers = questions[first.id]
                when {
                    answers != null -> ChatQuestionsCard(answers, modifier)
                    first.role == "tool" && first.tool != null -> ChatToolRow(row.mapNotNull { it.tool }, modifier, readOnly)
                    else -> ChatEntry(first, !cramped && first.id in turnEnds, modifier, images,
                        speech?.takeIf { it.answer.id == first.id }, speak, readOnly, showReadAloud, glass) { openImage = it }
                }
            }
        }
        if (!atLatest) Box(
            Modifier.align(if (cramped) Alignment.BottomEnd else Alignment.BottomCenter)
                .padding(end = if (cramped) 16.dp else 0.dp, bottom = if (cramped) 2.dp else 12.dp)
                .minimumInteractiveComponentSize().size(if (cramped) 30.dp else 40.dp)
                .background(Rex.surfaceHigh, CircleShape).border(1.dp, Rex.divider, CircleShape)
                .then(if (readOnly) Modifier else Modifier.roundClickable("Jump to latest") { scope.launch { scroll.scrollToItem(0) } }),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.ArrowDownward, "Jump to latest", tint = ChatLook.text, modifier = Modifier.size(20.dp)) }
        openImage?.let { image -> ChatImageViewer(images, image) { openImage = null } }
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
    previous.role == "user" && item.role == "assistant" -> 11.dp
    previous.role == "user" && item.role == "tool" -> 14.dp
    previous.role == "assistant" && item.role == "user" -> 11.5.dp
    else -> 16.dp
}

@Composable
private fun ChatEntry(
    item: ChatItem, turnEnd: Boolean, modifier: Modifier, images: ChatImageSource?,
    speech: SpeechState?, speak: ((ChatItem) -> Unit)?, readOnly: Boolean, showReadAloud: Boolean, glass: Boolean, onImage: (ChatImage) -> Unit,
) {
    when (item.role) {
        "user" -> Column(
            modifier.fillMaxWidth().layout { measurable, constraints ->
                val width = constraints.maxWidth
                val content = measurable.measure(constraints.copy(minWidth = 0, maxWidth = (width * 0.75f).roundToInt()))
                layout(width, content.height) { content.placeRelative(width - content.width, 0) }
            },
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.End,
        ) {
            if (item.images.isNotEmpty()) ChatImageAttachments(item.images, images, if (readOnly) null else onImage)
            val text = userText(item)
            if (text.isNotBlank() || item.images.isEmpty()) {
                val bubble = Modifier.testTag("chat-user-bubble").clip(RoundedCornerShape(18.dp))
                    .background(Rex.surfaceHigh.copy(alpha = if (glass) ChatLook.glassBubbleAlpha else 1f))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                // Prompts preserve what the user typed, including Markdown markers and line breaks.
                val content: @Composable () -> Unit = { Text(text, style = ChatLook.body) }
                if (readOnly) Box(bubble) { content() } else SelectionContainer(bubble, content)
            }
        }
        "assistant" -> Column(modifier.fillMaxWidth()) {
            ChatMarkdown(item.text, Modifier.fillMaxWidth(), readOnly = readOnly, glass = glass)
            if (turnEnd) ChatActions(item.text, speech, speak?.let { { it(item) } }, readOnly, showReadAloud)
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
private fun ChatActions(text: String, speech: SpeechState?, speak: (() -> Unit)?, readOnly: Boolean, showReadAloud: Boolean) {
    val context = LocalContext.current
    Row(Modifier.padding(top = 1.dp).offset(x = (-7.2).dp).testTag("chat-turn-actions"),
        verticalAlignment = Alignment.CenterVertically) {
        ChatAction(Icons.Outlined.ContentCopy, "Copy", if (readOnly) null else { { copyText(context, text) } })
        if (showReadAloud) {
            if (speech?.active == true) ChatAction(Icons.Outlined.Stop, "Stop read aloud", speak)
            else ChatAction(OutlinedPlay, "Read aloud", speak)
        }
        if (speech?.active == false) Text(speech.label, color = ChatLook.error, fontSize = 12.sp)
    }
}

@Composable
private fun ChatAction(icon: ImageVector, label: String, onClick: (() -> Unit)?) {
    Box(Modifier.size(48.dp).then(if (onClick == null) Modifier else Modifier.roundClickable(label, onClick = onClick)), contentAlignment = Alignment.Center) {
        Icon(icon, if (onClick == null) null else label, tint = ChatLook.icon, modifier = Modifier.size(16.dp))
    }
}

/** A tool or a contiguous run of tools; tapping it opens the existing detail sheet. */
@Composable
private fun ChatToolRow(tools: List<ChatTool>, modifier: Modifier, readOnly: Boolean = false) {
    val open = if (readOnly) null else rememberSaveable { mutableStateOf(false) }
    val single = tools.singleOrNull()
    val subject = remember(single) { single?.let(::toolSubject).orEmpty().ifEmpty { single?.description.orEmpty() } }
    val label = single?.name ?: remember(tools) { toolRowLabel(tools) }.orEmpty()
    val status = when {
        tools.any { it.status == "running" } -> "running"
        tools.any { it.status == "error" } -> "error"
        tools.any { it.status == "denied" } -> "denied"
        else -> "completed"
    }
    val icon = when (status) {
        "running" -> Icons.Outlined.Schedule
        "error", "denied" -> Icons.Outlined.Close
        else -> Icons.Outlined.Check
    }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clip(shape).background(Rex.surface)
            .then(if (open == null) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Show tool activity") {
                open.value = true
            }).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, toolStatusLabel(status), tint = toolStatusColor(status), modifier = Modifier.size(16.dp))
        val titleSpace = if (subject.isEmpty()) Modifier.weight(1f) else Modifier.widthIn(max = 112.dp)
        Text(label, titleSpace, style = ChatLook.toolLine, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subject.isNotEmpty()) Text(subject, Modifier.weight(1f), color = Rex.textDim,
            fontFamily = Rex.mono, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (open?.value == true) ChatToolSheet(tools) { open.value = false }
}

/**
 * The row's text when it isn't one finished tool's name and subject. Grouped counts
 * use a stable kind order, regardless of the order the calls were logged.
 */
internal fun toolRowLabel(tools: List<ChatTool>): String? {
    if (tools.isEmpty()) return null
    val description = tools.singleOrNull()?.description?.takeIf { it.isNotBlank() }
    if (tools.any { it.status == "running" }) return description ?: "Running"
    val failure = when {
        tools.any { it.status == "error" } -> "failed"
        tools.any { it.status == "denied" } -> "denied"
        else -> null
    }
    val single = tools.singleOrNull()
    if (single != null) return failure?.let {
        buildString {
            append(description ?: single.name)
            append(" · ").append(it)
            if (description == null) {
                val subject = toolSubject(single)
                if (subject.isNotEmpty()) append(": ").append(subject)
            }
        }
    } ?: description?.let { if (toolKind(single.name) == ToolKind.COMMAND) "Ran $it" else it }
    val counts = IntArray(ToolKind.entries.size)
    for (tool in tools) counts[toolKind(tool.name).ordinal]++
    return buildString {
        if (failure != null) append(failure.replaceFirstChar { it.uppercaseChar() }).append(" · ")
        var first = true
        for (kind in ToolKind.entries) {
            val count = counts[kind.ordinal]
            if (count == 0) continue
            val phrase = kind.phrase(count)
            if (first) append(phrase.replaceFirstChar { it.uppercaseChar() })
            else append(", ").append(phrase)
            first = false
        }
    }
}

internal enum class ToolKind(private val verb: String, private val noun: String, private val plural: String = noun + "s") {
    READ("read", "file"),
    SEARCH("searched", "pattern"),
    EDIT("edited", "file"),
    COMMAND("ran", "command"),
    WEB_SEARCH("ran", "web search", "web searches"),
    FETCH("fetched", "page"),
    AGENT("ran", "agent"),
    OTHER("used", "tool");

    fun phrase(n: Int) = "$verb $n ${if (n == 1) noun else plural}"
}

internal fun toolKind(name: String): ToolKind = when (name.lowercase()) {
    "bash", "powershell", "shell", "exec_command", "local_shell", "bashoutput" -> ToolKind.COMMAND
    "read", "view", "notebookread" -> ToolKind.READ
    "edit", "multiedit", "write", "notebookedit", "apply_patch" -> ToolKind.EDIT
    "grep", "glob", "find", "ls", "search" -> ToolKind.SEARCH
    "websearch", "web_search" -> ToolKind.WEB_SEARCH
    "webfetch", "web_fetch" -> ToolKind.FETCH
    "agent", "task", "spawn_agent" -> ToolKind.AGENT
    else -> ToolKind.OTHER
}

/** A path's file name, or the command or summary itself on one line. */
internal fun toolSubject(tool: ChatTool): String {
    val input = tool.input?.trim().orEmpty()
    if (input.isEmpty()) return ""
    val single = input.lineSequence().first()
    return if (tool.name in setOf("Read", "Edit", "Write", "MultiEdit", "NotebookEdit", "read", "edit", "write") && '/' in single)
        single.substringAfterLast('/') else single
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
    picker: ClaudePickerState? = null,
    pickerEnabled: Boolean = false,
    readOnly: Boolean = false,
    glass: Boolean = false,
    isClaude: Boolean = input?.isClaude == true,
    previewBottomInset: Dp = 0.dp,
    modifier: Modifier = Modifier,
    onReviewTerminal: (() -> Unit)? = null,
) = key(pane) {
    val context = LocalContext.current
    val attachments = if (readOnly) pane.attachments else rememberChatAttachmentDraft(pane)
    val (dictating, dictate) = if (readOnly) false to null else rememberChatDictation(pane, enabled)
    val scope = rememberCoroutineScope()
    val liveInput by rememberUpdatedState(input)
    val liveEnabled by rememberUpdatedState(enabled)
    val editable = enabled && !attachments.uploading && !attachments.picking && !dictating
    val canSubmit = editable && !attachments.submissionUnconfirmed
    val messageLabel = stringResource(R.string.chat_message_input)
    val compact = chatLandscape()
    val navigationInsets = WindowInsets.navigationBars.add(WindowInsets(bottom = if (compact) 0.dp else 16.dp))
    val keyboardInsets = WindowInsets.ime.add(WindowInsets(bottom = if (compact) 0.dp else 8.dp))
    val bottomInsets = navigationInsets.union(keyboardInsets).only(WindowInsetsSides.Bottom)
    // The row transition uses the destination, while the pill follows only the animated inset.
    val keyboardTarget = WindowInsets.imeAnimationTarget.getBottom(LocalDensity.current) > 0
    var fieldFocused by remember(pane) { mutableStateOf(false) }
    // Keep the result launchers registered while controls move or picker work disables the plus.
    val plus = remember(pane, attachments, readOnly) {
        movableContentOf { active: Boolean, clickable: Boolean ->
            val count = attachments.files.size
            val label = if (count == 0) "Add attachments" else "Attachments, $count of $MAX_CHAT_ATTACHMENTS added"
            val button: @Composable () -> Unit = {
                ComposerCircle(Icons.Outlined.Add, label, Color.Transparent, Rex.textDim, clickable,
                    badge = count.takeIf { it > 0 }?.toString(),
                    onClick = if (readOnly) null else ({ attachments.menu = true }))
            }
            if (readOnly) button() else AttachmentMenu(pane, attachments, active, button)
        }
    }
    val fieldSize = 15.sp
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
    fun startSend(command: String? = null) {
        if (input == null || !canSubmit || !liveEnabled || liveInput?.samePane(input) != true) return
        attachments.launchSend(scope) {
            val text = command ?: pane.draft
            val textOnly = command != null || attachments.files.isEmpty()
            attachments.send(pane, check = input::sendProblem, command = command,
                onSubmitted = { if (textOnly) picker?.sent(text) }) { files, message, progress ->
                input.send(files.map { it.upload(context.contentResolver) }, message, progress) {
                    liveEnabled && liveInput?.samePane(input) == true
                }
            }
        }
    }
    val sendCommand: (String) -> Unit = { if (pickerEnabled) startSend(it) }
    ChatFontScope {
        BoxWithConstraints(modifier.fillMaxWidth()
            .then(if (readOnly) Modifier.padding(bottom = previewBottomInset)
                else Modifier.windowInsetsPadding(bottomInsets).onSizeChanged { pane.preview.composerContentHeight = it.height })
            .padding(horizontal = 12.dp)
            .then(if (readOnly) Modifier else Modifier.keepTapsOffTerminal())) {
            val narrow = maxWidth < if (LocalDensity.current.fontScale > 1.4f) 430.dp else 340.dp
            val inlineLandscape = compact && !narrow
            val shortKeyboard = keyboardTarget && (compact || maxHeight < 250.dp)
            val useCommandDialog = compact || shortKeyboard
            val twoRows = !inlineLandscape && (narrow || (picker != null && ((fieldFocused && keyboardTarget) ||
                pane.draft.isNotEmpty() || attachments.files.isNotEmpty() || picker.sheetOpen)))
            val keyboard = LocalSoftwareKeyboardController.current
            if (!readOnly) LaunchedEffect(picker?.sheetOpen) {
                if (picker?.sheetOpen == true && (compact || narrow)) keyboard?.hide()
            }
            var showCommands by remember(enabled) { mutableStateOf(false) }
            val commands = if (isClaude && attachments.files.isEmpty()) slashSuggestions(pane.draft) else null
            val pickCommand: (Suggestion) -> Unit = { s ->
                pane.draft = s.text
                pane.error = null
                showCommands = false
            }
            val modelWidth = (maxWidth * 0.22f).coerceIn(64.dp, 148.dp)
            val iconStatus = maxWidth < 520.dp
            Column(Modifier.fillMaxWidth()) {
                if (!readOnly && !inlineLandscape && !shortKeyboard) ChatSendFeedback(pane, enabled, onReviewTerminal)
                if (commands != null && !useCommandDialog) ChatSlashMenu(commands, compact = false, editable, readOnly,
                    maxMenuHeight = if (keyboardTarget) 132.dp else 300.dp, onPick = pickCommand)
                if (!shortKeyboard && !compact) AttachmentChips(attachments, enabled, readOnly = readOnly)
                val field: @Composable (Modifier) -> Unit = { modifier ->
                    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
                        val suggested = suggestion?.takeIf { pane.draft.isEmpty() && attachments.files.isEmpty() }
                        if (commands != null && useCommandDialog) {
                            ComposerCircle(Icons.Outlined.Code, "Show Claude slash commands", Color.Transparent, Rex.textDim,
                                editable, onClick = if (readOnly) null else ({ keyboard?.hide(); showCommands = true }))
                        } else if (suggested != null) {
                            Box(Modifier.size(48.dp)
                                .then(if (readOnly) Modifier else Modifier.roundClickable("Use suggestion: $suggested", editable) {
                                    pane.draft = suggested; pane.error = null
                                }), contentAlignment = Alignment.Center) {
                                Box(Modifier.size(28.dp).background(Rex.working.copy(alpha = 0.16f), CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                        if (readOnly) null else "Use suggestion: $suggested", tint = Rex.working,
                                        modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                        val fieldModifier = Modifier.weight(1f).padding(horizontal = if (inlineLandscape) 6.dp else 12.dp)
                        val hint = suggested ?: if (working) "Queue a message" else "Reply"
                        if (readOnly) Text(
                            pane.draft.ifEmpty { hint },
                            modifier = fieldModifier,
                            style = ChatLook.body.copy(fontSize = fieldSize, lineHeight = fieldLine,
                                color = if (pane.draft.isEmpty()) ChatLook.composerHint else ChatLook.text),
                            maxLines = if (compact || pane.draft.isEmpty()) 1 else 5, overflow = TextOverflow.Ellipsis,
                        ) else BasicTextField(
                            value = pane.draft,
                            onValueChange = { if (!attachments.uploading) { pane.draft = it; pane.error = null } },
                            enabled = enabled, readOnly = attachments.uploading,
                            maxLines = if (compact) 1 else if (keyboardTarget) 3 else 5,
                            textStyle = ChatLook.body.copy(fontSize = fieldSize, lineHeight = fieldLine),
                            cursorBrush = SolidColor(ChatLook.text),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                            modifier = fieldModifier.onFocusChanged { fieldFocused = it.isFocused }
                                .semantics { contentDescription = messageLabel },
                            decorationBox = { field ->
                                Box {
                                    if (pane.draft.isEmpty()) Text(hint,
                                        style = ChatLook.body.copy(fontSize = fieldSize,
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
                        .padding(horizontal = if (compact) 2.dp else 4.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    val modelPill: @Composable (Modifier) -> Unit = { space ->
                        if (picker != null) Box(space.padding(start = 8.dp, end = 8.dp)) {
                            ModelPicker(picker, canSubmit && pickerEnabled, sendCommand, compact, readOnly)
                        }
                    }
                    val actions: @Composable () -> Unit = {
                        if (!readOnly && !inlineLandscape && shortKeyboard) ChatSendFeedback(pane, enabled, onReviewTerminal,
                            compactStatus = Modifier, concise = true)
                        ComposerCircle(Icons.Outlined.Mic, "Dictate message", Color.Transparent, Rex.textDim, editable,
                            onClick = if (readOnly) null else (dictate ?: {}))
                        if (working && pane.draft.isBlank() && attachments.files.isEmpty()) {
                            ComposerCircle(OutlinedStop, "Stop", Rex.surface, Rex.text,
                                editable && stopEnabled, dimWhenDisabled = true, onClick = onStop.takeUnless { readOnly })
                        } else {
                            val canSend = canSubmit && (pane.draft.isNotBlank() || attachments.files.isNotEmpty())
                            val fill by animateColorAsState(if (canSend) Rex.accent else Rex.surface, tween(120), label = "Send fill")
                            val tint by animateColorAsState(if (canSend) Rex.onAccent else Rex.textFaint, tween(120), label = "Send arrow")
                            ComposerCircle(Icons.Outlined.ArrowUpward, "Send chat message",
                                fill, tint, canSend, onClick = if (readOnly) null else ({ startSend() }))
                        }
                    }
                    if (inlineLandscape) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            plus(enabled, editable)
                            modelPill(Modifier.widthIn(max = modelWidth))
                            field(Modifier.weight(1f))
                            if (!readOnly) ChatSendFeedback(pane, enabled, onReviewTerminal,
                                compactStatus = if (iconStatus) Modifier else Modifier.widthIn(max = 168.dp), concise = iconStatus)
                            actions()
                        }
                    } else {
                        FoldingComposerRows(twoRows, narrow || (picker != null && pane.draft.isNotEmpty()),
                            field, { plus(enabled, editable) }, modelPill, actions)
                    }
                }
            }
            if (showCommands && commands != null && editable && !readOnly) AlertDialog(
                onDismissRequest = { showCommands = false },
                title = { Text("Claude slash commands") },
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
    val radius = 22.dp
    val shape = RoundedCornerShape(radius)
    val surface = Rex.surfaceHigh.copy(alpha = if (glass) ChatLook.glassComposerAlpha else 0.92f)
    val dark = Rex.palette.dark
    val highlight = if (dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.06f)
    val shadowColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.18f)
    // Before Android 9, hardware acceleration only supported Paint shadows on text.
    val hardwareShapeShadow = Build.VERSION.SDK_INT >= 28
    return (if (hardwareShapeShadow) this else shadow(6.dp, shape, clip = false))
        .drawWithCache {
            val edge = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
            val shadow = if (hardwareShapeShadow) Paint(Paint.ANTI_ALIAS_FLAG).apply {
                setShadowLayer(12.dp.toPx(), 0f, 6.dp.toPx(), shadowColor.toArgb())
            } else null
            val nativeEdge = if (shadow == null) null else edge.asAndroidPath()
            val stroke = Stroke(2.dp.toPx())
            onDrawWithContent {
                // An elevation shadow can show its interior cutout through a translucent fill.
                if (shadow != null && nativeEdge != null) clipPath(edge, ClipOp.Difference) {
                    drawIntoCanvas { it.nativeCanvas.drawPath(nativeEdge, shadow) }
                }
                drawPath(edge, surface)
                drawContent()
                clipPath(edge) {
                    clipRect(bottom = radius.toPx()) { drawPath(edge, highlight, style = stroke) }
                }
            }
        }.clip(shape).border(1.dp, Rex.divider, shape)
}

// Keep the field and controls mounted while their rows move.
@Composable
private fun FoldingComposerRows(
    twoRows: Boolean,
    wideDraft: Boolean,
    field: @Composable (Modifier) -> Unit,
    plus: @Composable () -> Unit,
    model: @Composable (Modifier) -> Unit,
    actions: @Composable () -> Unit,
) {
    val transition = updateTransition(twoRows, label = "Composer rows")
    val expansion by transition.animateFloat(transitionSpec = { tween(180) }, label = "Composer fold") {
        if (it) 1f else 0f
    }
    Layout(modifier = Modifier.fillMaxWidth(), content = {
        Box { field(Modifier.fillMaxWidth()) }
        Box { plus() }
        Box(Modifier.graphicsLayer { alpha = expansion }) {
            if (transition.currentState || twoRows) model(Modifier.fillMaxWidth())
        }
        Row(verticalAlignment = Alignment.CenterVertically) { actions() }
    }) { (fieldSlot, plusSlot, modelSlot, actionsSlot), constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val add = plusSlot.measure(loose)
        val buttons = actionsSlot.measure(loose.copy(maxWidth = width - add.width))
        val inlineWidth = width - add.width - buttons.width
        val chip = modelSlot.measure(loose.copy(maxWidth = inlineWidth))
        val fraction = expansion
        fun between(start: Int, end: Int) = (start + (end - start) * fraction).roundToInt()
        // Keep hints and suggestions at their inline width, including their ellipsis. A draft
        // with a picker already calls for two rows and can wrap at the full editing width.
        val fieldWidth = if (wideDraft) width else inlineWidth
        val input = fieldSlot.measure(loose.copy(minWidth = fieldWidth, maxWidth = fieldWidth))
        val foldedHeight = maxOf(input.height, add.height, buttons.height)
        val fieldRowHeight = maxOf(input.height, 26.dp.roundToPx())
        val controlsTop = fieldRowHeight + 8.dp.roundToPx()
        val controlsHeight = maxOf(add.height, chip.height, buttons.height)
        val height = constraints.constrainHeight(between(foldedHeight, controlsTop + controlsHeight))

        // Report the interpolated height to the curtain and preview, not just the target height.
        layout(width, height) {
            fun controlY(h: Int) = between((foldedHeight - h) / 2, controlsTop + (controlsHeight - h) / 2)
            chip.placeRelative(add.width, controlY(chip.height))
            val fieldX = between(add.width, 0)
            val fieldY = between((foldedHeight - input.height) / 2, (fieldRowHeight - input.height) / 2)
            val viewportWidth = between(inlineWidth, width)
            if (viewportWidth < fieldWidth) {
                // Reveal the wide draft as the controls clear it without remeasuring the text.
                input.placeRelativeWithLayer(fieldX, fieldY) {
                    shape = GenericShape { size, direction ->
                        val left = if (direction == LayoutDirection.Ltr) 0f else size.width - viewportWidth
                        addRect(Rect(left, 0f, left + viewportWidth, size.height))
                    }
                    clip = true
                }
            } else {
                input.placeRelative(fieldX, fieldY)
            }
            add.placeRelative(0, controlY(add.height))
            buttons.placeRelative(width - buttons.width, controlY(buttons.height))
        }
    }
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
        Modifier.fillMaxWidth().padding(bottom = 8.dp).heightIn(max = maxMenuHeight)
            .clip(shape).background(Rex.surface).border(1.dp, Rex.divider, shape)
            .verticalScroll(rememberScrollState(), enabled = !readOnly).padding(vertical = 8.dp),
    ) {
        commands.forEach { s ->
            Column(
                Modifier.fillMaxWidth().then(if (readOnly) Modifier else Modifier.clickable(enabled = enabled,
                    onClickLabel = "Use ${s.label}") { onPick(s) }).heightIn(min = 48.dp)
                    .padding(horizontal = 20.dp, vertical = if (compact) 6.dp else 10.dp),
            ) {
                Text(s.label, color = ChatLook.chipText, fontFamily = RexFonts.monoFamily(), fontSize = if (compact) 14.sp else 16.sp,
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
private fun ComposerCircle(
    icon: ImageVector, label: String, fill: Color, tint: Color, enabled: Boolean,
    dimWhenDisabled: Boolean = false, badge: String? = null, onClick: (() -> Unit)?,
) {
    val circleAlpha = if (dimWhenDisabled && !enabled) 0.4f else 1f
    Box(Modifier.size(48.dp).then(if (onClick == null) Modifier else Modifier.roundClickable(label, enabled, onClick)),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(40.dp).alpha(circleAlpha).background(fill, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, if (onClick == null) null else label, tint = tint, modifier = Modifier.size(20.dp))
            if (badge != null) Text(badge, Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-2).dp)
                .background(Rex.accent, CircleShape).padding(horizontal = 4.dp),
                color = Rex.onAccent, fontSize = 10.sp, maxLines = 1)
        }
    }
}

/** Remembers that the feed found no supported agent for this host's feed and program, so the palette says so. */
internal fun noteChatSupport(pane: PaneChatState?, status: ChatFeedStatus?, host: HostConfig, program: String) {
    if (pane == null) return
    when (status) {
        is ChatFeedStatus.Unsupported -> pane.unsupportedFor = host.chatFeedUrl to program
        ChatFeedStatus.Live, is ChatFeedStatus.WaitingForCodex -> pane.unsupportedFor = null
        else -> Unit
    }
}

internal fun canOfferChat(program: String, isClaude: Boolean): Boolean =
    isClaude || program.isEmpty() || when (agentProgramOf(program)) {
        AgentProgram.CODEX, AgentProgram.PI -> true
        else -> false
    }

/** Why the palette's Chat view can't help in this pane, or null when it can. */
internal fun chatUnavailable(pane: PaneChatState, host: HostConfig, program: String, isClaude: Boolean): String? = when {
    host.chatFeedUrl.isNullOrBlank() -> "Chat is not configured for this host"
    pane.unsupportedFor == (host.chatFeedUrl to program) -> "No supported agent in this pane"
    // The feed is authoritative; a shell or a wrapper can still host a supported agent.
    !canOfferChat(program, isClaude) -> "No supported agent detected"
    else -> null
}

internal fun shouldObserveChatFeed(
    active: Boolean, pane: PaneChatState?, host: HostConfig, program: String, isClaude: Boolean,
): Boolean {
    if (!active || pane == null) return false
    if (pane.shown) return true
    // An unknown program is allowed for manual chat, but don't pre-open before pane metadata arrives.
    return (program.isNotEmpty() || isClaude) && chatUnavailable(pane, host, program, isClaude) == null
}

private fun RemoteTerminal.chatInputReady() =
    streamState.value == StreamState.LIVE && !syncing.value && !catchingUp.value && !session.isUpdateHeld

internal fun chatPaneAgent(program: String?): String = when (val agent = agentProgramOf(program)) {
    AgentProgram.PI, AgentProgram.CODEX -> agent.usageId
    else -> AgentProgram.CLAUDE.usageId
}

internal class ChatPaneInput(
    private val terminal: RemoteTerminal?,
    private val conn: HostConnection,
    private val pane: PaneChatState?,
    private val acceptsInput: Boolean,
    private val paneSwitch: PaneSwitchState,
    private val agent: String?,
    private val controls: TerminalControls,
) {
    fun samePane(other: ChatPaneInput): Boolean = terminal === other.terminal && pane === other.pane &&
        conn === other.conn && agent == other.agent && acceptsInput

    fun sendProblem(): String? = currentInput().problem

    /** Whether the pane runs Claude Code, whose commands the composer suggests after "/". */
    val isClaude: Boolean get() = terminal?.let { paneAgent(it.blockId) == "claude" } == true

    private data class ReadInput(val text: String? = null, val problem: String? = null)

    private fun paneAgent(blockId: String): String =
        chatPaneAgent(agent ?: conn.state.value.blocks[blockId]?.process?.substringAfterLast('/'))

    private fun currentInput(allowPasted: Boolean = false, needsBracketedPaste: Boolean = false): ReadInput {
        val remote = terminal ?: return ReadInput(problem = "The pane isn’t ready.")
        val now = conn.state.value
        if (pane?.shown != true || !acceptsInput || paneSwitch.inputBlocked ||
            now.status != ConnStatus.ONLINE || !remote.chatInputReady()
        ) return ReadInput(problem = "The pane isn’t ready.")
        val blocked = now.blocks[remote.blockId]?.status?.state == "blocked"
        val known = remote.screenInfo.value
        chatSendProblem(blocked, known, "")?.let { return ReadInput(problem = it) }
        val emulator = remote.session.emulator ?: return ReadInput(problem = "The pane isn’t ready.")
        if (needsBracketedPaste && !emulator.isBracketedPasteMode) {
            return ReadInput(problem = "The agent isn’t ready for a multiline paste.")
        }
        val screen = ScreenReader.read(emulator)
        val text = when (paneAgent(remote.blockId)) {
            "codex" -> ScreenReader.codexChatInput(emulator, allowMultiline = allowPasted)
            "pi" -> attachmentPiInput(emulator)
            else -> screen.claudeInput
        }
        return ReadInput(text, chatSendProblem(false, screen, if (allowPasted) "" else text))
    }

    suspend fun send(
        files: List<TerminalUploadFile>, text: String, onProgress: (ChatSendProgress) -> Unit, stillActive: () -> Boolean,
    ) {
        val remote = terminal ?: throw IOException("The pane isn’t ready.")
        val targetAgent = paneAgent(remote.blockId)
        val sender = currentCoroutineContext()
        fun checked(allowPasted: Boolean, needsBracketedPaste: Boolean = false): String? {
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
        working && pane?.stopGuardActive == false && canStop(screen)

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
        if (!canInterruptCurrentFrame(remote)) return
        controls.interrupt()
        chat.markStopSent(SystemClock.uptimeMillis())
    }

    private fun canInterruptCurrentFrame(remote: RemoteTerminal): Boolean {
        val emulator = remote.session.emulator ?: return false
        val screen = ScreenReader.read(emulator)
        val state = conn.state.value.blocks[remote.blockId]?.status?.state
        return screen.prompt == null && screen.survey == null && agentWorking(true, state, screen.interruptible)
    }
}

private val OutlinedStop: ImageVector by lazy {
    ImageVector.Builder("OutlinedStop", 24.dp, 24.dp, 24f, 24f).apply {
        addPath(
            pathData = androidx.compose.ui.graphics.vector.PathParser().parsePathString(
                "M8.5 7h7a1.5 1.5 0 0 1 1.5 1.5v7a1.5 1.5 0 0 1 -1.5 1.5h-7A1.5 1.5 0 0 1 7 15.5v-7A1.5 1.5 0 0 1 8.5 7z").toNodes(),
            stroke = SolidColor(Color.White), strokeLineWidth = 1.2f,
        )
    }.build()
}

/** The Claude app's read-aloud icon: an outlined, rounded triangle rather than Material's filled one. */
private val OutlinedPlay: ImageVector by lazy {
    ImageVector.Builder("OutlinedPlay", 24.dp, 24.dp, 24f, 24f).apply {
        addPath(
            pathData = androidx.compose.ui.graphics.vector.PathParser().parsePathString(
                "M7.5 5.2v13.6c0 .8.9 1.3 1.6.9l10.4-6.8c.6-.4.6-1.3 0-1.7L9.1 4.3c-.7-.4-1.6.1-1.6.9z").toNodes(),
            fill = null, stroke = SolidColor(Color.White), strokeLineWidth = 1.8f,
            strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round,
        )
    }.build()
}

/** A circular touch target with a round ripple, without a clipping layer (which would also clip touches). */
internal fun Modifier.roundClickable(label: String, enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    clickable(
        interactionSource = remember { MutableInteractionSource() }, indication = ripple(bounded = false),
        enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick,
    )
}
