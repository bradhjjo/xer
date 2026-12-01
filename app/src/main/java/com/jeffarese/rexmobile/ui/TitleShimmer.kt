package com.jeffarese.rexmobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.rex.ProgramStatus
import kotlinx.coroutines.delay
import java.text.BreakIterator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val RADIUS_CHARS = 2.5f
internal const val SHIMMER_STEP_MS = 56L
internal const val SHIMMER_SWEEP_MS = 27 * SHIMMER_STEP_MS
internal const val SHIMMER_PAUSE_MS = 1_000L
internal const val SHIMMER_PULSE_MS = 14 * SHIMMER_STEP_MS
internal const val SHIMMER_CYCLE_MS = 2 * SHIMMER_SWEEP_MS + 3 * SHIMMER_PAUSE_MS + SHIMMER_PULSE_MS

internal enum class TitleInk { Base, StaticAccent, AnimatedAccent }

internal fun titleInk(working: Boolean, animationsOff: Boolean): TitleInk = when {
    !working -> TitleInk.Base
    animationsOff -> TitleInk.StaticAccent
    else -> TitleInk.AnimatedAccent
}

/** The working record supplies the colour even when a different pane leads a split tab's title. */
@Composable
internal fun workingTitleColor(meta: BlockMeta?, work: ProgramStatus? = meta?.statuses?.firstOrNull { it.state == "working" }): Color? {
    work ?: return null
    val app = work.effectiveApp ?: work.app ?: programOf(meta)
    return if (app.startsWith("claude", ignoreCase = true)) Color(217, 119, 87) else Rex.working
}

/** Wave centre in characters from the visible title's left edge, or a uniform pulse. */
internal data class ShimmerFrame(val centre: Float? = null, val glow: Float = 0f)

internal data class ShimmerStep(val frame: ShimmerFrame, val delayMs: Long)

internal fun titleShimmerStep(elapsedMs: Long, visibleChars: Int): ShimmerStep {
    val t = elapsedMs % SHIMMER_CYCLE_MS
    val reverseAt = SHIMMER_SWEEP_MS + SHIMMER_PAUSE_MS
    val pulseAt = 2 * reverseAt
    fun sweep(time: Long, fromRight: Boolean): ShimmerStep {
        val position = -RADIUS_CHARS + (visibleChars + 2 * RADIUS_CHARS) * (time.toFloat() / SHIMMER_SWEEP_MS)
        return ShimmerStep(ShimmerFrame(centre = if (fromRight) visibleChars - position else position),
            minOf(SHIMMER_STEP_MS, SHIMMER_SWEEP_MS - time))
    }
    return when {
        t < SHIMMER_SWEEP_MS -> sweep(t, fromRight = true)
        t < reverseAt -> ShimmerStep(ShimmerFrame(), reverseAt - t)
        t < reverseAt + SHIMMER_SWEEP_MS -> sweep(t - reverseAt, fromRight = false)
        t < pulseAt -> ShimmerStep(ShimmerFrame(), pulseAt - t)
        t < pulseAt + SHIMMER_PULSE_MS -> {
            val pulse = t - pulseAt
            ShimmerStep(ShimmerFrame(glow = (0.45 * sin(PI * pulse / SHIMMER_PULSE_MS)).toFloat()),
                minOf(SHIMMER_STEP_MS, SHIMMER_PULSE_MS - pulse))
        }
        else -> ShimmerStep(ShimmerFrame(), SHIMMER_CYCLE_MS - t)
    }
}

internal fun titleWaveAlpha(distanceInRadii: Float): Float =
    if (distanceInRadii !in -1f..1f) 0f else ((1 + cos(PI * distanceInRadii)) / 2).toFloat()

private data class VisibleTitle(val left: Float, val right: Float, val chars: Int)

private fun TextLayoutResult.visibleTitle(): VisibleTitle? {
    if (lineCount == 0 || size.width == 0) return null
    val left = getLineLeft(0).coerceIn(0f, size.width.toFloat())
    val right = getLineRight(0).coerceIn(left, size.width.toFloat())
    val text = layoutInput.text.text.substring(0, getLineEnd(0, visibleEnd = true))
    val clusters = BreakIterator.getCharacterInstance().apply { setText(text) }
    var count = if (isLineEllipsized(0)) 1 else 0
    while (clusters.next() != BreakIterator.DONE) count++
    return VisibleTitle(left, right, count).takeIf { count != 0 && right > left }
}

internal class TitleShimmer {
    private var title by mutableStateOf<VisibleTitle?>(null)
    private var inWindow by mutableStateOf(false)
    private var frame by mutableStateOf(ShimmerFrame())

    fun onTextLayout(layout: TextLayoutResult) { title = layout.visibleTitle() }

    @Composable
    fun modifier(modifier: Modifier, accent: Color): Modifier {
        val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        val chars = title?.chars ?: 0
        val playing = chars > 0 && inWindow && lifecycle.isAtLeast(Lifecycle.State.STARTED)
        LaunchedEffect(playing, chars) {
            if (!playing) {
                frame = ShimmerFrame()
                return@LaunchedEffect
            }
            var elapsed = 0L
            while (true) {
                val step = titleShimmerStep(elapsed, chars)
                frame = step.frame
                // A pause clears the tint once, then sleeps for its full duration.
                delay(step.delayMs)
                elapsed = (elapsed + step.delayMs) % SHIMMER_CYCLE_MS
            }
        }
        val ramp = remember(accent) {
            // Sample a raised cosine; the GPU interpolates the intermediate stops.
            List(17) { i -> accent.copy(alpha = titleWaveAlpha(i / 8f - 1f)) }
        }
        return modifier
            .onGloballyPositioned { coordinates -> inWindow = coordinates.boundsInWindow() != Rect.Zero }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                // Mask the wave to the original glyphs and inline braille cells. Only draw reads frame.
                val (centre, glow) = frame
                val visible = title ?: return@drawWithContent
                if (centre != null) {
                    val charWidth = (visible.right - visible.left) / visible.chars
                    val x = visible.left + centre * charWidth
                    val radius = RADIUS_CHARS * charWidth
                    drawRect(
                        brush = Brush.horizontalGradient(ramp, startX = x - radius, endX = x + radius),
                        topLeft = Offset(visible.left, 0f), size = Size(visible.right - visible.left, size.height),
                        blendMode = BlendMode.SrcAtop,
                    )
                } else if (glow > 0f) {
                    drawRect(accent.copy(alpha = glow), blendMode = BlendMode.SrcAtop)
                }
            }
    }
}
