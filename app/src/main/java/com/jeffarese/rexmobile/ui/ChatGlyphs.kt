package com.jeffarese.rexmobile.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

private fun outline(
    name: String, path: String, width: Int = 20, height: Int = width, stroke: Float = 1.6f, autoMirror: Boolean = false,
): ImageVector = ImageVector.Builder(name, width.dp, height.dp, width.toFloat(), height.toFloat(), autoMirror = autoMirror).apply {
    addPath(
        pathData = PathParser().parsePathString(path).toNodes(),
        stroke = SolidColor(Color.White), strokeLineWidth = stroke,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    )
}.build()

internal val ChatBack = outline("Back", "M20.1 12H3.9m0 0 6.2-6.2M3.9 12l6.2 6.2", width = 24, stroke = 1.52f, autoMirror = true)
internal val ChatSend = outline("Send", "M10 18.1V1.9m0 0-6 6m6-6 6 6", stroke = 1.6f)
internal val ChatPlus = outline("Plus", "M10 2.2v15.6M2.1 10h15.8", stroke = 1.6f)
internal val ChatClose = outline("Close", "M1.2 1.2l17.6 17.6m0-17.6L1.2 18.8")
internal val ChatMore = outline("More", "M10 3.2v.01M10 10v.01M10 16.8v.01", stroke = 3f)
internal val ChatBubble = outline("Side chat", "M10 1.8a8.2 8.2 0 1 1-3.9 15.4L1.8 18.2 2.8 14A8.2 8.2 0 0 1 10 1.8Z")
internal val ChatTrash = outline("Delete",
    "M1.8 4.6h16.4M6.6 4.6V3q0-1.4 1.4-1.4h4q1.4 0 1.4 1.4v1.6M3.6 4.6l.9 11.8q.1 1.8 1.9 1.8h7.2q1.8 0 1.9-1.8l.9-11.8M8 8.6v5.6m4-5.6v5.6")
internal val ChatMic = outline("Microphone",
    "M10 .8a4.4 4.4 0 0 1 4.4 4.4v3.4a4.4 4.4 0 0 1-8.8 0V5.2A4.4 4.4 0 0 1 10 .8ZM1.7 8v.6a8.3 7 0 0 0 16.6 0V8M10 15.6v3.6", stroke = 1.52f)
internal val OutlinedStop = outline("Stop",
    "M2.5.8h7A1.7 1.7 0 0 1 11.2 2.5v7A1.7 1.7 0 0 1 9.5 11.2h-7A1.7 1.7 0 0 1 .8 9.5v-7A1.7 1.7 0 0 1 2.5.8Z",
    width = 12)
internal val ChatCopy = outline("Copy",
    "M4.7 3.3h4.9q1.1 0 1.1 1.1v4.7q0 1.1-1.1 1.1H4.7q-1.1 0-1.1-1.1V4.4q0-1.1 1.1-1.1ZM10.7 7.5h2.85q.9 0 .9 1v4.6q0 1-1 1H8.7q-1 0-1-1v-2.8",
    width = 17, stroke = 1.35f)
internal val OutlinedPlay = outline("Play",
    "M.9 1.7q0-1.25 1.1-.65l8.2 4.7q1 .75 0 1.5L2 12q-1.1.6-1.1-.65Z",
    width = 12, height = 13, stroke = 1.45f)
internal val ChatCheck = outline("Check", "M1.8 10.8 7.8 17.7 18.2 2.3")
internal val ChatChevron = outline("Chevron", "M.8 .8l4.2 3.9L.8 8.6", width = 6, height = 10, stroke = 1.4f)
internal val ChatCodeMode = outline("Code", "M6.5 5 1 11l5.5 6M15.5 5 21 11l-5.5 6M13.4 2 8.6 20", width = 22)
internal val ChatPlanMode = outline("Plan",
    "M5 20H3V2h10l4 4v6m-4-10v5h4M6 8h4m-4 4h5m-5 4h2m2 4 .6-3.1L17 10.5l2.5 2.5-6.4 6.4Z", width = 22)
internal val ChatAutoMode = outline("Auto", "M1 3.5 10 11l-9 7.5Zm10 0 9 7.5-9 7.5Z", width = 22)
/** Fitted to the Claude app's bypass-permissions icon: an even corner radius and a dot wider than the bar. */
internal val ChatWarning = outline("Warning",
    "M12.19 3.2 18.85 14.53A2.545 2.545 0 0 1 16.66 18.37H3.35A2.545 2.545 0 0 1 1.15 14.53L7.81 3.2A2.545 2.545 0 0 1 12.19 3.2Z" +
        "M10 7.33v3.13M9.57 13.88a.43 .43 0 1 0 .86 0a.43 .43 0 1 0-.86 0ZM10 13.88v.01",
    stroke = 1.65f)
