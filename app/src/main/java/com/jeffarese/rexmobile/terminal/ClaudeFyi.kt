package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.terminal.emulator.TextStyle

internal object ClaudeFyi {

    /** What folds the panel away, at the right end of its first row on screen. */
    private const val HANDLE = "[-]"
    /** Under a panel taller than its room: the rows out of sight, as "↑ 3 more · ↓ 12 more". */
    private val CUE = Regex("""^(?:↑ (\d+) more)?(?: · )?(?:↓ (\d+) more)?$""")
    private val TAGGED = Regex("""^(You should know|Heads up) · (.*)$""")
    private val BUTTON = Regex("""^(\d): (\S.*)$""")
    private val BUTTON_START = Regex("""\d: \S""")
    private val BUTTON_GAP = Regex(""" {2,}""")
    private val NOTE_URL = Regex("""https?://\S+""")
    /** The panel wraps its text this many columns short of the screen's width. */
    private const val NOTE_MARGIN = 5
    internal const val MAX_NOTE_ROWS = 60

    /**
     * The panel Claude Code's "You should know" plugin draws just above the input box, past the
     * effort badge that may sit between them. The note's first row is blank; then "✦ " and the
     * note, the explanation once open, and the buttons, each a digit in Claude's accent colour,
     * ": " and a label, two spaces or more apart. The "[-]" that folds the panel sits at the right
     * end of its first row: the note's blank one, unless another plugin draws rows of its own over
     * the note, as one that pins background shells does. When the panel is taller than its room
     * it shows a window of its rows with "↑ 3 more · ↓ 12 more" under it, and the "[-]" over the
     * window's first row.
     *
     * @param box the row of the rule over Claude's input box.
     * @param trustFrom the first of [lines] that shows the panel as it is now, unless it is scrolled to its top.
     */
    internal fun fyiOf(
        lines: List<String>, rows: List<ScreenRow>, box: Int, columns: Int, trustFrom: Int = 0, style: ((row: Int, index: Int) -> Long)?,
    ): FyiNote? {
        val (last, cue) = panelBottom(rows, box, columns) ?: return null
        val bottom = if (cue != null) last - 1 else last
        val top = (bottom downTo maxOf(0, bottom - MAX_NOTE_ROWS)).firstOrNull { isHandle(lines[it], columns) } ?: return null
        val above = cue?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val below = cue?.groupValues?.get(2)?.toIntOrNull() ?: 0
        val window = (top..bottom).map { r ->
            val line = lines[r].replace('\u00a0', ' ').let { if (r == top) it.trimEnd().dropLast(HANDLE.length) else it }.trimEnd()
            fyiRow(line, r, style)
        }
        val trusted = { k: Int -> above == 0 || top + k >= trustFrom }
        val head = window.indices.firstOrNull { k -> trusted(k) && window[k].text.startsWith("✦ ") && (k == 0 || window[k - 1].text.isEmpty()) }
        // At the panel's top, the note's blank row and its ✦ are on screen.
        if (above == 0 && (head == null || head == 0)) return null
        val all = MutableList<FyiRow?>(above + window.size + below) { null }
        window.forEachIndexed { k, row -> if (trusted(k)) all[above + k] = row }
        // Over the ✦, only the note's blank row and another plugin's rows: blank, so rows that
        // change while a shell runs don't make the note look like a new one.
        if (head != null) for (i in 0 until above + head) all[i] = FyiRow("")
        return FyiNote(all, above until above + window.size, top, maxOf(1, columns - NOTE_MARGIN))
    }

    /**
     * The last row of the panel's window above Claude's input [box], past the effort badge, blank
     * rows and Claude's own right-aligned lines there (a hint such as "new task? /clear to save
     * 178.2k tokens", or an update notice), and the "↓ 12 more" cue if that row is one. Those
     * lines end a column or two short of the screen's edge, past any of the panel's rows: at phone
     * width, they may start further left than they end short of it.
     */
    internal fun panelBottom(rows: List<ScreenRow>, box: Int, columns: Int): Pair<Int, MatchResult?>? {
        val notPanel = { r: ScreenRow -> r.blank || r.rightAligned || r.text.length > columns - NOTE_MARGIN || ClaudeFooter.isEffortBadge(r.text) }
        var bottom = box - 1
        while (bottom >= 0 && notPanel(rows[bottom])) bottom--
        if (bottom < 0) return null
        val cue = rows[bottom].text.takeIf { it.isNotEmpty() && !it.startsWith(' ') }?.let(CUE::matchEntire)
            ?.takeIf { it.groupValues[1].isNotEmpty() || it.groupValues[2].isNotEmpty() }
        return bottom to cue
    }

    private fun isHandle(line: String, columns: Int): Boolean {
        val l = line.trimEnd()
        return l.endsWith(HANDLE) && l.length >= columns - 2 && (l.length == HANDLE.length || l[l.length - HANDLE.length - 1] == ' ')
    }

    /** A row of the panel, with its buttons apart from its text. */
    private fun fyiRow(line: String, row: Int, style: ((row: Int, index: Int) -> Long)?): FyiRow {
        val hotkey = { i: Int -> style == null || hotkeyAt(style, row, i) }
        val (text, actions) = splitButtons(line, hotkey)
        val first = text.indexOfFirst { it != ' ' }
        if (style == null) return FyiRow(text, actions)
        if (first < 0) return FyiRow(text, actions, bold = false, sketch = false)
        val ink = (first until text.length).filter { text[it] != ' ' }
        // A paragraph's text may have words in bold; a title is bold throughout.
        val bold = ink.all { TextStyle.decodeEffect(style(row, it)) and TextStyle.CHARACTER_ATTRIBUTE_BOLD != 0 }
        val colours = ink.map { TextStyle.decodeForeColor(style(row, it)) }.toSet()
        val sketch = colours.size == 1 && colours.first() != TextStyle.COLOR_INDEX_FOREGROUND && !text.trimStart().startsWith("✦")
        return FyiRow(text, actions, bold, sketch)
    }

    /** A button's digit is in a colour of its own, unlike the ": " after it; a "1:" in the note's text is not. */
    internal fun hotkeyAt(style: (row: Int, index: Int) -> Long, row: Int, index: Int): Boolean {
        val digit = look(style(row, index))
        return digit != look(style(row, index + 1)) && TextStyle.decodeForeColor(style(row, index)) != TextStyle.COLOR_INDEX_FOREGROUND
    }

    /**
     * Splits [line] into its text and the buttons that end it: from the first place where the rest
     * of the line is nothing but buttons, after the indent, two spaces or " · ".
     */
    private fun splitButtons(line: String, hotkey: (Int) -> Boolean): Pair<String, List<FyiAction>> {
        var from = 0
        while (true) {
            val at = BUTTON_START.find(line, from)?.range?.first ?: return line to emptyList()
            from = at + 1
            val before = line.substring(0, at)
            if (!(before.isBlank() || before.endsWith("  ") || before.endsWith(" · "))) continue
            val parts = line.substring(at).trimEnd().split(BUTTON_GAP)
            var offset = at
            val actions = mutableListOf<FyiAction>()
            for (p in parts) {
                val m = BUTTON.matchEntire(p) ?: break
                if (!hotkey(line.indexOf(p, offset))) break
                offset = line.indexOf(p, offset) + p.length
                actions += FyiAction(m.groupValues[1].toInt(), m.groupValues[2].trim())
            }
            if (actions.size == parts.size) return before.trimEnd().removeSuffix(" ·").trimEnd() to actions
        }
    }

    internal class FyiParts(
        val tag: String?,
        val headline: String?,
        val body: List<FyiLine>,
        val actions: List<FyiAction>,
        /** The row of each button, by index in the panel's rows. */
        val actionRows: Map<FyiAction, Int>,
        val link: String?,
    )

    /** Reads the note, its explanation and its buttons from a panel's rows, as far as they are known. */
    internal fun fyiParts(rows: List<FyiRow?>, width: Int): FyiParts {
        val actionRows = LinkedHashMap<FyiAction, Int>()
        // The buttons at the end, on rows of their own.
        var end = rows.size
        while (end > 0 && rows[end - 1]?.let { it.text.isBlank() && it.actions.isNotEmpty() } == true) end--
        // The ✦ line, wrapped with an indent; buttons may follow it on its last row, as after "Dismissed.".
        val head = rows.indexOfFirst { it?.text?.startsWith("✦ ") == true }
        var tag: String? = null
        var headline: String? = null
        var bodyFrom = 1
        if (head >= 0) {
            val sb = StringBuilder(rows[head]!!.text.removePrefix("✦ ").trim())
            var k = head
            while (rows[k]!!.actions.isEmpty() && k + 1 < end) {
                val next = rows[k + 1] ?: break
                if (next.text.isBlank() || next.bold == true || next.sketch == true || !next.text.startsWith("  ")) break
                join(sb, ScreenRow(rows[k]!!.text), ScreenRow(next.text), width)
                k++
            }
            for (i in head..k) rows[i]!!.actions.forEach { actionRows[it] = i }
            val m = TAGGED.matchEntire(sb)
            tag = m?.groupValues?.get(1)
            headline = (m?.groupValues?.get(2) ?: sb.toString()).trim()
            bodyFrom = k + 1
        }
        for (i in end until rows.size) rows[i]!!.actions.forEach { actionRows[it] = i }
        val body = fyiBody(rows, bodyFrom, end, width)
        val link = (listOfNotNull(headline) + body.map { it.text })
            .firstNotNullOfOrNull { NOTE_URL.find(it)?.value?.trimEnd('.', ',', ')') }
        return FyiParts(tag, headline, body, actionRows.keys.toList(), actionRows, link)
    }

    /** The explanation in rows [from] until [end]: titles, paragraphs with their lines joined, sketch lines as they are. */
    private fun fyiBody(rows: List<FyiRow?>, from: Int, end: Int, width: Int): List<FyiLine> {
        val out = mutableListOf<FyiLine>()
        var paragraph: StringBuilder? = null
        var prev: FyiRow? = null
        fun close() {
            paragraph?.let { out += FyiLine(FyiLine.Kind.TEXT, it.toString()) }
            paragraph = null
        }
        for (i in from until end) {
            val r = rows[i]
            when {
                r == null -> {
                    close()
                    if (out.lastOrNull()?.kind != FyiLine.Kind.MISSING) out += FyiLine(FyiLine.Kind.MISSING)
                }
                r.text.isBlank() -> {
                    close()
                    if (out.isNotEmpty() && out.last().kind != FyiLine.Kind.GAP) out += FyiLine(FyiLine.Kind.GAP)
                }
                r.sketch ?: looksSketched(r.text) -> {
                    close()
                    out += FyiLine(FyiLine.Kind.SKETCH, r.text.removePrefix("  ").trimEnd())
                }
                // A title starts a card, after a blank row, and may wrap.
                r.bold?.let { it && (prev?.text?.isBlank() != false || out.lastOrNull()?.kind == FyiLine.Kind.TITLE) }
                    ?: looksLikeTitle(rows, i, width) -> {
                    close()
                    out += FyiLine(FyiLine.Kind.TITLE, r.text.trim())
                }
                else -> {
                    val p = paragraph
                    if (p != null && prev != null && wraps(ScreenRow(prev.text), ScreenRow(r.text), width)) join(p, ScreenRow(prev.text), ScreenRow(r.text), width)
                    else {
                        close()
                        paragraph = StringBuilder(r.text.trim())
                    }
                }
            }
            prev = r
        }
        close()
        while (out.lastOrNull()?.kind == FyiLine.Kind.GAP) out.removeAt(out.lastIndex)
        return out
    }

    /** Without styles: box-drawing characters and arrows, or more indent than the cards' text has. */
    private fun looksSketched(text: String): Boolean =
        text.indexOfFirst { it != ' ' } > 2 || text.any { it in '─'..'╿' || it in '←'..'⇿' || it in '■'..'◿' }

    /** Without styles: a short line that starts a card and ends before the line had to wrap, without a full stop. */
    private fun looksLikeTitle(rows: List<FyiRow?>, i: Int, width: Int): Boolean {
        val text = rows[i]!!.text
        val next = rows.getOrNull(i + 1)
        val startsCard = rows.getOrNull(i - 1)?.text?.isBlank() == true
        return startsCard && next != null && next.text.isNotBlank() && !wraps(ScreenRow(text), ScreenRow(next.text), width) &&
            text.trimEnd().last() !in ".,;:!?)\"'…"
    }
}
