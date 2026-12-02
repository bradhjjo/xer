package com.jeffarese.rexmobile.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.terminal.ScreenInfo

internal val backgroundTaskBlue = Color(0xff6ba6e8)

private val rexBackground = Regex("""[1-9][0-9]* shells? still running""")

private fun ProgramStatus?.reportsBackgroundOnly(): Boolean =
    this?.state == "working" && msg?.matches(rexBackground) == true

internal fun backgroundTaskLabel(live: Boolean, claude: Boolean, screen: ScreenInfo, status: ProgramStatus?): String? {
    if (!live || !claude) return null
    return when (val count = screen.claudeBackgroundShells) {
        1 -> "1 running task"
        null -> if (status.reportsBackgroundOnly()) "Running task" else null
        else -> "$count running tasks"
    }
}

/** Rex's working status also covers detached shells; its synthetic interruptible bit does too. */
internal fun foregroundTurn(live: Boolean, claude: Boolean, screen: ScreenInfo, status: ProgramStatus?, fallback: Boolean): Boolean {
    if (!live || !claude || screen.prompt != null || screen.survey != null || status?.state == "blocked") return fallback
    if (screen.claudeBackgroundShells == null && !status.reportsBackgroundOnly()) return fallback
    // Visible foreground activity wins over a delayed Rex record. A visible shell footer
    // without foreground activity, or Rex's explicit background-only message, means idle.
    return screen.claudeTaskTurnActive == true
}

@Composable
internal fun BackgroundTaskRing() {
    val angle = rememberInfiniteTransition(label = "Background task").animateFloat(
        0f, 360f, infiniteRepeatable(tween(950, easing = LinearEasing)), label = "Ring angle",
    )
    Canvas(Modifier.size(16.dp)) {
        val stroke = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(ChatLook.muted.copy(alpha = 0.46f), style = stroke)
        drawArc(backgroundTaskBlue, angle.value, 18f, useCenter = false, style = stroke)
    }
}
