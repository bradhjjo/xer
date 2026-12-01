package com.jeffarese.rexmobile.ui

import java.net.URI

internal sealed interface MarkdownBlock {
    data class Paragraph(val text: String) : MarkdownBlock
    data class Heading(val text: String, val level: Int) : MarkdownBlock
    data class ListLine(val marker: String, val blocks: List<MarkdownBlock>, val checked: Boolean?) : MarkdownBlock
    data class Quote(val blocks: List<MarkdownBlock>) : MarkdownBlock
    data class Code(val language: String, val text: String) : MarkdownBlock
    data class Table(val rows: List<List<String>>, val alignments: List<ColumnAlignment>) : MarkdownBlock
    data object Rule : MarkdownBlock
}

internal enum class ColumnAlignment { Left, Center, Right }

private val listLine = Regex("""^( {0,3})([-*+]|\d{1,9}[.)])([ \t]+|$)(.*)$""")
private val taskMarker = Regex("""^\[([ xX])](?:[ \t]+|$)""")
private val headingLine = Regex("""^ {0,3}(#{1,6})(?:[ \t]+(.*))?$""")
private val headingClosing = Regex("""(?:^|[ \t]+)#+[ \t]*$""")
private val fenceOpening = Regex("""^( {0,3})(\x60{3,}|~{3,})(.*)$""")
private val quoteLine = Regex("""^ {0,3}>[ \t]?(.*)$""")
private val ruleLine = Regex("""^ {0,3}(?:(?:-[ \t]*){3,}|(?:\*[ \t]*){3,}|(?:_[ \t]*){3,})$""")
private val setextLine = Regex("""^ {0,3}(=+|-+)[ \t]*$""")
private val tableDelimiter = Regex(""":?-+:?""")

internal fun markdownBlocks(text: String): List<MarkdownBlock> = parseBlocks(text.splitToSequence('\n').map {
    it.removeSuffix("\r")
}.toList())

private fun parseBlocks(lines: List<String>, depth: Int = 0): List<MarkdownBlock> = buildList {
    if (depth >= 32) {
        add(MarkdownBlock.Paragraph(lines.joinToString("\n")))
        return@buildList
    }
    val paragraph = StringBuilder()
    fun flushParagraph() {
        if (paragraph.isNotEmpty()) add(MarkdownBlock.Paragraph(paragraph.toString()))
        paragraph.clear()
    }

    var index = 0
    while (index < lines.size) {
        val line = lines[index++]
        val heading = headingLine.matchEntire(line)
        val fence = fenceOpening.matchEntire(line)?.takeIf {
            it.groupValues[2][0] != '\u0060' || '\u0060' !in it.groupValues[3]
        }
        val quote = quoteLine.matchEntire(line)
        val item = listLine.matchEntire(line)
        val setext = setextLine.matchEntire(line)
        val header = if (paragraph.isEmpty() && '|' in line) tableCells(line) else emptyList()
        val delimiter = if (header.isNotEmpty() && index < lines.size) tableCells(lines[index]) else emptyList()
        when {
            fence != null -> {
                flushParagraph()
                val (indent, marker, info) = fence.destructured
                val body = mutableListOf<String>()
                while (index < lines.size) {
                    val codeLine = lines[index++]
                    val trimmed = codeLine.trim(' ', '\t')
                    if (codeLine.takeWhile { it == ' ' }.length <= 3 &&
                        trimmed.length >= marker.length && trimmed.all { it == marker[0] }
                    ) break
                    if (index == lines.size && codeLine.isEmpty()) break
                    body += codeLine.drop(minOf(indent.length, codeLine.takeWhile { it == ' ' }.length))
                }
                add(MarkdownBlock.Code(info.trim().takeWhile { !it.isWhitespace() }, body.joinToString("\n")))
            }
            heading != null -> {
                flushParagraph()
                add(MarkdownBlock.Heading(heading.groupValues[2].replace(headingClosing, "").trimEnd(), heading.groupValues[1].length))
            }
            quote != null -> {
                flushParagraph()
                val quoted = mutableListOf(quote.groupValues[1])
                while (index < lines.size) {
                    val next = quoteLine.matchEntire(lines[index]) ?: break
                    quoted += next.groupValues[1]
                    index++
                }
                add(MarkdownBlock.Quote(parseBlocks(quoted, depth + 1)))
            }
            header.size == delimiter.size && delimiter.isNotEmpty() && delimiter.all(tableDelimiter::matches) -> {
                index++
                val rows = mutableListOf(header)
                while (index < lines.size && '|' in lines[index] && !startsBlock(lines[index])) {
                    val cells = tableCells(lines[index++])
                    rows += List(header.size) { cells.getOrElse(it) { "" } }
                }
                val alignments = delimiter.map {
                    when {
                        it.startsWith(':') && it.endsWith(':') -> ColumnAlignment.Center
                        it.endsWith(':') -> ColumnAlignment.Right
                        else -> ColumnAlignment.Left
                    }
                }
                add(MarkdownBlock.Table(rows, alignments))
            }
            setext != null && paragraph.isNotEmpty() -> {
                add(MarkdownBlock.Heading(paragraph.toString(), if (setext.groupValues[1][0] == '=') 1 else 2))
                paragraph.clear()
            }
            ruleLine.matches(line) -> {
                flushParagraph()
                add(MarkdownBlock.Rule)
            }
            item != null -> {
                flushParagraph()
                val (indent, marker, spacing, content) = item.destructured
                val contentIndent = indent.length + marker.length + spacing.length.coerceAtLeast(1)
                val task = taskMarker.find(content)
                val body = mutableListOf(content.drop(task?.value?.length ?: 0))
                while (index < lines.size) {
                    val next = lines[index]
                    val leading = next.takeWhile { it == ' ' }.length
                    when {
                        next.isBlank() -> {
                            if (lines.getOrNull(index + 1)?.startsWith(" ".repeat(contentIndent)) != true) break
                            body += ""
                        }
                        leading >= contentIndent -> body += next.drop(contentIndent)
                        body.last().isNotBlank() && !startsBlock(next) -> body += next.trimStart()
                        else -> break
                    }
                    index++
                }
                add(MarkdownBlock.ListLine(
                    if (marker.length == 1) "•" else marker, parseBlocks(body, depth + 1),
                    task?.let { it.groupValues[1].equals("x", ignoreCase = true) },
                ))
            }
            line.isBlank() -> flushParagraph()
            else -> {
                if (paragraph.isNotEmpty()) paragraph.append(' ')
                paragraph.append(line.trim())
            }
        }
    }
    flushParagraph()
}

private fun startsBlock(line: String): Boolean = headingLine.matches(line) ||
    fenceOpening.matches(line) || quoteLine.matches(line) || ruleLine.matches(line) || listLine.matches(line)

private fun tableCells(line: String): List<String> {
    val cells = mutableListOf<String>()
    val cell = StringBuilder()
    val content = line.trim().removePrefix("|")
    var index = 0
    while (index < content.length) {
        val char = content[index++]
        when {
            char == '\\' && content.getOrNull(index) == '|' -> {
                cell.append('|')
                index++
            }
            char == '|' -> {
                cells += cell.toString().trim()
                cell.clear()
                if (index == content.length) return cells
            }
            else -> cell.append(char)
        }
    }
    cells += cell.toString().trim()
    return cells
}

internal fun safeMarkdownUrl(destination: String): String? {
    val candidate = if (destination.startsWith("www.", ignoreCase = true)) "https://$destination" else destination
    val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
    return candidate.takeIf {
        uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrEmpty()
    }
}
