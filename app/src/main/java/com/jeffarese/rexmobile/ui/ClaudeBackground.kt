package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.terminal.ScreenInfo

private val rexBackground = Regex("""[1-9][0-9]* shells? still running""")

private fun ProgramStatus?.reportsBackgroundOnly(): Boolean =
    this?.state == "working" && msg?.matches(rexBackground) == true

internal fun backgroundTaskLabel(live: Boolean, claude: Boolean, screen: ScreenInfo, status: ProgramStatus?): String? {
    if (!live) return null
    return when (val count = screen.agyBackgroundTasks ?: screen.claudeBackgroundShells.takeIf { claude }) {
        1 -> "1 running task"
        null -> if (claude && status.reportsBackgroundOnly()) "Running task" else null
        else -> "$count running tasks"
    }
}

/** Rex's working status also covers detached shells; its synthetic interruptible bit does too. */
internal fun foregroundTurn(live: Boolean, claude: Boolean, screen: ScreenInfo, status: ProgramStatus?, fallback: Boolean): Boolean {
    if (!live || screen.prompt != null || screen.survey != null || status?.state == "blocked") return fallback
    if (screen.agyBackgroundOnly) return false
    if (!claude) return fallback
    if (screen.claudeBackgroundShells == null && !status.reportsBackgroundOnly()) return fallback
    // Visible foreground activity wins over a delayed Rex record. A visible shell footer
    // without foreground activity, or Rex's explicit background-only message, means idle.
    return screen.claudeTaskTurnActive == true
}
