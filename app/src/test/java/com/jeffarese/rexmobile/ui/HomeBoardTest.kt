package com.jeffarese.rexmobile.ui

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.FakeRex.Companion.status
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.HostConnection
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** The Needs you board and tab list against a fake server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class HomeBoardTest {
    @get:Rule val rule = createComposeRule()

    private val rex = FakeRex("b1", "b2", "b3")
    // An empty saved list, so the store doesn't seed this build's preset hosts beside the fake one.
    private val context: Context = ApplicationProvider.getApplicationContext<Context>().also {
        it.getSharedPreferences("hosts", Context.MODE_PRIVATE).edit().putString("list", "[]").commit()
    }
    private val model = AppModel(context, rex)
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
        rule.setContent { RexTheme { HomeScreen(model, onOpen = {}, onHosts = {}) } }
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
}
