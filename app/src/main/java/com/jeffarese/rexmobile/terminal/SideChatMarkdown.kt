package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.terminal.emulator.TextStyle

// A /btw reply is only ever on Claude's screen: it isn't in the transcript the chat feed reads. These
// turn the drawn rows back into Markdown, so the reply reads like any other in chat.

private const val ESCAPED = "\\*_~`["
private const val VERTICAL = '│'
/** Private-use marks after a row with syntax highlighting, so a code block can be told from prose. */
private const val HIGHLIGHTED = '\uE000'
/** The same for a row coloured only as links are, which is a keyword's colour too. */
private const val LINKED = '\uE001'
private const val LINK_COLOR = 12

private val listItem = Regex("""^( *)([-•*]|\d{1,9}[.)]) +(?=\S)""")
private val url = Regex("""(?:https?://|www\.)\S+""")

private enum class Ink(val mark: String) { PLAIN(""), BOLD("**"), ITALIC("*"), BOTH("***"), CODE("`") }

private fun inkOf(style: Long): Ink {
    val effect = TextStyle.decodeEffect(style)
    val color = TextStyle.decodeForeColor(style)
    val bold = effect and TextStyle.CHARACTER_ATTRIBUTE_BOLD != 0
    val italic = effect and TextStyle.CHARACTER_ATTRIBUTE_ITALIC != 0
    return when {
        // Inline code has a colour of the theme's own; highlighted code blocks and links use the 16 ANSI ones.
        color !in 0..15 && color != TextStyle.COLOR_INDEX_FOREGROUND &&
            effect and TextStyle.CHARACTER_ATTRIBUTE_DIM == 0 -> Ink.CODE
        bold && italic -> Ink.BOTH
        bold -> Ink.BOLD
        italic -> Ink.ITALIC
        else -> Ink.PLAIN
    }
}

/** [text] with Markdown marks where [style], the style of the cell under a character, shows formatting. */
internal fun sideChatMarkup(text: String, style: (index: Int) -> Long): String {
    val links = url.findAll(text).map { it.range }.toList()
    fun linked(i: Int) = links.any { i in it }
    val sb = StringBuilder()
    fun plain(from: Int, to: Int) {
        for (i in from until to) {
            val c = text[i]
            val inWord = text.getOrNull(i - 1)?.isLetterOrDigit() == true && text.getOrNull(i + 1)?.isLetterOrDigit() == true
            if (c in ESCAPED && !linked(i) && !(inWord && c == '_')) sb.append('\\')
            sb.append(c)
        }
    }
    var i = 0
    while (i < text.length) {
        val ink = if (text[i] == ' ' || linked(i)) Ink.PLAIN else inkOf(style(i))
        var end = i + 1
        while (end < text.length && !linked(end) && (text[end] == ' ' && ink != Ink.PLAIN || text[end] != ' ' && inkOf(style(end)) == ink)) end++
        if (ink != Ink.PLAIN) while (text[end - 1] == ' ') end--
        val run = text.substring(i, end)
        // CommonMark won't read a mark between punctuation and a letter, as in **"a"**b; leave those unmarked.
        val before = text.getOrNull(i - 1)
        val after = text.getOrNull(end)
        val marks = ink == Ink.CODE || (run.first().isLetterOrDigit() || before?.isLetterOrDigit() != true) &&
            (run.last().isLetterOrDigit() || after?.isLetterOrDigit() != true)
        when {
            ink == Ink.CODE && '`' !in run -> sb.append('`').append(run).append('`')
            ink == Ink.PLAIN || ink == Ink.CODE || !marks -> plain(i, end)
            else -> { sb.append(ink.mark); plain(i, end); sb.append(ink.mark) }
        }
        i = end
    }
    val colors = text.indices.filter { text[it] != ' ' && !linked(it) }.map { TextStyle.decodeForeColor(style(it)) }.filter { it in 0..15 }
    if (colors.isNotEmpty()) sb.append(if (colors.all { it == LINK_COLOR }) LINKED else HIGHLIGHTED)
    return sb.toString()
}

/** Hangul, kana, CJK, fullwidth forms and emoji, which take two columns. */
private val WIDE = listOf(0x1100..0x115F, 0x2E80..0x303E, 0x3041..0xA4CF, 0xA960..0xA97F, 0xAC00..0xD7A3, 0xF900..0xFAFF,
    0xFE30..0xFE6F, 0xFF00..0xFF60, 0xFFE0..0xFFE6, 0x1F300..0x1F64F, 0x1F680..0x1F6FF, 0x1F900..0x1FAFF, 0x20000..0x3FFFD)

private fun width(text: String): Int {
    var sum = 0
    var i = 0
    while (i < text.length) {
        val point = text.codePointAt(i)
        sum += if (WIDE.any { point in it }) 2 else 1
        i += Character.charCount(point)
    }
    return sum
}

/** The reply's rows as Markdown, with the lines Claude wrapped to [room] columns joined again. */
internal fun sideChatMarkdown(rows: List<SideChatRow>, room: Int): String {
    val blocks = mutableListOf<Block>()
    var from = 0
    while (from < rows.size) {
        if (rows[from].text.isBlank()) { from++; continue }
        var to = from
        while (to < rows.size && rows[to].text.isNotBlank()) to++
        val block = blockOf(rows.subList(from, to), room)
        val last = blocks.lastOrNull()
        // A blank line inside a code block splits it in two on screen.
        if (last?.code == true && block.code) blocks[blocks.lastIndex] = Block(last.text + "\n\n" + block.text, code = true)
        else blocks += block
        from = to
    }
    return blocks.joinToString("\n\n") { if (it.code) fenced(it.text) else it.text }
}

private class Block(val text: String, val code: Boolean = false)

private fun fenced(text: String): String {
    val longest = Regex("`+").findAll(text).maxOfOrNull { it.value.length } ?: 0
    val fence = "`".repeat(maxOf(3, longest + 1))
    return "$fence\n${text.trimIndent()}\n$fence"
}

private fun blockOf(rows: List<SideChatRow>, room: Int): Block {
    val first = rows.first().text
    if (first.trimStart().startsWith('┌')) return Block(tableOf(rows) ?: return code(rows))
    val lists = rows.any { listItem.containsMatchIn(it.text) }
    val indented = rows.any { it.text.startsWith(' ') }
    if (!lists && rows.any { it.markup.endsWith(HIGHLIGHTED) || indented && it.markup.endsWith(LINKED) }) return code(rows)
    val lines = mutableListOf<StringBuilder>()
    rows.forEachIndexed { i, row ->
        val markup = row.markup.trimEnd(HIGHLIGHTED, LINKED)
        val quoted = row.text.trimStart().startsWith('▎')
        val item = listItem.containsMatchIn(row.text)
        val previous = rows.getOrNull(i - 1)
        val joins = previous != null && !item && quoted == previous.text.trimStart().startsWith('▎')
        if (joins && previous != null && wrapped(previous.text, row.text, room)) {
            val next = if (quoted) markup.trimStart().removePrefix("▎").trimStart() else markup.trimStart()
            append(lines.last(), next, broken = broken(previous.text, row.text, room))
        } else {
            // Markdown would run a line Claude broke on purpose into the one above.
            if (joins && !lists) lines += StringBuilder(if (quoted) ">" else "")
            lines += StringBuilder(when {
                quoted -> "> " + markup.trimStart().removePrefix("▎").trimStart()
                markup.trimStart().firstOrNull().let { it == '#' || it == '>' } -> markup.takeWhile { it == ' ' } + "\\" + markup.trimStart()
                item -> markup.replaceFirst("•", "-").replaceFirst("\\*", "*")
                else -> markup
            })
        }
    }
    return Block(lines.joinToString("\n"))
}

private fun code(rows: List<SideChatRow>) = Block(rows.joinToString("\n") { it.text }, code = true)

private fun words(text: String) = text.trimStart().removePrefix("▎").trimStart()

/** Whether [next] is on its own row only because its first word didn't fit after [previous]. */
private fun wrapped(previous: String, next: String, room: Int): Boolean =
    width(previous) + 1 + width(words(next).substringBefore(' ')) > room

/** Whether the row ended inside a word too long for a row of its own. */
private fun broken(previous: String, next: String, room: Int): Boolean =
    width(previous) >= room - 1 &&
        width(previous.substringAfterLast(' ')) + width(words(next).substringBefore(' ')) > room - previous.takeWhile { it == ' ' }.length

private fun append(line: StringBuilder, next: String, broken: Boolean) {
    if (!broken) {
        line.append(' ').append(next)
        return
    }
    val mark = Ink.entries.drop(1).map { it.mark }.sortedByDescending { it.length }
        .firstOrNull { line.endsWith(it) && next.startsWith(it) }
    if (mark == null) line.append(next)
    else {
        line.setLength(line.length - mark.length)
        line.append(next.removePrefix(mark))
    }
}

/** A table drawn with box lines, or null if its rows don't line up. */
private fun tableOf(rows: List<SideChatRow>): String? {
    val records = mutableListOf<MutableList<String>?>(null)
    for (row in rows) {
        val text = row.text.trim()
        if (text.first() != VERTICAL) {
            records += null
            continue
        }
        val cells = row.markup.trimEnd(HIGHLIGHTED, LINKED).trim().trim(VERTICAL).split(VERTICAL)
            .map { it.trim().replace("|", "\\|") }
        val open = records.last()
        if (open == null) records += cells.toMutableList()
        else {
            if (open.size != cells.size) return null
            cells.forEachIndexed { i, cell -> open[i] = "${open[i]} $cell".trim() }
        }
    }
    val table = records.filterNotNull()
    val columns = table.firstOrNull()?.size ?: return null
    if (table.any { it.size != columns }) return null
    val lines = table.map { it.joinToString(" | ", "| ", " |") }
    return (listOf(lines.first(), List(columns) { "---" }.joinToString(" | ", "| ", " |")) + lines.drop(1)).joinToString("\n")
}
