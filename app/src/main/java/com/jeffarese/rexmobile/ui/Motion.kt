package com.jeffarese.rexmobile.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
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

    fun <T> fade(): FiniteAnimationSpec<T> = tween(FADE_MS, easing = FastOutSlowInEasing)
    fun <T> size(): FiniteAnimationSpec<T> = tween(SIZE_MS, easing = FastOutSlowInEasing)

    /** For `AnimatedContent`: cross-fade the bodies and let the height follow. */
    fun crossFade(): ContentTransform =
        ContentTransform(fadeIn(fade()), fadeOut(fade()), sizeTransform = SizeTransform(clip = false) { _, _ -> size<IntSize>() })
}
