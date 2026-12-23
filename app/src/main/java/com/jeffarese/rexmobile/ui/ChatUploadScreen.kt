package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.rex.UploadedChatFile
import com.jeffarese.rexmobile.terminal.ChatPasteStep
import com.jeffarese.rexmobile.terminal.ScreenReader
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import java.io.IOException
import java.math.BigInteger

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
private val piCompactStats = Regex(""" · ctx [\d.kKmM]+/[\d.kKmM]+ \((?:\d+(?:\.\d+)?%|\?)\)""")

internal fun piEditorInput(lines: List<String>, columns: Int, hasCursor: (Int) -> Boolean): String? {
    fun rule(row: Int) = lines[row].length >= columns - 1 && lines[row].length >= 3 && lines[row].all { it == '─' }
    val last = lines.indexOfLast { it.isNotBlank() }
    // The default footer is cwd and stats; the compact footer combines both into one row.
    val bottom = (last - 1 downTo maxOf(2, last - 3)).firstOrNull { row ->
        rule(row) && (piCompactStats.containsMatchIn(lines[row + 1]) ||
            (row + 2 <= last && piStats.containsMatchIn(lines[row + 2])))
    } ?: return null
    val top = (bottom - 2 downTo maxOf(0, bottom - 41)).firstOrNull(::rule) ?: return null
    val rows = top + 1 until bottom
    if (rows.count(hasCursor) != 1) return null
    val editor = lines.subList(top + 1, bottom)
    if (!piCompactStats.containsMatchIn(lines[bottom + 1])) return editor.joinToString("\n").trim()
    val first = editor.first()
    if (first != "❯" && !first.startsWith("❯ ")) return null
    if (editor.drop(1).any { it.isNotEmpty() && !it.startsWith("  ") }) return null
    return (listOf(first.drop(2)) + editor.drop(1).map { it.drop(2) }).joinToString("\n").trim()
}

/** POSIX absolute paths, with the same backslash-space form as Rex's previous path paste.
 * Filenames are already sanitized; refuse unsupported characters in the server's home path.
 */
internal fun chatPasteSteps(files: List<UploadedChatFile>, draft: String, agent: String): List<ChatPasteStep> {
    val (images, regular) = files.partition { agent != "pi" && it.image }
    fun escaped(file: UploadedChatFile): String {
        if (!file.path.matches(safePath)) throw IOException("The upload path can’t be pasted safely.")
        return file.path.replace(" ", "\\ ")
    }
    val body = draft.replace("\r\n", "\n").replace('\r', '\n')
    if (body.any { it.isISOControl() && it != '\n' && it != '\t' }) throw IOException("The draft contains unsupported control characters.")
    val paths = regular.map(::escaped)
    val message = body.takeUnless(String::isBlank).orEmpty()
    return buildList {
        // Paste images one path at a time so each new attachment can be verified.
        images.forEachIndexed { index, file ->
            val path = escaped(file)
            add(ChatPasteStep(if (agent == "claude") path else file.path, settleBeforeEnterMs = settleMs(agent)) { input, before, _ ->
                val old = composer(before, index, agent)
                val new = composer(input, index + 1, agent)
                old?.text == "" && new?.text == "" && new.images.dropLast(1) == old.images &&
                    new.images.last() !in old.images
            })
        }
        val pathText = paths.joinToString(" ")
        val tail = listOf(pathText, message).filter(String::isNotEmpty).joinToString(" ")
        if (tail.isEmpty()) return@buildList
        val lead = if (images.isEmpty()) "" else " "
        val combined = lead + tail
        val marker = collapsedPaste(agent, combined)
        if (paths.isEmpty() || marker == null) {
            add(bodyStep(agent, combined, images.size, "", tail, marker))
            return@buildList
        }

        // Never hide paths inside a collapse marker. Check the full accumulated composer
        // after each batch; only the draft may collapse.
        var prefix = ""
        var batch = lead
        fun flushPaths() {
            val next = (prefix + batch).trimStart()
            add(bodyStep(agent, batch, images.size, prefix, next))
            prefix = next
            batch = ""
        }
        for ((index, path) in paths.withIndex()) {
            val part = if (index == 0) path else " $path"
            if (collapsedPaste(agent, batch + part) != null && batch.isNotBlank()) flushPaths()
            if (collapsedPaste(agent, batch + part) != null) {
                throw IOException("An upload path is too long to verify in Chat.")
            }
            batch += part
        }
        flushPaths()
        if (message.isNotEmpty()) {
            val paste = " $message"
            add(bodyStep(agent, paste, images.size, prefix, tail, collapsedPaste(agent, paste)))
        }
    }
}

private fun settleMs(agent: String) = if (agent == "codex") 400L else 0L

private fun bodyStep(agent: String, paste: String, images: Int, prefix: String, text: String, marker: CollapsedPaste? = null): ChatPasteStep {
    val verifyBefore: ((String?) -> Boolean)? = if (marker?.requiresFreshNumber == true) {
        { input -> composer(input, images, agent)?.let { matchesText(it.text, prefix) } == true }
    } else null
    return ChatPasteStep(paste, mayCollapse = marker != null, verifyBeforeUncountedPaste = verifyBefore, settleBeforeEnterMs = settleMs(agent)) { input, before, floor ->
        val old = composer(before, images, agent)
        val new = composer(input, images, agent)
        if (old == null || new == null || old.images != new.images || !matchesText(old.text, prefix)) {
            false
        } else if (matchesText(new.text, text)) {
            true
        } else {
            val token = marker?.renderedIn(new.text, floor)
            token != null && token.compact() !in old.text.compact() && matchesText(new.text, prefix + token)
        }
    }
}

private data class Composer(val images: List<String>, val text: String)

private fun composer(input: String?, imageCount: Int, agent: String): Composer? {
    if (input == null) return null
    val rendered = input.lineSequence().map { it.trim().replace(spaces, " ") }.joinToString("\n").trim()
    val images = mutableListOf<String>()
    var offset = 0
    repeat(imageCount) {
        val token = when (agent) {
            "omp" -> ompImage
            "antigravity" -> agyImage
            else -> imageToken
        }.matchAt(rendered, offset) ?: return null
        images += token.value
        offset += token.value.length
        while (rendered.getOrNull(offset)?.isWhitespace() == true) offset++
    }
    return Composer(images, rendered.substring(offset))
}

/** Compare the whole composer, allowing soft wraps. */
private fun matchesText(rendered: String, text: String): Boolean {
    var offset = 0
    for (ch in text.trim().replace(whitespace, " ")) {
        var wrapped = false
        while (rendered.getOrNull(offset) == '\n') { offset++; wrapped = true }
        if (wrapped && ch == ' ') continue
        if (rendered.getOrNull(offset++) != ch) return false
    }
    return offset == rendered.length
}

// Observed in bracketed-paste mode. A count-less Claude marker needs a new sequence number.
private fun collapsedPaste(agent: String, paste: String): CollapsedPaste? {
    val newlines = paste.count { it == '\n' }
    return when (agent) {
        "claude" -> when {
            newlines == 0 && paste.length > 800 -> CollapsedPaste("[Pasted text #", "]", requiresFreshNumber = true)
            newlines > 0 && (newlines >= 3 || paste.length > 800) -> CollapsedPaste("[Pasted text #", " +$newlines lines]")
            else -> null
        }
        "codex" -> paste.codePointCount(0, paste.length).takeIf { it > 1_000 }
            ?.let { CollapsedPaste("[Pasted Content $it chars]") }
        "omp" -> when {
            newlines >= 10 -> CollapsedPaste("[OMP paste #", " +${newlines + 1} lines]")
            paste.length > 1_000 -> CollapsedPaste("[OMP paste #", " ${paste.length} chars]")
            else -> null
        }
        "antigravity" -> when {
            newlines >= 15 -> CollapsedPaste("[Pasted text #", " +${newlines + 1} lines]")
            paste.length > 1_000 -> CollapsedPaste("[Pasted text #", " ${paste.length} chars]")
            else -> null
        }
        "pi" -> {
            val length = paste.length + 3 * paste.count { it == '\t' } // pi expands each tab to four spaces.
            when {
                newlines >= 10 -> CollapsedPaste("[paste #", " +${newlines + 1} lines]")
                length > 1_000 -> CollapsedPaste("[paste #", " $length chars]")
                else -> null
            }
        }
        else -> null
    }
}

private fun String.compact() = filterNot(Char::isWhitespace)

private class CollapsedPaste(
    private val start: String,
    private val end: String? = null,
    val requiresFreshNumber: Boolean = false,
) {
    private val numbered = end?.let {
        Regex(Regex.escape(start.compact()) + "([1-9][0-9]*)" + Regex.escape(it.compact()) + "$")
    }

    fun renderedIn(text: String, floor: BigInteger?): String? {
        if (numbered == null) return start
        // Discover only the ID across soft wraps. The full composer comparison then verifies
        // its position, exact spelling/count, and that there's no unrelated text.
        val id = numbered.find(text.compact())?.groupValues?.get(1) ?: return null
        if (requiresFreshNumber && (floor == null || id.toBigInteger() <= floor)) return null
        return start + id + end
    }
}

private val safePath = Regex("/[\\p{L}\\p{N}/._ -]+")
private val spaces = Regex("[ \\t\\u00a0]+")
private val whitespace = Regex("[\\s\\u00a0]+")
private val imageToken = Regex("""\[Image #[0-9]+]""")
private val ompImage = Regex("""📷 #[0-9]+""")
private val agyImage = Regex("""\[Agy media #[0-9]+]""")
