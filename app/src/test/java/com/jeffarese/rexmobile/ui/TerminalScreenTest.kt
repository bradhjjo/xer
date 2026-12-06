package com.jeffarese.rexmobile.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.RexMobileApp
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.model.ThumbnailKey
import com.jeffarese.rexmobile.rex.BlockInfo
import com.jeffarese.rexmobile.rex.Layer
import com.jeffarese.rexmobile.rex.LayoutNode
import com.jeffarese.rexmobile.rex.SessionSummary
import com.jeffarese.rexmobile.rex.SessionView
import com.jeffarese.rexmobile.rex.WindowView
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import com.jeffarese.rexmobile.terminal.view.TestSession
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.CompletableFuture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/** Opens the terminal screen for a host that isn't connected, so a crash in its layout fails here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class TerminalScreenTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var terminalComposeView: View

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
        var back = false
        rule.setContent { RexTheme { TerminalScreen(model, Target(host.id, "session", "window", null), onBack = { back = true }) } }
        rule.onNodeWithContentDescription("More").performClick()
        val fit = model.settings.phoneMode.value
        rule.onNodeWithText("Fit to this phone").performClick()
        assertEquals(!fit, model.settings.phoneMode.value)
        rule.onNodeWithContentDescription("Back").performClick()
        assertTrue(back)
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
        val tab = rule.onNodeWithText("Other tab").performScrollTo()
        rule.mainClock.autoAdvance = false
        tab.performClick()
        rule.mainClock.advanceTimeBy(112)
        rule.onNodeWithTag("terminal-outgoing").assertExists()
        rule.onNodeWithTag("terminal-cover").assertExists()
        rule.mainClock.advanceTimeBy(Motion.SLIDE_MS.toLong())
        rule.onNodeWithTag("terminal-outgoing").assertDoesNotExist()
        rule.onNodeWithText("Other tab").assertIsDisplayed()
        rule.onNodeWithText("Named tab").assertDoesNotExist()
    }

    @Test
    fun theTitleAnnouncesTerminalPanesWithoutMovingWhenAPaneCloses() {
        val state = openTwoPaneTab()
        val title = rule.onNodeWithText("Named tab")
        val paneHint = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 panes")
        title.assert(paneHint)
        val before = rule.onNodeWithText("Named tab", useUnmergedTree = true).getUnclippedBoundsInRoot()

        val session = state.value.views.getValue("session")
        val tab = session.windows!!.first()
        val layer = tab.layers!!.single()
        val singlePane = tab.copy(layers = listOf(layer.copy(blocks = layer.blocks!!.filter { it.blockId != "b" })))
        state.update { it.copy(views = mapOf("session" to session.copy(windows = listOf(singlePane)))) }

        rule.onNode(paneHint).assertDoesNotExist()
        assertEquals(before, rule.onNodeWithText("Named tab", useUnmergedTree = true).getUnclippedBoundsInRoot())
    }

    @Test
    fun theTopBarProgramFollowsThePaneSelectedOnThePhone() {
        openTwoPaneTab(firstProgram = "claude", secondProgram = "codex")
        val first = rule.onNodeWithContentDescription("Pane 1, Claude")
        val second = rule.onNodeWithContentDescription("Pane 2, Codex")
        val claude = rule.onNodeWithTag("top-bar-program-claude", useUnmergedTree = true)
        val codex = rule.onNodeWithTag("top-bar-program-codex", useUnmergedTree = true)

        first.assertIsSelected()
        claude.assertIsDisplayed()
        codex.assertDoesNotExist()
        second.performClick().assertIsSelected()
        codex.assertIsDisplayed()
        claude.assertDoesNotExist()
        rule.onNodeWithText("Named tab").assertIsDisplayed()
        first.performClick().assertIsSelected()
        claude.assertIsDisplayed()
        codex.assertDoesNotExist()
    }

    @Test
    fun anUnnamedTabTitleFollowsThePaneSelectedOnThePhone() {
        openTwoPaneTab(firstProgram = "claude", secondProgram = "codex", tabLabel = null)
        val claudeTitle = blockTitle(BlockMeta("session", process = "claude"))
        val codexTitle = blockTitle(BlockMeta("session", process = "codex"))

        rule.onNodeWithText(claudeTitle).assertIsDisplayed()
        rule.onNodeWithContentDescription("Pane 2, Codex").performClick().assertIsSelected()
        rule.onNodeWithText(codexTitle).assertIsDisplayed()
        rule.onNodeWithText(claudeTitle).assertDoesNotExist()
        rule.onNodeWithContentDescription("Pane 1, Claude").performClick().assertIsSelected()
        rule.onNodeWithText(claudeTitle).assertIsDisplayed()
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
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theTerminalZoomsIntoItsCardAndTheOverviewTitleReversesIt() {
        openTwoPaneTab()
        val terminal = rule.onNodeWithTag("terminal-viewport").fetchSemanticsNode().boundsInRoot
        val zoom = rule.onNodeWithTag("overview-zoom")
        val preview = rule.onNodeWithTag("overview-card-preview", useUnmergedTree = true)
        val hostChip = rule.onNodeWithContentDescription("Choose host")
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Named tab").performClick()
        rule.mainClock.advanceTimeBy(96)
        hostChip.assertExists()
        val shrinking = zoom.fetchSemanticsNode().boundsInRoot
        val card = preview.fetchSemanticsNode().boundsInRoot
        assertTrue(shrinking.width < terminal.width)
        assertTrue(shrinking.width > card.width)

        rule.mainClock.advanceTimeBy(192)
        val arriving = zoom.fetchSemanticsNode().boundsInRoot
        assertEquals(card.left, arriving.left, 12f)
        assertEquals(card.top, arriving.top, 12f)
        assertEquals(card.width, arriving.width, 12f)
        assertEquals(card.height, arriving.height, 12f)
        rule.mainClock.advanceTimeBy(80)
        zoom.assertDoesNotExist()
        preview.assertIsDisplayed()

        rule.onNode(SemanticsMatcher("overview title") {
            it.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label == "Dismiss tab overview"
        }).performTouchInput { click() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(112)
        assertTrue(zoom.fetchSemanticsNode().boundsInRoot.width > card.width)
        hostChip.assertExists()
        rule.mainClock.advanceTimeBy(250)
        hostChip.assertDoesNotExist()
        rule.onNodeWithContentDescription("Pane 1, bash").assertIsDisplayed()
    }

    @Test
    fun backClosesTheOverviewAfterTheZoom() {
        lateinit var pressBack: () -> Unit
        openTwoPaneTab(captureBack = { pressBack = it })
        rule.onNodeWithText("Named tab").performClick()
        val hostChip = rule.onNodeWithContentDescription("Choose host").assertIsDisplayed()
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { pressBack() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(112)
        hostChip.assertExists()
        rule.onNodeWithTag("overview-zoom").assertExists()
        rule.mainClock.advanceTimeBy(250)
        hostChip.assertDoesNotExist()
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
        val bar = rule.onNodeWithTag("terminal-top-bar").getUnclippedBoundsInRoot()
        assertEquals(bar.bottom, rule.onNodeWithTag("terminal-viewport").getUnclippedBoundsInRoot().top)
        first.assertIsDisplayed().assertIsSelected()
        second.assertIsDisplayed()
        map.assertDoesNotExist()

        rule.mainClock.autoAdvance = false
        second.performClick()
        rule.mainClock.advanceTimeBy(100)
        second.assertIsSelected()
        map.assertIsDisplayed()
        assertEquals(bar.bottom, map.getUnclippedBoundsInRoot().top)
        map.assertWidthIsEqualTo(50.dp).assertHeightIsEqualTo(32.dp)
        rule.onNodeWithTag("terminal-outgoing").assertExists()
        rule.onNodeWithTag("terminal-cover").assertExists()

        rule.mainClock.advanceTimeBy(800)
        rule.onNodeWithTag("terminal-outgoing").assertDoesNotExist()
        first.performClick()
        rule.mainClock.advanceTimeBy(800)
        first.assertIsSelected()
        map.assertIsDisplayed()
        rule.mainClock.advanceTimeBy(450)
        map.assertExists()
        rule.mainClock.advanceTimeBy(Motion.FADE_MS.toLong())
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
    fun draggingHalfwaySwitchesPaneAndShowsTheMapOnRelease() {
        openTwoPaneTab()
        val first = rule.onNodeWithContentDescription("Pane 1, bash")
        val second = rule.onNodeWithContentDescription("Pane 2, Claude")
        val map = rule.onNodeWithContentDescription("Pane map")
        val viewport = rule.onNodeWithTag("terminal-viewport")
        viewport.performTouchInput {
            down(Offset(width * 0.75f, centerY))
            for (i in 1..10) moveTo(Offset(width * (0.75f - i * 0.05f), centerY), delayMillis = 45)
        }
        first.assertIsSelected()
        map.assertDoesNotExist()
        rule.mainClock.autoAdvance = false
        viewport.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(650)
        second.assertIsSelected()
        map.assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun capturedNeighbourIsDrawnBesideTheTerminalAndSmallDragSpringsBack() {
        val previewColor = 0xff11663b.toInt()
        openTwoPaneTab(seed = { model, key ->
            model.settings.phoneMode.value = false
            val neighbour = TestSession(80, 24)
            neighbour.print("Neighbour pane")
            neighbour.emulator.mColors.mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND] = previewColor
            model.tabThumbnails.captureLive(key, neighbour.emulator)
        })
        val viewport = rule.onNodeWithTag("terminal-viewport")
        val before = drawTerminalScreen()
        val bounds = viewport.fetchSemanticsNode().boundsInRoot
        val x = (bounds.left + bounds.width * 0.92f).toInt()
        val y = bounds.center.y.toInt()
        viewport.performTouchInput {
            down(Offset(width * 0.75f, centerY))
            for (i in 1..6) moveTo(Offset(width * (0.75f - i * 0.025f), centerY), delayMillis = 55)
        }
        val during = drawTerminalScreen()
        assertEquals(previewColor, during.getPixel(x, y))
        assertEquals(before.getPixel(bounds.center.x.toInt(), y), during.getPixel(bounds.center.x.toInt(), y))
        viewport.performTouchInput { up() }
        rule.onNodeWithContentDescription("Pane 1, bash").assertIsSelected()
        rule.onNodeWithContentDescription("Pane map").assertDoesNotExist()
        assertEquals(before.getPixel(x, y), drawTerminalScreen().getPixel(x, y))
    }

    @Test
    fun removingTheLastTabFadesFromTheOldSurfaceToEmpty() {
        val state = openTwoPaneTab()
        rule.mainClock.autoAdvance = false
        rule.runOnIdle {
            state.update { it.copy(views = mapOf("session" to it.views.getValue("session").copy(windows = emptyList()))) }
        }
        shadowOf(Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeBy(96)
        rule.onNodeWithTag("terminal-outgoing").assertExists()
        rule.onNodeWithTag("terminal-cover").assertExists()
        rule.mainClock.advanceTimeBy(Motion.SIZE_MS.toLong())
        rule.onNodeWithTag("terminal-outgoing").assertDoesNotExist()
        rule.onNodeWithContentDescription("Pane 1, bash").assertDoesNotExist()
        assertTrue(rule.onAllNodesWithText("This tab has no terminal").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun newTabWaitsForItsModelEntryBeforeCrossFading() {
        val rex = FakeRex("b1")
        rex.windowLabel = "Original"
        rex.handle = { method, args ->
            if (method == "session.new_window") CompletableFuture.completedFuture(buildJsonObject { put("window_id", "new") })
            else rex.answer(method, args)
        }
        val model = AppModel(ApplicationProvider.getApplicationContext<RexMobileApp>(), rex)
        val id = model.hostStore.add("Studio", "studio.test").id
        try {
            waitUntil { model.connection(id) != null }
            val conn = checkNotNull(model.connection(id))
            conn.connect()
            waitUntil { conn.state.value.status == ConnStatus.ONLINE }
            model.settings.phoneMode.value = false
            rule.setContent { RexTheme { TerminalScreen(model, Target(id, "s1", "w1", null), onBack = {}) } }
            rule.onNodeWithContentDescription("More").performClick()
            rule.onNodeWithText("New tab").performClick()
            waitUntil { rex.count("session.new_window") == 1 }
            rule.onNodeWithText("Original").assertIsDisplayed()
            rule.onNodeWithTag("terminal-outgoing").assertDoesNotExist()

            rule.mainClock.autoAdvance = false
            rule.runOnIdle {
                (conn.state as MutableStateFlow<HostState>).update { state ->
                    val session = state.views.getValue("s1")
                    val tabs = listOf(WindowView("wrong", label = "Wrong tab")) + session.windows.orEmpty() + WindowView("new", label = "Created tab")
                    state.copy(views = mapOf("s1" to session.copy(windows = tabs)))
                }
            }
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(96)
            rule.onNodeWithText("Wrong tab").assertDoesNotExist()
            rule.onNodeWithTag("terminal-outgoing").assertExists()
            rule.onNodeWithTag("terminal-cover").assertExists()
            rule.mainClock.advanceTimeBy(Motion.FADE_MS.toLong())
            rule.onNodeWithTag("terminal-outgoing").assertDoesNotExist()
            rule.onNodeWithText("Created tab").assertIsDisplayed()
        } finally {
            model.connections.value.forEach { it.disconnect() }
            model.scope.cancel()
        }
    }

    private fun waitUntil(condition: () -> Boolean) = rule.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun drawTerminalScreen(): Bitmap = rule.runOnIdle {
        Bitmap.createBitmap(terminalComposeView.width, terminalComposeView.height, Bitmap.Config.ARGB_8888).also {
            terminalComposeView.draw(Canvas(it))
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aPhoneSwipeKeepsTheDesktopThumbnailOffTheMovingPaneAndCover() {
        val desktopColor = 0xff11663b.toInt()
        openTwoPaneTab(seed = { model, key ->
            model.settings.phoneMode.value = true
            val neighbour = TestSession(200, 100)
            neighbour.print("Desktop conversation")
            neighbour.emulator.mColors.mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND] = desktopColor
            model.tabThumbnails.captureLive(key, neighbour.emulator)
        })
        val viewport = rule.onNodeWithTag("terminal-viewport")
        val bounds = viewport.fetchSemanticsNode().boundsInRoot
        val x = (bounds.left + bounds.width * 0.92f).toInt()
        val y = bounds.center.y.toInt()
        viewport.performTouchInput {
            down(Offset(width * 0.75f, centerY))
            for (i in 1..10) moveTo(Offset(width * (0.75f - i * 0.05f), centerY), delayMillis = 45)
        }
        val neutral = drawTerminalScreen().getPixel(x, y)
        assertNotEquals(desktopColor, neutral)
        viewport.performTouchInput { up() }
        rule.onNodeWithContentDescription("Pane 2, Claude").assertIsSelected()
        assertEquals(neutral, drawTerminalScreen().getPixel(x, y))
    }

    @Test
    fun aVerticalGestureCannotTurnIntoAPaneSwipe() {
        openTwoPaneTab()
        rule.onNodeWithTag("terminal-viewport").performTouchInput {
            down(Offset(width * 0.75f, centerY))
            moveTo(Offset(width * 0.74f, centerY + height * 0.1f))
            moveTo(Offset(width * 0.20f, centerY + height * 0.12f))
            up()
        }
        rule.onNodeWithContentDescription("Pane 1, bash").assertIsSelected()
        rule.onNodeWithContentDescription("Pane map").assertDoesNotExist()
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

    private fun openTwoPaneTab(
        onOverview: () -> Unit = {},
        seed: (AppModel, ThumbnailKey) -> Unit = { _, _ -> },
        captureBack: (() -> Unit) -> Unit = {},
        firstProgram: String = "bash",
        secondProgram: String = "claude",
        tabLabel: String? = "Named tab",
    ): MutableStateFlow<HostState> {
        val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
        val host = model.hostStore.add("nowhere", "127.0.0.1:1")
        rule.waitUntil(5_000) { model.connection(host.id) != null }
        rule.runOnIdle { seed(model, ThumbnailKey(host.id, "session", "b")) }
        val state = model.connection(host.id)!!.state as MutableStateFlow<HostState>
        val tab = WindowView(
            windowId = "window", label = tabLabel, focusedBlockId = "a",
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
            sessions = listOf(SessionSummary("session", "Dev session")),
            views = mapOf("session" to session),
            blocks = mapOf("a" to BlockMeta("session", process = firstProgram), "b" to BlockMeta("session", process = secondProgram)),
        ) }
        rule.setContent {
            val view = LocalView.current
            val back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            SideEffect {
                terminalComposeView = view
                captureBack(back::onBackPressed)
            }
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
