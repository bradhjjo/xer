package com.jeffarese.rexmobile.ui

import android.os.Build

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal class ChatModeBounds {
    var curtainVisible by mutableStateOf(false)
}

@Composable
internal fun chatModeIconProgress(chat: Boolean): State<Float> = animateFloatAsState(
    if (chat) 1f else 0f, tween(Motion.CHAT_ICON_MS), label = "Chat mode icon",
)

@Composable
internal fun ChatModeButton(
    command: PaletteCommand,
    chat: Boolean,
    workingColor: Color?,
    shape: androidx.compose.ui.graphics.Shape = HeaderControlShape,
    segmented: Boolean = false,
) {
    val progress = chatModeIconProgress(chat)
    val circleSize = 40.dp
    val enabled = command.subtitle == null
    val orbit = if (enabled) workingOrbit(workingColor, circleSize) else Modifier
    Box(
        modifier = Modifier.size(48.dp).roundClickable(command.title, enabled, command.run).semantics {
            contentDescription = command.title
            if (enabled && workingColor != null) stateDescription = "Working"
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.offset(x = if (segmented) 1.dp else 0.dp)
                .size(if (segmented) HeaderCellWidth else circleSize, if (segmented) HeaderCellHeight else circleSize).background(ChatLook.headerCell, shape).then(orbit).testTag("chat-mode-glyph"),
            contentAlignment = Alignment.Center,
        ) {
            val color = if (enabled) ChatLook.text else ChatLook.disabledText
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
    mode: ChatModeMotion? = null,
    blurredChat: Boolean = false,
    terminal: @Composable BoxScope.() -> Unit,
    input: @Composable () -> Unit,
    curtain: @Composable () -> Unit,
    foreground: @Composable BoxScope.() -> Unit = {},
    topBar: @Composable () -> Unit = {},
) {
    Layout(modifier = modifier, content = {
        Box(Modifier.terminalBackdrop(mode?.progress.takeIf { blurredChat }).then(if (mode != null && chatShown) {
            Modifier.focusProperties { canFocus = false }.clearAndSetSemantics { }
        } else Modifier), content = terminal)
        Box(Modifier.terminalControlsFade(mode?.progress)) { input() }
        Box { curtain() }
        Box(content = foreground)
        Box { topBar() }
    }) { (terminal, input, curtain, foreground, topBar), constraints ->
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
        // The composer and terminal input can leave less room than the bar needs.
        val header = topBar.measure(Constraints.fixedWidth(width).copy(maxHeight = height))
        layout(width, height) {
            viewport.placeRelative(0, 0)
            panel.placeRelative(0, viewportHeight)
            sheet.placeRelative(0, 0)
            controls.placeRelative(0, 0)
            header.placeRelative(0, 0)
        }
    }
}

internal class ChatModeMotion(initiallyShown: Boolean) {
    val progress = Animatable(if (initiallyShown) 1f else 0f)
    val reveal = Animatable(if (initiallyShown) 1f else 0f)
    val elapsed = Animatable(if (initiallyShown) Motion.CHAT_OPEN_MS.toFloat() else 0f)
    var mounted by mutableStateOf(initiallyShown)
}

@Composable
internal fun rememberChatModeMotion(shown: Boolean, startSettled: Boolean, bounds: ChatModeBounds? = null): ChatModeMotion {
    val mode = remember(bounds) { ChatModeMotion(shown && startSettled) }
    val visible = shown || mode.mounted
    SideEffect { bounds?.curtainVisible = visible }
    DisposableEffect(bounds) {
        onDispose { bounds?.curtainVisible = false }
    }
    LaunchedEffect(mode, shown) {
        if (shown) mode.mounted = true
        val target = if (shown) 1f else 0f
        launch {
            if (mode.reveal.value != target) {
                mode.reveal.animateTo(target, if (shown) Motion.chatReveal(mode.reveal.value == 0f) else Motion.chatDismiss())
            }
        }
        if (mode.progress.value != target) mode.progress.animateTo(target, Motion.chatFocus(shown))
        if (!shown) {
            mode.mounted = false
            mode.elapsed.snapTo(0f)
        }
    }
    // Keep the row clock running through a reversal so a partially revealed row never jumps.
    LaunchedEffect(mode, visible) {
        if (visible && mode.elapsed.value < Motion.CHAT_OPEN_MS) {
            mode.elapsed.animateTo(Motion.CHAT_OPEN_MS.toFloat(), Motion.chatClock())
        }
    }
    return mode
}

internal fun Modifier.terminalBackdrop(progress: Animatable<Float, *>?): Modifier =
    if (progress == null || Build.VERSION.SDK_INT < 31) this else graphicsLayer {
        val radius = ChatLook.terminalBlurRadius.toPx() * progress.value
        renderEffect = if (radius > 0f) BlurEffect(radius, radius, TileMode.Decal) else null
    }

internal fun Modifier.terminalControlsFade(progress: Animatable<Float, *>?): Modifier =
    if (progress == null) this else graphicsLayer { alpha = 1f - progress.value }

@Composable
internal fun ChatModeLayer(
    shown: Boolean, bounds: ChatModeBounds, fromOverview: Boolean = false,
    modifier: Modifier = Modifier,
    mode: ChatModeMotion = rememberChatModeMotion(shown, fromOverview, bounds),
    blurredChat: Boolean = false,
    composer: @Composable () -> Unit = {},
    content: @Composable (State<Float>?) -> Unit,
) {
    if (!shown && !mode.mounted) return
    val palette = Rex.palette
    val scrim = remember(palette, blurredChat) {
        if (blurredChat) ChatLook.glassScrimAlpha(palette, Build.VERSION.SDK_INT >= 31) else 1f
    }
    val backdrop = if (blurredChat) palette.bg else ChatLook.outside
    Box(
        modifier.fillMaxSize().keepTapsOffTerminal().drawBehind {
            val opacity = mode.progress.value * scrim
            if (opacity > 0f) drawRect(backdrop, alpha = opacity)
        }.then(if (shown) Modifier else Modifier.focusProperties { canFocus = false }.clearAndSetSemantics { }),
    ) {
        Column(Modifier.fillMaxSize().padding(top = terminalBarHeight()).testTag("chat-surface")
            .graphicsLayer {
                alpha = mode.reveal.value
                if (blurredChat && Build.VERSION.SDK_INT >= 31) {
                    val radius = ChatLook.exitBlurRadius.toPx() * (1f - alpha)
                    renderEffect = if (alpha > 0f && radius > 0f) BlurEffect(radius, radius, TileMode.Decal) else null
                }
            }) {
            Box(Modifier.weight(1f).fillMaxSize()) { content(mode.elapsed.asState()) }
            Box(Modifier.fillMaxWidth().then(if (blurredChat) Modifier else Modifier.background(ChatLook.panel))
                .layout { measurable, constraints ->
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
