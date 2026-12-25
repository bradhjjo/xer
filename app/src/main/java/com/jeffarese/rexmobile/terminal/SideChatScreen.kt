package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator

/** A row of the reply: its [text], and the same with the bold, italic and code Claude drew as Markdown. */
internal data class SideChatRow(val text: String, val markup: String = text)

/** [more] is true while Claude's ↓ marks rows below the window. Older versions never draw it. */
internal data class SideChatScreen(val rows: List<SideChatRow>, val scrollable: Boolean, val more: Boolean = false)

private const val COPY_HINT = "c to copy"
private const val CLOSE_HINT = "esc to close"
private const val CLEAR_HINT = "x to clear history"

private val spaces = Regex("[\\s\\u00a0]+")
private val scrollMark = Regex("""\s+[↑↓]$""")

internal fun claudeHistoryVisible(lines: List<String>): Boolean =
    lines.takeLast(12).any { it.trim() == "Jump to bottom (ctrl+End) ↓" }

private class Overlay(val header: Int, val footer: Int, val hints: String)

/**
 * The /btw panel at the bottom of the screen: earlier questions, this one, its reply and the key hints,
 * which wrap onto more rows on a phone and gain "tab to browse" and "x to clear history" after the first question.
 */
private fun overlayOf(lines: List<String>): Overlay? {
    val end = lines.indexOfLast { it.isNotBlank() }
    if (end < 1) return null
    val footer = (end downTo maxOf(1, end - 4)).firstOrNull { lines[it - 1].isBlank() } ?: return null
    val hintRows = lines.subList(footer, end + 1)
    if (hintRows.any { !it.startsWith("  ") || it.startsWith("   ") }) return null
    val hints = hintRows.joinToString(" ") { it.trim() }.replace(spaces, " ").lowercase()
    if (!hints.endsWith(CLOSE_HINT)) return null
    val header = (footer - 2 downTo 0).firstOrNull { row ->
        lines[row].startsWith("  /btw ") && lines[row + 1].isBlank()
    } ?: return null
    return Overlay(header, footer, hints)
}

/** Whether a /btw panel, answered or not, covers Claude's prompt. */
internal fun sideChatOpen(lines: List<String>): Boolean = overlayOf(lines) != null

private fun Overlay.asks(lines: List<String>, question: String): Boolean {
    val echo = lines[header].trim().removePrefix("/btw ").replace(spaces, " ").trim()
    val normalized = question.replace(spaces, " ").trim()
    return echo == normalized || (echo.endsWith('…') && normalized.startsWith(echo.dropLast(1)))
}

/** Whether the panel on screen is the one for [question], answered or not. */
internal fun sideChatOpenFor(lines: List<String>, question: String): Boolean =
    overlayOf(lines)?.asks(lines, question) == true

/** Whether the answered panel for [question] offers to forget the questions before it. */
internal fun sideChatHasHistory(lines: List<String>, question: String): Boolean =
    overlayOf(lines)?.let { CLEAR_HINT in it.hints && COPY_HINT in it.hints && it.asks(lines, question) } == true

/** Reads a finished /btw overlay, not the command echo, spinner or normal Claude prompt. */
internal fun readSideChatScreen(
    lines: List<String>, question: String, markup: (row: Int, text: String) -> String = { _, text -> text },
): SideChatScreen? {
    val overlay = overlayOf(lines) ?: return null
    if (COPY_HINT !in overlay.hints || !overlay.asks(lines, question)) return null
    val first = overlay.header + 2
    val last = overlay.footer - 2
    if (first > last) return null
    val answer = lines.subList(first, last + 1)
    if (answer.all { it.isBlank() } || answer.any { it.isNotBlank() && !it.startsWith("    ") }) return null
    val scrollable = overlay.hints.startsWith("↑/↓")
    val rows = answer.mapIndexed { i, line ->
        // Claude marks hidden rows at the right edge of the first and last visible ones.
        val edge = scrollable && (i == 0 || i == answer.lastIndex)
        val text = (if (edge) line.replace(scrollMark, "") else line).trimEnd()
        if (text.isBlank()) SideChatRow("") else SideChatRow(text.drop(4), markup(first + i, text).drop(4))
    }
    return SideChatScreen(rows, scrollable, more = scrollable && answer.last().let { it.endsWith('↓') && scrollMark.containsMatchIn(it) })
}

internal fun readSideChatScreen(emulator: TerminalEmulator, question: String): SideChatScreen? =
    readSideChatScreen(ScreenReader.visibleLines(emulator), question) { row, text ->
        sideChatMarkup(text) { ScreenReader.styleAt(emulator, row, it) }
    }

/** Claude's ↓ advances up to three rows, keeping the rest of the old window on screen. */
internal fun sideChatNewRows(old: List<SideChatRow>, next: List<SideChatRow>): List<SideChatRow>? {
    if (old.size != next.size) return null
    val advance = (minOf(3, old.lastIndex) downTo 1).firstOrNull { count ->
        (0 until old.size - count).all { next[it] == old[it + count] }
    } ?: return null
    return next.takeLast(advance)
}
