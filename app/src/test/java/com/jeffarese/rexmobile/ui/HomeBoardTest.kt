package com.jeffarese.rexmobile.ui

import android.content.Context
import android.os.Looper
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.SemanticsMatcher
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.FakeRex.Companion.status
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.rex.str
import com.jeffarese.rexmobile.rex.WindowView
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The Needs you board and tab list against a fake server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
// Touches on a card with only some of its corners rounded are told apart with real paths.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeBoardTest {
    @get:Rule val rule = createComposeRule()

    private val rex = FakeRex("b1", "b2", "b3")
    // An empty saved list, so the store doesn't seed this build's preset hosts beside the fake one.
    private val context: Context = ApplicationProvider.getApplicationContext<Context>().also {
        it.getSharedPreferences("hosts", Context.MODE_PRIVATE).edit().putString("list", "[]").commit()
    }
    private val model = AppModel(context, rex)
    private var opened: Target? = null
    private var edited: String? = null
    private val fourMinutesAgo = Instant.now().minusSeconds(4 * 60 + 10).toString()

    @After
    fun tearDown() {
        model.connections.value.forEach { it.disconnect() }
        model.scope.cancel()
    }

    /** Home on a host whose blocks report [statuses], once their metadata and tab are visible. */
    private fun show(vararg statuses: Pair<String, String>) {
        statuses.forEach { (bid, state) -> rex.block(bid).statuses = listOf(status("agent", state, title = "Task $bid", at = fourMinutesAgo)) }
        model.hostStore.add("Studio", "fake.test")
        rule.waitUntil(5_000) { model.connections.value.isNotEmpty() }
        conn().connect()
        rule.setContent { RexTheme { HomeScreen(model, onOpen = { opened = it }, onHosts = {}, onEditHost = { edited = it }) } }
        rule.waitUntil(10_000) {
            conn().state.value.blocks.values.count { it.pwd == "/tmp" } == 3 &&
                statuses.all { (bid, state) -> conn().state.value.blocks[bid]?.status?.state == state } &&
                rule.onAllNodesWithTag("window:w1").fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** An item of the open menu: its text can be on Home behind it too. */
    private fun menuItem(text: String) = rule.onNode(hasText(text) and hasAnyAncestor(isPopup()))

    /** Change what the host says of b1. */
    private fun publish(change: (BlockMeta) -> BlockMeta) {
        val state = conn().state.value
        (conn().state as MutableStateFlow<HostState>).value = state.copy(blocks = state.blocks + ("b1" to change(state.blocks.getValue("b1"))))
    }

    private fun openTabMenu() = rule.onNodeWithTag("window:w1").performTouchInput { longClick() }

    private fun conn(): HostConnection = model.connections.value.single()

    @Test
    fun onlyWaitingPanesGetCardsAndTheirTabStaysInTheSession() {
        show("b1" to "blocked", "b2" to "working", "b3" to "error")
        rule.onNodeWithTag("agent:b1").assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Needs you, 4 minutes ago"))
        rule.onNodeWithTag("agent:b2").assertDoesNotExist()
        rule.onNodeWithTag("agent:b3").assertDoesNotExist()
        rule.onNodeWithTag("window:w1").assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Working, Failed, new"))
        // The time is spoken as part of the state, not read out twice.
        rule.onNodeWithText("4m", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aFinishedPaneShowsOnItsTabEvenWithAnotherPaneWorking() {
        show("b2" to "working", "b3" to "done")
        rule.onNodeWithText("Needs you").assertDoesNotExist()
        rule.onNodeWithTag("agent:b2").assertDoesNotExist()
        rule.onNodeWithTag("agent:b3").assertDoesNotExist()
        rule.onNodeWithTag("window:w1")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Working, Done, new"))
    }

    @Test
    fun aTabsMenuFoldsItsSessionToALineThatUnfoldsIt() {
        show()
        openTabMenu()
        menuItem("Session · one").performClick()
        menuItem("New tab").assertIsDisplayed()
        menuItem("Rename session").assertIsDisplayed()
        menuItem("Close session").assertIsDisplayed()
        menuItem("Fold session").performClick()
        rule.onNodeWithTag("window:w1").assertDoesNotExist()
        rule.onNode(hasText("one") and hasText("1 tab")).assertIsDisplayed().performTouchInput { longClick() }
        menuItem("Rename session").assertIsDisplayed()
        menuItem("Unfold session").performClick()
        rule.onNodeWithTag("window:w1").assertIsDisplayed()
    }

    @Test
    fun aSessionsHeaderFoldsItAndAddsATab() {
        show()
        rule.onNodeWithContentDescription("Fold one").performClick()
        rule.onNodeWithTag("window:w1").assertDoesNotExist()
        rule.onNode(hasText("one") and hasText("1 tab")).performClick()
        rule.onNodeWithTag("window:w1").assertIsDisplayed()

        rex.handle = { method, payload ->
            if (method == "session.new_window") CompletableFuture.completedFuture(buildJsonObject { put("window_id", "w9") })
            else rex.answer(method, payload)
        }
        rule.onNodeWithContentDescription("New tab in one").performClick()
        rule.waitUntil(5_000) { shadowOf(Looper.getMainLooper()).idle(); opened == Target(conn().id, "s1", "w9", null) }
    }

    @Test
    fun aRowSaysWhatItsAgentIsDoing() {
        rex.windowLabel = "Named tab"
        show()
        fun says(status: ProgramStatus, line: String) {
            publish { it.copy(statuses = listOf(status)) }
            rule.waitUntil(5_000) {
                shadowOf(Looper.getMainLooper()).idle()
                rule.onAllNodes(hasTestTag("window:w1") and hasText(line)).fetchSemanticsNodes().isNotEmpty()
            }
        }
        says(ProgramStatus(state = "working", msg = "Adding Apple Pay"), "Adding Apple Pay")
        says(ProgramStatus(state = "working"), "Working")
        says(ProgramStatus(state = "done"), "Done")
    }

    @Test
    fun anIdleTabIsARowThatOpensItAndOffersTheSameActions() {
        rex.windowLabel = "Named tab"
        show()
        val row = rule.onNodeWithTag("window:w1").fetchSemanticsNode()
        assertEquals("Tab menu", row.config[SemanticsActions.OnLongClick].label)
        assertEquals("Idle", row.config[SemanticsProperties.StateDescription])
        assertEquals(true, row.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("3 panes"))
        rule.onNodeWithText("Named tab").assertIsDisplayed()
        rule.onNodeWithText("3 panes").assertIsDisplayed()
        rule.onNodeWithTag("window:w1").assertHeightIsAtLeast(48.dp).performClick()
        rule.runOnIdle { assertEquals(Target(conn().id, "s1", "w1", null), opened) }
        openTabMenu()
        rule.onNodeWithText("Rename tab").assertIsDisplayed()
        rule.onNodeWithText("Close tab").assertIsDisplayed()
    }

    @Test
    fun aRowIsAsTallWhateverItsState() {
        show()
        fun height() = rule.onNodeWithTag("window:w1").getUnclippedBoundsInRoot().let { it.bottom - it.top }
        val idle = height()
        for (state in listOf("working", "blocked", "error", "done")) {
            rex.controls.single().blockEvent("b1", "program_status_changed", buildJsonObject {
                put("record", status("agent", state, title = "Task b1", at = fourMinutesAgo))
            })
            rule.waitUntil(5_000) {
                shadowOf(Looper.getMainLooper()).idle()
                conn().state.value.blocks["b1"]?.status?.state == state
            }
            rule.waitForIdle()
            assertEquals(state, idle, height())
        }
    }

    @Test
    fun aLongTitleLeavesRoomForWhyItsAgentFailed() {
        rex.windowLabel = "A tab with a title much too long to fit on one line of a phone"
        show()
        publish { it.copy(statuses = listOf(ProgramStatus(state = "error", msg = "No space left"))) }
        rule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.onAllNodesWithText("No space left", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        val why = rule.onNodeWithText("No space left", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("${why.right - why.left}", why.right - why.left > 60.dp)
    }

    @Test
    fun aTabNamedByItsSessionShowsTheQuestionWithoutTheAgentsName() {
        rex.block("b1").process = "claude"
        rex.block("b1").title = "Claude Code"
        show()
        publish { it.copy(statuses = listOf(ProgramStatus(state = "blocked")), notification = "Claude Code · Run the tests?") }
        rule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.onAllNodesWithTag("agent:b1").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("window:w1").assert(hasText("one")).assert(hasText("Run the tests?"))
        rule.onNodeWithTag("agent:b1").assert(hasText("one")).assert(hasText("Run the tests?"))
    }

    @Test
    fun aTabFadesOutLookingAsItDid() {
        rex.block("b1").title = "Fix login"
        show()
        rule.onNodeWithTag("window:w1").assert(hasText("Fix login"))
        val state = conn().state.value
        val view = state.views.getValue("s1")
        val window = view.windows.orEmpty().single()
        val other = window.copy(windowId = "w2", layers = window.layers.orEmpty().map { l -> l.copy(blocks = l.blocks.orEmpty().filter { it.blockId == "b2" }) })
        fun show(vararg windows: WindowView, blocks: Map<String, BlockMeta>) {
            (conn().state as MutableStateFlow<HostState>).value = state.copy(views = state.views + ("s1" to view.copy(windows = windows.toList())), blocks = blocks)
        }
        show(window, other, blocks = state.blocks)
        rule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.onAllNodesWithTag("window:w2").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        show(other, blocks = state.blocks - "b1")
        // Its outgoing row is hidden from a screen reader, but still drawn.
        val outgoing = rule.onNodeWithTag("row:w1", useUnmergedTree = true)
        rule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeByFrame()
            rule.onAllNodes(hasText("Fix login") and hasClickAction()).fetchSemanticsNodes().isEmpty()
        }
        outgoing.assertExists()
        rule.onNodeWithText("Fix login", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Offline", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("Terminal", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun theLatestThreeRequestsShowUntilAllAreAskedFor() {
        show()
        val state = conn().state.value
        val view = state.views.getValue("s1")
        val ids = (1..5).map { "b$it" }
        val windows = view.windows.orEmpty().map { w -> w.copy(layers = w.layers.orEmpty().map { l -> l.copy(blocks = ids.map { l.blocks.orEmpty().first().copy(blockId = it) }) }) }
        val blocks = ids.associateWith { id ->
            state.blocks.getValue("b1").copy(statuses = listOf(ProgramStatus(state = "blocked", title = "Task $id", updatedAt = "2026-12-01T00:00:0${id.last()}Z")))
        }
        (conn().state as MutableStateFlow<HostState>).value = state.copy(views = state.views + ("s1" to view.copy(windows = windows)), blocks = blocks)
        fun waitForCard(id: String) = rule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.onAllNodesWithTag("agent:$id").fetchSemanticsNodes().isNotEmpty()
        }
        waitForCard("b5")
        rule.waitForIdle()
        fun top(id: String) = rule.onNodeWithTag("agent:$id").getUnclippedBoundsInRoot().top
        assertTrue(top("b5") < top("b4") && top("b4") < top("b3"))
        rule.onNodeWithTag("agent:b2").assertDoesNotExist()
        rule.onNodeWithTag("window:w1").assertExists()
        rule.onNodeWithText("Show all waiting (5)").performClick()
        waitForCard("b1")
        rule.onNodeWithText("Show fewer").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("agent:b2").assertDoesNotExist()
    }

    @Test
    fun aSplitTabsMenuOpensItsPanesAndActsOnEach() {
        rex.block("b2").process = "claude"
        rex.block("b3").process = "codex"
        show("b2" to "working")
        val requests = CopyOnWriteArrayList<Pair<String, JsonObject>>()
        rex.handle = { method, payload -> requests += method to payload; rex.answer(method, payload) }
        openTabMenu()
        menuItem("Claude").performClick()
        rule.runOnIdle { assertEquals(Target(conn().id, "s1", "w1", "b2"), opened) }

        openTabMenu()
        rule.onNodeWithContentDescription("More for Claude").performClick()
        menuItem("Split down").performClick()
        rule.waitUntil(5_000) { requests.any { it.first == "session.new_split" } }
        val split = requests.first { it.first == "session.new_split" }.second
        assertEquals("b2", split.str("anchor_id"))
        assertEquals("vertical", split.str("direction"))

        openTabMenu()
        rule.onNodeWithContentDescription("More for Codex").performClick()
        menuItem("Close pane").performClick()
        rule.onNodeWithText("Close this pane?").assertIsDisplayed()
        assertEquals(0, requests.count { it.first == "block.close" })
        rule.onNodeWithText("Close").performClick()
        rule.waitUntil(5_000) { requests.any { it.first == "block.close" } }
        assertEquals("b3", requests.first { it.first == "block.close" }.second.str("block_id"))
    }

    @Test
    fun theSameTabKeepsItsMenuAndDialogAsItChangesFromIdleToWorkingToDone() {
        rex.windowLabel = "Named tab"
        show()
        openTabMenu()

        fun report(state: String) {
            rex.controls.single().blockEvent("b1", "program_status_changed", buildJsonObject {
                put("record", status("agent", state, at = fourMinutesAgo))
            })
            rule.waitUntil(5_000) { conn().state.value.blocks["b1"]?.status?.state == state }
        }

        report("working")
        rule.onNodeWithText("Rename tab").assertIsDisplayed()
        rule.onNodeWithText("Close tab").performClick()
        rule.onNodeWithText("Close this tab?").assertIsDisplayed()
        report("done")
        rule.onNodeWithText("Close this tab?").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick()
        rule.onNodeWithTag("window:w1").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Done, new"))
            .assert(SemanticsMatcher("says when it finished") { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("3 panes, 4 minutes ago") == true
            })
    }

    @Test
    fun aQuickReconnectLeavesAWorkingTabAndItsHostAsTheyAre() {
        show("b1" to "working")
        val row = rule.onNodeWithTag("row:w1", useUnmergedTree = true)
        row.assertIsDisplayed()
        rule.mainClock.autoAdvance = false
        conn().disconnect()
        rule.waitUntil(5_000) { conn().state.value.status == ConnStatus.IDLE }
        // Let the new status reach Home between frames, still within the wait.
        repeat(5) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(100) }
        fun says(state: String) = rule.onNodeWithTag("window:w1")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state))
        says("Working")
        rule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(100)
            rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Working")).fetchSemanticsNodes().isEmpty()
        }
        // Not that it is idle, which isn't known.
        says("Offline")
    }

    @Test
    fun searchFindsIdleTabsByFolderAndAgentsStillFiltersThem() {
        rex.windowLabel = "Named tab"
        show()
        rule.onNodeWithContentDescription("Agents only").performClick()
        rule.onNodeWithTag("window:w1").assertDoesNotExist()
        rule.onNodeWithContentDescription("Agents only").performClick()
        rule.onNodeWithContentDescription("Search").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("/tmp")
        rule.onNodeWithTag("window:w1").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextInput("/other")
        rule.onNodeWithTag("window:w1").assertDoesNotExist()
    }

    @Test
    fun aHostStartingWorkDoesNotPassAnIdleHost() {
        show()
        val second = model.hostStore.add("Laptop", "laptop.test")
        rule.waitUntil(5_000) { model.connection(second.id) != null }
        model.connection(second.id)!!.connect()
        rule.waitUntil(5_000) { model.connection(second.id)!!.state.value.blocks["b1"]?.pwd == "/tmp" }
        rex.controls.single { it.request().url.host == "laptop.test" }.blockEvent("b1", "program_status_changed", buildJsonObject {
            put("record", status("agent", "working"))
        })
        val working = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Working")
        rule.waitUntil(5_000) { rule.onAllNodes(working).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(rule.onNodeWithText("Studio").getUnclippedBoundsInRoot().top <
            rule.onNodeWithText("Laptop").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun aHostsMenuActsOnItAndOpensItsSessionsPanes() {
        rex.block("b2").process = "claude"
        rex.windowLabel = "Named tab"
        show()
        rule.onNodeWithText("Studio").performTouchInput { longClick() }
        menuItem("Reconnect").assertIsDisplayed()
        menuItem("New session").assertIsDisplayed()
        menuItem("one").performClick()
        menuItem("New tab").assertIsDisplayed()
        menuItem("Claude · Named tab").performClick()
        rule.runOnIdle { assertEquals(Target(conn().id, "s1", "w1", "b2"), opened) }

        // It opens on its first page again, and back leaves a session's.
        rule.onNodeWithText("Studio").performClick()
        menuItem("one").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        menuItem("Edit host").performClick()
        rule.runOnIdle { assertEquals(conn().id, edited) }
        rule.onNodeWithContentDescription("Menu for Studio").performClick()
        menuItem("New session").assertIsDisplayed()
    }

    @Test
    fun aTabThatGoesTakesItsOpenMenuWithIt() {
        show()
        rule.onNodeWithTag("window:w1").performTouchInput { longClick() }
        rule.onNodeWithText("Rename tab").assertIsDisplayed()
        rex.handle = { method, payload ->
            if (method == "session.view") CompletableFuture.completedFuture(buildJsonObject {
                put("revision", 2L)
                put("session_id", "s1")
                putJsonArray("windows") {}
            }) else rex.answer(method, payload)
        }
        rex.controls.first().viewChanged(2L)
        rule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.onAllNodesWithText("Rename tab").fetchSemanticsNodes().isEmpty()
        }
        rule.onNodeWithText("No tabs").assertIsDisplayed()
    }

    @Test
    fun sessionCollapseFadesTabsOutMidTransition() {
        show()
        openTabMenu()
        menuItem("Session · one").performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        menuItem("Fold session").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(Motion.FADE_MS / 2L)
        rule.onNodeWithTag("window:w1").assertExists()
        rule.mainClock.advanceTimeBy(Motion.SIZE_MS + 64L)
        rule.onNodeWithTag("window:w1").assertDoesNotExist()
        rule.onNodeWithText("1 tab").assertExists()
    }

    @Test
    fun lastTabRemovedCrossFadesToEmptySession() {
        show()
        rex.revision = 2L
        rex.handle = { method, payload ->
            if (method == "session.view") {
                CompletableFuture.completedFuture(buildJsonObject {
                    put("revision", 2L)
                    put("session_id", "s1")
                    putJsonArray("windows") {}
                })
            } else rex.answer(method, payload)
        }

        rule.mainClock.autoAdvance = false
        rex.controls.first().event(buildJsonObject {
            put("type", "session_event")
            putJsonObject("payload") {
                put("session_id", "s1")
                putJsonObject("event") {
                    put("type", "session_view_changed")
                    putJsonObject("payload") { put("revision", 2L) }
                }
            }
        })
        // Wait for the screen, not the connection: the state reaches Home through hostStates, on other threads.
        rule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeByFrame()
            rule.onAllNodesWithText("No tabs").fetchSemanticsNodes().isNotEmpty()
        }
        rule.mainClock.advanceTimeBy(Motion.FADE_MS / 2L)
        rule.onNodeWithTag("window:w1").assertExists()
        rule.onNodeWithText("No tabs").assertExists()

        rule.mainClock.advanceTimeBy(Motion.SIZE_MS + 64L)
        rule.onNodeWithTag("window:w1").assertDoesNotExist()
        rule.onNodeWithText("No tabs").assertExists()
    }
}
