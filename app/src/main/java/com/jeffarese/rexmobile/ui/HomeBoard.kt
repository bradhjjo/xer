package com.jeffarese.rexmobile.ui

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.DeferredTargetAnimation
import androidx.compose.animation.core.ExperimentalAnimatableApi
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.model.PanePrompt
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.model.programOf
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.rex.WindowView
import com.jeffarese.rexmobile.terminal.PromptOption
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.time.Instant

/** One agent on the board: a block whose program reports its status (OSC 7501), or has news not yet seen. */
internal data class BoardEntry(
    val hostId: String,
    val hostLabel: String,
    val sessionId: String,
    val sessionLabel: String?,
    val window: WindowView,
    val blockId: String,
    val meta: BlockMeta,
    val hostAddress: String? = null,
) {
    val key get() = "$hostId/$blockId"
}

/** Blocked agents and unhandled bells or notifications, longest waiting first. */
internal fun agentBoard(
    hosts: List<Pair<HostConfig, HostState>>,
    addresses: Map<String, String> = homeHostAddresses(hosts.map { it.first }),
): List<BoardEntry> = buildList {
    for ((host, state) in hosts) {
        for (view in state.views.values) {
            for (window in view.windows.orEmpty()) {
                for (block in window.blocks) {
                    val meta = state.blocks[block.blockId] ?: continue
                    val status = meta.status
                    if (status?.state == "blocked" || status == null && meta.unseen) {
                        add(BoardEntry(host.id, host.label, view.sessionId ?: meta.sessionId, view.label, window, block.blockId, meta, addresses[host.id]))
                    }
                }
            }
        }
    }
}.sortedWith(compareBy<BoardEntry> { it.meta.status?.updatedAt.orEmpty() }.thenBy { it.blockId })

/** How long ago [updatedAt] (RFC 3339, the server's clock) was, as "now", "4m", "2h" or "3d"; null if it can't be read. */
internal fun since(updatedAt: String?, now: Long): String? {
    val mins = minutesSince(updatedAt, now) ?: return null
    return when {
        mins < 1 -> "now"
        mins < 60 -> "${mins}m"
        mins < 24 * 60 -> "${mins / 60}h"
        else -> "${mins / (24 * 60)}d"
    }
}

/** [since] as a screen reader says it: "just now", "4 minutes ago", "1 hour ago". */
internal fun spokenSince(updatedAt: String?, now: Long): String? {
    val mins = minutesSince(updatedAt, now) ?: return null
    fun ago(n: Long, unit: String) = "$n $unit${if (n == 1L) "" else "s"} ago"
    return when {
        mins < 1 -> "just now"
        mins < 60 -> ago(mins, "minute")
        mins < 24 * 60 -> ago(mins / 60, "hour")
        else -> ago(mins / (24 * 60), "day")
    }
}

private fun minutesSince(updatedAt: String?, now: Long): Long? {
    val then = updatedAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return null
    // A server clock a little ahead of the phone's reads as now, not as the future.
    return ((now - then) / 60_000).coerceAtLeast(0)
}

/** The board's heading and count, read together. */
@Composable
internal fun BoardHeader(count: Int, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 4.dp)
            .semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Needs you", color = Rex.blocked, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Spacer(Modifier.width(6.dp))
        Text("$count", color = Rex.textFaint, fontSize = 12.sp)
    }
}

/**
 * A waiting agent: its program, what it needs, and when it asked. A tap opens its exact pane.
 * The cards join into one rounded box, with [first] and [last] rounding its ends.
 *
 * With [prompt], the Claude prompt its pane shows, the card offers its answers too, which [onAnswer] gives;
 * [answering] is the one under way. The rest of the options are a tap away, in the terminal.
 */
@Composable
internal fun AgentCard(
    e: BoardEntry,
    showHost: Boolean,
    now: Long,
    first: Boolean,
    last: Boolean,
    onOpen: (Target) -> Unit,
    prompt: PanePrompt? = null,
    answering: PromptOption? = null,
    onAnswer: (PanePrompt, PromptOption) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val status = e.meta.status
    val color = Rex.blocked
    // The tab's own name leads when someone gave it one, as in the tab list; what the agent says it's doing
    // follows. Its subtasks and message are still told apart from the agent's task, not from the tab's name.
    val task = blockTitle(e.meta)
    val title = boardTitle(e)
    val taskLine = task.takeUnless { it.equals(title, ignoreCase = true) }
    val detail = agentDetail(e.meta, task)
    val shape = RoundedCornerShape(
        topStart = if (first) 18.dp else 0.dp, topEnd = if (first) 18.dp else 0.dp,
        bottomStart = if (last) 18.dp else 0.dp, bottomEnd = if (last) 18.dp else 0.dp,
    )
    Box(modifier.padding(start = 16.dp, end = 16.dp, bottom = if (last) 4.dp else 0.dp)) {
        Column(
            Modifier.fillMaxWidth()
                .clip(shape).background(Rex.surface)
                .testTag("agent:${e.blockId}")
                .clickable { onOpen(Target(e.hostId, e.sessionId, e.window.windowId, e.blockId)) }
                .semantics { stateDescription = boardState(e, task, now) },
        ) {
            if (!first) HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 52.dp))
            Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp).animateContentSize(Motion.size())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // The group's colour as a dot on the icon's corner, ringed in the card's colour so it sits apart. It
                    // has nothing to say to a screen reader: the card's state says the group.
                    Box {
                        ProgramIcon(programOf(e.meta), size = 26.dp)
                        Box(
                            Modifier.align(Alignment.BottomEnd).offset(3.dp, 3.dp).size(11.dp)
                                .background(Rex.surface, CircleShape).padding(2.dp).background(color, CircleShape),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        TitleText(title, color = Rex.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        AnimatedContent(
                            taskLine, contentKey = { it != null }, transitionSpec = { Motion.crossFade() }, label = "agent task",
                        ) { line ->
                            if (line != null) TitleText(line, color = Rex.textDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        AnimatedContent(
                            detail, contentKey = { it != null }, transitionSpec = { Motion.crossFade() }, label = "agent detail",
                        ) { line ->
                            if (line != null) Text(line, color = color, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        // Where it runs. The title and message come from the program, so this is what tells a real
                        // agent from a program dressed up as one in another terminal, as OSC 7501 asks.
                        val source = agentSource(e, title, showHost || e.hostAddress != null)
                        AnimatedContent(
                            source, contentKey = { it != null }, transitionSpec = { Motion.crossFade() }, label = "agent source",
                        ) { line ->
                            if (line != null) Text(line, color = Rex.textFaint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        e.hostAddress?.let { Text(it, color = Rex.textDim, fontSize = 12.sp) }
                    }
                    Spacer(Modifier.width(10.dp))
                    // Spoken in the card's state, in words rather than as "4m".
                    since(status?.updatedAt, now)?.let { Text(it, color = Rex.textFaint, fontSize = 12.sp, modifier = Modifier.clearAndSetSemantics {}) }
                }
                Subtasks(e.meta, status, task)
                AnimatedContent(
                    prompt, contentKey = { it?.permission }, transitionSpec = { Motion.crossFade() }, label = "board answers",
                ) { displayed ->
                    if (displayed != null) BoardAnswers(
                        displayed, detail, answering, onAnswer = { if (displayed == prompt) onAnswer(displayed, it) },
                        Modifier.padding(start = 38.dp, top = 10.dp),
                    )
                }
            }
        }
    }
}

/**
 * What a screen reader says of an agent's card after what it reads on it: its group, what it waits for when the
 * card doesn't already say, and how long ago, as in "Needs you, waiting for permission, 4 minutes ago".
 */
internal fun boardState(e: BoardEntry, title: String, now: Long): String {
    val status = e.meta.status
    val waitingFor = kindText(status)
        ?.takeIf { status?.kind in setOf("permission", "question", "auth") && it != agentDetail(e.meta, title) }
    val ago = spokenSince(status?.updatedAt, now)
    val working = tabState(e.meta.statuses.firstOrNull { it.state == "working" }, unseen = false)
    return listOfNotNull("Needs you", waitingFor?.replaceFirstChar { it.lowercase() }, working, ago).joinToString(", ")
}

/**
 * The line under an agent's title: what it last said, else its notification, else what it waits for when that
 * says more than its group does ("Has a question", not "Waiting for you"). Null rather than repeat the title,
 * as a notification often starts with it, or the group's name, as "Finished" would under Done. What it said
 * may come from the record the title came from, which [subtasks] leaves out.
 */
/** A card's main line: the tab's name when someone gave it one, else what the agent is doing. */
internal fun boardTitle(e: BoardEntry): String = windowTitle(e.window, e.meta)

internal fun agentDetail(meta: BlockMeta, title: String): String? {
    val status = meta.status
    val waitingFor = kindText(status).takeIf { status?.state == "blocked" && status.kind in setOf("permission", "question", "auth") }
    val said = status?.msg?.takeIf { it.isNotBlank() }
        ?: meta.statuses.firstOrNull { isTitled(it, title) }?.msg?.takeIf { it.isNotBlank() }
    return (said ?: withoutTitle(meta.notification, title) ?: waitingFor)?.takeUnless { it.equals(title, ignoreCase = true) }
}

/**
 * The other records the agent reports (build, build/test…) that are doing something. A record titled like the
 * card isn't one: Claude Code reports its task as a record of its own beside the bare working one, and the card
 * already shows that title.
 */
internal fun subtasks(meta: BlockMeta, top: ProgramStatus?, title: String): List<ProgramStatus> =
    meta.statuses.filter { it !== top && it.id != null && it.state != "idle" && !isTitled(it, title) }

private fun isTitled(s: ProgramStatus, title: String) = s.title?.trim().equals(title.trim(), ignoreCase = true)

/** A notification ("title · body") without a leading [title] the card already shows; null if that was all of it. */
internal fun withoutTitle(text: String?, title: String): String? {
    val t = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (t.equals(title, ignoreCase = true)) return null
    val prefix = "$title · "
    return if (t.startsWith(prefix, ignoreCase = true)) t.substring(prefix.length).ifBlank { null } else t
}

/**
 * Where an agent runs: its host when there are several, its session and its folder. A session named like the
 * task or the folder (a session "billing" in ~/src/billing) says nothing more, so it's left out.
 */
internal fun agentSource(e: BoardEntry, title: String, showHost: Boolean): String? {
    val path = prettyPath(e.meta.pwd)
    val session = e.sessionLabel?.trim()?.takeIf {
        it.isNotEmpty() && !it.equals(title, ignoreCase = true) && !it.equals(path?.substringAfterLast('/'), ignoreCase = true)
    }
    return listOfNotNull(e.hostLabel.takeIf { showHost }, session, path).joinToString(" · ").ifEmpty { null }
}

/** The agent's [subtasks], a line each, at most three. */
@Composable
private fun Subtasks(meta: BlockMeta, top: ProgramStatus?, title: String) {
    val subs = subtasks(meta, top, title)
    data class SubtaskRow(val status: ProgramStatus?, val more: Int = 0)
    val rows = subs.take(3).map { SubtaskRow(it) } + if (subs.size > 3) listOf(SubtaskRow(null, subs.size - 3)) else emptyList()
    AnimatedHomeRows(rows, rowKey = { it.status?.id }, modifier = Modifier.padding(start = 38.dp)) { row, _, _ ->
            val s = row.status
            if (s == null) {
                Text("+${row.more} more", color = Rex.textFaint, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                return@AnimatedHomeRows
            }
            val depth = s.id!!.count { it == '/' }
            Row(Modifier.padding(start = (depth * 12).dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(statusColor(s.state)))
                Spacer(Modifier.width(8.dp))
                TitleText(
                    s.title?.takeIf { it.isNotBlank() } ?: s.id.substringAfterLast('/'),
                    color = Rex.textDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                val what = s.msg ?: kindText(s) ?: s.progress?.let { "$it%" }
                if (what != null) Text("  $what", color = Rex.textFaint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
    }
}

internal fun statusColor(state: String) = when (state) {
    "blocked" -> Rex.blocked
    "error" -> Rex.error
    "done" -> Rex.done
    "working" -> Rex.working
    else -> Rex.textFaint
}

private fun kindText(s: ProgramStatus?): String? = when (s?.state) {
    "blocked" -> when (s.kind) {
        "permission" -> "Waiting for permission"
        "question" -> "Has a question"
        "auth" -> "Needs a password"
        else -> "Waiting for you"
    }
    "done" -> "Finished"
    "error" -> "Failed"
    else -> null
}

@OptIn(ExperimentalAnimatableApi::class)
private class HomeRowMotion {
    var offset = DeferredTargetAnimation(IntOffset.VectorConverter)
    var position: IntOffset? = null
    var wrapped: Boolean? = null
}

/** A small, non-scrolling group inside Home's lazy list, with the same keyed placement and fades. */
@OptIn(ExperimentalAnimatableApi::class)
@Composable
internal fun <T> AnimatedHomeRows(
    rows: List<T>,
    rowKey: (T) -> Any?,
    modifier: Modifier = Modifier,
    wrap: ((T) -> Boolean)? = null,
    content: @Composable (T, active: Boolean, last: Boolean) -> Unit,
) {
    val current = rows.associateBy(rowKey)
    val retained = remember { mutableStateMapOf<Any?, T>().apply { putAll(current) } }
    val ids = current.keys + retained.keys
    val scope = rememberCoroutineScope()
    val wraps = ids.map { id -> wrap?.invoke(current[id] ?: retained.getValue(id)) == true }
    SideEffect { retained.putAll(current) }
    val offsets = ids.map { id -> key(id) { remember { HomeRowMotion() } } }
    Layout(
        modifier = modifier.animateContentSize(Motion.size()),
        content = {
            ids.forEach { id ->
                key(id) {
                    val active = id in current
                    val row = if (active) current.getValue(id) else retained.getValue(id)
                    val visible = remember { MutableTransitionState(id in retained) }
                    SideEffect { visible.targetState = active }
                    LaunchedEffect(active, visible.isIdle) {
                        if (!active && visible.isIdle && !visible.currentState) retained.remove(id)
                    }
                    val isLast = id == current.keys.lastOrNull()
                    // Keep the outgoing row drawn at its last position, but remove it from the target layout.
                    Box(if (active) Modifier else Modifier.clearAndSetSemantics {}) {
                        AnimatedVisibility(visible, enter = fadeIn(Motion.fade()), exit = fadeOut(Motion.fade())) {
                            content(row, active, isLast)
                        }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val inset = 12.dp.roundToPx()
        val gap = 6.dp.roundToPx()
        val placeables = measurables.mapIndexed { i, measurable ->
            val maxWidth = if (wraps[i]) (constraints.maxWidth - inset * 2).coerceAtLeast(0) else constraints.maxWidth
            measurable.measure(constraints.copy(minWidth = 0, minHeight = 0, maxWidth = maxWidth))
        }
        var x = inset
        var y = 0
        var lineHeight = 0
        val targets = placeables.take(current.size).mapIndexed { i, placeable ->
            if (!wraps[i]) {
                y += lineHeight
                x = inset
                lineHeight = 0
                IntOffset(0, y).also { y += placeable.height }
            } else {
                if (x > inset && x + placeable.width > constraints.maxWidth - inset) {
                    y += lineHeight
                    x = inset
                    lineHeight = 0
                }
                IntOffset(x, y).also {
                    x += placeable.width + gap
                    lineHeight = maxOf(lineHeight, placeable.height)
                }
            }
        }
        val width = if (wrap != null) constraints.maxWidth else placeables.maxOfOrNull { it.width } ?: 0
        val height = y + lineHeight
        layout(width.coerceIn(constraints.minWidth, constraints.maxWidth), height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            placeables.forEachIndexed { i, placeable ->
                val motion = offsets[i]
                val target = targets.getOrNull(i) ?: motion.position ?: IntOffset.Zero
                // One that turns from chip to row, or back, starts at its new place: sliding there would cut off its end.
                if (motion.wrapped != wraps[i]) {
                    motion.wrapped = wraps[i]
                    motion.offset = DeferredTargetAnimation(IntOffset.VectorConverter)
                }
                val position = motion.offset.updateTarget(target, scope, Motion.size())
                motion.position = position
                placeable.placeRelative(position.x, position.y)
            }
        }
    }
}

/**
 * Three dots lit in turn while something works. They step a few times a second instead of fading on every frame,
 * so a screen of working agents lets the display slow its refresh rate between steps, and they stand still with
 * the phone's animations off. A screen reader skips them: what they're on says the state.
 */
@Composable
fun WorkingDots(modifier: Modifier = Modifier, color: Color = Rex.working) {
    val context = LocalContext.current
    val still = remember(context) { animationsOff(context) }
    var lit by remember { mutableIntStateOf(0) }
    if (!still) {
        LaunchedEffect(Unit) {
            while (true) {
                delay(DOTS_STEP_MS)
                lit = (lit + 1) % 3
            }
        }
    }
    Row(modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            // Read in the layer, so each step only redraws the dots rather than recomposing every row with dots.
            Box(Modifier.size(4.dp).graphicsLayer { alpha = if (still) 1f else dotAlpha(i, lit) }.clip(CircleShape).background(color))
        }
    }
}

/** How long each of [WorkingDots]' steps lasts: a little over three a second. */
private const val DOTS_STEP_MS = 300L

/** The lit dot is full, the one it came from fading, the other faint: a wave that runs left to right. */
internal fun dotAlpha(dot: Int, lit: Int) = when ((lit - dot + 3) % 3) {
    0 -> 1f
    1 -> 0.55f
    else -> 0.25f
}

/** Whether the phone's animations are off: the animator duration scale at 0, as "Remove animations" sets it. */
internal fun animationsOff(context: Context) =
    android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
