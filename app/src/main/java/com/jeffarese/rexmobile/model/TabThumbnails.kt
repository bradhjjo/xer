package com.jeffarese.rexmobile.model

import android.os.SystemClock
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.emulator.TerminalColors
import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

internal data class ThumbnailKey(val hostId: String, val sessionId: String, val blockId: String)

/** A copy of the visible rows, independent of the emulator and its history. */
internal class TabThumbnail private constructor(
    val columns: Int,
    val rows: Int,
    val lines: List<List<Run>>,
    val palette: IntArray,
    val reverseVideo: Boolean,
    val readAt: Long,
    private val programColors: IntArray?,
) {
    data class Run(val column: Int, val width: Int, val text: String, val style: Long, val wide: Boolean)

    val background: Int get() = palette[if (reverseVideo) TextStyle.COLOR_INDEX_FOREGROUND else TextStyle.COLOR_INDEX_BACKGROUND]

    /** A control read can take the pane's theme later. A live capture already has its full palette. */
    fun withTheme(theme: IntArray): TabThumbnail {
        val overrides = programColors ?: return this
        val colors = IntArray(theme.size) { overrides[it].takeIf { color -> color != 0 } ?: theme[it] }
        return TabThumbnail(columns, rows, lines, colors, reverseVideo, readAt, overrides)
    }

    companion object {
        fun capture(emulator: TerminalEmulator): TabThumbnail = capture(emulator, null)

        fun captureControl(emulator: TerminalEmulator, theme: IntArray): TabThumbnail {
            // Save just the colors the redraw set, not defaults from the temporary emulator.
            emulator.mColors.mCurrentColors.fill(0)
            emulator.applyProgramColors()
            val overrides = emulator.mColors.mCurrentColors.copyOf()
            return capture(emulator, overrides).withTheme(theme)
        }

        private fun capture(emulator: TerminalEmulator, programColors: IntArray?): TabThumbnail {
            val columns = emulator.mColumns
            val rows = emulator.mRows
            val lines = List(rows) { y ->
                val row = emulator.screen.allocateFullLineIfNecessary(y)
                buildList {
                    var column = 0
                    while (column < columns) {
                        val style = row.getStyle(column)
                        val start = row.findStartOfColumn(column)
                        val glyphWidth = row.getWidth(column).coerceAtLeast(1)
                        var endColumn = (column + glyphWidth).coerceAtMost(columns)
                        var end = row.findStartOfColumn(endColumn)
                        // Batch ASCII text but leave other graphemes at their emulator cell positions.
                        if (endColumn == column + 1 && end == start + 1 && row.mText[start] in ' '..'~') {
                            while (endColumn < columns && row.getStyle(endColumn) == style && row.getWidth(endColumn) == 1 &&
                                row.findStartOfColumn(endColumn + 1) == end + 1 && row.mText[end] in ' '..'~'
                            ) {
                                endColumn++
                                end++
                            }
                        }
                        add(Run(column, endColumn - column, String(row.mText, start, end - start), style, wide = glyphWidth > 1))
                        column = endColumn
                    }
                }
            }
            return TabThumbnail(columns, rows, lines, emulator.mColors.mCurrentColors.copyOf(), emulator.isReverseVideo,
                SystemClock.elapsedRealtime(), programColors)
        }
    }
}

/** Last screens in memory. Reads belong to the caller's page, not the app's long-lived scope. */
internal class TabThumbnails(parallelism: Int = 3) {
    private val slots = Semaphore(parallelism)
    private val _screens = MutableStateFlow<Map<ThumbnailKey, TabThumbnail>>(emptyMap())
    val screens = _screens.asStateFlow()

    suspend fun request(host: HostConnection, sessionId: String, blockIds: Collection<String>) = coroutineScope {
        val theme = (RemoteTerminal.themeColors ?: TerminalColors.COLOR_SCHEME.mDefaultColors).copyOf()
        for (id in blockIds.distinct()) launch {
            slots.withPermit {
                val screen = withTimeoutOrNull(READ_MS) {
                    readPaneScreen(host, sessionId, id) { TabThumbnail.captureControl(it, theme) }
                }
                currentCoroutineContext().ensureActive()
                if (screen != null) store(ThumbnailKey(host.id, sessionId, id), screen)
            }
        }
    }

    /** Called on the main thread for the open pane's live emulator. */
    fun captureLive(key: ThumbnailKey, emulator: TerminalEmulator) = store(key, TabThumbnail.capture(emulator))

    private fun store(key: ThumbnailKey, screen: TabThumbnail) {
        synchronized(this) {
            val next = LinkedHashMap(_screens.value)
            // A refresh makes the entry the newest, so the oldest read is dropped first.
            next.remove(key)
            next[key] = screen
            if (next.size > MAX_ENTRIES) next.remove(next.keys.first())
            _screens.value = next
        }
    }

    private companion object {
        const val MAX_ENTRIES = 48
        const val READ_MS = 6_000L
    }
}
