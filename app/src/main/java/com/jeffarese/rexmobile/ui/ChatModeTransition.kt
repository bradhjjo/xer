package com.jeffarese.rexmobile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal class ChatModeBounds {
    var curtainVisible by mutableStateOf(false)
    private var terminalButton by mutableStateOf<Rect?>(null)
    private var chatButton by mutableStateOf<Rect?>(null)

    // Land on the terminal button that is revealed on close, even if the headers differ in size.
    val anchor get() = terminalButton ?: chatButton

    fun record(chat: Boolean, bounds: Rect) {
        if (chat) chatButton = bounds else terminalButton = bounds
    }
}

@Composable
internal fun chatModeIconProgress(chat: Boolean): State<Float> = animateFloatAsState(
    if (chat) 1f else 0f, tween(Motion.CHAT_ICON_MS), label = "Chat mode icon",
)

@Composable
internal fun ChatModeButton(
    command: PaletteCommand,
    chat: Boolean,
    bounds: ChatModeBounds?,
    progress: State<Float>,
    buttonSize: Dp,
    circleSize: Dp,
    background: Color,
    tint: Color,
    workingColor: Color?,
) {
    val enabled = command.subtitle == null
    val orbit = if (enabled) workingOrbit(workingColor, circleSize) else Modifier
    IconButton(
        onClick = command.run,
        enabled = enabled,
        modifier = Modifier.size(buttonSize).semantics {
            contentDescription = command.title
            if (enabled && workingColor != null) stateDescription = "Working"
        },
    ) {
        Box(
            Modifier.size(circleSize).background(background, CircleShape).then(orbit).onGloballyPositioned {
                bounds?.record(chat, Rect(it.localToRoot(Offset.Zero), Size(it.size.width.toFloat(), it.size.height.toFloat())))
            },
            contentAlignment = Alignment.Center,
        ) {
            val color = if (enabled) tint else tint.copy(alpha = 0.38f)
            Icon(Icons.Outlined.ChatBubbleOutline, null, tint = color, modifier = Modifier.size(22.dp).graphicsLayer {
                alpha = 1f - progress.value
                rotationZ = -45f * progress.value
            })
            Icon(Icons.Outlined.Terminal, null, tint = color, modifier = Modifier.size(22.dp).graphicsLayer {
                alpha = progress.value
                rotationZ = 45f * (1f - progress.value)
            })
        }
    }
}

@Composable
private fun workingOrbit(workingColor: Color?, circleSize: Dp): Modifier {
    val working = workingColor != null
    var lastColor by remember { mutableStateOf<Color?>(null) }
    if (workingColor != null) SideEffect { lastColor = workingColor }
    val color = workingColor ?: lastColor ?: return Modifier
    val opacity = remember { Animatable(0f) }
    var turn by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(working) { opacity.animateTo(if (working) 1f else 0f, tween(400)) }
    LaunchedEffect(working) {
        if (!working) return@LaunchedEffect // Freeze the dots during the fade-out.
        val motionScale = coroutineContext[MotionDurationScale]
        var previousFrame = 0L
        while (true) {
            val scale = motionScale?.scaleFactor ?: 1f
            if (scale == 0f) {
                turn = 0f
                snapshotFlow { motionScale?.scaleFactor }.first { it != 0f }
                previousFrame = 0L
            } else {
                withInfiniteAnimationFrameNanos { frame ->
                    if (previousFrame != 0L) {
                        turn = (turn + (frame - previousFrame) / (2_400_000_000f * scale)) % 1f
                    }
                    previousFrame = frame
                }
            }
        }
    }
    return Modifier.drawWithCache {
        val haloRadius = 3.5.dp.toPx()
        // The halo is wider than either dot or half the track stroke.
        val radius = minOf(circleSize.toPx(), size.minDimension) / 2f - haloRadius
        val track = Stroke(1.5.dp.toPx())
        val halo = Brush.radialGradient(
            listOf(color.copy(alpha = 0.65f), color.copy(alpha = 0f)),
            center = Offset.Zero, radius = haloRadius,
        )
        onDrawBehind {
            val alpha = opacity.value
            if (alpha == 0f) return@onDrawBehind
            val angle = 2.0 * PI * turn
            val offset = Offset(cos(angle).toFloat(), sin(angle).toFloat()) * radius
            val lead = center + offset
            drawCircle(color, radius, alpha = 0.22f * alpha, style = track)
            drawCircle(color, 2.dp.toPx(), center - offset, alpha = 0.55f * alpha)
            translate(lead.x, lead.y) {
                drawCircle(halo, haloRadius, Offset.Zero, alpha = alpha)
            }
            drawCircle(color, 2.5.dp.toPx(), lead, alpha = alpha)
        }
    }
}

private val ChatSlide = 18.dp
private val ChatComposerTop = HorizontalAlignmentLine { a, b -> minOf(a, b) }

/** The terminal and its input are measured independently of the curtain laid over them. */
@Composable
internal fun ChatCurtainLayout(
    chatShown: Boolean,
    modifier: Modifier = Modifier.fillMaxSize(),
    terminal: @Composable BoxScope.() -> Unit,
    input: @Composable () -> Unit,
    curtain: @Composable () -> Unit,
    foreground: @Composable BoxScope.() -> Unit = {},
) {
    Layout(modifier = modifier, content = {
        Box(content = terminal)
        Box { input() }
        Box { curtain() }
        Box(content = foreground)
    }) { (terminal, input, curtain, foreground), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val panel = input.measure(Constraints.fixedWidth(width).copy(maxHeight = height))
        val viewportHeight = height - panel.height
        val viewport = terminal.measure(Constraints.fixed(width, viewportHeight))
        val sheet = curtain.measure(Constraints.fixed(width, height))
        // Floating prompts still attach to the bottom of the active transcript or terminal area.
        val composerTop = if (chatShown) sheet[ChatComposerTop] else AlignmentLine.Unspecified
        val controls = foreground.measure(Constraints.fixed(width,
            if (composerTop == AlignmentLine.Unspecified) viewportHeight else composerTop.coerceIn(0, height)))
        layout(width, height) {
            viewport.placeRelative(0, 0)
            panel.placeRelative(0, viewportHeight)
            sheet.placeRelative(0, 0)
            controls.placeRelative(0, 0)
        }
    }
}

/** One draw clip for the transcript and its composer. */
@Composable
internal fun ChatModeLayer(
    shown: Boolean, bounds: ChatModeBounds, fromOverview: Boolean = false,
    modifier: Modifier = Modifier,
    composer: @Composable () -> Unit = {},
    content: @Composable (State<Float>?) -> Unit,
) {
    // An overview zoom already performed the entrance; don't replay the mode morph on hand-off.
    val state = remember { MutableTransitionState(shown && fromOverview) }
    state.targetState = shown
    val transition = rememberTransition(state, label = "Terminal ↔ chat")
    val morph = transition.animateFloat(transitionSpec = { Motion.chatMorph(targetState) }, label = "Chat container") {
        if (it) 1f else 0f
    }
    val reveal = transition.animateFloat(
        transitionSpec = { if (targetState) Motion.chatReveal() else Motion.fade() }, label = "Chat content",
    ) { if (it) 1f else 0f }
    // A shared, scaled clock keeps lazy rows in sync even if they aren't composed on the first frame.
    val elapsed = transition.animateFloat(
        transitionSpec = { if (targetState) Motion.chatClock() else snap() }, label = "Chat stagger clock",
    ) { if (it) Motion.CHAT_OPEN_MS.toFloat() else 0f }
    val visible = transition.currentState || transition.targetState || transition.isRunning
    SideEffect { bounds.curtainVisible = visible }
    DisposableEffect(bounds) {
        onDispose { bounds.curtainVisible = false }
    }
    if (!visible) return

    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier.fillMaxSize().onGloballyPositioned { origin = it.localToRoot(Offset.Zero) }.drawWithContent {
            val fraction = morph.value
            drawRect(Color.Black, alpha = 0.48f * fraction)
            if (fraction == 0f) return@drawWithContent
            val anchor = bounds.anchor
            if (fraction == 1f || anchor == null) {
                drawRect(ChatLook.outside)
                drawContent()
            } else {
                val rect = lerp(anchor.translate(-origin), Rect(Offset.Zero, size), fraction)
                val radius = minOf(anchor.width, anchor.height) / 2f * (1f - fraction)
                val path = Path().apply { addRoundRect(RoundRect(rect, CornerRadius(radius))) }
                clipPath(path) {
                    drawRect(ChatLook.outside)
                    this@drawWithContent.drawContent()
                }
            }
        }.then(if (shown) Modifier else Modifier.clearAndSetSemantics { }),
    ) {
        Column(Modifier.fillMaxSize().padding(top = chatHeaderHeight()).graphicsLayer { alpha = reveal.value }) {
            Box(Modifier.weight(1f).fillMaxSize()) {
                content(elapsed.takeIf { shown && !transition.currentState })
            }
            Box(Modifier.fillMaxWidth().background(Rex.bg).layout { measurable, constraints ->
                val panel = measurable.measure(constraints)
                layout(panel.width, panel.height, mapOf(ChatComposerTop to 0)) { panel.placeRelative(0, 0) }
            }) { composer() }
        }
    }
}

internal fun Modifier.chatRowEntrance(elapsed: State<Float>?, index: Int?): Modifier =
    if (elapsed == null || index == null) this else graphicsLayer {
        val progress = Motion.chatRowProgress(elapsed.value, index)
        alpha = progress
        translationY = ChatSlide.toPx() * (1f - progress)
    }
