package com.jeffarese.rexmobile.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import com.jeffarese.rexmobile.model.TabThumbnail
import com.jeffarese.rexmobile.terminal.emulator.TextStyle

@Composable
internal fun TabThumbnailCanvas(screen: TabThumbnail, modifier: Modifier = Modifier) {
    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = 16f
        }
    }
    val cellWidth = remember(paint) { paint.measureText("X") }
    val rowHeight = remember(paint) { paint.fontSpacing }
    val baseline = remember(paint) { -paint.ascent() }
    Canvas(modifier) {
        val scale = maxOf(size.width / (screen.columns * cellWidth), size.height / (screen.rows * rowHeight))
        if (scale <= 0f) return@Canvas
        val canvas = drawContext.canvas.nativeCanvas
        val bg = screen.palette[if (screen.reverseVideo) TextStyle.COLOR_INDEX_FOREGROUND else TextStyle.COLOR_INDEX_BACKGROUND]
        canvas.save()
        canvas.clipRect(0f, 0f, size.width, size.height)
        canvas.drawColor(bg)
        canvas.scale(scale, scale)
        screen.lines.forEachIndexed { y, line ->
            val top = y * rowHeight
            if (top * scale >= size.height) return@forEachIndexed
            for (run in line) {
                val left = run.column * cellWidth
                if (left * scale >= size.width) break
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
                paint.isFakeBoldText = bold
                paint.textSkewX = if (effect has TextStyle.CHARACTER_ATTRIBUTE_ITALIC) -0.35f else 0f
                paint.isUnderlineText = underline
                paint.isStrikeThruText = strike
                val measured = paint.measureText(run.text)
                if (measured > 0f) {
                    paint.textScaleX = width / measured
                    canvas.drawText(run.text, left, top + baseline, paint)
                }
                if (overline) canvas.drawRect(left, top + 1f, left + width, top + 2f, paint)
            }
        }
        canvas.restore()
    }
}

private infix fun Int.has(flag: Int) = this and flag != 0
