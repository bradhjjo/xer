package com.jeffarese.rexmobile.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.RexMobileApp
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.rex.BlockInfo
import com.jeffarese.rexmobile.rex.Layer
import com.jeffarese.rexmobile.rex.LayoutNode
import com.jeffarese.rexmobile.rex.SessionView
import com.jeffarese.rexmobile.rex.WindowView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** Opens the terminal screen for a host that isn't connected, so a crash in its layout fails here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class TerminalScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun opensWithoutAServer() {
        val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
        val host = model.hostStore.add("nowhere", "127.0.0.1:1")
        rule.waitUntil(5_000) { model.connection(host.id) != null }
        var back = false
        rule.setContent { RexTheme { TerminalScreen(model, Target(host.id, "session", "window", null), onBack = { back = true }) } }
        // Not connected, so nothing typed can go yet: input waits, and says why.
        rule.onNodeWithText("Waiting for the connection…").assertIsDisplayed()
        rule.onNodeWithText("^C").assertIsDisplayed()
        rule.onNodeWithText("esc").assertIsDisplayed()
        rule.onNodeWithContentDescription("Escape").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Press Enter").assertIsDisplayed().assertIsNotEnabled()
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Copy screen").assertIsDisplayed()
        rule.onNodeWithText("Copy all text").assertIsDisplayed()
        assertFalse(back)
    }

    @Test
    @Config(qualifiers = "w914dp-h411dp-land-xxhdpi")
    fun theTopBarRemainsAvailableInLandscape() {
        val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
        val host = model.hostStore.add("nowhere", "127.0.0.1:1")
        rule.waitUntil(5_000) { model.connection(host.id) != null }
        model.settings.terminalHeaderCollapsed.value = true
        var back = false
        rule.setContent { RexTheme { TerminalScreen(model, Target(host.id, "session", "window", null), onBack = { back = true }) } }
        rule.onNodeWithContentDescription("More").performClick()
        val fit = model.settings.phoneMode.value
        rule.onNodeWithText("Fit to this phone").performClick()
        assertEquals(!fit, model.settings.phoneMode.value)
        rule.onNodeWithContentDescription("Back").performClick()
        assertTrue(back)
        assertTrue(model.settings.terminalHeaderCollapsed.value)
    }

    @Test
    fun namedTabAppearsOnceAboveTheSessionAndOpensOverview() {
        var overviews = 0
        openTwoPaneTab(onOverview = { overviews++ })
        rule.onAllNodesWithText("Named tab").assertCountEquals(1)
        rule.onNodeWithText("Dev session").assertIsDisplayed()
        rule.onNodeWithText("Named tab").performClick()
        assertEquals(1, overviews)
        rule.onNodeWithContentDescription("Dismiss tab overview").performClick()

        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Other tab").performScrollTo().performClick()
        rule.onNodeWithText("Other tab").assertIsDisplayed()
        rule.onNodeWithText("Named tab").assertDoesNotExist()
    }

    @Test
    fun theTitleOpensTheOverviewOverTheTerminalAndCloseLeavesIt() {
        openTwoPaneTab()
        rule.onNodeWithText("Named tab").performClick()
        rule.onNodeWithContentDescription("Choose host").assertIsDisplayed()
        rule.onNodeWithContentDescription("Dismiss tab overview").performClick()
        rule.onNodeWithContentDescription("Choose host").assertDoesNotExist()
        rule.onNodeWithContentDescription("Pane 1, bash").assertIsDisplayed()
    }

    @Test
    fun pullingTheTitleOpensThePaletteWithoutOpeningOverview() {
        var overviews = 0
        openTwoPaneTab(onOverview = { overviews++ })
        rule.onNodeWithText("Named tab").performTouchInput { swipe(center, center + Offset(0f, 110.dp.toPx())) }
        rule.onNodeWithText("Search commands and places").assertIsDisplayed()
        rule.onNodeWithText("New tab").assertIsDisplayed()
        assertEquals(0, overviews)
    }

    @Test
    fun choosingAPaneShowsTheMapUntilItsTimeout() {
        val state = openTwoPaneTab()
        rule.onAllNodesWithContentDescription("Pane ", substring = true).assertCountEquals(2)
        val first = rule.onNodeWithContentDescription("Pane 1, bash")
        val second = rule.onNodeWithContentDescription("Pane 2, Claude")
        val map = rule.onNodeWithContentDescription("Pane map")
        first.assertIsDisplayed().assertIsSelected()
        second.assertIsDisplayed()
        map.assertDoesNotExist()

        rule.mainClock.autoAdvance = false
        second.performClick()
        rule.mainClock.advanceTimeBy(100)
        second.assertIsSelected()
        map.assertIsDisplayed()

        rule.mainClock.advanceTimeBy(800)
        first.performClick()
        rule.mainClock.advanceTimeBy(800)
        first.assertIsSelected()
        map.assertIsDisplayed()
        rule.mainClock.advanceTimeBy(600)
        map.assertDoesNotExist()

        first.performClick()
        rule.mainClock.advanceTimeBy(100)
        map.assertDoesNotExist()

        // Removing and restoring the layout must not replay the last pane change.
        val session = state.value.views.getValue("session")
        val tab = session.windows!!.first()
        val layer = tab.layers!!.single()
        val withoutLayout = tab.copy(layers = listOf(layer.copy(layout = null)))
        state.update { it.copy(views = mapOf("session" to session.copy(windows = listOf(withoutLayout)))) }
        rule.mainClock.advanceTimeBy(100)
        state.update { it.copy(views = mapOf("session" to session)) }
        rule.mainClock.advanceTimeBy(100)
        map.assertDoesNotExist()
    }

    @Test
    fun plusRunsTheSplitActionAndKeepsItOutOfTheMenu() {
        openTwoPaneTab()
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Split right").assertDoesNotExist()
        rule.onNodeWithText("Split down").assertDoesNotExist()
        rule.onNodeWithText("New tab").assertIsDisplayed()
        rule.onNodeWithText("Copy screen").assertIsDisplayed()
        rule.onNodeWithText("Copy all text").assertIsDisplayed()
        rule.onNodeWithText("Copy screen").performClick()

        rule.mainClock.autoAdvance = false
        val split = rule.onNodeWithContentDescription("Split pane")
        split.performClick()
        rule.mainClock.advanceTimeBy(100)
        split.assertIsNotEnabled()
        rule.mainClock.advanceTimeBy(16_000)
        assertEquals("Couldn't split the pane on nowhere: not connected", ShadowToast.getTextOfLatestToast())
        split.assertIsEnabled()
    }

    private fun openTwoPaneTab(onOverview: () -> Unit = {}): MutableStateFlow<HostState> {
        val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
        val host = model.hostStore.add("nowhere", "127.0.0.1:1")
        rule.waitUntil(5_000) { model.connection(host.id) != null }
        val state = model.connection(host.id)!!.state as MutableStateFlow<HostState>
        val tab = WindowView(
            windowId = "window", label = "Named tab", focusedBlockId = "a",
            layers = listOf(
                Layer(
                    blocks = listOf(BlockInfo("a"), BlockInfo("b"), BlockInfo("walkthrough", creatorName = "walkthrough")),
                    layout = LayoutNode(split = LayoutNode.Split(
                        before = LayoutNode(blockId = "a", rect = listOf(0.0, 0.0, 0.5, 1.0)),
                        after = LayoutNode(blockId = "b", rect = listOf(0.5, 0.0, 0.5, 1.0)),
                    )),
                ),
            ),
        )
        val session = SessionView(label = "Dev session", windows = listOf(tab, WindowView("other", label = "Other tab")))
        state.update { it.copy(
            views = mapOf("session" to session),
            blocks = mapOf("a" to BlockMeta("session", process = "bash"), "b" to BlockMeta("session", process = "claude")),
        ) }
        rule.setContent {
            RexTheme { TerminalScreen(model, Target(host.id, "session", "window", null), onBack = {}, onOverview = onOverview) }
        }
        return state
    }

    @Test
    fun aNewTabTakesOneTapAtATimeAndSaysWhyItDidntOpen() {
        val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
        val host = model.hostStore.add("nowhere", "127.0.0.1:1")
        rule.waitUntil(5_000) { model.connection(host.id) != null }
        rule.setContent { RexTheme { TerminalScreen(model, Target(host.id, "session", "window", null), onBack = {}) } }
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("New tab").assertIsEnabled()
        // Time stands still from here, so the call waits for the host until told otherwise.
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("New tab").performClick()
        rule.mainClock.advanceTimeBy(1_000)
        // While it waits for the host, another tap can't ask for a second tab.
        rule.onNodeWithContentDescription("More").performClick()
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("New tab").assertIsNotEnabled()
        // The host never answers: the call gives up, says why, and New tab works again.
        rule.mainClock.advanceTimeBy(16_000)
        assertEquals("Couldn't open a tab on nowhere: not connected", ShadowToast.getTextOfLatestToast())
        rule.onNodeWithText("New tab").assertIsEnabled()
    }
}
