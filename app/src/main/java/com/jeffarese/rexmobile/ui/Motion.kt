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
    const val CHAT_CLOSE_MS = 460
    const val CHAT_REVEAL_MS = 160
    const val CHAT_ROW_MS = 160
    const val CHAT_STAGGER_MS = 40
    const val CHAT_STAGGER_ROWS = 6
    const val CHAT_DISMISS_MS = 200
    const val CHAT_ICON_MS = 200

    private val emphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    private val chatFocusEasing = CubicBezierEasing(0.4f, 0f, 0.15f, 1f)

    fun chatFocus(open: Boolean) = tween<Float>(if (open) CHAT_OPEN_MS else CHAT_CLOSE_MS, easing = chatFocusEasing)

    fun chatClock() = tween<Float>(CHAT_OPEN_MS, easing = LinearEasing)

    fun chatReveal(fromHidden: Boolean) =
        tween<Float>(CHAT_ROW_MS, delayMillis = if (fromHidden) CHAT_REVEAL_MS else 0, easing = emphasizedDecelerate)

    fun chatDismiss() = tween<Float>(CHAT_DISMISS_MS, easing = FastOutSlowInEasing)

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
