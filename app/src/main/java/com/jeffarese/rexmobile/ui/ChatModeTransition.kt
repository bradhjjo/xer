package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal class ChatModeBounds {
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
) {
    val enabled = command.subtitle == null
    IconButton(
        onClick = command.run,
        enabled = enabled,
        modifier = Modifier.size(buttonSize).semantics { contentDescription = command.title },
    ) {
        Box(
            Modifier.size(circleSize).background(background, CircleShape).onGloballyPositioned {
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

private val ChatSlide = 18.dp

/** The terminal is never resized or replaced by the morph; the clip only affects chat drawing. */
@Composable
internal fun ChatModeLayer(shown: Boolean, bounds: ChatModeBounds, content: @Composable (State<Float>?) -> Unit) {
    val transition = updateTransition(shown, label = "Terminal ↔ chat")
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
    if (!transition.currentState && !transition.targetState && !transition.isRunning) return

    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { origin = it.localToRoot(Offset.Zero) }.drawWithContent {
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
        Box(Modifier.fillMaxSize().padding(top = chatHeaderHeight()).graphicsLayer { alpha = reveal.value }) {
            content(elapsed.takeIf { shown && !transition.currentState })
        }
    }
}

internal fun Modifier.chatRowEntrance(elapsed: State<Float>?, index: Int?): Modifier =
    if (elapsed == null || index == null) this else graphicsLayer {
        val progress = Motion.chatRowProgress(elapsed.value, index)
        alpha = progress
        translationY = ChatSlide.toPx() * (1f - progress)
    }

@Composable
internal fun chatInputTransition(): AnimatedContentTransitionScope<Boolean>.() -> ContentTransform {
    val offset = with(LocalDensity.current) { ChatSlide.roundToPx() }
    return {
        val fade = Motion.crossFade()
        if (targetState) ContentTransform(
            fadeIn(Motion.chatReveal()) + slideInVertically(Motion.chatReveal()) { offset },
            fade.initialContentExit,
            sizeTransform = fade.sizeTransform,
        ) else ContentTransform(
            fade.targetContentEnter,
            fadeOut(Motion.fade()) + slideOutVertically(Motion.fade()) { offset },
            sizeTransform = fade.sizeTransform,
        )
    }
}
