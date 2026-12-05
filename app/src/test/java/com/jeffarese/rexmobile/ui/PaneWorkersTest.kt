package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.rex.BlockInfo
import com.jeffarese.rexmobile.rex.Layer
import com.jeffarese.rexmobile.rex.LayoutNode
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.rex.SessionView
import com.jeffarese.rexmobile.rex.WindowView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class PaneWorkersTest {
    @Test fun `selects busy terminal panes in other tabs of the current session`() {
        val shown = WindowView("shown", layers = listOf(Layer(blocks = listOf(BlockInfo("shown-busy")))))
        val first = WindowView("first", layers = listOf(Layer(
            blocks = listOf(BlockInfo("working"), BlockInfo("right"), BlockInfo("left"), BlockInfo("done"),
                BlockInfo("idle"), BlockInfo("missing"), BlockInfo("non-terminal", creatorName = "walkthrough")),
            layout = LayoutNode(split = LayoutNode.Split(
                before = LayoutNode(rect = listOf(0.5, 0.0, 0.5, 1.0), blockId = "right"),
                after = LayoutNode(rect = listOf(0.0, 0.0, 0.5, 1.0), blockId = "left"),
            )),
        ), Layer(
            blocks = listOf(BlockInfo("short-rect")),
            layout = LayoutNode(rect = emptyList(), blockId = "short-rect"),
        ), Layer(
            blocks = listOf(BlockInfo("incomplete-rect")),
            layout = LayoutNode(rect = listOf(0.0, -1.0, 1.0), blockId = "incomplete-rect"),
        )))
        val second = WindowView("second", layers = listOf(Layer(blocks = listOf(BlockInfo("second-working"), BlockInfo("second-blocked")))))
        val other = WindowView("other", layers = listOf(Layer(blocks = listOf(BlockInfo("other-busy")))))
        val state = HostState(
            views = mapOf("here" to SessionView(windows = listOf(shown, first, second)), "elsewhere" to SessionView(windows = listOf(other))),
            blocks = mapOf(
                "shown-busy" to meta("blocked"),
                "working" to meta("working"),
                "right" to meta("blocked"),
                "left" to meta("blocked", "claude"),
                "short-rect" to meta("blocked"),
                "incomplete-rect" to meta("blocked"),
                "done" to meta("done"),
                "idle" to meta("idle"),
                "non-terminal" to meta("blocked"),
                "second-working" to meta("working"),
                "second-blocked" to meta("blocked"),
                "other-busy" to meta("working", session = "elsewhere"),
            ),
        )
        assertEquals(listOf(
            PaneWorker(Target("host", "here", "first", "left"), "claude", true),
            PaneWorker(Target("host", "here", "first", "right"), "bash", true),
            PaneWorker(Target("host", "here", "first", "short-rect"), "bash", true),
            PaneWorker(Target("host", "here", "first", "incomplete-rect"), "bash", true),
            PaneWorker(Target("host", "here", "second", "second-blocked"), "bash", true),
            PaneWorker(Target("host", "here", "first", "working"), "bash", false),
            PaneWorker(Target("host", "here", "second", "second-working"), "bash", false),
        ), selectPaneWorkers(state, "host", "here", "shown"))
    }

    @Test fun `fits up to three icons and grows overflow as space shrinks`() {
        assertEquals(WorkerFit(3, 0), fit(3, 52))
        assertEquals(WorkerFit(3, 8), fit(11, 73))
        assertEquals(WorkerFit(2, 9), fit(11, 72))
        assertEquals(WorkerFit(1, 10), fit(11, 57))
        assertEquals(WorkerFit(0, 11), fit(11, 21))
        assertNull(fit(11, 20))
        assertNull(fit(0, 200))
    }

    private fun meta(status: String, program: String = "bash", session: String = "here") =
        BlockMeta(session, process = program, statuses = listOf(ProgramStatus(state = status)))

    private fun fit(total: Int, width: Int) = fitPaneWorkers(
        total, width, stackWidth = { 22 + (it - 1) * 15 }, labelWidth = { "+$it".length * 7 }, gap = 7,
    )
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class PaneWorkerButtonTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `the worker button keeps the center fixed and takes taps only inside the visible strip`() {
        val workers = mutableStateOf(emptyList<PaneWorker>())
        val shown = mutableStateOf(true)
        var taps = 0
        rule.setContent {
            RexTheme {
                Column {
                    Spacer(Modifier.height(20.dp))
                    AnimatedVisibility(shown.value, exit = fadeOut(Motion.fade())) {
                        PaneHandle(
                            panes = listOf("shell"), selected = "shell", metas = emptyMap(),
                            onSelect = {}, onSplit = {}, canSplit = true,
                            workers = workers.value, workersEnabled = { shown.value }, onWorkers = { taps++ },
                        )
                    }
                }
            }
        }
        val split = rule.onNodeWithContentDescription("Split pane")
        val before = split.getUnclippedBoundsInRoot()
        rule.runOnIdle {
            workers.value = List(4) { PaneWorker(Target("host", "session", "other", "pane$it"), "bash", it == 0) }
        }
        val button = rule.onNodeWithContentDescription("4 workers, 1 waiting for you").assertIsDisplayed()
        val bounds = button.getUnclippedBoundsInRoot()
        assertEquals(before, split.getUnclippedBoundsInRoot())
        assertTrue(bounds.right < before.left)
        assertTrue(bounds.right - bounds.left >= 48.dp)
        assertEquals(36.dp, bounds.bottom - bounds.top)
        val x = (bounds.left + bounds.right) / 2f
        rule.onRoot().performTouchInput { click(Offset(x.toPx(), (bounds.top - 1.dp).toPx())) }
        rule.runOnIdle { assertEquals(0, taps) }
        rule.onRoot().performTouchInput { click(Offset(x.toPx(), (bounds.top + 1.dp).toPx())) }
        rule.runOnIdle { assertEquals(1, taps) }

        rule.mainClock.autoAdvance = false
        rule.runOnIdle {
            shown.value = false
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeBy(48)
        split.assertIsDisplayed() // Exit fade hasn't finished.
        button.assertDoesNotExist()
        rule.onRoot().performTouchInput { click(Offset(x.toPx(), (bounds.top + 1.dp).toPx())) }
        rule.runOnIdle { assertEquals(1, taps) }
    }
}
