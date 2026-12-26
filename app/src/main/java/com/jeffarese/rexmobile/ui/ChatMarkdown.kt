package com.jeffarese.rexmobile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.chat.ColumnAlignment
import com.jeffarese.rexmobile.chat.MarkdownBlock
import com.jeffarese.rexmobile.chat.markdownBlocks

/*
 * The chat draws an agent's Markdown the way the Claude app draws a Claude Code session, measured from
 * its screenshots at the same size: wrapped body text, inline code on a subtle chip, and fenced
 * code under a header with the language, highlighted and wrapped rather than scrolled sideways.
 */
internal object ChatLook {
    val terminalBlurRadius = 6.5.dp
    val exitBlurRadius = 2.dp
    const val glassBubbleAlpha = 0.76f
    const val glassCodeAlpha = 0.76f
    const val glassComposerAlpha = 0.72f
    /** The densest blurred rows of terminal text measured 27% of their ink; leave room for Hangul and bold. */
    private const val BLURRED_INK = 0.35f

    fun glassScrimAlpha(palette: Palette, blurred: Boolean): Float {
        val minimum = if (blurred) 0.36f else 0.72f
        val darkInk = palette.textDim.luminance() < palette.bg.luminance()
        val worst = glassWorstInk(palette, blurred)
        var lower = minimum
        var upper = 1f
        fun readable(alpha: Float): Boolean {
            val bg = palette.bg.copy(alpha = alpha).compositeOver(worst)
            return Palette.contrast(palette.text, bg) >= Palette.READABLE &&
                Palette.contrast(palette.textDim, bg) >= Palette.READABLE &&
                (bg.luminance() > palette.textDim.luminance()) == darkInk
        }
        if (readable(minimum)) return minimum
        repeat(12) {
            val middle = (lower + upper) / 2f
            if (readable(middle)) upper = middle else lower = middle
        }
        return upper
    }

    private fun glassWorstInk(palette: Palette, blurred: Boolean): Color {
        // Blurred terminal text spreads its ink over the gaps around it. Sharp text keeps all of it.
        val ink = if (palette.textDim.luminance() < palette.bg.luminance()) Color.Black else Color.White
        return if (blurred) ink.copy(alpha = BLURRED_INK).compositeOver(palette.bg) else ink
    }

    fun glassContrastSurface(palette: Palette, blurred: Boolean): Color =
        palette.bg.copy(alpha = glassScrimAlpha(palette, blurred)).compositeOver(glassWorstInk(palette, blurred))

    // Shade toward neutral black only as much as these light surfaces require.
    private fun lightInk(color: Color, surfaces: List<Color>, ratio: Float): Color =
        if (Rex.palette.dark) color else Palette.legible(color, Color.Black, surfaces, ratio)

    private val defaultDark get() = Rex.palette === Palette.Default
    val outside get() = if (defaultDark) Color(0xFF0A0A0A) else lerp(Rex.bg, Color.Black, if (Rex.palette.dark) 0.15f else 0.06f)
    val panel get() = if (defaultDark) Color(0xFF181818) else Rex.bg
    val panelEdge get() = if (defaultDark) Color(0xFF2C2C2C) else Rex.divider
    val tableLine get() = if (defaultDark) Color(0xFF333333) else Rex.divider
    val text get() = if (defaultDark) Color(0xFFEFEFEF) else Rex.text
    val muted get() = if (defaultDark) Color(0xFF9D9D9D) else Rex.textDim
    val icon get() = muted
    /** Copy and play under an answer. */
    val turnAction get() = if (defaultDark) Color(0xFF888888) else icon
    val bubble get() = if (defaultDark) Color(0xFF1C2C44) else lerp(Rex.surfaceHigh, Rex.accent, 0.13f)
    val headerCell get() = if (defaultDark) Color(0xFF2E2E2E) else Rex.surfaceHigh
    val chip get() = if (defaultDark) Color(0xFF2B2B2B) else Rex.surfaceHigh
    val hairlineEdge get() = if (defaultDark) Color(0xFF3C3C3C) else panelEdge
    val chipText get() = activityLink
    val codeHeader get() = if (defaultDark) Color(0xFF0D0D0D) else Rex.surfaceHigh
    val codeBody get() = if (defaultDark) Color(0xFF111111) else Rex.surface
    val codeText get() = if (defaultDark) Color(0xFFEBECF0) else text
    val composer get() = if (defaultDark) Color(0xFF1F1F1F) else Rex.surfaceHigh
    val composerEdge get() = panelEdge
    val composerHint get() = muted
    val composerButton get() = when {
        defaultDark -> Color(0xFF303030)
        Rex.palette.dark -> headerCell
        else -> lerp(composer, text, 0.12f)
    }
    val menu get() = if (defaultDark) Color(0xFF2F2F2F) else Rex.surfaceHigh
    val sheet get() = panel
    val sheetCard get() = composer
    val actionFill get() = if (defaultDark) Color(0xFFFBFBFB) else if (Rex.palette.dark) text else Color(0xFF242424)
    val actionInk get() = if (Rex.palette.dark) Color(0xFF242424) else Color.White
    val warning get() = when {
        defaultDark -> Color(0xFFD39F4C)
        Rex.palette.dark -> Rex.blocked
        else -> Color(0xFF805000)
    }
    val bypassGlyph get() = if (defaultDark) Color(0xFFE3990B) else warning
    val success get() = Rex.done
    val commentColor get() = if (defaultDark) Color(0xFF9399A4) else muted
    val typeColor get() = if (defaultDark) Color(0xFFEEAD6C) else warning
    val propertyColor get() = if (defaultDark) Color(0xFFE47A84) else error
    val numberColor get() = if (defaultDark) Color(0xFF6DE5E4) else activityLink
    val callColor get() = if (defaultDark) Color(0xFF76B3F0) else activityLink
    val stringColor get() = if (defaultDark) Color(0xFF9FE070) else Rex.done
    val keywordColor get() = if (defaultDark) Color(0xFFC482E4) else Rex.accent
    val pillModel get() = if (defaultDark) Color(0xFFF8F7FA) else text
    val pillEffort get() = if (defaultDark) Color(0xFFC0C0C0) else muted
    val mic get() = if (defaultDark) Color(0xFFC3C3C3) else text
    val sendDisabled get() = if (defaultDark) Color(0xFF838383) else disabledText
    val usageRing get() = if (defaultDark) Color(0xFF247CDF) else activityLink
    val disabledFill get() = if (Rex.palette.dark) Color(0xFF363636) else Color(0xFFDDDDDD)
    val disabledText get() = if (Rex.palette.dark) Color(0xFFACACAC) else Color(0xFF626262)
    val error get() = Rex.error
    val activityLink get() = if (defaultDark) Color(0xFF74AEFE) else Rex.unseen
    val pickerSelectionText get() = lightInk(activityLink, listOf(sheetCard), Palette.READABLE)
    val pickerSelectionMark get() = lightInk(activityLink, listOf(sheetCard), 3f)
    fun acceptEditsGlyph(on: Color) = lightInk(Color(0xFFB89AE8), listOf(on), 3f)
    fun planGlyph(on: Color) = lightInk(Color(0xFF89BEA8), listOf(on), 3f)
    fun autoGlyph(on: Color) = lightInk(working, listOf(on), 3f)

    val working get() = if (defaultDark) Color(0xFFD97757) else Rex.working
    fun workingDots(glass: Boolean) = workingOnTranscript(glass, 3f)
    fun workingLabel(glass: Boolean) = workingOnTranscript(glass, Palette.READABLE)
    val sheetWorkingDot get() = lightInk(working, listOf(sheet), 3f)

    private fun workingOnTranscript(glass: Boolean, ratio: Float): Color {
        val palette = Rex.palette
        if (palette.dark) return working
        val surfaces = if (glass) listOf(
            glassContrastSurface(palette, blurred = true), glassContrastSurface(palette, blurred = false),
        ) else listOf(panel)
        return lightInk(working, surfaces, ratio)
    }
    val turnDone get() = muted

    /** The chat font from Settings, or null for the phone's own; the chat's text styles and [ChatFontScope] use it. */
    var font: FontFamily? by mutableStateOf(null)

    val body get() = TextStyle(fontFamily = font, fontSize = 14.5.sp, lineHeight = 20.3.sp, color = text)
    /** The Claude app draws its working verb and turn-done line a little larger than the transcript. */
    val workingLine get() = TextStyle(fontFamily = font, fontSize = 15.1.sp, lineHeight = 20.6.sp, color = working)
    /** Tool rows ("Ran 2 commands ›") are set about a tenth smaller than the transcript, as in the Claude app. */
    val toolLine get() = TextStyle(fontFamily = font, fontSize = 13.2.sp, lineHeight = 19.4.sp, color = muted)
    /** "Worked 39s" takes over the spinner's line, so it has the size of the spinner's message. */
    val turnDoneLine get() = toolLine.copy(color = turnDone)
    val code get() = TextStyle(fontFamily = RexFonts.monoFamily(), fontSize = 11.5.sp, lineHeight = 15.8.sp, color = codeText, fontFeatureSettings = NO_LIGATURES)
    val inlineCode get() = SpanStyle(fontFamily = RexFonts.monoFamily(), fontSize = 13.sp, color = if (defaultDark) Color(0xFF67ABF2) else activityLink, fontFeatureSettings = NO_LIGATURES)
    /** JetBrains Mono joins => into one arrow; the Claude app shows the characters. */
    const val NO_LIGATURES = "liga 0, calt 0"
}

/** Gives text inside, styled or not, the chat font from Settings. */
@Composable
internal fun ChatFontScope(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.merge(TextStyle(fontFamily = ChatLook.font)), content = content)
}

private val LocalGlassMarkdown = staticCompositionLocalOf { false }
private val LocalReadOnlyMarkdown = staticCompositionLocalOf { false }

@Composable
internal fun ChatMarkdown(
    text: String, modifier: Modifier = Modifier, style: TextStyle = ChatLook.body, readOnly: Boolean = false,
    glass: Boolean = false,
) {
    val blocks = remember(text) { markdownBlocks(text) }
    if (readOnly) CompositionLocalProvider(LocalReadOnlyMarkdown provides true) {
        Box(modifier) { MarkdownBlocks(blocks, style) }
    } else CompositionLocalProvider(LocalGlassMarkdown provides glass) {
        SelectionContainer(modifier) { MarkdownBlocks(blocks, style) }
    }
}

private val headingScales = listOf(1.55f, 1.35f, 1.2f, 1.1f, 1f, 0.95f)

@Composable
private fun MarkdownBlocks(blocks: List<MarkdownBlock>, style: TextStyle) {
    Column {
        blocks.forEachIndexed { index, block ->
            if (index > 0) {
                val previous = blocks[index - 1]
                val gap = when {
                    block is MarkdownBlock.ListLine && previous is MarkdownBlock.ListLine -> 5.8.dp
                    block is MarkdownBlock.Code -> 8.dp
                    else -> 15.dp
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
                is MarkdownBlock.ListLine -> Row(Modifier.padding(start = 7.4.dp)) {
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
                            block.marker == "•" -> Box(Modifier.width(10.6.dp).height(lineHeight),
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
                is MarkdownBlock.Table -> MarkdownTable(block, style)
                is MarkdownBlock.RawTable -> ChatCodeBlock("Markdown table", block.text, raw = true)
                MarkdownBlock.Rule -> HorizontalDivider(color = ChatLook.panelEdge)
            }
        }
    }
}

/** The space between a table's columns, and the least a wrapped column gets before the table is stacked instead. */
private val TABLE_GAP = 15.dp
private val TABLE_WRAPPED_MIN = 96.dp
/** The column names of a stacked table; its values start 96dp in. */
private val STACKED_NAME_WIDTH = 81.dp
/** Full line heights at a cell's top and bottom too, so that rows with and without code are as tall. */
private val TABLE_LINES = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/**
 * How wide each column of a table is in [room], from the widths its text takes on one line. Short columns keep
 * theirs and the long ones share what is left; room to spare goes to the last. Null when a table of three or more
 * columns would leave a wrapped one less than [wrappedMin].
 */
internal fun tableColumnWidths(natural: List<Int>, room: Int, wrappedMin: Int): List<Int>? {
    var left = room.coerceAtLeast(0)
    if (natural.sum() <= left) return natural.dropLast(1) + (left - natural.dropLast(1).sum())
    val widths = natural.toMutableList()
    val order = natural.indices.sortedBy { natural[it] }
    for ((done, column) in order.withIndex()) {
        val share = left / (order.size - done)
        if (natural[column] > share) {
            if (natural.size >= 3 && share < wrappedMin) return null
            widths[column] = share
        }
        left -= widths[column]
    }
    return widths
}

@Composable
private fun MarkdownTable(table: MarkdownBlock.Table, style: TextStyle) {
    val headerStyle = style.copy(fontWeight = FontWeight.SemiBold)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val readOnly = LocalReadOnlyMarkdown.current
    val cells = remember(table, readOnly) { table.rows.map { row -> row.map { markdownInline(it, links = !readOnly) } } }
    val columnCount = table.alignments.size
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val natural = remember(cells, measurer, density, style) {
            List(columnCount) { column ->
                // A pixel more, so that rounding to dp and back can't wrap the widest cell.
                1 + cells.indices.maxOf { row ->
                    measurer.measure(cells[row][column], if (row == 0) headerStyle else style, softWrap = false).size.width
                }
            }
        }
        val widths = with(density) {
            tableColumnWidths(natural, constraints.maxWidth - TABLE_GAP.roundToPx() * (columnCount - 1), TABLE_WRAPPED_MIN.roundToPx())
        }
        if (widths == null) {
            StackedTable(cells, style, headerStyle)
        } else {
            Column(Modifier.fillMaxWidth()) {
                cells.forEachIndexed { rowIndex, row ->
                    if (rowIndex > 0) HorizontalDivider(thickness = 0.65.dp, color = ChatLook.tableLine)
                    Row(
                        Modifier.fillMaxWidth().padding(
                            top = if (rowIndex == 0) 5.8.dp else 6.7.dp, bottom = if (rowIndex == cells.lastIndex) 5.dp else 6.7.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(TABLE_GAP),
                    ) {
                        row.forEachIndexed { column, cell ->
                            val alignment = when (table.alignments[column]) {
                                // As in the Claude app, a short last column ends at the table's edge.
                                ColumnAlignment.Auto ->
                                    if (column > 0 && column == columnCount - 1 && widths[column] >= natural[column]) TextAlign.End
                                    else TextAlign.Start
                                ColumnAlignment.Left -> TextAlign.Start
                                ColumnAlignment.Center -> TextAlign.Center
                                ColumnAlignment.Right -> TextAlign.End
                            }
                            MarkdownLine(
                                cell, (if (rowIndex == 0) headerStyle else style).copy(textAlign = alignment, lineHeightStyle = TABLE_LINES),
                                Modifier.width(with(density) { widths[column].toDp() }),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A table too wide for its columns: under each row's first cell in bold, a line for each other column with its name. */
@Composable
private fun StackedTable(cells: List<List<AnnotatedString>>, style: TextStyle, headerStyle: TextStyle) {
    val valueStyle = style.copy(lineHeightStyle = TABLE_LINES)
    val titleStyle = headerStyle.copy(lineHeightStyle = TABLE_LINES)
    val nameStyle = valueStyle.copy(fontSize = style.fontSize * 0.85f, color = ChatLook.icon)
    val header = cells.first()
    Column(Modifier.fillMaxWidth()) {
        if (header.first().isNotBlank()) {
            MarkdownLine(header.first(), nameStyle, Modifier.padding(top = 7.4.dp, bottom = 8.8.dp))
        }
        cells.drop(1).forEachIndexed { index, row ->
            if (index > 0 || header.first().isNotBlank()) HorizontalDivider(thickness = 0.65.dp, color = ChatLook.tableLine)
            Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                if (row.first().isNotBlank()) MarkdownLine(row.first(), titleStyle)
                for (column in 1 until row.size) {
                    Row(horizontalArrangement = Arrangement.spacedBy(TABLE_GAP)) {
                        MarkdownLine(header[column], nameStyle, Modifier.width(STACKED_NAME_WIDTH))
                        MarkdownLine(row[column], valueStyle, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownLine(text: String, style: TextStyle) {
    val readOnly = LocalReadOnlyMarkdown.current
    val annotated = remember(text, readOnly) { markdownInline(text, links = !readOnly) }
    MarkdownLine(annotated, style)
}

@Composable
private fun MarkdownLine(annotated: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier) {
    val chips = remember(annotated) { annotated.getStringAnnotations(CHIP, 0, annotated.length) }
    if (chips.isEmpty()) {
        RevealedText(annotated, modifier, style)
        return
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    RevealedText(
        annotated, style = style, onTextLayout = { layout = it },
        modifier = modifier.drawBehind {
            val result = layout ?: return@drawBehind
            val radius = CornerRadius(6.dp.toPx())
            val chipHeight = 19.3.dp.toPx()
            for (chip in chips) {
                drawChip(result, chip.start, chip.end, chipHeight, radius)
            }
        },
    )
}

/** Text whose lines take part in [chatAnswerReveal]. */
@Composable
private fun RevealedText(
    text: AnnotatedString, modifier: Modifier, style: TextStyle, softWrap: Boolean = true,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    val lines = LocalChatRevealLines.current
    val key = remember { Any() }
    Text(
        text, if (lines == null) modifier else modifier.onPlaced { lines.placed(key, it) }, style = style, softWrap = softWrap,
        onTextLayout = { lines?.laidOut(key, it); onTextLayout(it) },
    )
}

/** Paint each wrapped fragment behind its glyphs without adding to the line height. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawChip(
    layout: TextLayoutResult, start: Int, end: Int, height: Float, radius: CornerRadius,
) {
    if (start >= end) return
    for (line in layout.getLineForOffset(start)..layout.getLineForOffset(end - 1)) {
        val from = maxOf(start, layout.getLineStart(line))
        val to = minOf(end, layout.getLineEnd(line, visibleEnd = true))
        if (from >= to) continue
        // Bounding the fragment by its first and last glyph also works at a soft wrap.
        val first = layout.getBoundingBox(from)
        val last = layout.getBoundingBox(to - 1)
        val left = minOf(first.left, last.left)
        val right = maxOf(first.right, last.right)
        val top = layout.getLineTop(line)
        val bottom = layout.getLineBottom(line)
        val chipHeight = height.coerceAtMost(bottom - top)
        val offset = Offset(left, (top + bottom - chipHeight) / 2)
        val chipSize = Size(right - left, chipHeight)
        drawRoundRect(ChatLook.chip, offset, chipSize, radius)
        val edge = 0.5.dp.toPx()
        if (chipSize.width > edge) drawRoundRect(ChatLook.hairlineEdge,
            offset + Offset(edge / 2, edge / 2), Size(chipSize.width - edge, chipSize.height - edge),
            CornerRadius(radius.x - edge / 2), style = Stroke(edge))
    }
}

@Composable
internal fun ChatCodeBlock(language: String, text: String, modifier: Modifier = Modifier, raw: Boolean = false) {
    val context = LocalContext.current
    val readOnly = LocalReadOnlyMarkdown.current
    var wide by remember(raw) { mutableStateOf(raw) }
    val highlighted = remember(text, raw, Rex.palette) { if (raw) AnnotatedString(text) else highlightCode(text) }
    val glass = LocalGlassMarkdown.current
    val bodyColor = ChatLook.codeBody
    val headerColor = ChatLook.codeHeader
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
        .then(if (glass) Modifier else Modifier.background(bodyColor))) {
        Row(
            Modifier.fillMaxWidth().background(headerColor.copy(alpha = if (glass) ChatLook.glassCodeAlpha else 1f)).height(48.dp).padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(language.ifBlank { "Text" }.replaceFirstChar { it.uppercase() }, Modifier.weight(1f),
                color = ChatLook.icon, fontSize = 14.sp)
            CodeHeaderIcon(ChatCopy, "Copy code", if (readOnly) null else { { copyText(context, text) } })
            CodeHeaderIcon(Icons.Outlined.OpenInFull, if (wide) "Wrap lines" else "Show long lines", if (readOnly) null else { { wide = !wide } })
        }
        Box(if (glass) Modifier.fillMaxWidth().background(bodyColor.copy(alpha = ChatLook.glassCodeAlpha)) else Modifier) {
            val padding = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 15.dp)
            if (wide) RevealedText(highlighted, Modifier.horizontalScroll(rememberScrollState(), enabled = !readOnly).then(padding),
                style = ChatLook.code, softWrap = false)
            else RevealedText(highlighted, padding, style = ChatLook.code)
        }
    }
}

@Composable
private fun CodeHeaderIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: (() -> Unit)?) {
    Box(Modifier.size(34.dp, 48.dp).then(if (onClick == null) Modifier else Modifier.roundClickable(label, onClick = onClick)),
        contentAlignment = Alignment.Center) {
        Icon(icon, label.takeIf { onClick != null }, tint = ChatLook.icon, modifier = Modifier.size(17.dp))
    }
}

internal fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Chat", text))
}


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
private const val MAX_HIGHLIGHT_BLOCK_LENGTH = 256 * 1024

private val codeToken = Regex(
    """(//[^\n]*|#[^\n]*|/\*)|("(?:\\.|[^"\\\n])*+"|'(?:\\.|[^'\\\n])*+'|`(?:\\.|[^`\\])*+`)|""" +
        """\b(\d+(?:\.\d+)?)\b|([A-Za-z_$][\w$]*)""",
)

/** A small highlighter: comments, strings, numbers, keywords, calls, object keys and type-like names. */
internal fun highlightCode(text: String): AnnotatedString = buildAnnotatedString {
    if (text.length > MAX_HIGHLIGHT_BLOCK_LENGTH) {
        append(text)
        return@buildAnnotatedString
    }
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
    while (start < text.length) {
        val match = codeToken.find(text, start) ?: break
        val from = match.range.first
        append(text, start, from)
        val (comment, string, number, word) = match.destructured
        val end = if (comment == "/*") {
            // Consume the rest of the batch if unfinished instead of retrying at nested openers.
            val close = text.indexOf("*/", from + 2)
            if (close < 0) text.length else close + 2
        } else match.range.last + 1
        val color = when {
            comment.isNotEmpty() -> if (comment.startsWith("#") && match.range.first > 0 && text[match.range.first - 1] != '\n' &&
                text.substring(text.lastIndexOf('\n', match.range.first - 1) + 1, match.range.first).isNotBlank()) null else ChatLook.commentColor
            // A quoted key, as in JSON, takes the key color.
            string.isNotEmpty() -> if (text.getOrNull(nextNonSpace(match.range.last + 1)) == ':') ChatLook.propertyColor else ChatLook.stringColor
            number.isNotEmpty() -> ChatLook.numberColor
            word in keywords -> ChatLook.keywordColor
            word in builtins -> ChatLook.typeColor
            else -> {
                val next = nextNonSpace(match.range.last + 1)
                when {
                    word.first().isUpperCase() -> ChatLook.typeColor
                    text.getOrNull(next) == '(' -> ChatLook.callColor
                    text.getOrNull(next) == ':' && text.getOrNull(next + 1) != ':' -> ChatLook.propertyColor
                    else -> null
                }
            }
        }
        if (color == null) append(text, from, end) else withStyle(SpanStyle(color = color)) { append(text, from, end) }
        start = end
    }
    append(text, start, text.length)
}
