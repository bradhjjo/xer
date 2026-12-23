package com.jeffarese.rexmobile.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle

/** One sweep and the rest before the next, fitted to a recording of the Claude app: a highlight every 3 s. */
private const val SWEEP_MS = 2_400
private const val SWEEP_REST_MS = 600
private val SWEEP = CubicBezierEasing(0.73f, 0.02f, 0.27f, 0.9f)

/** Text of a running step: a highlight as wide as the label crosses it from left to right, then rests. */
@Composable
internal fun TextStyle.shimmer(active: Boolean): TextStyle {
    if (!active || animationsOff(LocalContext.current)) return this
    // The highlight's middle, in label widths. It starts and ends just out of sight.
    val middle = rememberInfiniteTransition(label = "Shimmer").animateFloat(
        initialValue = -0.5f, targetValue = 1.5f,
        animationSpec = infiniteRepeatable(tween(SWEEP_MS, SWEEP_REST_MS, SWEEP)), label = "Shimmer position",
    )
    val base = ChatLook.muted
    val light = ChatLook.text
    val brush = remember(middle, base, light) {
        object : ShaderBrush() {
            // Read while drawing, so a sweep redraws the label without recomposing it.
            override fun createShader(size: Size) = LinearGradientShader(
                Offset((middle.value - 0.5f) * size.width, 0f), Offset((middle.value + 0.5f) * size.width, 0f),
                listOf(base, light, base),
            )
        }
    }
    return copy(brush = brush)
}
