package com.jeffarese.rexmobile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The chat draws an agent's Markdown the way the Claude app draws a Claude Code session, measured from
 * its screenshots at the same size: 16sp text on 21.6dp lines, inline code as an outlined chip, fenced
 * code under a header with the language, highlighted and wrapped rather than scrolled sideways.
 */
internal object ChatLook {
    val outside = Color(0xff0b0b0b)
    val panel = Color(0xff151515)
    val panelEdge = Color(0xff2c2c2c)
    val text = Color(0xfff5f5f3)
    val muted = Color(0xff9a9893)
    val icon = Color(0xffc2c2b8)
    val bubble = Color(0xff0d0d0d)
    val chip = Color(0xff262626)
    val chipEdge = Color(0xff3d3d3b)
    val chipText = Color(0xff73a5df)
    val codeHeader = Color(0xff0d0d0d)
    val codeBody = Color(0xff111111)
    val codeText = Color(0xffebecf0)
    val composer = Color(0xff222220)
    val composerEdge = Color(0xff42413d)
    val composerHint = Color(0xff97958e)
    val composerButton = Color(0xff2f2f2f)
    val plusIcon = Color(0xffe4e3e0)
    val micIcon = Color(0xffbcbcb2)
    val send = Color(0xff777777)
    val sendArrow = Color(0xff21211f)
    val error = Color(0xffffa9a9)
    val working = Color(0xffda7757)
    val turnDone = Color(0xff98958e)
    val workingShimmer = Color(0xffffb597)

    val body = TextStyle(fontSize = 14.5.sp, lineHeight = 21.6.sp, color = text)
    /** The Claude app draws its working verb and turn-done line a little larger than the transcript. */
    val workingLine = TextStyle(fontSize = 16.25.sp, lineHeight = 24.2.sp, color = working)
    val turnDoneLine = TextStyle(fontSize = 15.6.sp, lineHeight = 23.2.sp, color = turnDone)
    val code get() = TextStyle(fontFamily = RexFonts.monoFamily(), fontSize = 11.5.sp, lineHeight = 15.8.sp, color = codeText, fontFeatureSettings = NO_LIGATURES)
    val inlineCode get() = SpanStyle(fontFamily = RexFonts.monoFamily(), fontSize = 13.sp, color = chipText, fontFeatureSettings = NO_LIGATURES)
    /** JetBrains Mono joins => into one arrow; the Claude app shows the characters. */
    const val NO_LIGATURES = "liga 0, calt 0"
}

/** Annotation tag on inline code, so the chip behind it can be drawn from the text layout. */
private const val CHIP = "chip"
private const val CHIP_PAD = " "

// Inline regex alternatives retry overlapping delimiter runs. Cap their work on streamed text.
private const val MAX_INLINE_LENGTH = 2_048

private val inlineToken = Regex(
    """(?<escape>\\[!"#$%&'()*+,\-./:;<=>?@\[\]\\^_\x60{|}~])|""" +
        """(?<ticks>\x60+)(?!\x60)(?<code>.*?)\k<ticks>(?!\x60)|""" +
        """\[(?<label>[^\]\n]+)]\((?<target>(?:[^\s()]|\([^()\s]*\))++)(?:\s+"[^"]*")?\)|""" +
        """<(?<angle>https?://[^<>\s]+)>|""" +
        """(?<url>(?<![\w@./])(?:https?://|www\.)[^\s<>\x60]+)|""" +
        """(?<both>\*{3}|(?<!\w)_{3})(?!\s)(?<bolditalic>.+?)(?<!\s)\k<both>|""" +
        """(?<strong>\*{2}|(?<!\w)_{2})(?!\s)(?<bold>.+?)(?<!\s)\k<strong>(?!\*)|""" +
        """(?<strike>~~?)(?![~\s])(?<deleted>.+?)(?<!\s)\k<strike>(?!~)|""" +
        """(?<em>\*|(?<!\w)_)(?![\s*_])(?<italic>.+?)(?<!\s)\k<em>(?!\*)""",
    RegexOption.IGNORE_CASE,
)

private fun trimBareUrl(url: String): String {
    var end = url.length
    var open = url.count { it == '(' }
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

internal fun markdownInline(text: String): AnnotatedString = buildAnnotatedString { appendInline(text) }

private fun AnnotatedString.Builder.appendInline(text: String, allowLinks: Boolean = true, depth: Int = 0) {
    if (depth >= 16 || text.length > MAX_INLINE_LENGTH) {
        append(text)
        return
    }
    var start = 0
    for (token in inlineToken.findAll(text)) {
        append(text, start, token.range.first)
        fun group(name: String) = token.groups[name]?.value
        val code = group("code")
        val label = group("label")
        val angle = group("angle")
        val bare = group("url")
        when {
            group("escape") != null -> append(token.value[1])
            code != null -> {
                val content = if (code.startsWith(' ') && code.endsWith(' ') && code.any { it != ' ' }) {
                    code.drop(1).dropLast(1)
                } else code
                pushStringAnnotation(CHIP, "")
                // The chip moves to the next line as a unit.
                withStyle(ChatLook.inlineCode) { append(CHIP_PAD + content.replace(' ', '\u00a0') + CHIP_PAD) }
                pop()
            }
            label != null -> appendLink(group("target").orEmpty(), allowLinks) {
                appendInline(label, allowLinks = false, depth = depth + 1)
            }
            angle != null -> appendLink(angle, allowLinks) { append(angle) }
            bare != null -> {
                val destination = trimBareUrl(bare)
                appendLink(destination, allowLinks) { append(destination) }
                append(bare.drop(destination.length))
            }
            else -> {
                val (content, style) = when {
                    group("bolditalic") != null -> group("bolditalic") to SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
                    group("bold") != null -> group("bold") to SpanStyle(fontWeight = FontWeight.Bold)
                    group("deleted") != null -> group("deleted") to SpanStyle(textDecoration = TextDecoration.LineThrough)
                    else -> group("italic") to SpanStyle(fontStyle = FontStyle.Italic)
                }
                withStyle(style) { appendInline(content.orEmpty(), allowLinks, depth + 1) }
            }
        }
        start = token.range.last + 1
    }
    append(text, start, text.length)
}

private fun AnnotatedString.Builder.appendLink(
    destination: String,
    allowLinks: Boolean,
    content: AnnotatedString.Builder.() -> Unit,
) {
    val url = if (allowLinks) safeMarkdownUrl(destination) else null
    if (url == null) {
        content()
    } else {
        withLink(LinkAnnotation.Url(url, TextLinkStyles(
            style = SpanStyle(color = ChatLook.chipText, textDecoration = TextDecoration.Underline),
        )), content)
    }
}

@Composable
internal fun ChatMarkdown(text: String, modifier: Modifier = Modifier, style: TextStyle = ChatLook.body) {
    val blocks = remember(text) { markdownBlocks(text) }
    SelectionContainer(modifier) { MarkdownBlocks(blocks, style) }
}

private val headingScales = listOf(1.55f, 1.35f, 1.2f, 1.1f, 1f, 0.95f)

@Composable
private fun MarkdownBlocks(blocks: List<MarkdownBlock>, style: TextStyle) {
    Column {
        blocks.forEachIndexed { index, block ->
            if (index > 0) {
                val previous = blocks[index - 1]
                val gap = when {
                    block is MarkdownBlock.ListLine && previous is MarkdownBlock.ListLine -> 4.dp
                    block is MarkdownBlock.Code -> 8.dp
                    else -> 7.5.dp
                }
                Box(Modifier.height(gap))
            }
            when (block) {
                is MarkdownBlock.Paragraph -> MarkdownLine(block.text, style)
                is MarkdownBlock.Heading -> {
                    val scale = headingScales[block.level - 1]
                    MarkdownLine(block.text, style.copy(
                        fontSize = style.fontSize * scale,
                        lineHeight = style.lineHeight * scale.coerceAtLeast(1f),
                        fontWeight = FontWeight.Bold,
                    ))
                }
                is MarkdownBlock.ListLine -> Row(Modifier.padding(start = 7.7.dp)) {
                    val lineHeight = with(LocalDensity.current) { style.lineHeight.toDp() }
                    DisableSelection {
                        when {
                            block.checked != null -> Box(Modifier.width(21.dp).height(lineHeight),
                                contentAlignment = Alignment.CenterStart) {
                                val shape = RoundedCornerShape(3.dp)
                                Box(
                                    Modifier.size(14.dp).semantics { role = Role.Checkbox; toggleableState = ToggleableState(block.checked) }
                                        .clip(shape).background(if (block.checked) ChatLook.chipText else Color.Transparent)
                                        .border(1.dp, if (block.checked) ChatLook.chipText else ChatLook.muted, shape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (block.checked) Icon(Icons.Outlined.Check, null, Modifier.size(12.dp), tint = ChatLook.outside)
                                }
                            }
                            block.marker == "•" -> Box(Modifier.width(10.3.dp).height(lineHeight),
                                contentAlignment = Alignment.CenterStart) {
                                Box(Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(style.color))
                            }
                            else -> Text(block.marker, Modifier.widthIn(min = 18.dp).padding(end = 4.dp), style = style, softWrap = false)
                        }
                    }
                    if (block.blocks.isNotEmpty()) {
                        Column(Modifier.weight(1f)) { MarkdownBlocks(block.blocks, style) }
                    }
                }
                is MarkdownBlock.Code -> ChatCodeBlock(block.language, block.text)
                is MarkdownBlock.Quote -> Box(Modifier.drawBehind {
                    val stroke = 2.dp.toPx()
                    drawLine(ChatLook.muted, Offset(stroke / 2f, 0f), Offset(stroke / 2f, size.height), stroke)
                }.padding(start = 11.dp)) {
                    MarkdownBlocks(block.blocks, style.copy(color = ChatLook.muted))
                }
                is MarkdownBlock.Table -> {
                    MarkdownTable(block, style)
                    if (block.isTruncated) {
                        Text("Table truncated", Modifier.padding(top = 4.dp), style = style.copy(color = ChatLook.muted))
                    }
                }
                MarkdownBlock.Rule -> HorizontalDivider(color = ChatLook.panelEdge)
            }
        }
    }
}

@Composable
private fun MarkdownTable(table: MarkdownBlock.Table, style: TextStyle) {
    val headerStyle = style.copy(fontWeight = FontWeight.Bold)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val cells = remember(table) { table.rows.map { row -> row.map(::markdownInline) } }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val maxColumnWidth = (maxWidth * 0.65f).coerceIn(80.dp, 240.dp)
        val widths = remember(cells, measurer, density, maxColumnWidth, style) {
            table.alignments.indices.map { column ->
                val widest = cells.indices.maxOf { row ->
                    measurer.measure(cells[row][column], if (row == 0) headerStyle else style, softWrap = false).size.width
                }
                (with(density) { widest.toDp() } + 22.dp).coerceIn(64.dp, maxColumnWidth)
            }
        }
        val tableWidth = widths.fold(0.dp) { sum, width -> sum + width }
        val shape = RoundedCornerShape(6.dp)
        Row(Modifier.horizontalScroll(rememberScrollState()).clip(shape).border(1.dp, ChatLook.panelEdge, shape)) {
            Column {
                cells.forEachIndexed { rowIndex, row ->
                    if (rowIndex > 0) HorizontalDivider(Modifier.width(tableWidth), color = ChatLook.panelEdge)
                    Row(Modifier.background(if (rowIndex == 0) ChatLook.chip else Color.Transparent).drawBehind {
                        val stroke = 1.dp.toPx()
                        var x = 0f
                        for (column in 0 until widths.lastIndex) {
                            x += widths[column].roundToPx()
                            drawLine(ChatLook.panelEdge, Offset(x, 0f), Offset(x, size.height), stroke)
                        }
                    }) {
                        row.forEachIndexed { column, cell ->
                            val alignment = when (table.alignments[column]) {
                                ColumnAlignment.Left -> TextAlign.Start
                                ColumnAlignment.Center -> TextAlign.Center
                                ColumnAlignment.Right -> TextAlign.End
                            }
                            Box(Modifier.width(widths[column]).padding(horizontal = 10.dp, vertical = 5.dp)) {
                                MarkdownLine(cell, (if (rowIndex == 0) headerStyle else style).copy(textAlign = alignment),
                                    Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownLine(text: String, style: TextStyle) {
    val annotated = remember(text) { markdownInline(text) }
    MarkdownLine(annotated, style)
}

@Composable
private fun MarkdownLine(annotated: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val density = LocalDensity.current
    Text(
        annotated, style = style, onTextLayout = { layout = it },
        modifier = modifier.drawBehind {
            val result = layout ?: return@drawBehind
            val radius = CornerRadius(with(density) { 6.dp.toPx() })
            val stroke = with(density) { 1.dp.toPx() }
            for (chip in annotated.getStringAnnotations(CHIP, 0, annotated.length)) {
                chipBoxes(result, chip.start, chip.end).forEach { (topLeft, size) ->
                    drawRoundRect(ChatLook.chip, topLeft, size, radius)
                    drawRoundRect(ChatLook.chipEdge, topLeft + Offset(stroke / 2, stroke / 2),
                        Size(size.width - stroke, size.height - stroke), radius, style = Stroke(stroke))
                }
            }
        },
    )
}

/** One box per line the chip's text runs across, the height of the line's glyphs plus a little. */
private fun chipBoxes(layout: TextLayoutResult, start: Int, end: Int): List<Pair<Offset, Size>> {
    if (start >= end) return emptyList()
    val first = layout.getLineForOffset(start)
    val last = layout.getLineForOffset(end - 1)
    return (first..last).mapNotNull { line ->
        val from = maxOf(start, layout.getLineStart(line))
        val to = minOf(end, layout.getLineEnd(line, visibleEnd = true))
        if (from >= to) return@mapNotNull null
        val left = layout.getHorizontalPosition(from, usePrimaryDirection = true)
        val right = if (to == end) layout.getHorizontalPosition(to, usePrimaryDirection = true) else layout.getLineRight(line)
        val top = layout.getLineTop(line)
        val bottom = layout.getLineBottom(line)
        val inset = (bottom - top) * 0.06f
        Offset(left, top + inset) to Size(right - left, bottom - top - 2 * inset)
    }
}

@Composable
internal fun ChatCodeBlock(language: String, text: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var wide by remember { mutableStateOf(false) }
    val highlighted = remember(text, language) { highlightCode(text) }
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(ChatLook.codeBody)) {
        Row(
            Modifier.fillMaxWidth().background(ChatLook.codeHeader).height(40.dp).padding(start = 16.dp, end = 13.5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(language.ifBlank { "Text" }.replaceFirstChar { it.uppercase() }, Modifier.weight(1f),
                color = ChatLook.icon, fontSize = 14.sp)
            CodeHeaderIcon(Icons.Outlined.ContentCopy, "Copy code") { copyText(context, text) }
            CodeHeaderIcon(Icons.Outlined.OpenInFull, if (wide) "Wrap lines" else "Show long lines") { wide = !wide }
        }
        val body = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 15.dp)
        if (wide) Text(highlighted, Modifier.horizontalScroll(rememberScrollState()).then(body), style = ChatLook.code, softWrap = false)
        else Text(highlighted, body, style = ChatLook.code)
    }
}

@Composable
private fun CodeHeaderIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(35.dp).roundClickable(label, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = ChatLook.icon, modifier = Modifier.size(15.dp))
    }
}

internal fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Chat", text))
}

// Colors measured from the Claude app's code blocks.
private val keywordColor = Color(0xffc482e4)
private val stringColor = Color(0xff9fe070)
private val callColor = Color(0xff76b3f0)
private val numberColor = Color(0xff6de5e4)
private val propertyColor = Color(0xffe47a84)
private val typeColor = Color(0xffeead6c)
private val commentColor = Color(0xff9399a4)

private val keywords = setOf(
    "const", "let", "var", "function", "return", "if", "else", "for", "while", "do", "switch", "case", "break",
    "continue", "throw", "new", "try", "catch", "finally", "class", "extends", "import", "from", "export",
    "default", "async", "await", "yield", "typeof", "instanceof", "in", "of", "delete", "void", "this", "super",
    "true", "false", "null", "undefined", "def", "lambda", "pass", "raise", "with", "as", "elif", "None", "True",
    "False", "fun", "val", "when", "is", "object", "interface", "type", "enum", "struct", "impl", "fn", "pub",
    "use", "mod", "match", "self", "static", "public", "private", "protected", "package", "go", "func", "defer",
)
/** Builtins the Claude app shows in the type color, such as require. */
private val builtins = setOf("require", "module", "exports", "console", "process", "print", "len", "range")

private const val MAX_HIGHLIGHT_LINE_LENGTH = 2_048

private val codeToken = Regex(
    """(//[^\n]*|#[^\n]*|/\*[\s\S]*?\*/)|("(?:\\.|[^"\\\n])*+"|'(?:\\.|[^'\\\n])*+'|`(?:\\.|[^`\\])*+`)|""" +
        """\b(\d+(?:\.\d+)?)\b|([A-Za-z_$][\w$]*)""",
)

/** A small highlighter: comments, strings, numbers, keywords, calls, object keys and type-like names. */
internal fun highlightCode(text: String): AnnotatedString = buildAnnotatedString {
    // Preserve multiline tokens across ordinary lines; don't tokenize exceptionally long lines.
    var batchStart = 0
    var lineStart = 0
    while (lineStart < text.length) {
        val newline = text.indexOf('\n', lineStart)
        val lineEnd = if (newline < 0) text.length else newline
        val next = if (newline < 0) text.length else newline + 1
        if (lineEnd - lineStart > MAX_HIGHLIGHT_LINE_LENGTH) {
            if (batchStart < lineStart) appendHighlightedCode(text.substring(batchStart, lineStart))
            append(text, lineStart, next)
            batchStart = next
        }
        lineStart = next
    }
    if (batchStart < text.length) appendHighlightedCode(text.substring(batchStart))
}

private fun AnnotatedString.Builder.appendHighlightedCode(text: String) {
    fun nextNonSpace(offset: Int): Int {
        var index = offset
        while (index < text.length && text[index] == ' ') index++
        return index
    }

    var start = 0
    for (match in codeToken.findAll(text)) {
        append(text, start, match.range.first)
        val (comment, string, number, word) = match.destructured
        val color = when {
            comment.isNotEmpty() -> if (comment.startsWith("#") && match.range.first > 0 && text[match.range.first - 1] != '\n' &&
                text.substring(text.lastIndexOf('\n', match.range.first - 1) + 1, match.range.first).isNotBlank()) null else commentColor
            // A quoted key, as in JSON, takes the key color.
            string.isNotEmpty() -> if (text.getOrNull(nextNonSpace(match.range.last + 1)) == ':') propertyColor else stringColor
            number.isNotEmpty() -> numberColor
            word in keywords -> keywordColor
            word in builtins -> typeColor
            else -> {
                val next = nextNonSpace(match.range.last + 1)
                when {
                    word.first().isUpperCase() -> typeColor
                    text.getOrNull(next) == '(' -> callColor
                    text.getOrNull(next) == ':' && text.getOrNull(next + 1) != ':' -> propertyColor
                    else -> null
                }
            }
        }
        if (color == null) append(match.value) else withStyle(SpanStyle(color = color)) { append(match.value) }
        start = match.range.last + 1
    }
    append(text, start, text.length)
}
