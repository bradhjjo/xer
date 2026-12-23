package com.jeffarese.rexmobile.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

private fun outline(
    name: String, path: String, width: Int = 20, height: Int = width, stroke: Float = 1.6f,
): ImageVector = ImageVector.Builder(name, width.dp, height.dp, width.toFloat(), height.toFloat()).apply {
    addPath(
        pathData = PathParser().parsePathString(path).toNodes(),
        stroke = SolidColor(Color.White), strokeLineWidth = stroke,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    )
}.build()

internal val ChatPlus = outline("Plus", "M10 1.1v17.8M1.1 10h17.8", stroke = 1.8f)
internal val ChatClose = outline("Close", "M1.2 1.2l17.6 17.6m0-17.6L1.2 18.8")
internal val ChatMic = outline("Microphone",
    "M10 1a3.4 3.4 0 0 1 3.4 3.4v4.3a3.4 3.4 0 0 1-6.8 0V4.4A3.4 3.4 0 0 1 10 1ZM2.2 7.8v.8a7.8 6.6 0 0 0 15.6 0v-.8M10 15.2V19")
internal val OutlinedStop = outline("Stop",
    "M2.5.8h7A1.7 1.7 0 0 1 11.2 2.5v7A1.7 1.7 0 0 1 9.5 11.2h-7A1.7 1.7 0 0 1 .8 9.5v-7A1.7 1.7 0 0 1 2.5.8Z",
    width = 12)
internal val ChatCopy = outline("Copy",
    "M6.2 5.7h8.6q1.2 0 1.2 1.2v8q0 1.2-1.2 1.2H6.2Q5 16.1 5 14.9v-8q0-1.2 1.2-1.2ZM2 11.4H1.9Q.9 11.4.9 10.2v-8Q.9 1 2.1 1h8.2q1.2 0 1.2 1.2v.7",
    width = 17, stroke = 1.5f)
internal val OutlinedPlay = outline("Play",
    "M1.3 2.1q0-1.6 1.5-1l12.1 6.4q1.8 1 0 2L2.8 16q-1.5.6-1.5-1Z",
    width = 17)
internal val ChatCheck = outline("Check", "M1.8 10.8 7.8 17.7 18.2 2.3")
internal val ChatChevron = outline("Chevron", "M.9 1l4.2 4.5L.9 10", width = 6, height = 11, stroke = 1.4f)
internal val ChatCodeMode = outline("Code", "M6.5 5 1 11l5.5 6M15.5 5 21 11l-5.5 6M13.4 2 8.6 20", width = 22)
internal val ChatPlanMode = outline("Plan",
    "M5 20H3V2h10l4 4v6m-4-10v5h4M6 8h4m-4 4h5m-5 4h2m2 4 .6-3.1L17 10.5l2.5 2.5-6.4 6.4Z", width = 22)
internal val ChatAutoMode = outline("Auto", "M1 3.5 10 11l-9 7.5Zm10 0 9 7.5-9 7.5Z", width = 22)
/** Fitted to the Claude app's bypass-permissions icon: an even corner radius and a dot wider than the bar. */
internal val ChatWarning = outline("Warning",
    "M12.19 3.2 18.85 14.53A2.545 2.545 0 0 1 16.66 18.37H3.35A2.545 2.545 0 0 1 1.15 14.53L7.81 3.2A2.545 2.545 0 0 1 12.19 3.2Z" +
        "M10 7.33v3.13M9.57 13.88a.43 .43 0 1 0 .86 0a.43 .43 0 1 0-.86 0ZM10 13.88v.01",
    stroke = 1.65f)
