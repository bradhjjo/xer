package com.jeffarese.rexmobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** The Claude app writes about five lines a second, with a soft tail almost a line long. */
internal const val CHAT_REVEAL_LINE_NANOS = 200_000_000L
internal const val CHAT_REVEAL_TAIL = 0.9f
/** An answer arrives here whole, so a long one is written faster rather than kept back. */
internal const val CHAT_REVEAL_MAX_NANOS = 1_600_000_000L
/** The row makes room for its first line before that is written. */
internal const val CHAT_REVEAL_OPEN_NANOS = 120_000_000L
/** The part of a line's time, before it starts, in which the answer grows to make room for it. */
private const val ROOM_LEAD = 0.4f

internal fun chatRevealPending(arrival: Long?, mounted: Long, now: Long, enabled: Boolean): Boolean =
    enabled && arrival != null && arrival > mounted && now - arrival < CHAT_REVEAL_MAX_NANOS

/** How far the writing has come, in lines. It is done at [lines] + [CHAT_REVEAL_TAIL]. */
internal fun chatRevealFront(elapsed: Long, lines: Int): Float {
    val end = lines + CHAT_REVEAL_TAIL
    val duration = (end * CHAT_REVEAL_LINE_NANOS).coerceAtMost((CHAT_REVEAL_MAX_NANOS - CHAT_REVEAL_OPEN_NANOS).toFloat())
    return ((elapsed - CHAT_REVEAL_OPEN_NANOS) / duration * end).coerceIn(0f, end)
}

/** The bottom of each visual line; texts side by side, as in a table's row, share one. */
internal fun chatRevealBottoms(lines: List<Pair<Float, Float>>): List<Float> {
    val bottoms = mutableListOf<Float>()
    for ((top, bottom) in lines.sortedBy { it.first }) {
        if (bottoms.isNotEmpty() && top < bottoms.last() - 1f) bottoms[bottoms.lastIndex] = maxOf(bottoms.last(), bottom)
        else bottoms += bottom
    }
    return bottoms
}

/** The height that is open when the writing is at [front]. */
internal fun chatRevealHeight(front: Float, bottoms: List<Float>, full: Float): Float {
    if (front + ROOM_LEAD >= bottoms.size) return full
    val line = (front + ROOM_LEAD).toInt()
    val opened = ((front + ROOM_LEAD - line) / ROOM_LEAD).coerceIn(0f, 1f)
    // The last line also opens what is under it, such as the padding of a code block.
    val bottom = if (line == bottoms.lastIndex) full else bottoms[line]
    val previous = if (line == 0) return bottom else bottoms[line - 1]
    return previous + (bottom - previous) * opened * opened * (3 - 2 * opened)
}

/** The texts of an answer that is being written, for finding its lines. */
internal class ChatRevealLines {
    private class Entry { var coordinates: LayoutCoordinates? = null; var layout: TextLayoutResult? = null }
    private val entries = mutableMapOf<Any, Entry>()
    var root: LayoutCoordinates? = null

    fun placed(key: Any, coordinates: LayoutCoordinates) { entries.getOrPut(key) { Entry() }.coordinates = coordinates }
    fun laidOut(key: Any, layout: TextLayoutResult) { entries.getOrPut(key) { Entry() }.layout = layout }

    fun bottoms(): List<Float> {
        val root = root?.takeIf { it.isAttached } ?: return emptyList()
        return chatRevealBottoms(entries.values.flatMap { entry ->
            val layout = entry.layout
            val coordinates = entry.coordinates?.takeIf { it.isAttached }
            if (layout == null || coordinates == null) return@flatMap emptyList()
            val top = root.localPositionOf(coordinates, Offset.Zero).y
            List(layout.lineCount) { top + layout.getLineTop(it) to top + layout.getLineBottom(it) }
        })
    }
}

/** Set while an answer is being written. */
internal val LocalChatRevealLines = staticCompositionLocalOf<ChatRevealLines?> { null }

/** Whether the list has an answer that is being written; its own growth then moves the rows, not their animations. */
@Composable
internal fun rememberChatWriting(arrival: Long?, mounted: Long, readOnly: Boolean): MutableState<Boolean> {
    val context = LocalContext.current
    val writing = remember(arrival, mounted, readOnly) {
        mutableStateOf(chatRevealPending(arrival, mounted, System.nanoTime(), !readOnly && !animationsOff(context)))
    }
    // The answer ends this itself, unless it is out of sight.
    LaunchedEffect(writing) {
        if (writing.value) delay(CHAT_REVEAL_MAX_NANOS / 1_000_000)
        writing.value = false
    }
    return writing
}

/** The writing of a new answer, for [LocalChatRevealLines], [chatRevealRow] and [chatAnswerReveal], or null. */
@Composable
internal fun rememberChatReveal(arrival: Long?, mounted: Long, readOnly: Boolean, onWritten: () -> Unit): ChatReveal? {
    val context = LocalContext.current
    val enabled = !readOnly && !animationsOff(context)
    val written by rememberUpdatedState(onWritten)
    var reveal by remember(arrival, mounted, enabled) {
        mutableStateOf(if (chatRevealPending(arrival, mounted, System.nanoTime(), enabled)) ChatReveal() else null)
    }
    LaunchedEffect(arrival, mounted, enabled) {
        val running = reveal ?: return@LaunchedEffect
        while (withFrameNanos { running.advance(System.nanoTime() - arrival!!) }) Unit
        reveal = null
        written()
    }
    return reveal
}

internal class ChatReveal {
    val lines = ChatRevealLines()
    var bottoms by mutableStateOf(emptyList<Float>())
        private set
    var front by mutableFloatStateOf(0f)
        private set
    /** How much of the row's first room is open, from 0 to 1. */
    var opened by mutableFloatStateOf(0f)
        private set

    /** False once everything is written. */
    fun advance(elapsed: Long): Boolean {
        bottoms = lines.bottoms()
        opened = (elapsed.toFloat() / CHAT_REVEAL_OPEN_NANOS).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        if (bottoms.isNotEmpty()) front = chatRevealFront(elapsed, bottoms.size)
        return elapsed < CHAT_REVEAL_MAX_NANOS && (bottoms.isEmpty() || front < bottoms.size + CHAT_REVEAL_TAIL)
    }
}

/** Opens the row of a new answer, with the gap above it. */
internal fun Modifier.chatRevealRow(reveal: ChatReveal?): Modifier = if (reveal == null) this else layout { measurable, constraints ->
    val content = measurable.measure(constraints)
    layout(content.width, (content.height * reveal.opened).roundToInt()) { content.place(0, 0) }
}

/** Writes an answer in reading order, line by line, as the Claude app does; it grows as its lines come. */
internal fun Modifier.chatAnswerReveal(reveal: ChatReveal?): Modifier {
    if (reveal == null) return this
    // Mask paint only so paragraph flow, text actions, selection and links keep their full layout.
    return layout { measurable, constraints ->
        val content = measurable.measure(constraints)
        val full = content.height.toFloat()
        val height = if (reveal.bottoms.isEmpty()) minOf(full, 20.dp.toPx())
            else chatRevealHeight(reveal.front, reveal.bottoms, full).coerceIn(0f, full)
        layout(content.width, height.roundToInt()) { content.place(0, 0) }
    }.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen; clip = true }.drawWithContent {
        drawContent()
        val front = reveal.front
        var top = 0f
        reveal.bottoms.forEachIndexed { line, lineBottom ->
            val bottom = if (line == reveal.bottoms.lastIndex) size.height else lineBottom
            val end = (front - line) * size.width
            val start = end - CHAT_REVEAL_TAIL * size.width
            if (start < size.width && bottom > top) drawRect(
                Brush.linearGradient(listOf(Color.Black, Color.Transparent), Offset(start, 0f), Offset(end, 0f)),
                Offset(0f, top), Size(size.width, bottom - top), blendMode = BlendMode.DstIn,
            )
            top = lineBottom
        }
        if (reveal.bottoms.isEmpty()) drawRect(Color.Transparent, blendMode = BlendMode.Clear)
    }.onPlaced { reveal.lines.root = it }
}
