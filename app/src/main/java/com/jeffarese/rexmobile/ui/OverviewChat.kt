package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.chat.ChatFeedState
import com.jeffarese.rexmobile.chat.ChatFeedStatus
import com.jeffarese.rexmobile.chat.ChatImageSource
import com.jeffarese.rexmobile.tts.SpeechState
import com.jeffarese.rexmobile.model.Target
import kotlin.math.roundToInt

/** Geometry and inputs from the live chat, not the terminal grid hidden behind it. */
internal class ChatPreviewState {
    var body by mutableStateOf<Rect?>(null)
    var cardHeight by mutableStateOf(0)
    var composerHeight by mutableStateOf<Int?>(null)
    var composerContentHeight by mutableStateOf<Int?>(null)
    var approval by mutableStateOf<ChatApprovalPreview?>(null)
    var workingPaint by mutableStateOf<ChatWorkingPaint?>(null)
    var transcript by mutableStateOf<ChatPreviewInputs?>(null)
    var composer by mutableStateOf<ChatComposerPreview?>(null)

    val bounds get() = body?.let { it.copy(bottom = it.bottom + (composerHeight ?: 0)) }
}

internal data class ChatPreviewInputs(
    val working: Boolean,
    val backgroundTask: String? = null,
    val awaitingApproval: Boolean = false,
    val spin: ClaudeSpin? = null,
    val readAloud: Boolean = true,
    val speech: SpeechState? = null,
    val images: ChatImageSource? = null,
)

internal data class ChatWorkingPaint(val verb: String, val dots: State<List<SpinnerDot>>)

internal data class ChatApprovalPreview(val approval: ChatApproval?, val fallback: ChatApproval, val workingDirectory: String? = null)

internal data class ChatComposerPreview(
    val enabled: Boolean,
    val working: Boolean,
    val stopEnabled: Boolean,
    val composerCovered: Boolean,
    val suggestion: String?,
    val picker: ClaudePickerState?,
    val pickerEnabled: Boolean,
    val isClaude: Boolean,
    val tabs: List<ChatDockTab> = emptyList(),
    val selectedTab: Target? = null,
)

internal data class OverviewChat(
    val state: ChatFeedState,
    val inputs: ChatPreviewInputs,
    val bounds: Rect?,
    val firstIndex: Int = 0,
    val firstOffset: Int = 0,
    val cardHeight: Int = 0,
    val composerHeight: Int? = null,
    val composerContentHeight: Int? = null,
    val composer: ChatComposerPreview? = null,
    val approval: ChatApprovalPreview? = null,
    val workingPaint: ChatWorkingPaint? = null,
    val pane: PaneChatState? = null,
)

internal fun PaneChatState.overviewChat(state: ChatFeedState, working: Boolean, fallback: Rect?): OverviewChat =
    OverviewChat(state, preview.transcript ?: ChatPreviewInputs(working, spin = ClaudeSpin(null).takeIf { working && state.agent == "claude" }),
        preview.bounds ?: fallback, scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset,
        preview.cardHeight, preview.composerHeight, preview.composerContentHeight, preview.composer,
        preview.approval, preview.workingPaint, this)

/** Keep the selected chat at the last zoom frame while a different pane connects. */
@Composable
internal fun ChatOverviewCover(chat: OverviewChat?) {
    var previous by remember { mutableStateOf<OverviewChat?>(null) }
    val visibility = remember { MutableTransitionState(chat != null) }
    visibility.targetState = chat != null
    if (chat != null) SideEffect { previous = chat }
    if (chat == null && !visibility.currentState && visibility.isIdle) LaunchedEffect(Unit) { previous = null }
    val preview = chat ?: previous ?: return
    val bounds = preview.bounds ?: return
    var origin by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current
    AnimatedVisibility(visibility, enter = EnterTransition.None, exit = fadeOut(Motion.fade()),
        modifier = Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }.clearAndSetSemantics {}) {
        // AnimatedVisibility measures its content at the full overlay size. Let the
        // preview inside that overlay measure at the same size as the last zoom frame.
        Box {
            OverviewChatCanvas(preview, Modifier.absoluteOffset {
                IntOffset((bounds.left - origin.x).roundToInt(), (bounds.top - origin.y).roundToInt())
            }.size(with(density) { bounds.width.toDp() }, with(density) { bounds.height.toDp() }))
        }
    }
}

/** Both the settled card and every zoom frame measure this same surface at the live pixel size. */
@Composable
internal fun OverviewChatCanvas(chat: OverviewChat, modifier: Modifier = Modifier) {
    Layout(
        modifier = modifier.fillMaxSize().clipToBounds().background(ChatLook.outside).testTag("overview-chat-thumbnail"),
        content = { OverviewChatSurface(chat) },
    ) { measurables, constraints ->
        val frame = IntSize(constraints.maxWidth, constraints.maxHeight)
        val source = chat.bounds?.let { IntSize(it.width.roundToInt().coerceAtLeast(1), it.height.roundToInt().coerceAtLeast(1)) }
            ?: frame
        val child = measurables.single().measure(Constraints.fixed(source.width, source.height))
        val scale = maxOf(frame.width.toFloat() / source.width, frame.height.toFloat() / source.height)
        layout(frame.width, frame.height) {
            // Keep the composer at the bottom throughout the zoom to the 1:1 endpoint.
            child.placeWithLayer(0, 0) {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                translationX = (frame.width - source.width * scale) / 2f
                translationY = frame.height - source.height * scale
            }
        }
    }
}

@Composable
private fun OverviewChatSurface(chat: OverviewChat) {
    // The preview has no gestures and never measures or modifies the live pane's LazyListState.
    val scroll = remember(chat.pane, chat.state.generation, chat.firstIndex, chat.firstOffset) {
        LazyListState(chat.firstIndex, chat.firstOffset)
    }
    val density = LocalDensity.current
    val pane = chat.pane ?: remember { PaneChatState() }
    Column(Modifier.fillMaxSize().background(ChatLook.outside)) {
        ChatCardLayout(Modifier.weight(1f).fillMaxWidth(), readOnly = true, transcript = { cardBelow ->
            ChatView(chat.state, scroll, chat.inputs.working, {}, null, Modifier.fillMaxSize(),
                awaitingApproval = chat.inputs.awaitingApproval,
                composerUnderlay = !cardBelow, backgroundTask = chat.inputs.backgroundTask, images = chat.inputs.images,
                readOnly = true, showReadAloud = chat.inputs.readAloud, previewInputs = chat.inputs, workingPaint = chat.workingPaint)
        }, card = {
            if (chat.cardHeight > 0) Box(Modifier.fillMaxWidth().height(with(density) { chat.cardHeight.toDp() })) {
                chat.approval?.let { ChatApprovalCard(it.approval, it.fallback, {}, onReviewInTerminal = {},
                    onCollapse = {}, readOnly = true, workingDirectory = it.workingDirectory) }
            }
        })
        if (chat.state.status == ChatFeedStatus.NotConfigured || chat.state.status is ChatFeedStatus.Unsupported) {
            Spacer(Modifier.height(with(density) { (chat.composerHeight ?: 0).toDp() }))
        } else {
            val composer = chat.composer
            Box(Modifier.fillMaxWidth().then(chat.composerHeight?.let { with(density) { Modifier.height(it.toDp()) } } ?: Modifier)
                .then(if (composer?.composerCovered == true) Modifier.background(ChatLook.panel) else Modifier)) {
                if (composer?.composerCovered != true) ChatComposer(
                    pane, composer?.enabled ?: true, composer?.working ?: chat.inputs.working,
                    composer?.stopEnabled ?: false, {}, suggestion = composer?.suggestion,
                    picker = composer?.picker, pickerEnabled = composer?.pickerEnabled ?: false,
                    readOnly = true, isClaude = composer?.isClaude ?: (chat.state.agent == "claude"),
                    tabs = composer?.tabs.orEmpty(), selectedTab = composer?.selectedTab,
                    previewBottomInset = with(density) {
                        ((chat.composerHeight ?: 0) - (chat.composerContentHeight ?: chat.composerHeight ?: 0)).coerceAtLeast(0).toDp()
                    },
                    modifier = if (chat.composerHeight == null) Modifier else Modifier.fillMaxSize(),
                )
            }
        }
    }
}
