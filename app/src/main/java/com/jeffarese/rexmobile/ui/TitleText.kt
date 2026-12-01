package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em

private const val BRAILLE_CELL = "braille-cell"
private val brailleRuns = Regex("[\u2800-\u28ff]+")
private val braillePlaceholder = Placeholder(0.7.em, 0.9.em, PlaceholderVerticalAlign.TextCenter)

@Composable
internal fun TitleText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    workingColor: Color? = null,
) {
    val inlineTitle = remember(text) { inlineBrailleTitle(text) }
    val mode = if (workingColor == null) TitleInk.Base else {
        val context = LocalContext.current
        titleInk(working = true, animationsOff = remember(context) { animationsOff(context) })
    }
    val shimmer = if (mode == TitleInk.AnimatedAccent) remember { TitleShimmer() } else null
    val titleModifier = shimmer?.modifier(modifier, workingColor!!) ?: modifier
    val titleColor = if (mode == TitleInk.StaticAccent) workingColor!! else color
    val onLayout = remember(shimmer) { shimmer?.let { it::onTextLayout } }
    if (inlineTitle == null) {
        Text(text, titleModifier, color = titleColor, fontSize = fontSize, fontWeight = fontWeight,
            maxLines = maxLines, overflow = overflow, onTextLayout = onLayout)
        return
    }
    val ambientColor = LocalContentColor.current
    val styleColor = LocalTextStyle.current.color
    val ink = titleColor.takeOrElse { styleColor.takeOrElse { ambientColor } }
    val cells = remember(ink) {
        mapOf(BRAILLE_CELL to InlineTextContent(braillePlaceholder) { BrailleCell(it.single(), ink) })
    }
    Text(inlineTitle, titleModifier, color = titleColor, fontSize = fontSize, fontWeight = fontWeight,
        maxLines = maxLines, overflow = overflow, inlineContent = cells, onTextLayout = onLayout ?: {})
}

// Use the surrounding text's metrics and preserve each original character as its alternate text.
// The sub-em box fits inside the title line instead of introducing the symbols font's metrics.
internal fun inlineBrailleTitle(text: String): AnnotatedString? {
    val first = brailleRuns.find(text) ?: return null
    return buildAnnotatedString {
        var end = 0
        for (run in generateSequence(first) { it.next() }) {
            append(text, end, run.range.first)
            for (cell in run.value) appendInlineContent(BRAILLE_CELL, cell.toString())
            end = run.range.last + 1
        }
        append(text, end, text.length)
    }
}

// Unicode dot numbers (bit indices), in row order: 1/4, 2/5, 3/6, 7/8.
private val dotBits = intArrayOf(0, 3, 1, 4, 2, 5, 6, 7)

internal fun brailleDotIsSet(cell: Char, row: Int, column: Int): Boolean =
    (cell.code - 0x2800) and (1 shl dotBits[row * 2 + column]) != 0

@Composable
private fun BrailleCell(cell: Char, ink: Color) {
    Canvas(Modifier.fillMaxSize()) {
        val em = size.height / 0.9f
        for (row in 0..3) for (column in 0..1) {
            if (brailleDotIsSet(cell, row, column)) {
                drawCircle(ink, radius = em * 0.07f, center = Offset(
                    center.x + (column - 0.5f) * em * 0.267f,
                    center.y + (row - 1.5f) * em * 0.25f,
                ))
            }
        }
    }
}

// Keep the title crossfade for real changes, not each frame of a spinner.
internal fun titleAnimationKey(text: String): String = brailleRuns.replace(text) { "\u2800".repeat(it.value.length) }
