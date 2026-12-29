package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex

/**
 * Choose which of [all] show, and in what order: those [shown] in a list to drag, move up and
 * down or take off, then the rest to put back at the end.
 */
@Composable
internal fun ArrangePage(
    title: String,
    detail: String,
    shown: List<String>,
    all: List<String>,
    label: (String) -> String,
    mono: Boolean,
    onChange: (List<String>) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val off = all.filterNot { it in shown }
    fun change(to: List<String>) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onChange(to)
    }
    val list = rememberLazyListState()
    val drag = remember(list) { RowDrag(list) }
    // A dropped row keeps its place here until the setting has it, so it doesn't jump back for a frame.
    LaunchedEffect(shown) { if (drag.dragged == null) drag.order = null }
    val rows = drag.order ?: shown
    val saved by rememberUpdatedState(shown)
    val save by rememberUpdatedState(onChange)
    val edge = with(LocalDensity.current) { 64.dp.toPx() }
    val step = with(LocalDensity.current) { 8.dp.toPx() }
    val moved = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    // Held near the top or bottom, the list scrolls under the row until it can't.
    LaunchedEffect(drag.scrolling) {
        while (drag.scrolling != 0) {
            withFrameNanos {}
            if (list.scrollBy(drag.scrolling * step) == 0f) break
        }
    }
    // A quick drag passes several rows before the first move is laid out, and scrolling brings more.
    LaunchedEffect(drag.dragged) {
        if (drag.dragged != null) snapshotFlow { list.layoutInfo }.collect { if (drag.settle(edge)) moved() }
    }
    fun move(i: Int, by: Int) = change(shown.toMutableList().apply { add(i + by, removeAt(i)) })
    SubPage(title, onBack) {
        LazyColumn(state = list, contentPadding = readableListPadding()) {
            item("detail") {
                Text("$detail Drag a row by its handle, or use the arrows, to move it.", color = Rex.textDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
            }
            item("shown") { Box(Modifier.padding(bottom = 8.dp)) { SectionTitle("Shown") } }
            if (shown.isEmpty()) {
                item("empty") { Card(Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade())) { SettingRow("Nothing", "Add some from below") } }
            }
            itemsIndexed(rows, key = { _, id -> "row:$id" }) { i, id ->
                val held = drag.dragged == id
                val place = if (held) Modifier.zIndex(1f).graphicsLayer { translationY = drag.offset() }.alpha(0.9f)
                else Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade())
                ArrangeGroupRow(i, rows.lastIndex, place) {
                    val handle = Modifier.testTag("drag:$id").pointerInput(id) {
                        detectDragGestures(
                            onDragStart = { if (drag.start(id, saved)) moved() },
                            onDragEnd = { drag.drop()?.let { if (it == saved) drag.order = null else save(it) } },
                            onDragCancel = { drag.drop(); drag.order = null },
                        ) { change, by ->
                            change.consume()
                            if (drag.by(by.y, edge)) moved()
                        }
                    }
                    ArrangeRow(label(id), mono, handle = handle) {
                        IconButton(onClick = { move(i, -1) }, enabled = i > 0) {
                            Icon(Icons.Outlined.KeyboardArrowUp, "Move ${label(id)} up", tint = if (i > 0) Rex.text else Rex.textFaint)
                        }
                        IconButton(onClick = { move(i, 1) }, enabled = i < rows.lastIndex) {
                            Icon(Icons.Outlined.KeyboardArrowDown, "Move ${label(id)} down", tint = if (i < rows.lastIndex) Rex.text else Rex.textFaint)
                        }
                        IconButton(onClick = { change(shown - id) }) {
                            Icon(Icons.Outlined.Remove, "Hide ${label(id)}", tint = Rex.error)
                        }
                    }
                }
            }
            if (off.isNotEmpty()) {
                item("hidden") {
                    Box(Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()).padding(vertical = 8.dp)) { SectionTitle("Hidden") }
                }
                itemsIndexed(off, key = { _, id -> "row:$id" }) { i, id ->
                    ArrangeGroupRow(i, off.lastIndex, Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade())) {
                        ArrangeRow(label(id), mono, dim = true) {
                            IconButton(onClick = { change(shown + id) }) {
                                Icon(Icons.Outlined.Add, "Show ${label(id)}", tint = Rex.done)
                            }
                        }
                    }
                }
            }
            item("reset") {
                Card(Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()).padding(top = 8.dp)) {
                    SettingRow("Reset to the defaults", null, onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onReset() })
                }
            }
        }
    }
}

@Composable
private fun ArrangeGroupRow(index: Int, lastIndex: Int, modifier: Modifier, content: @Composable () -> Unit) {
    val top = if (index == 0) 18.dp else 0.dp
    val bottom = if (index == lastIndex) 18.dp else 0.dp
    Card(modifier, RoundedCornerShape(top, top, bottom, bottom)) {
        if (index > 0) Divider()
        content()
    }
}

@Composable
private fun ArrangeRow(label: String, mono: Boolean, dim: Boolean = false, handle: Modifier? = null, actions: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = if (handle == null) 16.dp else 0.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The arrows do the same for a screen reader, so it isn't told of the handle.
        if (handle != null) Box(handle.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.DragHandle, null, tint = Rex.textDim, modifier = Modifier.size(20.dp))
        }
        Text(
            label, color = if (dim) Rex.textDim else Rex.text, fontFamily = if (mono) Rex.mono else null,
            fontSize = 15.sp, modifier = Modifier.weight(1f),
        )
        actions()
    }
}

/** A row being dragged through [list], and the [order] it makes on the way, saved once it is dropped. */
@Stable
private class RowDrag(private val list: LazyListState) {
    var order by mutableStateOf<List<String>?>(null)
    var dragged by mutableStateOf<String?>(null)
        private set

    /** Which way the list scrolls while the row is held near an end of it: -1 up, 1 down. */
    var scrolling by mutableIntStateOf(0)
        private set
    private var top by mutableFloatStateOf(0f)

    private fun row(id: String?) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "row:$id" }

    /** How far the row is drawn from its place in the list. */
    fun offset(): Float = row(dragged)?.let { top - it.offset } ?: 0f

    fun start(id: String, from: List<String>): Boolean {
        val row = row(id) ?: return false
        order = from
        dragged = id
        top = row.offset.toFloat()
        return true
    }

    /** Move the row by [y]. True if it changed places. */
    fun by(y: Float, edge: Float): Boolean {
        if (dragged == null) return false
        top += y
        return settle(edge)
    }

    /** Give the row the place it is over, and scroll within [edge] of the list's ends. True if it changed places. */
    fun settle(edge: Float): Boolean {
        val id = dragged ?: return false
        val now = order ?: return false
        val own = row(id) ?: return false
        val info = list.layoutInfo
        scrolling = when {
            top < info.viewportStartOffset + edge && list.canScrollBackward -> -1
            top + own.size > info.viewportEndOffset - edge && list.canScrollForward -> 1
            else -> 0
        }
        val from = now.indexOf(id)
        val middle = top + own.size / 2f
        // Past the rows' ends, it is over the last one there: the finger can go further than the list.
        val rows = info.visibleItemsInfo.filter { (it.key as? String)?.removePrefix("row:") in now }
        val over = rows.firstOrNull { middle < it.offset + it.size } ?: rows.last()
        if (over.key == own.key) return false
        val to = now.indexOf((over.key as String).removePrefix("row:"))
        // Until the last move is laid out, the rows are still where they were before it.
        if (over.index - own.index != to - from) return false
        // The list keeps its first row in place, so a move that takes it would scroll the list along.
        if (own.index == list.firstVisibleItemIndex || over.index == list.firstVisibleItemIndex) {
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
        order = now.toMutableList().apply { add(to, removeAt(from)) }
        return true
    }

    /** Let go of the row. The order it was left in, or null if none was held. */
    fun drop(): List<String>? {
        scrolling = 0
        return order.takeIf { dragged != null }.also { dragged = null }
    }
}
