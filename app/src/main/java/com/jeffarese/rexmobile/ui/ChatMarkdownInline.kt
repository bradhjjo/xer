package com.jeffarese.rexmobile.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle

/** Annotation tag on inline code, so the chip behind it can be drawn from the text layout. */
internal const val CHIP = "chip"
private const val CHIP_PAD = " "
private const val ESCAPABLE = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"

private val linkSuffix = Regex("""\]\(((?:[^\s()]|\([^()\s]*\))++)(?:\s+"[^"]*")?\)""")
private val angleUrl = Regex("""<(https?://[^<>\s]+)>""", RegexOption.IGNORE_CASE)
private val bareUrl = Regex("""(?:https?://|www\.)[^\s<>\x60]+""", RegexOption.IGNORE_CASE)
private val lineBreaks = charArrayOf('\n', '\r', '\u0085', '\u2028', '\u2029')

private enum class Delimiter(val marker: String, val style: SpanStyle, val stop: Char? = null) {
    TripleStar("***", SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)),
    TripleUnderscore("___", TripleStar.style),
    DoubleStar("**", SpanStyle(fontWeight = FontWeight.Bold), '*'),
    DoubleUnderscore("__", DoubleStar.style, '*'),
    DoubleTilde("~~", SpanStyle(textDecoration = TextDecoration.LineThrough), '~'),
    Tilde("~", DoubleTilde.style, '~'),
    Star("*", SpanStyle(fontStyle = FontStyle.Italic), '*'),
    Underscore("_", Star.style, '*');

    fun opens(text: String, at: Int): Boolean {
        val next = text.getOrNull(at + marker.length) ?: return false
        return !next.isWhitespace() &&
            !(marker[0] == '_' && text.getOrNull(at - 1).isWord()) &&
            !(marker[0] == '~' && next == '~') &&
            !((this == Star || this == Underscore) && (next == '*' || next == '_')) &&
            text.startsWith(marker, at)
    }

    fun closes(text: String, at: Int): Boolean = !text[at - 1].isWhitespace() &&
        text.startsWith(marker, at) && (stop == null || text.getOrNull(at + marker.length) != stop)
}

private fun Char?.isWord() = this != null && (this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9' || this == '_')

private class Offsets {
    val positions = mutableListOf<Int>()
    private var cursor = 0

    fun atOrAfter(start: Int): Int {
        while (cursor < positions.size && positions[cursor] < start) cursor++
        return positions.getOrElse(cursor) { Int.MAX_VALUE }
    }
}

/** Index possible closers once, then advance each cursor only forward. No suffix scan per opener. */
private class InlineClosers(text: String) {
    val styles = Array(Delimiter.entries.size) { Offsets() }
    val ticks = mutableMapOf<Int, Offsets>()

    init {
        var i = 0
        while (i < text.length) {
            when (text[i]) {
                '`' -> {
                    val end = tickEnd(text, i)
                    ticks.getOrPut(end - i, ::Offsets).positions.add(i)
                    i = end
                    continue
                }
                '*', '_', '~' -> if (i > 0) {
                    for (delimiter in Delimiter.entries) {
                        if (delimiter.marker[0] == text[i] && delimiter.closes(text, i)) {
                            styles[delimiter.ordinal].positions.add(i)
                        }
                    }
                }
            }
            i++
        }
    }
}

private fun tickEnd(text: String, start: Int): Int {
    var end = start + 1
    while (end < text.length && text[end] == '`') end++
    return end
}

internal fun markdownInline(text: String): AnnotatedString = buildAnnotatedString { appendInline(text) }

private fun AnnotatedString.Builder.appendInline(text: String, allowLinks: Boolean = true, depth: Int = 0) {
    // Matched interiors at each depth are disjoint. Keep nested formatting, but bound total passes.
    if (depth >= 16) {
        append(text)
        return
    }
    val closers = InlineClosers(text)
    var lineEnd = -1
    var bracket = -1
    var suffix: MatchResult? = null
    var start = 0
    var i = 0
    while (i < text.length) {
        if (i > lineEnd) lineEnd = text.indexOfAny(lineBreaks, i).let { if (it < 0) text.length else it }
        var next = i + 1
        val char = text[i]
        when (char) {
            '\\' -> if (text.getOrNull(next)?.let { it in ESCAPABLE } == true) {
                append(text, start, i)
                append(text[next])
                start = ++next
            }
            '`' -> {
                val end = tickEnd(text, i)
                val length = end - i
                val close = closers.ticks[length]?.atOrAfter(end) ?: Int.MAX_VALUE
                if (close < lineEnd) {
                    append(text, start, i)
                    appendCodeChip(text.substring(end, close))
                    start = close + length
                    next = start
                } else next = end
            }
            '[' -> {
                if (bracket <= i) {
                    bracket = text.indexOf(']', next).let { if (it < 0) text.length else it }
                    suffix = null
                    if (bracket < text.length && text.getOrNull(bracket + 1) == '(') {
                        // All '[' before this bracket share the same suffix; try it just once.
                        suffix = linkSuffix.matchAt(text, bracket)
                    }
                }
                val link = suffix
                if (link != null && bracket > next && bracket < lineEnd) {
                    append(text, start, i)
                    appendLink(link.groupValues[1], allowLinks) {
                        appendInline(text.substring(next, bracket), allowLinks = false, depth = depth + 1)
                    }
                    start = link.range.last + 1
                    next = start
                }
            }
            '<' -> angleUrl.matchAt(text, i)?.let { link ->
                append(text, start, i)
                val destination = link.groupValues[1]
                appendLink(destination, allowLinks) { append(destination) }
                start = link.range.last + 1
                next = start
            }
            'h', 'H', 'w', 'W' -> {
                val previous = text.getOrNull(i - 1)
                if (!previous.isWord() && previous != '@' && previous != '.' && previous != '/') {
                    bareUrl.matchAt(text, i)?.let { link ->
                        append(text, start, i)
                        val bare = link.value
                        val destination = trimBareUrl(bare)
                        appendLink(destination, allowLinks) { append(destination) }
                        append(bare, destination.length, bare.length)
                        start = link.range.last + 1
                        next = start
                    }
                }
            }
            '*', '_', '~' -> for (delimiter in Delimiter.entries) {
                if (char != delimiter.marker[0] || !delimiter.opens(text, i)) continue
                val from = i + delimiter.marker.length
                val close = closers.styles[delimiter.ordinal].atOrAfter(from + 1)
                if (close >= lineEnd) continue
                append(text, start, i)
                withStyle(delimiter.style) { appendInline(text.substring(from, close), allowLinks, depth + 1) }
                start = close + delimiter.marker.length
                next = start
                break
            }
        }
        i = next
    }
    append(text, start, text.length)
}

private fun AnnotatedString.Builder.appendCodeChip(code: String) {
    val content = if (code.startsWith(' ') && code.endsWith(' ') && code.any { it != ' ' }) {
        code.drop(1).dropLast(1)
    } else code
    pushStringAnnotation(CHIP, "")
    // The chip moves to the next line as a unit.
    withStyle(ChatLook.inlineCode) { append(CHIP_PAD + content.replace(' ', '\u00a0') + CHIP_PAD) }
    pop()
}

private fun trimBareUrl(url: String): String {
    var end = url.length
    val open = url.count { it == '(' }
    var close = url.count { it == ')' }
    while (end > 0) {
        when (url[end - 1]) {
            '.', ',', ':', ';', '!', '?', '*', '~', ']' -> end--
            ')' -> {
                if (close <= open) break
                close--
                end--
            }
            else -> break
        }
    }
    return url.substring(0, end)
}

private fun AnnotatedString.Builder.appendLink(
    destination: String,
    allowLinks: Boolean,
    content: AnnotatedString.Builder.() -> Unit,
) {
    val url = if (allowLinks) safeMarkdownUrl(destination) else null
    if (url == null) content()
    else withLink(LinkAnnotation.Url(url, TextLinkStyles(
        style = SpanStyle(color = ChatLook.chipText, textDecoration = TextDecoration.Underline),
    )), content)
}
