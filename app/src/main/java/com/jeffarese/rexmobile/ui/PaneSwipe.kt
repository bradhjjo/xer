package com.jeffarese.rexmobile.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.model.ThumbnailKey
import com.jeffarese.rexmobile.model.programOf
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.RemoteSize
import com.jeffarese.rexmobile.terminal.TerminalGrid
import com.jeffarese.rexmobile.terminal.TerminalViewport
import com.jeffarese.rexmobile.terminal.emulator.TerminalColors
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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
    // Overview handoffs for chat panes must not reveal either terminal during navigation.
    val chat: OverviewChat? = null,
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

internal class PaneInputHistory(var lastSeen: Target? = null)

internal class PaneSwitchState(
    initialOverview: OverviewCover? = null,
    private val inputHistory: PaneInputHistory = PaneInputHistory(),
) {
    var cover by mutableStateOf<PanePreview?>(null)
    var overviewCover by mutableStateOf(initialOverview)
    var refresh by mutableStateOf<PaneRefresh?>(null)
    var revealed by mutableStateOf<RemoteTerminal?>(null)
    var loading by mutableStateOf(true)

    private var inputTarget: Target? = null
    var inputBlocked by mutableStateOf(false)
        private set

    fun selectInputTarget(target: Target?) {
        if (inputTarget == target) return
        inputTarget = target
        val previous = inputHistory.lastSeen
        inputBlocked = target != null && previous != null && target != previous
        if (previous == null) inputHistory.lastSeen = target
    }

    fun releaseInput(target: Target, seen: Boolean) {
        if (inputTarget != target) return
        inputBlocked = false
        if (seen) inputHistory.lastSeen = target
    }
}

internal class PaneRefresh(val terminal: RemoteTerminal, var frame: Bitmap?)

private data class PaneSurface(val background: Color, val preview: PanePreview? = null, val frame: Bitmap? = null) {
    @Composable
    fun Draw(modifier: Modifier) {
        when {
            frame != null -> Image(frame.asImageBitmap(), null, modifier.background(background), contentScale = ContentScale.FillBounds)
            preview != null -> PanePreviewScreen(preview, modifier)
            else -> Box(modifier.background(background))
        }
    }
}

private class PresentedPane(
    val window: String?, val block: String?, val order: List<String>, val frozen: PaneSurface? = null,
    val freeze: () -> PaneSurface,
)

private class PanePresentation(var last: PresentedPane? = null)
private class RevealKey(var handoff: Any? = null)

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
    switch: PaneSwitchState,
    selectPane: (String) -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    paneOrder: List<String> = emptyList(),
    tabOrder: List<String> = emptyList(),
    orderedTab: Boolean = false,
) {
    var activeDrag by remember(host, sessionId, windowId) { mutableStateOf<PaneDrag?>(null) }
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(blockId)
    val neighbours by rememberUpdatedState(previous to next)
    val select by rememberUpdatedState(selectPane)
    val overview = switch.overviewCover
    val target = Target(host.id, sessionId, windowId.orEmpty(), blockId)

    fun preview(id: String): PanePreview {
        val cached = model.cachedTerminal(host, sessionId, id)
        val theme = cached?.themePalette()
            ?: blockId?.let { model.cachedTerminal(host, sessionId, it)?.themePalette() }
            ?: RemoteTerminal.themeColors ?: TerminalColors.COLOR_SCHEME.mDefaultColors
        val thumbnail = model.tabThumbnails.screens.value[ThumbnailKey(host.id, sessionId, id)]?.withTheme(theme)
        return viewport.panePreview(id, cached, thumbnail, programOf(metas[id]), theme[TextStyle.COLOR_INDEX_BACKGROUND])
    }

    SideEffect {
        // A refresh can cover the same attachment again without taking its input away.
        switch.selectInputTarget(target.takeIf { active && blockId != null })
        if (activeDrag?.from != blockId) activeDrag = null
        if (switch.cover?.id != blockId) switch.cover = null
        viewport.onPaneDragStart = if (active && overview == null && blockId != null && (previous != null || next != null)) {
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

    val presentation = remember { PanePresentation() }
    val neutral = PaneSurface(Rex.bg)
    val frozen = remember(active) { if (!active) presentation.last?.freeze?.invoke() else null }
    val explicit = switch.cover?.takeIf { it.id == blockId }
    val old = presentation.last
    val refresh = switch.refresh?.takeIf { it.terminal === terminal }
    val key = remember(windowId, blockId, terminal, active) { RevealKey() }
    // Clearing a spent cover must not start a new readiness wait for the same attachment.
    val handoff = refresh ?: overview ?: explicit ?: key.handoff
    SideEffect { key.handoff = handoff }
    var incoming by remember(key, handoff) {
        mutableStateOf(when {
            active && refresh?.frame != null -> PaneSurface(neutral.background, frame = refresh.frame)
            // Chat carries its own window-coordinate cover, outside the terminal viewport.
            overview != null -> PaneSurface(Color(overview.preview.background), preview = overview.preview.takeIf { it.chat == null })
            !active -> frozen ?: blockId?.let { preview(it).let { p -> PaneSurface(Color(p.background), preview = p) } } ?: neutral
            explicit != null -> PaneSurface(Color(explicit.background), preview = explicit)
            old?.frozen != null && old.window == windowId && old.block == blockId -> old.frozen
            blockId != null -> preview(blockId).let {
                PaneSurface(Color(it.background), preview = it.takeIf { it.screen != null || old != null })
            }
            else -> neutral
        })
    }
    val step = remember(windowId, blockId, active) {
        when {
            old == null -> 0
            old.window == windowId && old.block in old.order && blockId in old.order ->
                old.order.indexOf(blockId).compareTo(old.order.indexOf(old.block))
            orderedTab && old.window in tabOrder && windowId in tabOrder ->
                tabOrder.indexOf(windowId).compareTo(tabOrder.indexOf(old.window))
            else -> 0
        }
    }
    var outgoing by remember(windowId, blockId, active) {
        mutableStateOf(old?.takeIf { active && overview == null && explicit == null &&
            (it.window != windowId || it.block != blockId) }?.freeze?.invoke())
    }
    val swap = remember(windowId, blockId, active) { Animatable(if (outgoing == null) 1f else 0f) }
    LaunchedEffect(swap) {
        if (outgoing != null) {
            swap.animateTo(1f, if (step == 0) Motion.fade() else tween(Motion.SLIDE_MS, easing = FastOutSlowInEasing))
            outgoing = null
        }
    }

    val reveal = remember(key, handoff) { Animatable(1f) }
    var expired by remember(reveal) { mutableStateOf(false) }
    var covered by remember(reveal) { mutableStateOf(true) }
    val fade = remember(reveal) { Animatable(1f) }
    LaunchedEffect(reveal) {
        if (!active) return@LaunchedEffect
        switch.revealed = null
        val matches = overview == null || overview.target == target
        if (blockId == null && overview == null) return@LaunchedEffect
        val timeout = overview?.let { overviewWaitRemaining(it.openedAt) } ?: SWITCH_TIMEOUT_MS
        val ready = withTimeoutOrNull(timeout) {
            if (terminal == null || !matches) {
                delay(timeout)
                false
            } else {
                // Check the draw after the entrance, in case the grid changed during the motion.
                snapshotFlow { swap.value }.first { it == 1f }
                viewport.awaitSettledDraw(terminal)
                true
            }
        } == true
        if (!ready) {
            expired = true
            switch.releaseInput(target, seen = false)
            if (incoming.preview != null || incoming.frame != null) fade.animateTo(0f, Motion.fade())
            if (terminal == null || !matches) return@LaunchedEffect
            viewport.awaitSettledDraw(terminal)
        }
        switch.revealed = terminal
        switch.releaseInput(target, seen = true)
        reveal.animateTo(0f, tween(if (overview != null && !expired) OVERVIEW_FADE_MS else COVER_FADE_MS))
        covered = false
        if (switch.cover === explicit) switch.cover = null
        if (switch.overviewCover === overview) switch.overviewCover = null
        if (switch.refresh === refresh) switch.refresh = null
        refresh?.frame = null
        if (incoming.frame != null) incoming = incoming.copy(frame = null)
    }
    val hasPreview = incoming.preview != null || incoming.frame != null
    val loading = if (hasPreview) neutral else incoming
    SideEffect {
        if (refresh != null && active) viewport.coverApplied()
        if (active && switch.refresh?.terminal !== terminal) switch.refresh = null
        switch.loading = active && covered && (expired || (overview == null && explicit == null && incoming.preview?.screen == null && incoming.frame == null))
        if (!active && old != null && frozen != null) {
            presentation.last = PresentedPane(old.window, old.block, old.order, frozen) { frozen }
        }
        if (active) presentation.last = PresentedPane(windowId, blockId, paneOrder) {
            val lastFrame = switch.refresh?.takeIf { it.terminal === terminal }?.frame
            when {
                lastFrame != null && !expired -> PaneSurface(neutral.background, frame = lastFrame)
                switch.revealed === terminal && terminal != null ->
                    PaneSurface(neutral.background, frame = viewport.freezeFrame(), preview = incoming.preview)
                expired -> loading
                else -> incoming
            }
        }
    }

    val drag = activeDrag?.takeIf { active && overview == null && it.from == blockId }
    Box(modifier.clipToBounds().drawBehind {
        drawRect(drag?.background?.let(::Color) ?: if (covered) incoming.background else Color(viewport.terminalBackground))
    }.testTag("terminal-viewport")) {
        if (active && blockId != null) {
            // The snapshots move, never the newly attached live grid.
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = drag?.offset ?: 0f }) {
                AndroidView(factory = { viewport }, modifier = Modifier.fillMaxSize())
            }
        }
        outgoing?.Draw(Modifier.fillMaxSize().testTag("terminal-outgoing").graphicsLayer {
            translationX = -step * size.width * swap.value
        })
        if (covered) {
            Box(Modifier.fillMaxSize().testTag("terminal-cover").graphicsLayer {
                translationX = (drag?.offset ?: 0f) + step * size.width * (1f - swap.value)
                alpha = reveal.value * if (step == 0) swap.value else 1f
            }.then(if (overview != null && switch.inputBlocked) Modifier.keepTapsOffTerminal() else Modifier)) {
                if (expired) loading.Draw(Modifier.fillMaxSize().testTag("terminal-loading"))
                if (!expired || fade.value > 0f && hasPreview) {
                    incoming.Draw(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value })
                }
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
    if (preview.chat != null) {
        OverviewChatCanvas(preview.chat, modifier)
    } else if (preview.screen != null) {
        TabThumbnailCanvas(preview.screen, modifier, preview.grid, preview.cursorColumn, preview.cursorRow)
    } else {
        Box(modifier.background(Color(preview.background)), contentAlignment = Alignment.Center) {
            ProgramIcon(preview.program)
        }
    }
}

private suspend fun TerminalViewport.awaitSettledDraw(terminal: RemoteTerminal) =
    suspendCancellableCoroutine<Unit> { continuation ->
        val cancel = afterTerminalDraw(terminal.session, revision = {
            val emulator = terminal.session.emulator
            val size = emulator?.let { RemoteSize(it.mColumns, it.mRows) }
            val sizeReady = if (mode == TerminalViewport.Mode.PHONE) {
                terminal.atRequestedPhoneSize && size == phoneGridSize(previewGrid(null))
            } else size == remoteSize && size == terminal.remoteSize.value
            if (sizeReady) terminal.revealFrame else null
        }) { continuation.resume(Unit) }
        continuation.invokeOnCancellation { cancel() }
    }
