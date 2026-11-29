package com.jeffarese.rexmobile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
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
import android.os.SystemClock
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.TabThumbnail
import com.jeffarese.rexmobile.model.ThumbnailKey
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.RemoteSize
import com.jeffarese.rexmobile.terminal.TerminalGrid
import com.jeffarese.rexmobile.terminal.TerminalViewport
import com.jeffarese.rexmobile.terminal.emulator.TerminalColors
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

private const val COMMIT_FRACTION = 1f / 3f
private const val FLING_WIDTHS_PER_SECOND = 1.5f
private const val EDGE_RESISTANCE = 0.28f
private const val SWITCH_TIMEOUT_MS = 1_500L
private const val COVER_FADE_MS = 120
private const val OVERVIEW_FADE_MS = 180
internal const val OVERVIEW_COVER_TIMEOUT_MS = 3_000L

internal fun overviewWaitRemaining(openedAt: Long, now: Long = SystemClock.elapsedRealtime()) =
    (OVERVIEW_COVER_TIMEOUT_MS - (now - openedAt)).coerceIn(0L, OVERVIEW_COVER_TIMEOUT_MS)
internal fun overviewHandoffFresh(openedAt: Long, now: Long = SystemClock.elapsedRealtime()) =
    now >= openedAt && now - openedAt < OVERVIEW_COVER_TIMEOUT_MS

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

private val RemoteTerminal.previewEmulator
    get() = session.emulator.takeIf { switchFrame != null }

@Composable
internal fun PrefetchPaneNeighbours(
    model: AppModel, host: HostConnection, sessionId: String, previous: String?, next: String?, online: Boolean,
) {
    val requested = remember { mutableSetOf<String>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(previous, next, online) {
        if (!online) return@LaunchedEffect
        val missing = listOfNotNull(previous, next).filter { id ->
            model.cachedTerminal(host, sessionId, id)?.previewEmulator == null &&
                model.tabThumbnails.screens.value[ThumbnailKey(host.id, sessionId, id)] == null &&
                requested.add(id)
        }
        if (missing.isNotEmpty()) scope.launch { model.tabThumbnails.request(host, sessionId, missing) }
    }
}

internal data class PanePreview(
    val id: String, val screen: TabThumbnail?, val grid: TerminalGrid, val program: String, val background: Int,
    val cursorColumn: Int? = null, val cursorRow: Int? = null,
    val remoteSize: RemoteSize? = null,
)

internal fun TerminalViewport.panePreview(
    id: String, cached: RemoteTerminal?, thumbnail: TabThumbnail?, program: String, fallbackBackground: Int,
): PanePreview {
    val emulator = cached?.previewEmulator
    val size = emulator?.let { RemoteSize(it.mColumns, it.mRows) }
        ?: thumbnail?.let { RemoteSize(it.columns, it.rows) } ?: cached?.remoteSize?.value
    val grid = previewGrid(size)
    val screen = when (mode) {
        // Only a settled phone-grid emulator can show the result without cropping a desktop layout.
        TerminalViewport.Mode.PHONE -> emulator?.takeIf { size == phoneGridSize(grid) }?.let(TabThumbnail::capture)
        TerminalViewport.Mode.MIRROR -> emulator?.let(TabThumbnail::capture) ?: thumbnail
    }
    val cursor = emulator?.takeIf { screen != null && it.isCursorEnabled }
    return PanePreview(id, screen, grid, program, screen?.background ?: fallbackBackground,
        cursor?.cursorCol, cursor?.cursorRow, size)
}

private class PaneDrag(
    val from: String, val previous: String?, val next: String?, val width: Float, val background: Int,
) {
    var offset by mutableFloatStateOf(0f)
    var previousPreview by mutableStateOf<PanePreview?>(null)
    var nextPreview by mutableStateOf<PanePreview?>(null)

    fun step(velocity: Float) = paneSettleStep(offset, velocity, width, previous != null, next != null)
}

internal data class OverviewCover(
    val target: Target,
    val preview: PanePreview,
    val openedAt: Long = SystemClock.elapsedRealtime(),
)

internal class PaneSwitchState(initialOverview: OverviewCover? = null) {
    var cover by mutableStateOf<PanePreview?>(null)
    var overviewCover by mutableStateOf(initialOverview)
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
    terminal: RemoteTerminal?,
    phoneMode: Boolean,
    switch: PaneSwitchState,
    selectPane: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeDrag by remember(host, sessionId, windowId) { mutableStateOf<PaneDrag?>(null) }
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(blockId)
    val neighbours by rememberUpdatedState(previous to next)
    val select by rememberUpdatedState(selectPane)
    val overview = switch.overviewCover

    fun preview(id: String): PanePreview {
        val cached = model.cachedTerminal(host, sessionId, id)
        val theme = cached?.themePalette()
            ?: blockId?.let { model.cachedTerminal(host, sessionId, it)?.themePalette() }
            ?: RemoteTerminal.themeColors ?: TerminalColors.COLOR_SCHEME.mDefaultColors
        val thumbnail = model.tabThumbnails.screens.value[ThumbnailKey(host.id, sessionId, id)]?.withTheme(theme)
        return viewport.panePreview(id, cached, thumbnail, programOf(metas[id]), theme[TextStyle.COLOR_INDEX_BACKGROUND])
    }

    SideEffect {
        if (activeDrag?.from != blockId) activeDrag = null
        if (switch.cover?.id != blockId) switch.cover = null
        viewport.onPaneDragStart = if (overview == null && blockId != null && (previous != null || next != null)) {
            {
                if (activeDrag != null || viewport.width <= 0) false else {
                    val background = switch.cover?.background ?: viewport.terminalBackground
                    activeDrag = PaneDrag(blockId, previous, next, viewport.width.toFloat(), background)
                    true
                }
            }
        } else null
        viewport.onPaneDrag = { distance ->
            activeDrag?.let { drag ->
                if (distance > 0f && drag.previous != null && drag.previousPreview == null) {
                    drag.previousPreview = preview(drag.previous)
                }
                if (distance < 0f && drag.next != null && drag.nextPreview == null) {
                    drag.nextPreview = preview(drag.next)
                }
                drag.offset = paneDragOffset(distance, drag.width, drag.previous != null, drag.next != null)
            }
        }
        viewport.onPaneDragEnd = { velocity, cancelled ->
            activeDrag?.let { drag ->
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
                    if (activeDrag === drag) {
                        if (allowed) {
                            switch.cover = incoming
                            select(incoming.id)
                        }
                        activeDrag = null
                    }
                }
            }
        }
    }

    val cover = overview?.preview ?: switch.cover?.takeIf { it.id == blockId }
    val selected = overview?.target
    val overviewTerminal = terminal?.takeIf {
        selected != null && selected.hostId == host.id && selected.sessionId == sessionId &&
            selected.windowId == windowId && selected.blockId == blockId
    }
    val coverAlpha = if (overview == null) remember(cover) { Animatable(1f) }
        else remember(overview, overviewTerminal, phoneMode) { Animatable(1f) }
    LaunchedEffect(viewport, coverAlpha, terminal, phoneMode) {
        if (cover == null) return@LaunchedEffect
        if (overview != null) {
            // A slow route or resize must not uncover the old viewport or an unfinished B.
            val remaining = overviewWaitRemaining(overview.openedAt)
            if (remaining > 0) {
                withTimeoutOrNull(remaining) {
                    if (overviewTerminal != null) viewport.awaitSettledDraw(overviewTerminal, phoneMode)
                    else delay(remaining)
                }
            }
            coverAlpha.animateTo(0f, tween(OVERVIEW_FADE_MS))
            if (switch.overviewCover === overview) switch.overviewCover = null
        } else {
            if (terminal == null) delay(SWITCH_TIMEOUT_MS) else withTimeoutOrNull(SWITCH_TIMEOUT_MS) {
                viewport.awaitSettledDraw(terminal, phoneMode)
            }
            coverAlpha.animateTo(0f, tween(COVER_FADE_MS))
            if (switch.cover === cover) switch.cover = null
        }
    }

    val drag = activeDrag?.takeIf { overview == null && it.from == blockId }
    Box(modifier.clipToBounds().drawBehind {
        drawRect(Color(drag?.background ?: cover?.background ?: viewport.terminalBackground))
    }.testTag("terminal-viewport")) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationX = drag?.offset ?: 0f }) {
            AndroidView(factory = { viewport }, modifier = Modifier.fillMaxSize())
            if (cover != null) {
                val layer = Modifier.fillMaxSize().graphicsLayer { alpha = coverAlpha.value }
                PanePreviewScreen(cover, if (overview != null) layer.keepTapsOffTerminal() else layer)
            }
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
internal fun PanePreviewScreen(preview: PanePreview, modifier: Modifier) {
    if (preview.screen != null) {
        TabThumbnailCanvas(preview.screen, modifier, preview.grid, preview.cursorColumn, preview.cursorRow)
    } else {
        Box(modifier.background(Color(preview.background)), contentAlignment = Alignment.Center) {
            ProgramIcon(preview.program)
        }
    }
}

private suspend fun TerminalViewport.awaitSettledDraw(terminal: RemoteTerminal, phoneMode: Boolean) =
    suspendCancellableCoroutine<Unit> { continuation ->
        val cancel = afterTerminalDraw(terminal.session, revision = {
            val sizeReady = if (phoneMode) mode == TerminalViewport.Mode.PHONE && terminal.atRequestedPhoneSize
            else mode == TerminalViewport.Mode.MIRROR && remoteSize == terminal.remoteSize.value
            if (sizeReady) terminal.switchFrame else null
        }) { continuation.resume(Unit) }
        continuation.invokeOnCancellation { cancel() }
    }
