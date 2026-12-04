package com.jeffarese.rexmobile.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke

/**
 * A ring around the whole canvas: a full [track], then [fraction] of [color] from the top, clockwise.
 * [inset] leaves room for a second ring and [stroke] is the line's width.
 */
internal fun DrawScope.drawUsageRing(fraction: Float, color: Color, track: Color, stroke: Float, inset: Float) {
    val topLeft = Offset(inset + stroke / 2, inset + stroke / 2)
    val s = Size(size.width - 2 * inset - stroke, size.height - 2 * inset - stroke)
    drawArc(track, 0f, 360f, false, topLeft, s, style = Stroke(stroke))
    if (fraction > 0f) drawArc(color, -90f, 360f * fraction, false, topLeft, s, style = Stroke(stroke, cap = StrokeCap.Round))
}
