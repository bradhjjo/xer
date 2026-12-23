package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.chat.ChatImage
import com.jeffarese.rexmobile.chat.ChatImageSource
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.chat.ChatTool
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

private val sheetRule get() = ChatLook.panelEdge
private val sheetHandle get() = ChatLook.panelEdge
private val sheetCode get() = ChatLook.sheetCard
private val sheetSubtle get() = ChatLook.muted
private val sheetMono get() = ChatLook.code.copy(fontSize = 11.5.sp, lineHeight = 16.5.sp, letterSpacing = 0.sp)

@Composable
internal fun ChatToolSheet(
    tools: List<ChatTool>,
    thumbnails: List<ChatImage?> = emptyList(),
    images: ChatImageSource? = null,
    thinking: Boolean = false,
    summary: String? = null,
    onDismiss: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { keyboard?.hide() }
    var selected by rememberSaveable { mutableIntStateOf(-1) }
    val detail = tools.getOrNull(selected)
    if (tools.isEmpty() && !thinking) return
    val title = summary ?: when {
        tools.isEmpty() -> "Working"
        tools.map(::toolKind).distinct().size > 1 -> "Summary"
        else -> toolRowLabel(tools).orEmpty()
    }
    ToolSheetFrame(title, null, sheetSubtle, onDismiss,
        scrim = if (detail == null) ToolSheetScrim else Color.Transparent) {
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(tools) { index, tool ->
                ToolGroupRow(tool, thumbnails.getOrNull(index), images, index > 0,
                    index < tools.lastIndex || thinking) { selected = index }
            }
            if (thinking) item {
                Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(6.dp).background(ChatLook.sheetWorkingDot, RoundedCornerShape(50)))
                    }
                    Text("Thinking", style = ChatLook.toolLine)
                }
            }
        }
    }
    if (detail != null) ToolDetailSheet(detail) { selected = -1 }
}

/** The shells behind "1 running task". Agents and feeds that don't report them get the terminal as an explicit choice. */
@Composable
internal fun BackgroundTaskSheet(tasks: List<ChatItem>, running: Boolean, onTerminal: () -> Unit, onDismiss: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { keyboard?.hide() }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val detail = tasks.firstOrNull { it.id == selected }?.tool
    ToolSheetFrame("Running tasks", null, sheetSubtle, onDismiss,
        scrim = if (detail == null) ToolSheetScrim else Color.Transparent) {
        if (tasks.isEmpty()) Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (running) "Task details aren’t available here." else "No tasks are running.",
                style = ChatLook.body.copy(color = ChatLook.muted))
            if (running) TextButton(onClick = onTerminal) { Text("Terminal view", color = ChatLook.chipText, fontSize = 16.sp) }
        } else LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(tasks, key = { _, task -> task.id }) { index, task ->
                ToolGroupRow(task.tool ?: return@itemsIndexed, null, null, index > 0, index < tasks.lastIndex) { selected = task.id }
            }
        }
    }
    // The call itself completed when the shell detached; its output only says so.
    if (detail != null) ToolDetailSheet(detail.copy(status = "running", output = null, outputDetail = null, outputTruncated = false)) {
        selected = null
    }
}

private val ToolSheetScrim = Color.Black.copy(alpha = 0.32f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolSheetFrame(
    title: String,
    subtitle: String?,
    subtitleColor: Color,
    onDismiss: () -> Unit,
    scrim: Color = ToolSheetScrim,
    body: @Composable ColumnScope.() -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Match the reference's roughly 345dp of sheet on a phone, without crowding shorter windows.
    val height = (LocalConfiguration.current.screenHeightDp * 0.444f).dp.coerceIn(168.dp, 420.dp)
    ChatModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        shape = RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp),
        containerColor = ChatLook.panel,
        contentColor = ChatLook.text,
        scrimColor = scrim,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = {
            Box(Modifier.fillMaxWidth().height(16.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp, 5.dp).background(sheetHandle, RoundedCornerShape(50)))
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().height(height - 16.dp)) {
            Box(Modifier.fillMaxWidth().height(48.dp)) {
                IconButton(onClick = onDismiss, Modifier.align(Alignment.CenterStart).padding(start = 14.dp)
                    .semantics { contentDescription = "Close tool sheet" }) {
                    Canvas(Modifier.size(15.dp)) {
                        drawLine(ChatLook.text, Offset.Zero, Offset(size.width, size.height), 1.5.dp.toPx(), StrokeCap.Round)
                        drawLine(ChatLook.text, Offset(0f, size.height), Offset(size.width, 0f), 1.5.dp.toPx(), StrokeCap.Round)
                    }
                }
                Column(Modifier.align(Alignment.Center).padding(start = 62.dp, end = 62.dp, bottom = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(title, style = TextStyle(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) Text(subtitle, style = TextStyle(fontSize = 13.5.sp, lineHeight = 19.sp), color = subtitleColor,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            SheetDivider()
            body()
        }
        Spacer(Modifier.fillMaxWidth().windowInsetsBottomHeight(WindowInsets.navigationBars))
    }
}

@Composable
private fun SheetDivider() = HorizontalDivider(thickness = Dp.Hairline, color = sheetRule)

@Composable
private fun ToolGroupRow(
    tool: ChatTool, thumbnail: ChatImage?, images: ChatImageSource?,
    continuesAbove: Boolean, continuesBelow: Boolean, onClick: () -> Unit,
) {
    val kind = toolKind(tool)
    val rule = ChatLook.icon.copy(alpha = 0.45f)
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 58.dp).drawBehind {
                val x = 30.dp.toPx()
                val middle = size.height / 2
                if (continuesAbove) drawLine(rule, Offset(x, 0f), Offset(x, middle - 12.dp.toPx()), strokeWidth = 1.dp.toPx())
                if (continuesBelow) drawLine(rule, Offset(x, middle + 12.dp.toPx()), Offset(x, size.height), strokeWidth = 1.dp.toPx())
            }.padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            Icon(kind.icon, null, Modifier.size(20.dp), tint = ChatLook.text)
        }
        val label = if (kind == ToolKind.READ) toolSubject(tool).takeIf(String::isNotBlank)?.let { "Read $it" } else null
        val display = label ?: tool.description?.takeIf(String::isNotBlank)
            ?: toolSubject(tool).ifBlank { toolRowLabel(listOf(tool)) ?: tool.name }
        Text(display, Modifier.weight(1f).padding(horizontal = 8.dp), style = ChatLook.body,
            fontSize = 15.5.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (thumbnail != null) Box(
            Modifier.size(72.dp, 46.dp).clip(RoundedCornerShape(10.dp)).background(ChatLook.chip),
            contentAlignment = Alignment.Center,
        ) {
            AttachmentImage(images, thumbnail, original = false, label = "Tool image")
        }
        ToolChevron()
    }
}

@Composable
internal fun ToolDetailSheet(tool: ChatTool, onDismiss: () -> Unit) {
    val kind = toolKind(tool)
    val command = kind == ToolKind.COMMAND || (tool.kind == null && isCommandTool(tool.name))
    val path = kind == ToolKind.READ || kind == ToolKind.EDIT
    val input = tool.inputDetail ?: tool.input?.takeIf { it.isNotBlank() }
    val inlineInput = !command && !tool.inputTruncated && (tool.inputDetail == null ||
        (path && input != null && input.length <= 240 &&
            input.none { it == '\r' || it == '\n' || it == '\t' }))
    val inputLines = rememberToolLines(if (inlineInput) null else input)
    val output = tool.outputDetail ?: tool.output
    val outputLines = rememberToolLines(output,
        numberedRead = kind == ToolKind.READ && tool.status == "completed",
        truncated = tool.outputTruncated)
    ToolSheetFrame(tool.name, toolStatusLabel(tool.status), toolStatusColor(tool.status), onDismiss) {
        if (inlineInput && input != null) {
            Box(Modifier.fillMaxWidth().height(32.dp).padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart) {
                if (path) ToolPath(input)
                else Text(input, style = sheetMono, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            SheetDivider()
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (!inlineInput && input != null) {
                item(key = "input-label") {
                    ToolSectionLabel(if (command) "Command" else "Input", tool.inputTruncated)
                }
                toolCode("input", inputLines)
            }
            if (tool.outputTruncated || (!inlineInput && input != null && output != null)) {
                item(key = "output-label") { ToolSectionLabel("Output", tool.outputTruncated) }
            }
            toolCode("output", outputLines)
        }
    }
}

@Composable
private fun ToolSectionLabel(label: String, truncated: Boolean) {
    Text(if (truncated) "$label truncated (16 KiB limit)" else label, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        fontSize = 11.sp, color = sheetSubtle)
}

@Composable
private fun ToolPath(path: String) {
    BoxWithConstraints {
        val available = with(LocalDensity.current) { maxWidth.roundToPx() }
        val style = sheetMono
        val measurer = rememberTextMeasurer(cacheSize = 0)
        val display = remember(path, available, style, measurer) {
            val start = toolPathSuffix(path) { candidate ->
                measurer.measure(candidate, style, softWrap = false, maxLines = 1).size.width <= available
            }
            val startOfName = maxOf(start, toolFileNameStart(path))
            buildAnnotatedString {
                withStyle(SpanStyle(color = sheetSubtle)) {
                    if (start != 0) append('…')
                    append(path, start, startOfName)
                }
                withStyle(SpanStyle(color = ChatLook.text)) { append(path, startOfName, path.length) }
            }
        }
        Text(display, style = style, maxLines = 1, softWrap = false)
    }
}

/** Compose 1.7 only supports end ellipsis; measure the longest suffix that fits instead. */
internal fun toolPathSuffix(path: String, fits: (String) -> Boolean): Int {
    if (fits(path)) return 0
    var start = 1
    var end = path.length
    while (start < end) {
        val middle = start + (end - start) / 2
        if (fits("…" + path.substring(middle))) end = middle else start = middle + 1
    }
    return if (start < path.length && path[start].isLowSurrogate()) start + 1 else start
}

internal fun toolFileNameStart(path: String) = maxOf(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1

internal fun isCommandTool(name: String) = toolKind(name) == ToolKind.COMMAND ||
    name.equals("PowerShell", ignoreCase = true)

internal fun toolStatusLabel(status: String) = status.replaceFirstChar { it.uppercase() }

internal fun toolStatusColor(status: String) = when (status) {
    "running" -> ChatLook.working
    "denied" -> ChatLook.warning
    "error", "failed" -> ChatLook.error
    "completed" -> ChatLook.success
    else -> ChatLook.muted
}

@Composable
private fun rememberToolLines(text: String?, numberedRead: Boolean = false, truncated: Boolean = false): List<ToolCodeRow> {
    // Start immediately for the usual small preview. For larger results, index on a worker and
    // leave highlighting/layout to the lazy items, including for very long unbroken lines.
    if (text == null) return emptyList()
    if (text.length <= 4096) return remember(text, numberedRead, truncated) { toolCodeRows(text, numberedRead, truncated) }
    val rows by produceState(emptyList<ToolCodeRow>(), text, numberedRead, truncated) {
        value = withContext(Dispatchers.Default) { toolCodeRows(text, numberedRead, truncated) }
    }
    return rows
}

private fun LazyListScope.toolCode(section: String, rows: List<ToolCodeRow>) {
    val digits = rows.lastOrNull()?.lineNumber?.toString()?.length ?: 1
    val gutter = (32 + 7 * (digits - 1)).dp
    itemsIndexed(rows, key = { index, _ -> "$section-$index" }, contentType = { _, _ -> "code" }) { _, row ->
        ToolCodeLine(row, gutter)
    }
}

@Composable
private fun ToolCodeLine(row: ToolCodeRow, gutter: Dp) {
    val highlighted = remember(row.text, Rex.palette) { highlightCode(row.text) }
    Row(Modifier.fillMaxWidth().heightIn(min = 16.5.dp).background(sheetCode).drawBehind {
        val x = gutter.toPx()
        drawLine(sheetRule, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
    }) {
        Text(if (row.continuation) "" else row.lineNumber.toString(),
            Modifier.width(gutter), style = sheetMono, color = sheetSubtle, textAlign = TextAlign.Center)
        Text(highlighted, Modifier.weight(1f).padding(start = 10.dp, end = 8.dp), style = sheetMono)
    }
}

internal data class ToolCodeRow(val lineNumber: Int, val text: String, val continuation: Boolean = false)

private val numberedReadLine = Regex("""^ *([0-9]{1,9})[\t→](.*)$""")
private val partialReadGutter = Regex("""^ *[0-9]{0,9}$""")
private val flattenedReadJson = Regex("""^([0-9]{1,9}) ([{\[].*[}\]])(?: ([0-9]{1,9}))?$""")
private const val TOOL_ROW_LIMIT = 512

internal fun toolCodeRows(text: String, numberedRead: Boolean = false, truncated: Boolean = false): List<ToolCodeRow> {
    if (text.isEmpty()) return emptyList()
    val lines = text.lines()
    val numbered = if (numberedRead) readToolRows(lines, truncated) else null
    return buildList {
        for (index in 0 until (numbered?.size ?: lines.size)) {
            val number = numbered?.get(index)?.lineNumber ?: index + 1
            val line = numbered?.get(index)?.text ?: lines[index]
            var from = 0
            do {
                var end = minOf(from + TOOL_ROW_LIMIT, line.length)
                if (end < line.length && line[end - 1].isHighSurrogate() && line[end].isLowSurrogate()) end--
                add(ToolCodeRow(number, line.substring(from, end), continuation = from != 0))
                from = end
            } while (from < line.length)
        }
    }
}

private fun readToolRows(lines: List<String>, truncated: Boolean): List<ToolCodeRow>? {
    // Claude Read can supply its own `lineNumber\tcontents` gutter. Keep its starting offset.
    val tabbed = buildList<ToolCodeRow> {
        for (line in lines) {
            val match = numberedReadLine.matchEntire(line) ?: break
            val number = match.groupValues[1].toInt()
            if (isNotEmpty() && number != last().lineNumber + 1) break
            add(ToolCodeRow(number, match.groupValues[2]))
        }
    }
    if (tabbed.isNotEmpty()) {
        if (tabbed.size == lines.size) return tabbed
        if (tabbed.size == lines.size - 1) {
            if (truncated && partialReadGutter.matches(lines.last())) return tabbed
            if (lines.last().isEmpty()) return tabbed + ToolCodeRow(tabbed.last().lineNumber + 1, "")
        }
    }
    // Older feeds collapse whitespace. Only unwrap when a complete single-line JSON value gives
    // us an unambiguous boundary; don't guess splits in arbitrary file contents or command output.
    val single = lines.singleOrNull() ?: return null
    if (single.length > 4096) return null
    val match = flattenedReadJson.matchEntire(single) ?: return null
    val (first, payload, trailing) = match.destructured
    val number = first.toInt()
    if (trailing.isNotEmpty() && trailing.toInt() != number + 1) return null
    val json = runCatching { Json.parseToJsonElement(payload) }.getOrNull()
    if (json !is JsonObject && json !is JsonArray) return null
    val row = ToolCodeRow(number, payload)
    return if (trailing.isEmpty()) listOf(row) else listOf(row, ToolCodeRow(number + 1, ""))
}
