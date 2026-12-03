package com.jeffarese.rexmobile.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.unit.IntSize

/**
 * One set of timings for the whole app, so no screen or state changes in a single frame.
 * A content swap in place fades, a height change follows it, and a push or pop slides.
 */
internal object Motion {
    /** Content replaced in place: a state, a body, a label. */
    const val FADE_MS = 160
    /** A visible size or position change that follows a content swap. */
    const val SIZE_MS = 200
    /** A small overlay or a panel coming in; it leaves in [FADE_MS]. */
    const val ENTER_MS = 200
    /** Moving between panes or tabs in a known order. */
    const val SLIDE_MS = 240
    /** Push and pop between screens. */
    const val PUSH_MS = 260
    const val POP_MS = 240
    /** A card zooming to or from the screen it stands for. */
    const val ZOOM_MS = 280

    const val CHAT_OPEN_MS = 520
    const val CHAT_CLOSE_MS = 360
    const val CHAT_REVEAL_MS = 160
    const val CHAT_ROW_MS = 160
    const val CHAT_STAGGER_MS = 40
    const val CHAT_STAGGER_ROWS = 6
    const val CHAT_ICON_MS = 200

    private val emphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    private val emphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    fun chatMorph(open: Boolean) = if (open) tween<Float>(CHAT_OPEN_MS, easing = emphasizedDecelerate)
        else tween(CHAT_CLOSE_MS, easing = emphasizedAccelerate)

    fun chatClock() = tween<Float>(CHAT_OPEN_MS, easing = LinearEasing)

    fun <T> chatReveal() = tween<T>(CHAT_ROW_MS, delayMillis = CHAT_REVEAL_MS, easing = emphasizedDecelerate)

    fun chatRowProgress(elapsed: Float, index: Int): Float {
        val delay = CHAT_REVEAL_MS + CHAT_STAGGER_MS * index.coerceAtMost(CHAT_STAGGER_ROWS - 1)
        return emphasizedDecelerate.transform(((elapsed - delay) / CHAT_ROW_MS).coerceIn(0f, 1f))
    }

    fun <T> fade(): FiniteAnimationSpec<T> = tween(FADE_MS, easing = FastOutSlowInEasing)
    fun <T> size(): FiniteAnimationSpec<T> = tween(SIZE_MS, easing = FastOutSlowInEasing)

    /** For `AnimatedContent`: cross-fade the bodies and let the height follow. */
    fun crossFade(): ContentTransform =
        ContentTransform(fadeIn(fade()), fadeOut(fade()), sizeTransform = SizeTransform(clip = false) { _, _ -> size<IntSize>() })
}
