package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.programOf
import kotlinx.coroutines.delay

internal val PANE_HANDLE_HEIGHT = 36.dp
private val WorkerIconSize = 18.dp
private val WorkerRing = 2.dp
private val WorkerPitch = WorkerIconSize - 3.dp
private val WorkerMinWidth = 48.dp
private val WorkerInset = 8.dp
private val WorkerLabelGap = 7.dp

@Composable
internal fun PaneHandle(
    panes: List<String>,
    selected: String?,
    metas: Map<String, BlockMeta>,
    onSelect: (String) -> Unit,
    onSplit: () -> Unit,
    canSplit: Boolean,
    modifier: Modifier = Modifier,
    windowId: String? = null,
    workers: List<PaneWorker> = emptyList(),
    workersEnabled: () -> Boolean = { true },
    animateWorkers: () -> Boolean = { true },
    onWorkers: () -> Unit = {},
) {
    val measurer = rememberTextMeasurer()
    val viewConfiguration = LocalViewConfiguration.current
    val minTouch = viewConfiguration.minimumTouchTargetSize
    val labelStyle = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = Rex.mono)
    SubcomposeLayout(modifier.height(PANE_HANDLE_HEIGHT).clipToBounds()) { constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val stripHeight = height.toDp()
        // Give the original center controls the entire strip first, just as before.
        val center = subcompose("controls") {
            StripTouchBounds(viewConfiguration, minTouch.copy(height = minOf(minTouch.height, stripHeight))) {
                Box(Modifier.clipToBounds()) {
                    key(windowId) { PaneControls(panes, selected, metas, onSelect, onSplit, canSplit) }
                }
            }
        }.single().measure(Constraints(maxWidth = width, maxHeight = height))
        val centerX = Alignment.CenterHorizontally.align(center.width, width, layoutDirection)
        // Leave a gutter outside the center's layout bounds for its expanded touch targets.
        val sideLimit = (centerX - 8.dp.roundToPx()).coerceAtLeast(0)
        val minTouchWidth = minTouch.width.roundToPx()
        // A narrow button can get extra hit slop on both sides from Compose.
        val sideWidth = if (sideLimit >= minTouchWidth) sideLimit else (2 * sideLimit - minTouchWidth).coerceAtLeast(0)
        val tileWidth = WorkerIconSize.roundToPx() + 2 * WorkerRing.roundToPx()
        val pitch = WorkerPitch.roundToPx()
        val fit = if (sideWidth < WorkerMinWidth.roundToPx()) null else fitPaneWorkers(
            total = workers.size,
            available = sideWidth - WorkerInset.roundToPx(),
            stackWidth = { workerStackWidth(it, tileWidth, pitch) },
            labelWidth = { measurer.measure("+$it", style = labelStyle, maxLines = 1, softWrap = false).size.width },
            gap = WorkerLabelGap.roundToPx(),
        )
        val side = subcompose("workers") {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                StripTouchBounds(viewConfiguration, minTouch.copy(height = 0.dp)) {
                    WorkerButton(workers, fit, labelStyle, workersEnabled(), animateWorkers(), onWorkers)
                }
            }
        }.single().measure(Constraints(maxWidth = sideWidth, maxHeight = height))
        layout(width, height) {
            center.place(centerX, height - center.height)
            side.place(0, height - side.height)
        }
    }
}

@Composable
private fun StripTouchBounds(configuration: ViewConfiguration, targetSize: DpSize, content: @Composable () -> Unit) {
    // Clipping alone still permits Compose's near-hit expansion beyond the clipped bounds.
    val bounded = remember(configuration, targetSize) {
        object : ViewConfiguration by configuration {
            override val minimumTouchTargetSize = targetSize
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides bounded, content = content)
}

private data class WorkerDisplay(val icons: List<PaneWorker>, val hidden: Int)

@Composable
private fun WorkerButton(
    workers: List<PaneWorker>,
    fit: WorkerFit?,
    labelStyle: TextStyle,
    enabled: Boolean,
    animate: Boolean,
    onClick: () -> Unit,
) {
    val display = fit?.let { WorkerDisplay(workers.take(it.icons), it.hidden) }
    val state = remember { MutableTransitionState<WorkerDisplay?>(null) }
    state.targetState = display
    val transition = rememberTransition(state, label = "Busy workers")
    val waiting = workers.count { it.blocked }
    val button = if (enabled && display != null) {
        val description = "${workers.size} ${if (workers.size == 1) "worker" else "workers"}, $waiting waiting for you"
        Modifier.clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
    } else Modifier
    val width = if (display != null) Modifier.defaultMinSize(minWidth = WorkerMinWidth) else Modifier
    Box(Modifier.clipToBounds().then(width).then(button).height(PANE_HANDLE_HEIGHT)) {
        transition.AnimatedContent(
            modifier = Modifier.align(Alignment.BottomStart).height(PANE_HANDLE_HEIGHT)
                .padding(start = WorkerInset).clearAndSetSemantics { },
            contentAlignment = Alignment.CenterStart,
            transitionSpec = { (fadeIn(Motion.fade()) togetherWith fadeOut(Motion.fade())).using(null) },
            contentKey = { it?.let { it.icons.map(PaneWorker::target) to it.hidden } },
        ) { content ->
            if (content != null) {
                Row(
                    Modifier.wrapContentSize(Alignment.CenterStart, unbounded = true),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WorkerStack(content.icons, animate)
                    if (content.hidden > 0) {
                        if (content.icons.isNotEmpty()) Spacer(Modifier.width(WorkerLabelGap))
                        Text("+${content.hidden}", color = Rex.textDim, style = labelStyle, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

private fun workerStackWidth(count: Int, tileWidth: Int, pitch: Int): Int =
    if (count == 0) 0 else tileWidth + (count - 1) * pitch

@Composable
private fun WorkerStack(workers: List<PaneWorker>, animate: Boolean) {
    Layout(content = { workers.forEach { worker -> key(worker.target) { WorkerIcon(worker, animate) } } }) { children, _ ->
        val tiles = children.map { it.measure(Constraints()) }
        val pitch = WorkerPitch.roundToPx()
        val width = workerStackWidth(tiles.size, tiles.firstOrNull()?.width ?: 0, pitch)
        layout(width, tiles.maxOfOrNull { it.height } ?: 0) {
            // Later tiles (including their rings) draw over the preceding icons.
            tiles.forEachIndexed { index, tile -> tile.place(index * pitch, 0) }
        }
    }
}

@Composable
private fun WorkerIcon(worker: PaneWorker, animate: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.background(Rex.bg, RoundedCornerShape(WorkerIconSize * 0.27f + WorkerRing)).padding(WorkerRing)) {
            ProgramIcon(worker.program, size = WorkerIconSize)
        }
        // The icon ends 2dp before the edge of its ring.
        Spacer(Modifier.height(4.dp - WorkerRing))
        val pulse = if (animate && !worker.blocked) {
            rememberInfiniteTransition(label = "Working bar").animateFloat(
                initialValue = 1f, targetValue = 0.3f,
                animationSpec = infiniteRepeatable(tween(700, easing = EaseInOut), RepeatMode.Reverse),
                label = "Working bar alpha",
            )
        } else null
        Box(Modifier.size(width = 12.dp, height = 2.dp)
            .graphicsLayer { alpha = pulse?.value ?: 1f }
            .background(if (worker.blocked) Rex.blocked else Rex.working, CircleShape))
    }
}

@Composable
private fun PaneControls(
    panes: List<String>,
    selected: String?,
    metas: Map<String, BlockMeta>,
    onSelect: (String) -> Unit,
    onSplit: () -> Unit,
    canSplit: Boolean,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(panes, selected) {
        val index = panes.indexOf(selected)
        if (index >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            listState.animateScrollToItem(index)
        }
    }
    Row(
        Modifier.height(PANE_HANDLE_HEIGHT).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(
            modifier = Modifier.weight(1f, fill = false).clip(CircleShape).selectableGroup(),
            state = listState,
        ) {
            itemsIndexed(panes, key = { _, id -> id }) { index, id ->
                val meta = metas[id]
                val title = blockTitle(meta)
                val active = id == selected
                val color by animateColorAsState(if (active) Rex.accentSoft else Color.Transparent, Motion.fade(), label = "pane selection")
                Box(
                    Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade())
                        .size(width = 38.dp, height = 26.dp).clip(CircleShape)
                        .selectable(selected = active, role = Role.Tab) { onSelect(id) }
                        .semantics { contentDescription = "Pane ${index + 1}, $title" }
                        .background(color),
                    contentAlignment = Alignment.Center,
                ) {
                    ProgramIcon(programOf(meta), size = 17.dp)
                }
            }
        }
        Box(
            Modifier.size(PANE_HANDLE_HEIGHT).clip(CircleShape)
                .clickable(enabled = canSplit, role = Role.Button, onClick = onSplit),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.Add, "Split pane", modifier = Modifier.size(16.dp),
                tint = if (canSplit) Rex.text else Rex.textDim,
            )
        }
    }
}

@Composable
internal fun PaneMap(
    panes: List<Pair<String, List<Double>>>,
    selected: String?,
    modifier: Modifier = Modifier,
) {
    var visible by remember { mutableStateOf(false) }
    var observed by remember { mutableStateOf(selected) }
    LaunchedEffect(selected) {
        if (selected != observed) {
            observed = selected
            visible = true
            delay(1_200)
            visible = false
        }
    }
    AnimatedVisibility(
        visible && panes.size > 1, modifier = modifier,
        enter = fadeIn(Motion.fade()), exit = fadeOut(Motion.fade()),
    ) {
        val colors = panes.associate { (id, _) ->
            id to key(id) {
                animateColorAsState(if (id == selected) Rex.accent else Rex.divider, Motion.fade(), label = "map selection").value
            }
        }
        Canvas(
            Modifier.size(width = 50.dp, height = 32.dp)
                .alpha(0.5f)
                .clip(RoundedCornerShape(6.dp)).background(Rex.surfaceHigh)
                .semantics { contentDescription = "Pane map" }.padding(3.dp),
        ) {
            val gap = 1.dp.toPx()
            panes.forEach { (id, rect) ->
                val (x, y, w, h) = rect
                drawRoundRect(
                    color = colors.getValue(id),
                    topLeft = Offset(x.toFloat() * size.width + gap / 2, y.toFloat() * size.height + gap / 2),
                    size = Size((w.toFloat() * size.width - gap).coerceAtLeast(0f), (h.toFloat() * size.height - gap).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }
        }
    }
}
