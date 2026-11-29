package com.jeffarese.rexmobile.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun pullUpProgress(isClaude: Boolean, scrollbackRows: Int, distanceDp: Float): Float =
    if (isClaude && scrollbackRows == 0) (distanceDp / 176f).coerceIn(0f, 1f) else 0f

internal const val PULL_UP_STEPS = 10

internal fun pullUpStep(progress: Float, highestStep: Int): Int =
    maxOf(highestStep, (progress.coerceIn(0f, 1f) * PULL_UP_STEPS).toInt())

internal fun opensSideChat(progress: Float, cancelled: Boolean): Boolean = progress == 1f && !cancelled

@Composable
internal fun PullUpGauge(progress: Float, modifier: Modifier = Modifier) {
    val opacity by animateFloatAsState(if (progress > 0f) 1f else 0f, label = "Pull up visibility")
    if (opacity == 0f && progress == 0f) return
    val full = progress >= 1f
    val accent = Rex.accent
    val iconColor = if (full) Rex.onAccent else Rex.text
    Column(
        modifier.alpha(opacity), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(42.dp).background(if (full) accent else Rex.surfaceHigh, CircleShape), contentAlignment = Alignment.Center) {
            if (!full) Canvas(Modifier.size(37.dp)) {
                val stroke = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(accent.copy(alpha = .24f), style = stroke)
                drawArc(accent, -90f, 360f * progress, useCenter = false, style = stroke)
            }
            Icon(Icons.Outlined.ChatBubbleOutline, null, tint = iconColor, modifier = Modifier.size(21.dp))
            Icon(Icons.Outlined.Search, null, tint = iconColor, modifier = Modifier.offset(x = 1.dp, y = (-1).dp).size(10.dp))
        }
        Text(
            if (full) "Release for side chat" else "Pull up for side chat",
            color = Rex.text, fontSize = 12.sp,
            modifier = Modifier.background(Rex.surfaceHigh, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}
