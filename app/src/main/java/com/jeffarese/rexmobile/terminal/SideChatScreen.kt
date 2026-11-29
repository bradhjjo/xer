package com.jeffarese.rexmobile.terminal

internal data class SideChatScreen(val rows: List<String>, val scrollable: Boolean)

private const val COPY_AND_CLOSE = "c to copy · f to fork · Esc to close"
private const val SCROLL_HINT = "↑/↓ to scroll · "

private val spaces = Regex("[\\s\\u00a0]+")

internal fun claudeHistoryVisible(lines: List<String>): Boolean =
    lines.takeLast(12).any { it.trim() == "Jump to bottom (ctrl+End) ↓" }

/** Reads a finished /btw overlay, not the command echo, spinner or normal Claude prompt. */
internal fun readSideChatScreen(lines: List<String>, question: String): SideChatScreen? {
    val end = lines.indexOfLast { it.isNotBlank() }
    if (end < 1) return null
    val footer = (end downTo maxOf(1, end - 3)).firstOrNull { row ->
        lines[row - 1].isBlank() && lines[row].startsWith("  ") &&
            lines.subList(row, end + 1).joinToString(" ") { it.trim() }.replace(spaces, " ")
            .let { it == COPY_AND_CLOSE || it == SCROLL_HINT + COPY_AND_CLOSE }
    } ?: return null
    val header = (footer - 2 downTo 0).firstOrNull { row ->
        lines[row].startsWith("  /btw ") && lines[row + 1].isBlank()
    } ?: return null
    val echo = lines[header].trim().removePrefix("/btw ").replace(spaces, " ")
    val normalized = question.replace(spaces, " ")
    val matches = echo == normalized || (echo.endsWith('…') && normalized.startsWith(echo.dropLast(1)))
    if (!matches || header + 2 >= footer - 1) return null
    val answer = lines.subList(header + 2, footer - 1)
    if (answer.all { it.isBlank() } || answer.any { it.isNotBlank() && !it.startsWith("    ") }) return null
    return SideChatScreen(answer.map { it.removePrefix("    ") }, lines[footer].trimStart().startsWith("↑/↓"))
}

/** Claude's ↓ advances up to three rows, keeping the rest of the old window on screen. */
internal fun sideChatNewRows(old: List<String>, next: List<String>): List<String>? {
    if (old.size != next.size) return null
    val advance = (minOf(3, old.lastIndex) downTo 1).firstOrNull { count ->
        (0 until old.size - count).all { next[it] == old[it + count] }
    } ?: return null
    return next.takeLast(advance)
}
