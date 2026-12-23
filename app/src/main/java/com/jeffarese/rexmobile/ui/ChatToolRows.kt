package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.chat.ChatImage
import com.jeffarese.rexmobile.chat.ChatImageSource
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.chat.ChatTool

@Composable
internal fun ChatToolRow(
    items: List<ChatItem>, modifier: Modifier, working: Boolean, thinking: Boolean,
    dots: State<List<SpinnerDot>>?, readOnly: Boolean, images: ChatImageSource?, glass: Boolean, onImage: (ChatImage) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val tools = remember(items) { items.mapNotNull { it.tool } }
    val label = remember(tools, working) { toolRowLabel(tools, working).orEmpty() }
    val kind = remember(tools) { tools.map(::toolKind).distinct().singleOrNull() }
    val thumbnails = remember(items) { items.flatMap { it.images }.distinctBy { it.id } }
    val subject = tools.singleOrNull()?.takeIf {
        toolKind(it) == ToolKind.READ && it.status == "completed" && label.startsWith("Read ")
    }?.let(::toolSubject).orEmpty()
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 32.dp)
                .then(if (readOnly) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Show tool activity") {
                    open = true
                }).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (dots != null) ChatSpinner(dots, glass)
            else if (kind != null) Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                Icon(kind.icon, null, Modifier.size(16.dp), tint = ChatLook.icon)
            }
            Text(buildAnnotatedString {
                val subjectStart = if (subject.isEmpty()) -1 else label.indexOf(subject, startIndex = 5)
                if (subjectStart < 0) append(label)
                else {
                    append(label.substring(0, subjectStart))
                    withStyle(SpanStyle(fontFamily = Rex.mono, color = ChatLook.text)) { append(subject) }
                    append(label.substring(subjectStart + subject.length))
                }
            }, Modifier.weight(1f, fill = false), style = ChatLook.toolLine.shimmer(dots != null && !readOnly), maxLines = 1, overflow = TextOverflow.Ellipsis)
            ToolChevron()
        }
        if (thumbnails.isNotEmpty()) Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            thumbnails.forEachIndexed { index, image ->
                Box(
                    Modifier.size(96.dp).clip(RoundedCornerShape(10.dp)).background(ChatLook.chip)
                        .then(if (readOnly) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Open tool image") {
                            onImage(image)
                        }),
                    contentAlignment = Alignment.Center,
                ) {
                    AttachmentImage(images, image, original = false, label = "Tool image ${index + 1}")
                }
            }
        }
    }
    if (open && !readOnly) {
        ChatToolSheet(tools, items.map { it.images.firstOrNull() }, images, thinking, summary = label) { open = false }
    }
}

@Composable
internal fun ToolChevron() {
    val direction = LocalLayoutDirection.current
    Icon(ChatChevron, null, Modifier.padding(start = 5.3.dp).size(5.8.dp, 9.7.dp)
        .scale(scaleX = if (direction == LayoutDirection.Ltr) 1f else -1f, scaleY = 1f), tint = ChatLook.icon)
}

internal fun toolRowLabel(tools: List<ChatTool>, @Suppress("UNUSED_PARAMETER") working: Boolean = false): String? {
    val single = tools.singleOrNull()
    val description = single?.description?.takeIf(String::isNotBlank)
    val running = tools.lastOrNull { it.status == "running" }
    if (running != null) return running.description?.takeIf(String::isNotBlank) ?: toolKind(running).running
    if (tools.isEmpty()) return null
    val counts = tools.groupingBy(::toolKind).eachCount()
    val failures = tools.count { it.status == "error" || it.status == "failed" }
    val denials = tools.count { it.status == "denied" }
    val added = tools.sumOf { it.addedLines?.coerceAtLeast(0)?.toLong() ?: 0 }
    val removed = tools.sumOf { it.removedLines?.coerceAtLeast(0)?.toLong() ?: 0 }
    return buildString {
        val readSubject = single?.takeIf { toolKind(it) == ToolKind.READ }?.let(::toolSubject).orEmpty()
        append(when {
            description != null && failures + denials == 0 -> description
            readSubject.isNotEmpty() && failures + denials == 0 -> "Read $readSubject"
            else -> ToolKind.entries.mapNotNull { kind -> counts[kind]?.let(kind::phrase) }
                .joinToString(", ").replaceFirstChar(Char::uppercaseChar)
        })
        val failuresByStatus = listOfNotNull(
            failures.takeIf { it > 0 }?.let { "$it failed" },
            denials.takeIf { it > 0 }?.let { "$it denied" },
        )
        if (failuresByStatus.isNotEmpty()) append(failuresByStatus.joinToString(", ", " (", ")"))
        if (added > 0) append(" +$added")
        if (removed > 0) append(" −$removed")
    }
}

internal val CommandGlyph = ImageVector.Builder("Command", 24.dp, 24.dp, 24f, 24f).apply {
    addPath(
        pathData = PathParser().parsePathString("M.95 4.9l6 6.5-6 6.5M9.8 17.9h7.2").toNodes(),
        stroke = SolidColor(androidx.compose.ui.graphics.Color.White), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round,
    )
}.build()

private val OpenBookGlyph = ImageVector.Builder("Open book", 24.dp, 24.dp, 24f, 24f).apply {
    addPath(
        pathData = PathParser().parsePathString(
            "M12 6c-3-2-6-2-9-1v14c3-1 6-1 9 1 3-2 6-2 9-1V5c-3-1-6-1-9 1v14M6 9c1-.2 2 0 3 .5m-3 3c1-.2 2 0 3 .5m6-3.5c1-.5 2-.7 3-.5m-3 4c1-.5 2-.7 3-.5",
        ).toNodes(),
        stroke = SolidColor(androidx.compose.ui.graphics.Color.White), strokeLineWidth = 1.5f,
    )
}.build()

internal enum class ToolKind(
    private val singular: String,
    private val plural: String,
    val running: String,
    val icon: ImageVector,
) {
    READ("read a file", "read %d files", "Reading a file", OpenBookGlyph),
    SEARCH("ran a search", "ran %d searches", "Searching", Icons.Outlined.Search),
    EDIT("edited a file", "edited %d files", "Editing a file", Icons.Outlined.Edit),
    COMMAND("ran a command", "ran %d commands", "Running a command", CommandGlyph),
    AGENT("used an agent", "used %d agents", "Running an agent", Icons.Outlined.Person),
    QUESTION("asked a question", "asked %d questions", "Asking a question", Icons.Outlined.Description),
    OTHER("used a tool", "used %d tools", "Using a tool", Icons.Outlined.Build),
    WEB_SEARCH("browsed the web", "ran %d web searches", "Searching the web", Icons.Outlined.Language),
    FETCH("fetched a page", "fetched %d pages", "Fetching a page", Icons.Outlined.Language);

    fun phrase(count: Int) = if (count == 1) singular else plural.replace("%d", count.toString())
}

internal fun toolKind(tool: ChatTool): ToolKind =
    ToolKind.entries.firstOrNull { it.name.equals(tool.kind, ignoreCase = true) } ?: toolKind(tool.name)

internal fun toolKind(name: String): ToolKind = when (name.lowercase()) {
    "bash", "powershell", "shell", "exec_command", "local_shell", "bashoutput" -> ToolKind.COMMAND
    "read", "view", "notebookread" -> ToolKind.READ
    "edit", "multiedit", "write", "notebookedit", "apply_patch" -> ToolKind.EDIT
    "grep", "glob", "find", "ls", "search" -> ToolKind.SEARCH
    "websearch", "web_search" -> ToolKind.WEB_SEARCH
    "webfetch", "web_fetch" -> ToolKind.FETCH
    "agent", "task", "spawn_agent" -> ToolKind.AGENT
    "askuserquestion", "request_user_input" -> ToolKind.QUESTION
    else -> ToolKind.OTHER
}

internal fun toolSubject(tool: ChatTool): String {
    val first = tool.input?.trim()?.lineSequence()?.firstOrNull().orEmpty()
    return when (toolKind(tool)) {
        ToolKind.READ, ToolKind.EDIT -> first.substringAfterLast('/').substringAfterLast('\\')
        else -> first
    }
}
