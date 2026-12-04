package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.terminal.emulator.TextStyle

/**
 * The colour and the dim and italic effects of a cell's style: what sets a description apart
 * from a label, where bold or underline may only mark a word inside one.
 */
internal fun look(style: Long): Long =
    TextStyle.decodeForeColor(style).toLong() shl 32 or
        (TextStyle.decodeEffect(style) and (TextStyle.CHARACTER_ATTRIBUTE_DIM or TextStyle.CHARACTER_ATTRIBUTE_ITALIC)).toLong()

/** True if [next] carries on [prev]'s text, because prev had no room left for next's first word. */
internal fun wraps(prev: ScreenRow, next: ScreenRow, width: Int): Boolean {
    val room = (prev.limit ?: width) - prev.text.length
    return next.text.trimStart().substringBefore(' ').length + 1 > room
}

/** Joins a wrapped line, without a space where a word too long for the line was broken. */
internal fun join(sb: StringBuilder, prev: ScreenRow, next: ScreenRow, width: Int) {
    val text = next.text.trim()
    val full = prev.text.length >= (prev.limit ?: width)
    val broken = full && sb.toString().substringAfterLast(' ').length + text.substringBefore(' ').length > (prev.limit ?: width) - next.indent
    if (!broken) sb.append(' ')
    sb.append(text)
}

// ---- Lines ----

private const val VERTICAL = "│┃║╎╏┆┇┊┋"
private const val RULE = "─━═╌╍┄┅┈┉-–—╭╮╯╰┌┐└┘├┤┬┴┼╔╗╚╝▔▁ "
private const val DASHED = "╌╍┄┅┈┉ "

/** A screen line with any box border and no-break spaces turned into spaces. */
internal class ScreenRow(raw: String) {
    val text: String
    /** The column of the line's right-hand border, if it had one. */
    val limit: Int?

    init {
        val chars = raw.replace(' ', ' ').toCharArray()
        val first = chars.indexOfFirst { it != ' ' }
        var right: Int? = null
        if (first >= 0 && chars[first] in VERTICAL) {
            chars[first] = ' '
            val last = chars.indexOfLast { it != ' ' }
            if (last > first && chars[last] in VERTICAL) {
                chars[last] = ' '
                right = last - 1
            }
        }
        text = String(chars).trimEnd()
        limit = right
    }

    val blank = text.isEmpty()
    val indent = text.indexOfFirst { it != ' ' }
    val rule = text.trim().let { t -> t.length >= 3 && t.all { it in RULE } }
    /** A rule with a title in it, such as Claude Code's input box with the session's name: "──── Fix the build ─". */
    val titledRule = !rule && text.trim().let { t ->
        t.length >= 6 && t.first() in RULE && t.last() in RULE && t.count { it in RULE } * 2 >= t.length
    }
    /** Text pushed to the right: more space before it than text, as Claude's hints over its input box. */
    val rightAligned = !blank && indent >= 8 && indent * 2 >= text.length
    /** A dashed rule, such as the ones Claude Code draws around a command or a file's text. */
    val dashed = rule && text.trim().all { it in DASHED }
}
