package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.rex.BlockInfo
import com.jeffarese.rexmobile.rex.Layer
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.rex.WindowView
import org.junit.Assert.assertEquals
import org.junit.Test

class TabOrderTest {
    private fun window(id: String, vararg panes: String) =
        WindowView(id, layers = listOf(Layer(blocks = panes.map { BlockInfo(it) })))

    private fun meta(vararg states: String) = BlockMeta("s1", statuses = states.map { ProgramStatus(state = it) })

    @Test
    fun tabsThatNeedTheUserComeFirstThenWorkingOnesAndFinishedOnesLast() {
        val metas = mapOf(
            "done" to meta("done"), "idle" to meta(), "working" to meta("working"),
            "error" to meta("error"), "blocked" to meta("blocked"), "done2" to meta("done"),
            "mixed-a" to meta("done"), "mixed-b" to meta("working"),
        )
        val windows = listOf(
            window("w-done", "done"), window("w-idle", "idle"), window("w-working", "working"),
            window("w-error", "error"), window("w-blocked", "blocked"), window("w-done2", "done2"),
            window("w-mixed", "mixed-a", "mixed-b"),
        )
        val order = windows.sortedBy { tabOrder(it, metas, live = true) }.map { it.windowId }
        assertEquals(listOf("w-blocked", "w-error", "w-working", "w-mixed", "w-idle", "w-done", "w-done2"), order)
    }

    @Test
    fun workOnAnOfflineHostIsNotClaimed() {
        val metas = mapOf("working" to meta("working"), "idle" to meta())
        val windows = listOf(window("w-working", "working"), window("w-idle", "idle"))
        assertEquals(tabOrder(windows[1], metas, live = false), tabOrder(windows[0], metas, live = false))
    }

    @Test
    fun offlineTabsWithWorkAndAResultStillSortAsFinished() {
        val metas = mapOf("mixed" to meta("working", "done"), "working" to meta("working"), "done" to meta("done"))
        val windows = listOf(
            window("w-mixed-pane", "mixed"), window("w-split", "working", "done"), window("w-idle", "idle"),
        )
        val order = windows.sortedBy { tabOrder(it, metas, live = false) }.map { it.windowId }
        assertEquals(listOf("w-idle", "w-mixed-pane", "w-split"), order)
    }
}
