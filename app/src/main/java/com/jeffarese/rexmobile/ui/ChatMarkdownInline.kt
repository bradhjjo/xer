package com.jeffarese.rexmobile.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import com.jeffarese.rexmobile.chat.safeMarkdownUrl

/** Annotation tag on inline code, so the chip behind it can be drawn from the text layout. */
internal const val CHIP = "chip"
private const val CHIP_PAD = " "
private const val ESCAPABLE = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"

private val linkSuffix = Regex("""\]\(((?:[^\s()]|\([^()\s]*\))++)(?:\s+"[^"]*")?\)""")
private val angleUrl = Regex("""<(https?://[^<>\s]+)>""", RegexOption.IGNORE_CASE)
private val bareUrl = Regex("""(?:https?://|www\.)[^\s<>\x60]+""", RegexOption.IGNORE_CASE)
private val lineBreaks = charArrayOf('\n', '\r', '\u0085', '\u2028', '\u2029')

private enum class Delimiter(val marker: String, val style: SpanStyle) {
    TripleStar("***", SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)),
    TripleUnderscore("___", TripleStar.style),
    DoubleStar("**", SpanStyle(fontWeight = FontWeight.Bold)),
    DoubleUnderscore("__", DoubleStar.style),
    DoubleTilde("~~", SpanStyle(textDecoration = TextDecoration.LineThrough)),
    Tilde("~", DoubleTilde.style),
    Star("*", SpanStyle(fontStyle = FontStyle.Italic)),
    Underscore("_", Star.style);
}

private data class Flanks(val opens: Boolean, val closes: Boolean)

/** CommonMark flanking is based on the characters outside the entire run, not each marker. */
private fun flanks(text: String, start: Int, end: Int): Flanks {
    val before = if (start == 0) ' '.code else text.codePointBefore(start)
    val after = if (end == text.length) ' '.code else text.codePointAt(end)
    val beforeSpace = before.isMarkdownSpace()
    val afterSpace = after.isMarkdownSpace()
    val beforePunct = before.isMarkdownPunctuation()
    val afterPunct = after.isMarkdownPunctuation()
    val left = !afterSpace && (!afterPunct || beforeSpace || beforePunct)
    val right = !beforeSpace && (!beforePunct || afterSpace || afterPunct)
    return if (text[start] == '_') Flanks(left && (!right || beforePunct), right && (!left || afterPunct))
    else Flanks(left, right)
}

private fun Int.isMarkdownSpace() = this == '\t'.code || this == '\n'.code || this == '\u000c'.code ||
    this == '\r'.code || Character.getType(this) == Character.SPACE_SEPARATOR.toInt()

private fun Int.isMarkdownPunctuation(): Boolean = (this < 128 && toChar() in ESCAPABLE) ||
    when (Character.getType(this)) {
        Character.CONNECTOR_PUNCTUATION.toInt(), Character.DASH_PUNCTUATION.toInt(),
        Character.START_PUNCTUATION.toInt(), Character.END_PUNCTUATION.toInt(),
        Character.INITIAL_QUOTE_PUNCTUATION.toInt(), Character.FINAL_QUOTE_PUNCTUATION.toInt(),
        Character.OTHER_PUNCTUATION.toInt(), Character.MATH_SYMBOL.toInt(), Character.CURRENCY_SYMBOL.toInt(),
        Character.MODIFIER_SYMBOL.toInt(), Character.OTHER_SYMBOL.toInt() -> true
        else -> false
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

/** Index closers once, then advance each cursor only forward. Code spans and escapes own their
 * input before emphasis can see it. Never scan a suffix for each unmatched opener. */
private class InlineClosers(text: String) {
    val styles = Array(Delimiter.entries.size) { Offsets() }
    val codeClose = IntArray(text.length) { -1 }

    init {
        val ticks = mutableMapOf<Int, Offsets>()
        var i = 0
        while (i < text.length) {
            if (text[i] == '`') {
                val end = runEnd(text, i)
                ticks.getOrPut(end - i, ::Offsets).positions.add(i)
                i = end
            } else i++
        }
        i = 0
        var lineEnd = -1
        while (i < text.length) {
            if (i > lineEnd) lineEnd = endOfLine(text, i)
            when (text[i]) {
                '\\' -> if (text.getOrNull(i + 1)?.let { it in ESCAPABLE } == true) i++
                '`' -> {
                    val end = runEnd(text, i)
                    val length = end - i
                    val close = ticks[length]?.atOrAfter(end) ?: Int.MAX_VALUE
                    if (close < lineEnd) {
                        codeClose[i] = close
                        i = close + length
                    } else i = end
                    continue
                }
                '*', '_', '~' -> {
                    val end = runEnd(text, i)
                    val delimiter = delimiterFor(text[i], end - i)
                    if (delimiter != null && flanks(text, i, end).closes) styles[delimiter.ordinal].positions.add(i)
                    i = end
                    continue
                }
            }
            i++
        }
    }
}

private fun endOfLine(text: String, start: Int) = text.indexOfAny(lineBreaks, start).let { if (it < 0) text.length else it }

private fun runEnd(text: String, start: Int): Int {
    var end = start + 1
    while (end < text.length && text[end] == text[start]) end++
    return end
}

private fun delimiterFor(marker: Char, length: Int) = Delimiter.entries.firstOrNull {
    it.marker[0] == marker && it.marker.length == length
}

internal fun markdownInline(text: String, links: Boolean = true): AnnotatedString =
    buildAnnotatedString { appendInline(text, allowLinks = links) }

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
        if (i > lineEnd) lineEnd = endOfLine(text, i)
        var next = i + 1
        val char = text[i]
        when (char) {
            '\\' -> if (text.getOrNull(next)?.let { it in ESCAPABLE } == true) {
                append(text, start, i)
                append(text[next])
                start = ++next
            }
            '`' -> {
                val end = runEnd(text, i)
                val close = closers.codeClose[i]
                if (close >= 0) {
                    append(text, start, i)
                    appendCodeChip(text.substring(end, close))
                    start = close + end - i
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
            '*', '_', '~' -> {
                val from = runEnd(text, i)
                next = from
                val delimiter = delimiterFor(char, from - i)
                if (delimiter != null && flanks(text, i, from).opens) {
                    val close = closers.styles[delimiter.ordinal].atOrAfter(from + 1)
                    if (close < lineEnd) {
                        append(text, start, i)
                        withStyle(delimiter.style) { appendInline(text.substring(from, close), allowLinks, depth + 1) }
                        start = close + delimiter.marker.length
                        next = start
                    }
                }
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
    withStyle(ChatLook.inlineCode) {
        val padding = SpanStyle(textGeometricTransform = TextGeometricTransform(scaleX = 1.8f))
        withStyle(padding) { append(CHIP_PAD) }
        append(content.replace(' ', '\u00a0'))
        withStyle(padding) { append(CHIP_PAD) }
    }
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
