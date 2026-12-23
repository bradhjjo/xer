package com.jeffarese.rexmobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext

internal const val CHAT_REVEAL_NANOS = 850_000_000L

internal fun chatRevealProgress(arrival: Long?, mounted: Long, now: Long, enabled: Boolean): Float {
    if (!enabled || arrival == null || arrival <= mounted) return 1f
    return ((now - arrival).toFloat() / CHAT_REVEAL_NANOS).coerceIn(0f, 1f)
}

@Composable
internal fun Modifier.chatAnswerReveal(arrival: Long?, mounted: Long, readOnly: Boolean): Modifier {
    val context = LocalContext.current
    val enabled = !readOnly && !animationsOff(context)
    var progress by remember(arrival, mounted, enabled) {
        mutableFloatStateOf(chatRevealProgress(arrival, mounted, System.nanoTime(), enabled))
    }
    val complete by remember(arrival, mounted, enabled) { derivedStateOf { progress >= 1f } }
    if (complete) return this
    LaunchedEffect(arrival, mounted, enabled) {
        while (progress < 1f) {
            withFrameNanos { progress = chatRevealProgress(arrival, mounted, System.nanoTime(), enabled) }
        }
    }
    // Mask paint only so paragraph flow, text actions, selection and links keep their full layout.
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val front = size.width * progress * 1.18f
        val fade = size.width * 0.18f
        if (fade > 0f) drawRect(
            brush = Brush.linearGradient(
                listOf(Color.Black, Color.Transparent),
                start = Offset(front - fade, 0f),
                end = Offset(front, 0f),
            ),
            blendMode = BlendMode.DstIn,
        )
    }
}
