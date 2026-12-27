package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.rex.BlockInfo
import com.jeffarese.rexmobile.rex.Layer
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.rex.WindowView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test
    fun aTabShowsItsMostUrgentPanesStatusAndNoWorkWhileOffline() {
        val metas = mapOf("idle" to meta("idle"), "done" to meta("done"), "working" to meta("working"), "error" to meta("error"))
        fun state(live: Boolean, vararg panes: String) = tabStatus(window("w", *panes), metas, live)?.second?.state
        assertEquals("error", state(true, "done", "working", "error"))
        assertEquals("working", state(true, "done", "working"))
        assertEquals("done", state(false, "done", "working"))
        assertNull(state(false, "working"))
        assertNull(state(true, "idle"))
    }

    @Test
    fun activityAndNewOutputPutATabAboveIdleOnes() {
        val w = window("w", "a", "b")
        fun active(a: BlockMeta = meta(), b: BlockMeta = meta(), live: Boolean = true, closing: Boolean = false) =
            tabIsActive(w, mapOf("a" to a, "b" to b), live, closing)
        assertEquals(false, active())
        assertEquals(false, active(meta("idle")))
        assertEquals(false, active(meta().copy(exited = true)))
        assertEquals(true, active(b = meta().copy(unseen = true)))
        for (state in listOf("working", "blocked", "error", "done")) {
            assertEquals(state, true, active(b = meta(state)))
        }
        assertEquals(true, active(closing = true))
        assertEquals(false, active(b = meta("working"), live = false))
        assertEquals(true, active(b = meta("working").copy(unseen = true), live = false))
    }

    @Test
    fun onlyBlockedAndFailedTabsShowWhatTheAgentSaid() {
        fun detail(state: String, msg: String?) =
            ProgramStatus(state = state, msg = msg).let { tabDetail(BlockMeta("s1", statuses = listOf(it)) to it, "Fix login") }
        assertNull(detail("working", "Running tests"))
        assertNull(detail("done", "Tests passed"))
        assertEquals("Tests failed", detail("error", "Tests failed"))
        assertEquals("Confirm access", detail("blocked", "Confirm access"))
        assertNull(detail("error", null))
        assertNull(detail("error", "Fix login"))
        assertNull(tabDetail(null, "bash"))
    }
}
