package com.jeffarese.rexmobile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.OpenInFull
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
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

internal sealed interface MarkdownBlock {
    data class Paragraph(val text: String) : MarkdownBlock
    data class Heading(val text: String) : MarkdownBlock
    data class ListLine(val marker: String, val text: String) : MarkdownBlock
    data class Code(val language: String, val text: String) : MarkdownBlock
}

private val listLine = Regex("""^\s*([-*+]|\d+[.)])\s+(.*)$""")
private val headingLine = Regex("""^ {0,3}#{1,6}(?:[ \t]+(.*))?$""")
private val headingClosing = Regex("""(?:^|[ \t]+)#+[ \t]*$""")
private val inlineToken = Regex("""`([^`\n]+)`|\*\*(.+?)\*\*|__([^\n]+?)__|\[([^\]\n]+)]\(([^)\n]+)\)""")

internal fun markdownBlocks(text: String): List<MarkdownBlock> = buildList {
    val buffer = StringBuilder()
    var fence = ""
    var language = ""
    fun flushParagraph() {
        if (buffer.isNotEmpty()) add(MarkdownBlock.Paragraph(buffer.toString()))
        buffer.clear()
    }
    for (line in text.lineSequence()) {
        val trimmed = line.trimStart()
        if (fence.isNotEmpty()) {
            if (trimmed.trimEnd().let { it.length >= fence.length && it.all { ch -> ch == fence[0] } }) {
                add(MarkdownBlock.Code(language, buffer.toString().removeSuffix("\n")))
                buffer.clear()
                fence = ""
            } else buffer.append(line).append('\n')
            continue
        }
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            flushParagraph()
            fence = trimmed.takeWhile { it == trimmed[0] }
            language = trimmed.drop(fence.length).trim().substringBefore(' ')
            continue
        }
        if (trimmed.startsWith('#')) {
            val heading = headingLine.matchEntire(line)
            if (heading != null) {
                flushParagraph()
                add(MarkdownBlock.Heading(heading.groupValues[1].replace(headingClosing, "").trimEnd()))
                continue
            }
        }
        val list = listLine.matchEntire(line)
        when {
            list != null -> {
                flushParagraph()
                val marker = list.groupValues[1]
                add(MarkdownBlock.ListLine(if (marker.length == 1) "•" else marker, list.groupValues[2]))
            }
            line.isBlank() -> flushParagraph()
            else -> {
                if (buffer.isNotEmpty()) buffer.append(' ')
                buffer.append(line.trim())
            }
        }
    }
    if (fence.isNotEmpty()) add(MarkdownBlock.Code(language, buffer.toString().removeSuffix("\n"))) else flushParagraph()
}

/** Annotation tag on inline code, so the chip behind it can be drawn from the text layout. */
private const val CHIP = "chip"
/** Thin spaces inside the chip give the code its side padding. */
private const val CHIP_PAD = " "

private fun AnnotatedString.Builder.appendInline(text: String, allowBold: Boolean = true) {
    var start = 0
    for (token in inlineToken.findAll(text)) {
        append(text, start, token.range.first)
        val (code, stars, underscores, label, _) = token.destructured
        when {
            code.isNotEmpty() -> {
                pushStringAnnotation(CHIP, "")
                // Non-breaking spaces: the Claude app moves a whole chip to the next line rather than splitting it.
                withStyle(ChatLook.inlineCode) { append(CHIP_PAD + code.replace(' ', '\u00a0') + CHIP_PAD) }
                pop()
            }
            label.isNotEmpty() -> append(label)
            allowBold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendInline(stars.ifEmpty { underscores }, allowBold = false) }
            else -> append(token.value)
        }
        start = token.range.last + 1
    }
    append(text, start, text.length)
}

@Composable
internal fun ChatMarkdown(text: String, modifier: Modifier = Modifier, style: TextStyle = ChatLook.body) {
    val blocks = remember(text) { markdownBlocks(text) }
    Column(modifier) {
        blocks.forEachIndexed { index, block ->
            if (index > 0) {
                // 4dp between list items, 7.5dp between other blocks and 8dp before code, as measured.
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
                is MarkdownBlock.Heading -> MarkdownLine(block.text, style.copy(fontWeight = FontWeight.Bold))
                // A 6dp dot 7.7dp in, the text at 18dp, as measured; numbered items keep their number.
                is MarkdownBlock.ListLine -> Row(Modifier.padding(start = 7.7.dp)) {
                    if (block.marker == "•") Box(Modifier.width(10.3.dp).height(with(LocalDensity.current) { style.lineHeight.toDp() }),
                        contentAlignment = Alignment.CenterStart) {
                        Box(Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(style.color))
                    } else Text(block.marker, Modifier.width(18.dp), style = style)
                    MarkdownLine(block.text, style)
                }
                is MarkdownBlock.Code -> ChatCodeBlock(block.language, block.text)
            }
        }
    }
}

@Composable
private fun MarkdownLine(text: String, style: TextStyle) {
    val annotated = remember(text) { buildAnnotatedString { appendInline(text) } }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val density = LocalDensity.current
    Text(
        annotated, style = style, onTextLayout = { layout = it },
        modifier = Modifier.drawBehind {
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

private val codeToken = Regex(
    """(//[^\n]*|#[^\n]*|/\*[\s\S]*?\*/)|("(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'|`(?:\\.|[^`\\])*`)|""" +
        """\b(\d+(?:\.\d+)?)\b|([A-Za-z_$][\w$]*)""",
)

/** A small highlighter: comments, strings, numbers, keywords, calls, object keys and type-like names. */
internal fun highlightCode(text: String): AnnotatedString = buildAnnotatedString {
    var start = 0
    for (match in codeToken.findAll(text)) {
        append(text, start, match.range.first)
        val (comment, string, number, word) = match.destructured
        val color = when {
            comment.isNotEmpty() -> if (comment.startsWith("#") && match.range.first > 0 && text[match.range.first - 1] != '\n' &&
                text.substring(text.lastIndexOf('\n', match.range.first - 1) + 1, match.range.first).isNotBlank()) null else commentColor
            // A quoted key, as in JSON, takes the key color.
            string.isNotEmpty() -> if (text.substring(match.range.last + 1).trimStart(' ').startsWith(":")) propertyColor else stringColor
            number.isNotEmpty() -> numberColor
            word in keywords -> keywordColor
            word in builtins -> typeColor
            else -> {
                val rest = text.substring(match.range.last + 1).trimStart(' ')
                when {
                    word.first().isUpperCase() -> typeColor
                    rest.startsWith("(") -> callColor
                    rest.startsWith(":") && !rest.startsWith("::") -> propertyColor
                    else -> null
                }
            }
        }
        if (color == null) append(match.value) else withStyle(SpanStyle(color = color)) { append(match.value) }
        start = match.range.last + 1
    }
    append(text, start, text.length)
}
