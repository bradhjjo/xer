package com.jeffarese.rexmobile.ui

import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import com.jeffarese.rexmobile.model.Settings
import com.jeffarese.rexmobile.model.TabThumbnail
import com.jeffarese.rexmobile.terminal.TerminalGrid
import com.jeffarese.rexmobile.terminal.emulator.TextStyle

@Composable
internal fun TabThumbnailCanvas(
    screen: TabThumbnail, modifier: Modifier = Modifier, grid: TerminalGrid? = null,
    cursorColumn: Int? = null, cursorRow: Int? = null,
) {
    val fonts = if (grid == null) {
        val context = LocalContext.current
        val choice = Settings.readTerminalFont(context.getSharedPreferences("ui", Context.MODE_PRIVATE))
        remember(context, choice) { RexFonts.terminal(context, choice) }
    } else null
    val regular = grid?.typeface ?: checkNotNull(fonts).regular
    val boldTypeface = grid?.boldTypeface ?: fonts?.bold
    val paint = remember(grid, regular) {
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = regular
            textSize = grid?.textSize ?: 16f
        }
    }
    val cellWidth = grid?.cellWidth ?: remember(paint) { paint.measureText("X") }
    val rowHeight = grid?.rowHeight ?: remember(paint) { paint.fontSpacing }
    val baseline = if (grid == null) remember(paint) { -paint.ascent() } else rowHeight - grid.firstRowTop
    val contentRows = if (grid != null && cursorRow == null) remember(screen) {
        // A cached screen has no cursor: skip empty rows below its last line of text.
        screen.lines.indexOfLast { line -> line.any { it.text.isNotBlank() } } + 1
    } else screen.rows
    Canvas(modifier) {
        val scale = if (grid == null) {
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
        if (grid != null) {
            val visibleRows = ((size.height - grid.firstRowTop) / rowHeight).toInt().coerceAtLeast(1)
            val visibleColumns = ((size.width - 2 * grid.sidePadding) / cellWidth).toInt().coerceAtLeast(1)
            firstRow = minOf(cursorRow ?: contentRows, (contentRows - visibleRows).coerceAtLeast(0))
            // Keep the beginning of each line unless a known cursor would be off the right edge.
            firstColumn = cursorColumn?.let { (it - visibleColumns + 1).coerceAtLeast(0) } ?: 0
            val left = if (grid.centered) {
                ((size.width - screen.columns * cellWidth - 2) / 2).toInt().coerceAtLeast(grid.sidePadding)
            } else grid.sidePadding
            canvas.translate(left - firstColumn * cellWidth, grid.firstRowTop)
        }
        for (y in firstRow until screen.rows) {
            val top = (y - firstRow) * rowHeight
            if (top * scale + (grid?.firstRowTop ?: 0f) >= size.height) break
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
                val boldFace = boldTypeface?.takeIf { bold }
                paint.typeface = boldFace ?: regular
                paint.isFakeBoldText = bold && boldFace == null
                paint.textSkewX = if (effect has TextStyle.CHARACTER_ATTRIBUTE_ITALIC) -0.35f else 0f
                paint.isUnderlineText = underline
                paint.isStrikeThruText = strike
                val measured = paint.measureText(run.text)
                if (measured > 0f) {
                    val y = top + baseline
                    if (run.wide) {
                        // Keep a wide glyph's shape; shrink it uniformly only if it won't fit.
                        val fit = (width / measured).coerceAtMost(1f)
                        val x = left + (width - measured * fit) / 2f
                        if (fit < 1f) {
                            canvas.save()
                            canvas.scale(fit, fit, x, y)
                            canvas.drawText(run.text, x, y, paint)
                            canvas.restore()
                        } else {
                            canvas.drawText(run.text, x, y, paint)
                        }
                    } else {
                        paint.textScaleX = width / measured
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
