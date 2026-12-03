package com.jeffarese.rexmobile.ui

import androidx.compose.ui.graphics.Color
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
