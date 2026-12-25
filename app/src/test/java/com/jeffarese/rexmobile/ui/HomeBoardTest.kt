package com.jeffarese.rexmobile.ui

import android.content.Context
import android.os.Looper
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.SemanticsMatcher
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.FakeRex.Companion.status
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.rex.str
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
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
        rule.setContent { RexTheme { HomeScreen(model, onOpen = { opened = it }, onHosts = {}) } }
        rule.waitUntil(10_000) {
            conn().state.value.blocks.values.count { it.pwd == "/tmp" } == 3 &&
                statuses.all { (bid, state) -> conn().state.value.blocks[bid]?.status?.state == state } &&
                rule.onAllNodesWithTag("window:w1").fetchSemanticsNodes().isNotEmpty()
        }
    }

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
    fun theSessionChevronFoldsTabsAndLongPressOpensManagement() {
        show()
        rule.onNodeWithContentDescription("Collapse").performClick()
        rule.onNodeWithTag("window:w1").assertDoesNotExist()
        rule.onNodeWithContentDescription("Expand").performClick()
        rule.onNodeWithTag("window:w1").assertIsDisplayed()
        rule.onNodeWithContentDescription("Collapse").performTouchInput { longClick() }
        rule.onNodeWithText("Rename session").assertIsDisplayed()
        rule.onNodeWithText("Close session").assertIsDisplayed()
    }

    @Test
    fun aTabLongPressOffersRenameAndClose() {
        rex.windowLabel = "Named tab"
        show()
        val row = rule.onNodeWithTag("window:w1").fetchSemanticsNode()
        assertEquals("Tab menu", row.config[SemanticsActions.OnLongClick].label)
        assertEquals(true, row.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("3 panes"))
        rule.onNodeWithText("Named tab").assertIsDisplayed()
        rule.onNodeWithText("/tmp").assertIsDisplayed()
        rule.onNodeWithTag("window:w1").performTouchInput { longClick() }
        rule.onNodeWithText("Rename tab").assertIsDisplayed()
        rule.onNodeWithText("Close tab").assertIsDisplayed()
    }

    @Test
    fun aSplitTabShowsItsPanesWhichOpenAndHaveTheirOwnMenu() {
        show("b2" to "working")
        val requests = CopyOnWriteArrayList<Pair<String, JsonObject>>()
        rex.handle = { method, payload -> requests += method to payload; rex.answer(method, payload) }
        rule.onNodeWithTag("pane:b2").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Working")).performClick()
        rule.runOnIdle { assertEquals(Target(conn().id, "s1", "w1", "b2"), opened) }

        rule.onNodeWithTag("pane:b2").performTouchInput { longClick() }
        rule.onNodeWithText("Split down").performClick()
        rule.waitUntil(5_000) { requests.any { it.first == "session.new_split" } }
        val split = requests.first { it.first == "session.new_split" }.second
        assertEquals("b2", split.str("anchor_id"))
        assertEquals("vertical", split.str("direction"))

        rule.onNodeWithTag("pane:b3").performTouchInput { longClick() }
        rule.onNodeWithText("Close pane").performClick()
        rule.onNodeWithText("Close this pane?").assertIsDisplayed()
        assertEquals(0, requests.count { it.first == "block.close" })
        rule.onNodeWithText("Close").performClick()
        rule.waitUntil(5_000) { requests.any { it.first == "block.close" } }
        assertEquals("b3", requests.first { it.first == "block.close" }.second.str("block_id"))
    }

    @Test
    fun holdingASessionOrHostTitleActsOnIt() {
        show()
        rule.onNodeWithContentDescription("Collapse").performTouchInput { longClick() }
        rule.onNodeWithText("Open").performClick()
        rule.runOnIdle { assertEquals(Target(conn().id, "s1", "w1", null), opened) }
        // The long press that opened the menu didn't fold the session too.
        rule.onNodeWithTag("window:w1").assertIsDisplayed()

        rule.onNodeWithText("Studio").performTouchInput { longClick() }
        rule.onNodeWithText("Reconnect").assertIsDisplayed()
        // The name field's cursor blinks for as long as the dialog is up, which would never be idle.
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("New session").performClick()
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("New session on Studio").assertIsDisplayed()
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
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("Collapse").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(Motion.FADE_MS / 2L)
        rule.onNodeWithTag("window:w1").assertExists()
        rule.mainClock.advanceTimeBy(Motion.SIZE_MS + 64L)
        rule.onNodeWithTag("window:w1").assertDoesNotExist()
        rule.onNodeWithContentDescription("Expand").assertExists()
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
