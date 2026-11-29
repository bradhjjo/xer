package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import com.jeffarese.rexmobile.model.TabThumbnail
import com.jeffarese.rexmobile.terminal.TerminalGrid
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import com.jeffarese.rexmobile.terminal.view.TerminalRenderer
import kotlin.math.abs
import kotlin.math.ceil

@Composable
internal fun TabThumbnailCanvas(
    screen: TabThumbnail, modifier: Modifier, grid: TerminalGrid,
    cursorColumn: Int? = null, cursorRow: Int? = null, fitToCard: Boolean = false,
) {
    val paint = remember(grid) { TerminalRenderer.textPaint(grid.textSize, grid.typeface) }
    val cellWidth = grid.cellWidth
    val rowHeight = grid.rowHeight
    val contentRows = if (!fitToCard && cursorRow == null) remember(screen) {
        // A cached screen has no cursor: skip empty rows below its last line of text.
        screen.lines.indexOfLast { line -> line.any { it.text.isNotBlank() } } + 1
    } else screen.rows
    Canvas(modifier) {
        val scale = if (fitToCard) {
            maxOf(size.width / (screen.columns * cellWidth), size.height / (screen.rows * rowHeight))
        } else 1f
        if (scale <= 0f) return@Canvas
        val canvas = drawContext.canvas.nativeCanvas
        val bg = screen.background
        canvas.save()
        canvas.clipRect(0f, 0f, size.width, size.height)
        canvas.drawColor(bg)
        canvas.scale(scale, scale)
        var firstRow = 0
        var firstColumn = 0
        if (!fitToCard) {
            val visibleRows = ((size.height - grid.firstRowTop) / rowHeight).toInt().coerceAtLeast(1)
            val visibleColumns = ((size.width - 2 * grid.sidePadding) / cellWidth).toInt().coerceAtLeast(1)
            firstRow = minOf(cursorRow ?: contentRows, (contentRows - visibleRows).coerceAtLeast(0))
            // Keep the beginning of each line unless a known cursor would be off the right edge.
            firstColumn = cursorColumn?.let { (it - visibleColumns + 1).coerceAtLeast(0) } ?: 0
            val left = grid.mirrorColumns?.let {
                (size.width.toInt() - ceil(it * cellWidth).toInt() - 2) / 2
            } ?: grid.sidePadding
            canvas.translate(left - firstColumn * cellWidth, grid.firstRowTop)
        }
        for (y in firstRow until screen.rows) {
            val top = (y - firstRow) * rowHeight
            if (top * scale + (if (fitToCard) 0f else grid.firstRowTop) >= size.height) break
            for (run in screen.lines[y]) {
                if (run.column + run.width <= firstColumn) continue
                val left = run.column * cellWidth
                if ((run.column - firstColumn) * cellWidth * scale >= size.width) break
                val width = run.width * cellWidth
                val effect = TextStyle.decodeEffect(run.style)
                var fg = TextStyle.decodeForeColor(run.style)
                val bold = effect has TextStyle.CHARACTER_ATTRIBUTE_BOLD || effect has TextStyle.CHARACTER_ATTRIBUTE_BLINK
                if (bold && fg in 0..7) fg += 8
                fg = screen.palette.getOrNull(fg) ?: fg
                var back = TextStyle.decodeBackColor(run.style).let { screen.palette.getOrNull(it) ?: it }
                if (screen.reverseVideo xor (effect has TextStyle.CHARACTER_ATTRIBUTE_INVERSE)) {
                    val swap = fg
                    fg = back
                    back = swap
                }
                paint.textScaleX = 1f
                if (back != bg) {
                    paint.color = back
                    canvas.drawRect(left, top, left + width, top + rowHeight, paint)
                }
                if (effect has TextStyle.CHARACTER_ATTRIBUTE_INVISIBLE) continue
                val underline = effect has TextStyle.CHARACTER_ATTRIBUTE_UNDERLINE
                val overline = effect has TextStyle.CHARACTER_ATTRIBUTE_OVERLINE
                val strike = effect has TextStyle.CHARACTER_ATTRIBUTE_STRIKETHROUGH
                if (!underline && !overline && !strike && run.text.isBlank()) continue
                paint.color = fg
                if (effect has TextStyle.CHARACTER_ATTRIBUTE_DIM) paint.alpha = 170
                val boldFace = grid.boldTypeface?.takeIf { bold }
                paint.typeface = boldFace ?: grid.typeface
                paint.isFakeBoldText = false
                paint.textSkewX = 0f
                val measured = paint.measureText(run.text)
                paint.isFakeBoldText = bold && boldFace == null
                paint.textSkewX = if (effect has TextStyle.CHARACTER_ATTRIBUTE_ITALIC) -0.35f else 0f
                paint.isUnderlineText = underline
                paint.isStrikeThruText = strike
                if (measured > 0f) {
                    val y = top + grid.baseline
                    if (fitToCard && run.wide) {
                        val fit = minOf(1f, width / measured)
                        val x = left + (width - measured * fit) / 2f
                        canvas.save()
                        canvas.scale(fit, fit, x, y)
                        canvas.drawText(run.text, x, y, paint)
                        canvas.restore()
                    } else if (abs(measured / cellWidth - run.width) > 0.01) {
                        // Match the live renderer's horizontal fit, keeping the baseline and height.
                        canvas.save()
                        canvas.scale(width / measured, 1f)
                        canvas.drawText(run.text, left * (measured / width), y, paint)
                        canvas.restore()
                    } else {
                        canvas.drawText(run.text, left, y, paint)
                    }
                }
                if (overline) canvas.drawRect(left, top + 1f, left + width, top + 2f, paint)
            }
        }
        canvas.restore()
    }
}

private infix fun Int.has(flag: Int) = this and flag != 0
