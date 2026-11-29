package com.jeffarese.rexmobile.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.TabThumbnail
import com.jeffarese.rexmobile.model.ThumbnailKey
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.TerminalGrid
import com.jeffarese.rexmobile.terminal.TerminalViewport
import com.jeffarese.rexmobile.terminal.emulator.TerminalColors
import com.jeffarese.rexmobile.terminal.emulator.TerminalSession
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import kotlin.math.abs
import kotlinx.coroutines.launch

private const val COMMIT_FRACTION = 1f / 3f
private const val FLING_WIDTHS_PER_SECOND = 1.5f
private const val EDGE_RESISTANCE = 0.28f

internal fun paneDragOffset(distance: Float, width: Float, previous: Boolean, next: Boolean): Float {
    if ((!previous && !next) || width <= 0f) return 0f
    val hasNeighbour = if (distance > 0) previous else next
    return if (hasNeighbour) distance.coerceIn(-width, width)
    else distance * EDGE_RESISTANCE / (1f + abs(distance) / width)
}

/** Fling in the direction the finger last moved, or use the drag distance on a slow release. */
internal fun paneSettleStep(distance: Float, velocity: Float, width: Float, previous: Boolean, next: Boolean): Int {
    if (width <= 0f || distance == 0f) return 0
    val direction = if (distance < 0f) 1 else -1
    if (if (direction == 1) !next else !previous) return 0
    val fling = abs(velocity) >= width * FLING_WIDTHS_PER_SECOND
    val commit = if (fling) distance * velocity > 0 else abs(distance) >= width * COMMIT_FRACTION
    return if (commit) direction else 0
}

private fun livePane(model: AppModel, host: HostConnection, sessionId: String, blockId: String) =
    model.cachedTerminal(host, sessionId, blockId)?.takeUnless { it.syncing.value }?.session?.emulator

@Composable
internal fun PrefetchPaneNeighbours(
    model: AppModel, host: HostConnection, sessionId: String, previous: String?, next: String?, online: Boolean,
) {
    val requested = remember { mutableSetOf<String>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(previous, next, online) {
        if (!online) return@LaunchedEffect
        val missing = listOfNotNull(previous, next).filter { id ->
            livePane(model, host, sessionId, id) == null &&
                model.tabThumbnails.screens.value[ThumbnailKey(host.id, sessionId, id)] == null &&
                requested.add(id)
        }
        if (missing.isNotEmpty()) scope.launch { model.tabThumbnails.request(host, sessionId, missing) }
    }
}

private data class PanePreview(
    val id: String, val screen: TabThumbnail?, val grid: TerminalGrid, val program: String, val background: Int,
)

private class PaneDrag(
    val from: String, val previous: String?, val next: String?, val width: Float, val grid: TerminalGrid, val background: Int,
) {
    var offset by mutableFloatStateOf(0f)
    var previousPreview by mutableStateOf<PanePreview?>(null)
    var nextPreview by mutableStateOf<PanePreview?>(null)

    fun step(velocity: Float) = paneSettleStep(offset, velocity, width, previous != null, next != null)
}

private class PaneSwipeState {
    var drag by mutableStateOf<PaneDrag?>(null)
    var cover by mutableStateOf<PanePreview?>(null)
}

@Composable
internal fun PaneSwipe(
    viewport: TerminalViewport,
    windowId: String?,
    blockId: String?,
    previous: String?,
    next: String?,
    metas: Map<String, BlockMeta>,
    model: AppModel,
    host: HostConnection,
    sessionId: String,
    readySession: TerminalSession?,
    selectPane: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = remember(host, sessionId, windowId) { PaneSwipeState() }
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(blockId)
    val neighbours by rememberUpdatedState(previous to next)
    val select by rememberUpdatedState(selectPane)

    fun preview(id: String, grid: TerminalGrid): PanePreview {
        val terminal = model.cachedTerminal(host, sessionId, id)
        val theme = terminal?.themePalette()
            ?: blockId?.let { model.cachedTerminal(host, sessionId, it)?.themePalette() }
            ?: RemoteTerminal.themeColors ?: TerminalColors.COLOR_SCHEME.mDefaultColors
        val screen = terminal?.takeUnless { it.syncing.value }?.session?.emulator?.let(TabThumbnail::capture)
            ?: model.tabThumbnails.screens.value[ThumbnailKey(host.id, sessionId, id)]?.withTheme(theme)
        return PanePreview(id, screen, grid, programOf(metas[id]), screen?.background ?: theme[TextStyle.COLOR_INDEX_BACKGROUND])
    }

    SideEffect {
        if (state.drag?.from != blockId) state.drag = null
        if (state.cover?.id != blockId) state.cover = null
        viewport.onPaneDragStart = if (blockId != null && (previous != null || next != null)) {
            {
                if (state.drag != null || viewport.width <= 0) false else {
                    val cover = state.cover
                    val grid = cover?.grid ?: viewport.paneGrid()
                    val background = cover?.background ?: viewport.terminalBackground
                    state.drag = PaneDrag(blockId, previous, next, viewport.width.toFloat(), grid, background)
                    true
                }
            }
        } else null
        viewport.onPaneDrag = { distance ->
            state.drag?.let { drag ->
                if (distance > 0f && drag.previous != null && drag.previousPreview == null) {
                    drag.previousPreview = preview(drag.previous, drag.grid)
                }
                if (distance < 0f && drag.next != null && drag.nextPreview == null) {
                    drag.nextPreview = preview(drag.next, drag.grid)
                }
                drag.offset = paneDragOffset(distance, drag.width, drag.previous != null, drag.next != null)
            }
        }
        viewport.onPaneDragEnd = { velocity, cancelled ->
            state.drag?.let { drag ->
                val step = if (cancelled) 0 else drag.step(velocity)
                val incoming = when (step) {
                    -1 -> drag.previousPreview
                    1 -> drag.nextPreview
                    else -> null
                }
                scope.launch {
                    val target = -step * drag.width
                    animate(
                        initialValue = drag.offset,
                        targetValue = target,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium,
                            visibilityThreshold = 0.5f,
                        ),
                    ) { value, _ -> drag.offset = value }
                    val allowed = incoming != null && current == drag.from &&
                        incoming.id == (if (step < 0) neighbours.first else neighbours.second)
                    if (state.drag === drag) {
                        if (allowed) {
                            state.cover = incoming
                            select(incoming.id)
                        }
                        state.drag = null
                    }
                }
            }
        }
    }

    val cover = state.cover?.takeIf { it.id == blockId }
    DisposableEffect(viewport, cover, readySession) {
        val cancel = if (cover != null && readySession != null) viewport.afterTerminalDraw(readySession) {
            if (state.cover === cover) state.cover = null
        } else null
        onDispose { cancel?.invoke() }
    }

    val drag = state.drag?.takeIf { it.from == blockId }
    Box(modifier.clipToBounds().drawBehind {
        drawRect(Color(drag?.background ?: cover?.background ?: viewport.terminalBackground))
    }.testTag("terminal-viewport")) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationX = drag?.offset ?: 0f }) {
            AndroidView(factory = { viewport }, modifier = Modifier.fillMaxSize())
            if (cover != null) PanePreviewScreen(cover, Modifier.fillMaxSize())
        }
        drag?.previousPreview?.let {
            PanePreviewScreen(it, Modifier.fillMaxSize().graphicsLayer { translationX = drag.offset - size.width })
        }
        drag?.nextPreview?.let {
            PanePreviewScreen(it, Modifier.fillMaxSize().graphicsLayer { translationX = drag.offset + size.width })
        }
    }
}

@Composable
private fun PanePreviewScreen(preview: PanePreview, modifier: Modifier) {
    if (preview.screen != null) {
        TabThumbnailCanvas(preview.screen, modifier, preview.grid)
    } else {
        Box(modifier.background(Color(preview.background)), contentAlignment = Alignment.Center) {
            ProgramIcon(preview.program)
        }
    }
}
