package com.jeffarese.rexmobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.TabThumbnail
import com.jeffarese.rexmobile.model.ThumbnailKey
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
internal fun KeepTabScreensLive(
    model: AppModel, host: HostConnection, sessionId: String, blockIds: List<String>, active: Boolean,
    live: RemoteTerminal? = null,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, host, sessionId, blockIds, active, lifecycle, live) {
        if (!active || blockIds.isEmpty()) return@LaunchedEffect
        val panes = blockIds.distinct()
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            host.dataCompressed.map { it == true }.distinctUntilChanged().collectLatest { compressed ->
                refreshTabScreens(model, host, sessionId, panes, compressed, live)
            }
        }
    }
}

private suspend fun refreshTabScreens(
    model: AppModel, host: HostConnection, sessionId: String, blockIds: List<String>, compressed: Boolean,
    live: RemoteTerminal?,
) = coroutineScope {
    // Once per page, not once per tick: warming a large page repeatedly would evict its own streams.
    if (compressed) blockIds.forEach { model.prewarm(host, sessionId, it) }
    val cache = model.tabThumbnails
    for (id in blockIds) launch {
        val key = ThumbnailKey(host.id, sessionId, id)
        val pane = listOf(id)
        var initialRead = true
        while (isActive) {
            // The pane on screen shows its emulator even while it catches up, as the user sees it.
            val shown = live?.takeIf { it.host === host && it.sessionId == sessionId && it.blockId == id }
            val terminal = shown ?: model.cachedTerminal(host, sessionId, id)?.takeUnless { it.paused }
            val emulator = terminal?.takeUnless { it !== shown && it.syncing.value }?.session?.emulator
            val previous = cache.screens.value[key]
            when {
                emulator != null -> {
                    if (!terminal.session.isUpdateHeld && (previous == null || !emulator.matches(previous))) {
                        cache.captureLive(key, emulator)
                    }
                    delay(LIVE_REFRESH_MS)
                }
                !compressed -> {
                    // Await the read before scheduling another one. The cache limits work across panes.
                    cache.request(host, sessionId, pane)
                    delay(CONTROL_REFRESH_MS)
                }
                else -> {
                    // Keep the initial thumbnail for panes prewarm could not keep or start.
                    if (terminal == null && initialRead && previous == null) cache.request(host, sessionId, pane)
                    initialRead = false
                    delay(LIVE_REFRESH_MS)
                }
            }
        }
    }
}

// The session's screen callback is private to its view. Compare the visible rows in place rather
// than allocating a thumbnail on every tick; the emulator already caches unchanged rows.
private fun TerminalEmulator.matches(screen: TabThumbnail): Boolean {
    if (mColumns != screen.columns || mRows != screen.rows || isReverseVideo != screen.reverseVideo ||
        !mColors.mCurrentColors.contentEquals(screen.palette)
    ) return false
    val buffer = this.screen
    for (y in 0 until mRows) {
        val row = buffer.allocateFullLineIfNecessary(y)
        for (run in screen.lines[y]) {
            val start = row.findStartOfColumn(run.column)
            val endColumn = run.column + run.width
            if (row.findStartOfColumn(endColumn) - start != run.text.length) return false
            for (i in run.text.indices) if (row.mText[start + i] != run.text[i]) return false
            // A run is one grapheme or a batch of single-column ASCII cells of one style.
            if (run.width > 1 && run.text.length == run.width && run.text.all { it in ' '..'~' }) {
                for (x in run.column until endColumn) {
                    if (row.getWidth(x) != 1 || row.getStyle(x) != run.style) return false
                }
            } else if (row.getWidth(run.column) != run.width || row.getStyle(run.column) != run.style) return false
        }
    }
    return true
}

private const val LIVE_REFRESH_MS = 250L
private const val CONTROL_REFRESH_MS = 1_000L
