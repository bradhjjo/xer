package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.rex.UploadedChatFile
import com.jeffarese.rexmobile.terminal.ChatPasteStep
import com.jeffarese.rexmobile.terminal.ScreenReader
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import java.io.IOException

/** Codex continuation lines have the same two-cell inset as the first line's prompt. */
internal fun attachmentCodexInput(emulator: TerminalEmulator): String? {
    ScreenReader.codexChatInput(emulator)?.let { return it }
    if (!emulator.isCursorEnabled) return null
    val lines = ScreenReader.visibleLines(emulator)
    val cursor = emulator.cursorRow
    val first = (cursor downTo maxOf(0, cursor - 40)).firstOrNull { lines[it].startsWith("› ") } ?: return null
    val continuation = lines.subList(first + 1, cursor + 1)
    if (continuation.any { !it.startsWith("  ") }) return null
    if (lines.indexOfLast { it.isNotBlank() } - cursor > 4) return null
    return (listOf(lines[first].drop(2)) + continuation.map { it.drop(2) }).joinToString("\n")
}

/** pi shows either a hardware cursor or a single inverse cell inside the two editor rules. */
internal fun attachmentPiInput(emulator: TerminalEmulator): String? {
    val lines = ScreenReader.visibleLines(emulator)
    return piEditorInput(lines, emulator.mColumns) { row ->
        if (emulator.isCursorEnabled) row == emulator.cursorRow
        else {
            val line = emulator.screen.allocateFullLineIfNecessary(row)
            (0 until emulator.mColumns).count { column ->
                TextStyle.decodeEffect(line.getStyle(column)) and TextStyle.CHARACTER_ATTRIBUTE_INVERSE != 0
            } == 1
        }
    }
}

private val piStats = Regex("""(?:\d+(?:\.\d+)?%|\?)/\d""")

internal fun piEditorInput(lines: List<String>, columns: Int, hasCursor: (Int) -> Boolean): String? {
    fun rule(row: Int) = lines[row].length >= columns - 1 && lines[row].length >= 3 && lines[row].all { it == '─' }
    val last = lines.indexOfLast { it.isNotBlank() }
    // The default pi footer is two lines (cwd and context stats) plus optional extension status.
    val bottom = (last - 2 downTo maxOf(2, last - 3)).firstOrNull { rule(it) && piStats.containsMatchIn(lines[it + 2]) }
        ?: return null
    val top = (bottom - 2 downTo maxOf(0, bottom - 41)).firstOrNull(::rule) ?: return null
    val rows = top + 1 until bottom
    if (rows.count(hasCursor) != 1) return null
    return lines.subList(top + 1, bottom).joinToString("\n").trim()
}

/** POSIX absolute paths, with the same backslash-space form as Rex's previous path paste.
 * Filenames are already sanitized; refuse unsupported characters in the server's home path.
 */
internal fun chatPasteSteps(files: List<UploadedChatFile>, draft: String, agent: String): List<ChatPasteStep> {
    val (images, regular) = files.partition { agent == "claude" && it.image }
    fun escaped(file: UploadedChatFile): String {
        if (!file.path.matches(safePath)) throw IOException("The upload path can’t be pasted safely.")
        return file.path.replace(" ", "\\ ")
    }
    val body = draft.replace("\r\n", "\n").replace('\r', '\n')
    if (body.any { it.isISOControl() && it != '\n' && it != '\t' }) throw IOException("The draft contains unsupported control characters.")
    val tail = (regular.map(::escaped) + listOf(body).filter(String::isNotBlank)).joinToString(" ")
    return buildList {
        // Claude only converts a standalone image path paste to an actual image. Keep them in
        // the same queued send, ahead of the regular paths and draft, without submitting midway.
        images.forEachIndexed { index, file ->
            add(ChatPasteStep(escaped(file)) { matchesChatPaste(it, index + 1, "") })
        }
        if (tail.isNotEmpty()) {
            val expected = tail.trim().replace(whitespace, " ")
            add(ChatPasteStep(if (images.isEmpty()) tail else " $tail") { matchesChatPaste(it, images.size, expected) })
        }
    }
}

/** Compare the whole composer, allowing soft wraps. Opaque paste placeholders fail closed. */
private fun matchesChatPaste(input: String?, images: Int, text: String): Boolean {
    if (input.isNullOrBlank()) return false
    val rendered = input.lineSequence().map { it.trim().replace(spaces, " ") }.joinToString("\n").trim()
    var offset = 0
    repeat(images) {
        val token = imageToken.matchAt(rendered, offset) ?: return false
        offset += token.value.length
        while (rendered.getOrNull(offset)?.isWhitespace() == true) offset++
    }
    for (ch in text) {
        var wrapped = false
        while (rendered.getOrNull(offset) == '\n') { offset++; wrapped = true }
        if (wrapped && ch == ' ') continue
        if (rendered.getOrNull(offset++) != ch) return false
    }
    return offset == rendered.length
}

private val safePath = Regex("/[\\p{L}\\p{N}/._ -]+")
private val spaces = Regex("[ \\t\\u00a0]+")
private val whitespace = Regex("[\\s\\u00a0]+")
private val imageToken = Regex("""\[Image #[0-9]+]""")
