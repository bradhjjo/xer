package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.model.programOf

internal data class PaneWorker(val target: Target, val program: String, val blocked: Boolean)

internal fun selectPaneWorkers(state: HostState, hostId: String, sessionId: String, shownWindowId: String?): List<PaneWorker> {
    val workers = buildList {
        for (window in state.views[sessionId]?.windows.orEmpty()) {
            if (window.windowId == shownWindowId) continue
            val terminals = window.terminalBlocks.associateBy { it.blockId }
            val placed = paneOrder(window.placedBlocks.filter { (id, rect) -> id in terminals && rect.size >= 4 }).distinct()
            for (id in placed + (terminals.keys - placed.toSet())) {
                val meta = state.blocks[id]
                val status = meta?.status?.state
                if (status == "blocked" || status == "working") {
                    add(PaneWorker(Target(hostId, sessionId, window.windowId, id), programOf(meta), status == "blocked"))
                }
            }
        }
    }
    return workers.sortedByDescending { it.blocked }
}

internal data class WorkerFit(val icons: Int, val hidden: Int)

/** Pick the largest prefix that fits, counting the full (potentially wider) overflow label each time. */
internal fun fitPaneWorkers(
    total: Int,
    available: Int,
    stackWidth: (Int) -> Int,
    labelWidth: (Int) -> Int,
    gap: Int,
): WorkerFit? {
    if (total == 0) return null
    for (icons in minOf(total, 3) downTo 0) {
        val hidden = total - icons
        val width = (if (icons > 0) stackWidth(icons) else 0) +
            (if (hidden > 0) labelWidth(hidden) else 0) +
            (if (icons > 0 && hidden > 0) gap else 0)
        if (width <= available) return WorkerFit(icons, hidden)
    }
    return null
}
