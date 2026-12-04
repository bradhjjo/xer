package com.jeffarese.rexmobile.tts

import com.jeffarese.rexmobile.chat.MarkdownBlock
import com.jeffarese.rexmobile.chat.markdownBlocks
import java.lang.Character.UnicodeScript

// Possessive runs keep a long URL from recursing once per character in the regex engine.
private val link = Regex("""!?\[([^\]\n]*+)]\((?:[^()\n]++|\([^()\n]*+\))*+\)""")
private val url = Regex("""(?i)<?(?:[a-z][a-z0-9+.-]*://|mailto:|www\.)[^\s<>]+>?""")
private val inlineMarks = Regex("""[`*_~|#\\]+""")
private val listStart = Regex("""^ {0,3}(?:[-+*]|\d{1,9}[.)])\s+""")
private val fenceStart = Regex("""^ {0,3}(`{3,}|~{3,})(.*)$""")

internal fun readAloudText(markdown: String): String {
    // The render parser trims paragraphs. Remove indented code before that information is lost: at the top
    // level, and inside a list when a blank line is followed by a line four columns past the item's content.
    // List continuations and fenced content are left to the block parser.
    var fence: String? = null
    var listIndent = -1
    var listCode = false
    var blankBefore = false
    val source = markdown.lineSequence().map { line ->
        val current = fence
        val start = fenceStart.matchEntire(line.trimEnd('\r'))
        val blank = line.isBlank()
        val indent = line.indentWidth()
        val item = listStart.find(line)
        val kept = when {
            current != null -> {
                if (start != null && start.groupValues[1].first() == current.first() &&
                    start.groupValues[1].length >= current.length && start.groupValues[2].isBlank()) fence = null
                line
            }
            start != null && (start.groupValues[1].first() != '`' || '`' !in start.groupValues[2]) -> {
                fence = start.groupValues[1]
                line
            }
            listIndent >= 0 && !blank && indent >= listIndent + 4 && (blankBefore || listCode) -> { listCode = true; "" }
            item != null -> { listIndent = item.value.length; listCode = false; line }
            indent >= 4 && !blank -> if (listIndent >= 0) line else ""
            else -> {
                if (!blank) { listCode = false; if (indent == 0) listIndent = -1 }
                line
            }
        }
        blankBefore = blank
        kept
    }.joinToString("\n")
    fun text(blocks: List<MarkdownBlock>): Sequence<String> = blocks.asSequence().flatMap { block ->
        when (block) {
            is MarkdownBlock.Paragraph -> sequenceOf(block.text)
            is MarkdownBlock.Heading -> sequenceOf(block.text)
            is MarkdownBlock.ListLine -> text(block.blocks)
            is MarkdownBlock.Quote -> text(block.blocks)
            else -> emptySequence()
        }
    }
    return text(markdownBlocks(source)).map { raw ->
        val labels = link.replace(raw) { it.groupValues[1] }
        inlineMarks.replace(url.replace(labels, " "), "").trim()
    }.filter { it.hasSpeech() }.joinToString("\n")
}

/** Columns of leading whitespace, a tab reaching the next multiple of four. */
private fun String.indentWidth(): Int {
    var width = 0
    for (c in this) width = when (c) { ' ' -> width + 1; '\t' -> width + 4 - width % 4; else -> return width }
    return width
}

internal fun String.hasSpeech() = codePoints().anyMatch { Character.isLetterOrDigit(it) }
internal fun String.points() = codePointCount(0, length)

internal enum class SpeechLanguage(val tag: String, val cap: Int) { KO("ko", 120), EN("en", 300), NA("na", 120) }
internal data class SpeechChunk(val text: String, val language: SpeechLanguage)

internal fun speechLanguage(text: String): SpeechLanguage {
    var latin = false
    var other = false
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        i += Character.charCount(cp)
        if (Character.isLetter(cp)) when (UnicodeScript.of(cp)) {
            UnicodeScript.HANGUL -> return SpeechLanguage.KO
            UnicodeScript.LATIN -> latin = true
            else -> other = true
        }
    }
    return if (latin && !other) SpeechLanguage.EN else SpeechLanguage.NA
}

private val sentenceEnd = Regex("""[.!?。！？]+[”’」』\"')\]]*(?=\s|$)|[。！？]+[”’」』]*""")
private val abbreviation = Regex("""(?i)(?:^|\s)(?:dr|mr|mrs|ms|prof|sr|jr|st|etc|e\.g|i\.e|ph\.d|[a-z])\.$""")

internal fun speechChunks(text: String): Sequence<SpeechChunk> = sequence {
    var first = true
    for (paragraph in text.lineSequence()) {
        var start = 0
        val boundaries = sentenceEnd.findAll(paragraph).mapNotNull { match ->
            (match.range.last + 1).takeUnless { end ->
                match.value == "." && abbreviation.containsMatchIn(paragraph.substring(start, end))
            }
        } + sequenceOf(paragraph.length)
        var pending: SpeechChunk? = null
        for (end in boundaries) {
            val sentence = paragraph.substring(start, end).trim()
            start = end
            if (!sentence.hasSpeech()) continue
            val language = speechLanguage(sentence)
            var position = 0
            var remaining = sentence.points()
            while (position < sentence.length) {
                val cap = if (first) 80 else language.cap
                val split = if (remaining <= cap) sentence.length else {
                    val hard = sentence.offsetByCodePoints(position, cap)
                    position + cutAt(sentence.substring(position, hard), cap)
                }
                val part = sentence.substring(position, split).trim()
                remaining -= sentence.codePointCount(position, split)
                position = split
                while (position < sentence.length && sentence[position].isWhitespace()) { position++; remaining-- }
                if (!part.hasSpeech()) continue
                val previous = pending
                when {
                    first -> { yield(SpeechChunk(part, language)); first = false }
                    previous != null && previous.language == language && previous.text.points() + 1 + part.points() <= cap ->
                        pending = previous.copy(text = "${previous.text} $part")
                    else -> {
                        if (previous != null) yield(previous)
                        pending = SpeechChunk(part, language)
                    }
                }
            }
        }
        pending?.let { yield(it) }
    }
}

internal fun cutAt(text: String, cap: Int): Int {
    val hard = text.offsetByCodePoints(0, cap)
    val prefix = text.substring(0, hard)
    val comma = prefix.indexOfLast { it == ',' || it == '，' } + 1
    val space = prefix.indexOfLast { it.isWhitespace() }
    val minimum = text.offsetByCodePoints(0, (cap / 3).coerceAtLeast(1))
    return when {
        comma >= minimum -> comma
        space >= minimum -> space
        else -> hard
    }
}
