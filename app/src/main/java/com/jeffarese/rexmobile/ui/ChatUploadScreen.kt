package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.rex.TerminalUploadFile
import com.jeffarese.rexmobile.terminal.ScreenReader
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator
import com.jeffarese.rexmobile.terminal.emulator.TextStyle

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

/**
 * Rex uses a separate ref directory for each file and pastes the paths in batch order. Compare
 * the entire composer, not just a nonempty input or a filename, since the desktop may have typed
 * something in the meantime. TUI wrapping changes whitespace, including at the path boundary.
 */
internal fun hasUploadPaste(input: String?, block: String, files: List<TerminalUploadFile>, agent: String): Boolean {
    if (input == null || files.isEmpty()) return false
    val compact = input.filterNot(Char::isWhitespace)
    val id = block.removePrefix("block:")
    // Some renderers fold large single-line bracketed pastes. Accept only a whole-editor marker
    // for the expected agent and a length consistent with paths sharing a single Rex directory.
    val count = when (agent) {
        "pi" -> piPaste.matchEntire(input.trim())
        "codex" -> codexPaste.matchEntire(compact)
        else -> null
    }?.groupValues?.get(1)?.toIntOrNull()
    if (count != null) {
        val suffixLength = files.sumOf { file -> 2 + id.length + file.id.toString().length + 1 + file.name.length + file.name.count { it == ' ' } }
        return (0..1).any { trailingSpace ->
            val rootsLength = count - suffixLength - (files.size - 1) - trailingSpace
            rootsLength > 0 && rootsLength % files.size == 0 && rootsLength / files.size in 10..4096
        }
    }
    var prefix: String? = null
    var offset = 0
    for (file in files) {
        // Claude Code can resolve an uploaded image inside the paste and display only a token.
        val image = if (agent == "claude" && file.image) imageToken.matchAt(compact, offset) else null
        if (image != null) {
            offset += image.value.length
            continue
        }
        val anchor = "/$id/${file.id}/"
        val at = compact.indexOf(anchor, offset)
        if (at < 0) return false
        val root = compact.substring(offset, at)
        if (prefix == null) {
            if (!root.startsWith('/') || !root.contains("/uploads/") || root.any { it in "\"'`<>|;[]" }) return false
            prefix = root
        } else if (root != prefix) return false
        val path = anchor + file.name.replace(" ", "\\")
        if (!compact.startsWith(path, at)) return false
        offset = at + path.length
    }
    return offset == compact.length
}

private val imageToken = Regex("""\[Image#[0-9]+]""")
private val piPaste = Regex("""\[paste #\d+ (\d+) chars]""")
private val codexPaste = Regex("""\[PastedContent(\d+)chars]""")
