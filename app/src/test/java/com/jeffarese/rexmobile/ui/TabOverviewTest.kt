package com.jeffarese.rexmobile.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Typeface
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpRect
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.chat.ChatFeed
import com.jeffarese.rexmobile.chat.ChatFeedState
import com.jeffarese.rexmobile.chat.ChatFeedStatus
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.chat.ChatTool
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.model.ThumbnailKey
import com.jeffarese.rexmobile.rex.AttachedSession
import com.jeffarese.rexmobile.rex.BlockInfo
import com.jeffarese.rexmobile.rex.BootstrapResult
import com.jeffarese.rexmobile.rex.Layer
import com.jeffarese.rexmobile.rex.obj
import com.jeffarese.rexmobile.rex.RexJson
import com.jeffarese.rexmobile.rex.SessionList
import com.jeffarese.rexmobile.rex.SessionSummary
import com.jeffarese.rexmobile.rex.SessionView
import com.jeffarese.rexmobile.rex.str
import com.jeffarese.rexmobile.rex.TERMINAL_CREATOR
import com.jeffarese.rexmobile.rex.WindowView
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.TerminalViewport
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabOverviewTest {
    @get:Rule val rule = createComposeRule()

    private val rex = FakeRex("b1", "b2", "b3", "b4", "b5")
    private val context = ApplicationProvider.getApplicationContext<Context>().also {
        it.getSharedPreferences("hosts", Context.MODE_PRIVATE).edit().putString("list", "[]").commit()
    }
    private val model = AppModel(context, rex)
    private var visible by mutableStateOf(true)
    private lateinit var current: Target
    private lateinit var live: RemoteTerminal
    private lateinit var overviewView: View
    private var opened: Target? = null
    private var openedPreview: PanePreview? = null
    private var adding = false

    @After
    fun tearDown() {
        if (::live.isInitialized) live.close()
        model.connections.value.forEach { host ->
            listOf("b1", "b2", "b5").forEach { model.dropTerminal(host, it) }
            host.disconnect()
        }
        model.scope.cancel()
    }

    @Test
    fun eachPageIsTwoColumnsWithAWhiteBorderOnlyAroundTheCurrentTab() {
        show()
        val a = card("First tab").assertIsDisplayed().assert(selected(true))
        val b = card("Second tab").assertIsDisplayed().assert(selected(false))
        val c = card("Third tab").assertIsDisplayed().assert(selected(false))
        val first = a.getUnclippedBoundsInRoot()
        val second = b.getUnclippedBoundsInRoot()
        val third = c.getUnclippedBoundsInRoot()
        assertEquals(first.top, second.top)
        assertEquals((first.right - first.left).value, (second.right - second.left).value, 0.5f)
        assertTrue(first.right < second.left)
        assertEquals(first.left, third.left)
        assertTrue(third.top > first.bottom)
        rule.runOnIdle {
            val bitmap = Bitmap.createBitmap(overviewView.width, overviewView.height, Bitmap.Config.ARGB_8888)
            overviewView.draw(Canvas(bitmap))
            with(rule.density) {
                val y = first.top.roundToPx() + 2
                assertEquals(android.graphics.Color.WHITE, bitmap.getPixel(((first.left + first.right) / 2).roundToPx(), y))
                assertNotEquals(android.graphics.Color.WHITE, bitmap.getPixel(((second.left + second.right) / 2).roundToPx(), y))
            }
        }
    }

    @Test
    fun swipingPagesReadsOnlyThatSessionAndTappingOpensItsShownPane() {
        show()
        rule.onNodeWithContentDescription("Page 1 of 2").assertIsDisplayed()
        waitUntil { model.tabThumbnails.screens.value.size >= 3 }
        val screens = model.tabThumbnails.screens.value
        assertEquals(setOf("s1"), screens.keys.map { it.sessionId }.toSet())
        assertTrue(screens.getValue(ThumbnailKey(current.hostId, "s1", "b1")).lines[0].any { it.text.startsWith("Already on screen") })
        assertEquals(0, rex.count("data.connect"))

        card("Second tab").performTouchInput { swipeLeft(startX = right - 10f, endX = -width.toFloat()) }
        rule.onNodeWithContentDescription("Page 2 of 2").assertIsDisplayed()
        rule.onNodeWithText("Other session").assertIsDisplayed()
        card("Second tab").assertDoesNotExist()
        waitUntil { ThumbnailKey(current.hostId, "s2", "b5") in model.tabThumbnails.screens.value }
        assertTrue(ThumbnailKey(current.hostId, "s2", "b4") !in model.tabThumbnails.screens.value)
        assertEquals(0, rex.count("data.connect"))
        val other = cardMatcher("Other tab")
        val preview = rule.onNodeWithTag("overview-card-preview", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val zoom = rule.onNodeWithTag("overview-zoom")
        rule.mainClock.autoAdvance = false
        rule.onNode(other).performClick()
        rule.mainClock.advanceTimeBy(32)
        val from = zoom.fetchSemanticsNode().boundsInRoot
        assertEquals(preview.left, from.left, 2f)
        assertEquals(preview.top, from.top, 2f)
        assertEquals(preview.width, from.width, 2f)
        assertEquals(preview.height, from.height, 2f)

        rule.mainClock.advanceTimeBy(112)
        val expanding = zoom.fetchSemanticsNode().boundsInRoot
        assertTrue(expanding.width > from.width)
        assertTrue(expanding.height > from.height)
        rule.runOnIdle { assertNull(opened) }

        rule.mainClock.advanceTimeBy(200)
        rule.runOnIdle {
            assertEquals(Target(current.hostId, "s2", "w4", "b5"), opened)
            val preview = checkNotNull(openedPreview)
            assertEquals("b5", preview.id)
            assertTrue(preview.screen?.lines?.first()?.any { it.text.startsWith("Actual b5") } == true)
        }
        zoom.assertDoesNotExist()
    }

    @Test
    fun chatCardsShowOnlySyncedHistoryAndObserveOnlyTheSettledPage() {
        val first = ChatItem("first", role = "assistant", text = "Synced chat answer")
        val tool = ChatItem("tool", role = "tool", text = "", tool = ChatTool("Read", status = "running"))
        val second = PreviewFeed(ChatFeedState(ChatFeedStatus.Connecting, items = listOf(first)))
        val other = PreviewFeed(ChatFeedState(ChatFeedStatus.Live, items = listOf(first.copy(text = "Other page chat"))))
        show(chatFeeds = mapOf("b2" to second, "b5" to other))
        rule.onNodeWithText("Connecting to chat…", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText(first.text, useUnmergedTree = true).assertDoesNotExist()
        rule.runOnIdle {
            assertEquals(1, second.opens)
            assertEquals(0, other.opens)
        }
        waitUntil { ThumbnailKey(current.hostId, "s1", "b1") in model.tabThumbnails.screens.value }
        fun terminalIn(title: String) = rule.onNode(hasTestTag("overview-terminal-thumbnail") and
            hasAnyAncestor(hasClickAction() and hasAnyDescendant(hasText(title))), useUnmergedTree = true)
        terminalIn("First tab").assertIsDisplayed()
        terminalIn("Second tab").assertDoesNotExist()
        assertTrue(ThumbnailKey(current.hostId, "s1", "b2") !in model.tabThumbnails.screens.value)

        rule.runOnIdle { second.state.value = ChatFeedState(ChatFeedStatus.Live, items = listOf(first, tool)) }
        // A short transcript can sit above the bottom-anchored crop in the overview.
        val answer = rule.onNodeWithText(first.text, useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Reading a file", useUnmergedTree = true).assertExists().assert(!hasClickAction())
        rule.onNodeWithContentDescription("Copy").assertDoesNotExist()
        val latest = first.copy(id = "latest", text = "Just arrived")
        rule.runOnIdle { second.state.value = second.state.value.copy(items = listOf(first, tool, latest)) }
        val liveAnswer = rule.onNodeWithText(latest.text, useUnmergedTree = true).assertExists()
        assertTrue(liveAnswer.getUnclippedBoundsInRoot().top > answer.getUnclippedBoundsInRoot().top)
        rule.onNodeWithText("Working…", useUnmergedTree = true).assertExists()

        card("Second tab").performTouchInput { swipeLeft(startX = right - 10f, endX = -width.toFloat()) }
        rule.onNodeWithText("Other page chat", useUnmergedTree = true).assertExists()
        rule.runOnIdle {
            assertEquals(1, second.closes)
            assertEquals(1, other.opens)
            assertEquals(0, other.closes)
        }

        rule.mainClock.autoAdvance = false
        card("Other tab").performClick()
        rule.mainClock.advanceTimeBy(224)
        rule.onNode(hasText("Other page chat") and hasAnyAncestor(hasTestTag("overview-zoom")), useUnmergedTree = true)
            .assertIsDisplayed()
        rule.mainClock.advanceTimeBy(250)
        rule.runOnIdle {
            assertEquals(1, other.closes)
            assertEquals(Target(current.hostId, "s2", "w4", "b5"), opened)
            val cover = checkNotNull(openedPreview)
            assertNull(cover.screen)
            assertEquals("Other page chat", cover.chat?.state?.items?.single()?.text)
            assertTrue(model.paneChats.find(current.hostId, "b5")?.shown == true)
        }
    }

    private class PreviewFeed(initial: ChatFeedState) : ChatFeed {
        override val state = MutableStateFlow(initial)
        var opens = 0
        var closes = 0
        override fun close() { closes++ }
    }

    @Test
    fun chatZoomAndCoverLandAtLiveChatBoundsWithSystemBars() {
        rex.block("b1").process = "claude"
        connectHosts(chatUrl = "https://chat.example.test")
        val draft = "Composer draft"
        val pane = model.paneChats.getOrCreate(current.hostId, "b1").apply {
            shown = true
            this.draft = draft
        }
        val feed = PreviewFeed(ChatFeedState(ChatFeedStatus.Live, agent = "claude",
            items = listOf(ChatItem("answer", role = "assistant", text = "At the live edge"))))
        model.settings.phoneMode.value = false
        rule.setContent {
            val root = LocalView.current
            SideEffect { overviewView = root }
            RexTheme {
                TerminalScreen(model, current, onBack = {}, openChatFeed = { _, _ -> feed })
            }
        }

        val status = WindowInsets.Type.statusBars()
        val nav = WindowInsets.Type.navigationBars()
        val statusTop = with(rule.density) { 24.dp.roundToPx() }
        val navBottom = with(rule.density) { 48.dp.roundToPx() }
        rule.runOnIdle {
            overviewView.dispatchApplyWindowInsets(WindowInsets.Builder()
                .setInsets(status, Insets.of(0, statusTop, 0, 0)).setVisible(status, true)
                .setInsets(nav, Insets.of(0, 0, 0, navBottom)).setVisible(nav, true)
                .build())
        }
        fun bounds(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        fun composerBounds(surface: String) = rule.onNode(
            hasText(draft) and hasAnyAncestor(hasTestTag(surface)), useUnmergedTree = true,
        ).getUnclippedBoundsInRoot()
        fun assertAligned(expected: DpRect, actual: DpRect) {
            assertEquals(expected.left.value, actual.left.value, 0.5f)
            assertEquals(expected.top.value, actual.top.value, 0.5f)
            assertEquals(expected.right.value, actual.right.value, 0.5f)
            assertEquals(expected.bottom.value, actual.bottom.value, 0.5f)
        }
        val liveBounds = bounds("chat-surface")
        val liveComposer = composerBounds("chat-surface")
        assertEquals(24.dp + 64.dp, liveBounds.top)
        assertEquals(bounds("terminal-top-bar").bottom, liveBounds.top)
        assertTrue(liveComposer.bottom <= liveBounds.bottom - 48.dp)
        rule.runOnIdle {
            assertEquals(statusTop + with(rule.density) { 64.dp.roundToPx() }, pane.preview.bounds?.top?.toInt())
            assertEquals(overviewView.height, pane.preview.bounds?.bottom?.toInt())
            assertEquals(navBottom + with(rule.density) { 16.dp.roundToPx() },
                checkNotNull(pane.preview.composerHeight) - checkNotNull(pane.preview.composerContentHeight))
        }
        val overviewAction = SemanticsMatcher("Open tab overview action") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open tab overview"
        }

        rule.mainClock.autoAdvance = false
        rule.onNode(overviewAction).performClick()
        rule.mainClock.advanceTimeBy(32)
        assertAligned(liveBounds, bounds("overview-zoom"))
        assertAligned(liveComposer, composerBounds("overview-zoom"))
        rule.mainClock.advanceTimeBy(320)

        val activePreview = rule.onNode(hasTestTag("overview-card-preview") and hasAnyAncestor(selected(true)),
            useUnmergedTree = true).getUnclippedBoundsInRoot()
        rule.runOnIdle {
            val image = Bitmap.createBitmap(overviewView.width, overviewView.height, Bitmap.Config.ARGB_8888)
            overviewView.draw(Canvas(image))
            with(rule.density) {
                assertEquals(Color.WHITE, image.getPixel(((activePreview.left + activePreview.right) / 2).roundToPx(),
                    activePreview.top.roundToPx() + 2))
            }
            image.recycle()
        }
        rule.mainClock.autoAdvance = true
        card("Second tab").performClick()
        rule.onNodeWithTag("overview-grid").assertDoesNotExist()
        rule.onNodeWithTag("chat-surface").assertDoesNotExist()
        rule.mainClock.autoAdvance = false
        rule.onNode(overviewAction).performClick()
        rule.mainClock.advanceTimeBy(352)
        card("First tab").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        var lastZoom: DpRect? = null
        var lastZoomComposer: DpRect? = null
        repeat(22) {
            rule.mainClock.advanceTimeByFrame()
            if (rule.onAllNodesWithTag("overview-zoom", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) {
                lastZoom = bounds("overview-zoom")
                lastZoomComposer = composerBounds("overview-zoom")
            }
        }
        assertAligned(liveBounds, checkNotNull(lastZoom))
        assertAligned(liveComposer, checkNotNull(lastZoomComposer))
        assertAligned(liveBounds, bounds("overview-chat-thumbnail"))
        assertAligned(liveComposer, composerBounds("overview-chat-thumbnail"))
        assertAligned(liveBounds, bounds("chat-surface"))
        assertAligned(liveComposer, composerBounds("chat-surface"))
    }

    @Test
    fun selectingADesktopTabInPhoneModeHandsOffANeutralCover() {
        show(phoneMode = true)
        val key = ThumbnailKey(current.hostId, "s1", "b2")
        waitUntil { key in model.tabThumbnails.screens.value }
        val desktop = model.tabThumbnails.screens.value.getValue(key)
        assertEquals(80, desktop.columns)
        assertTrue(desktop.lines.first().any { it.text.startsWith("Actual b2") })
        card("Second tab").performClick()
        rule.runOnIdle {
            assertEquals(Target(current.hostId, "s1", "w2", "b2"), opened)
            val preview = checkNotNull(openedPreview)
            assertNull(preview.screen)
            assertEquals(desktop.background, preview.background)
        }
    }

    @Test
    fun openingTheCurrentTabDoesNotHandOffAPreview() {
        show()
        card("First tab").performClick()
        rule.runOnIdle {
            assertEquals(current, opened)
            assertNull(openedPreview)
        }
    }

    @Test
    fun hostMenuTicksTheSelectedHostAndOffersAddHost() {
        show()
        rule.onNodeWithContentDescription("Choose host").performClick()
        rule.onNodeWithContentDescription("Current host").assertIsDisplayed().assert(selected(true)).assert(hasText("Studio"))
        rule.onNodeWithText("Laptop").assertIsDisplayed().assert(selected(false)).performClick()
        rule.onNodeWithContentDescription("Choose host").assert(hasText("Laptop")).performClick()
        rule.onNodeWithContentDescription("Current host").assertIsDisplayed().assert(hasText("Laptop"))
        rule.onNodeWithText("Add Host").assertIsDisplayed().performClick()
        rule.runOnIdle { assertTrue(adding) }
    }

    private fun swipe(x: Float = 0f, y: Float = 0f) {
        rule.onNodeWithTag("overview-grid").performTouchInput {
            // Slow enough to go by its distance.
            swipe(center, center + Offset(width * x, height * y), durationMillis = 1_500)
        }
        rule.waitForIdle()
    }

    private fun assertOn(host: String, page: String) {
        rule.onNodeWithContentDescription("Choose host").assert(hasText(host))
        rule.onNodeWithContentDescription(page).assertIsDisplayed()
    }

    @Test
    fun swipingPastTheLastSessionGoesOnToTheNextHostAndBack() {
        show()
        swipe(x = .45f)
        assertOn("Studio", "Page 1 of 2")
        swipe(x = -.45f)
        assertOn("Studio", "Page 2 of 2")
        swipe(x = -.45f)
        assertOn("Laptop", "Page 1 of 2")
        card("First tab").assert(selected(false))
        swipe(x = .45f)
        assertOn("Studio", "Page 2 of 2")
        repeat(2) { swipe(x = -.45f) }
        assertOn("Laptop", "Page 2 of 2")
        swipe(x = -.45f)
        assertOn("Laptop", "Page 2 of 2")
        card("Other tab").performClick()
        rule.runOnIdle { assertEquals(Target(model.connections.value.first { it.id != current.hostId }.id, "s2", "w4", "b5"), opened) }
    }

    @Test
    fun swipingUpAndDownGoesBetweenHostsAtTheirLastSession() {
        show()
        swipe(y = .4f)
        assertOn("Studio", "Page 1 of 2")
        swipe(x = -.45f)
        swipe(y = -.1f)
        assertOn("Studio", "Page 2 of 2")
        swipe(y = -.4f)
        assertOn("Laptop", "Page 1 of 2")
        rule.onNodeWithTag("overview-grid").assertIsDisplayed()
        swipe(y = -.4f)
        assertOn("Laptop", "Page 1 of 2")
        swipe(y = .4f)
        assertOn("Studio", "Page 2 of 2")
        card("Other tab").assertIsDisplayed()
        rule.runOnIdle { assertNull(opened) }
    }

    @Test
    fun aLongPageScrollsToItsEndBeforeASwipeChangesTheHost() {
        show(moreTabs = 9)
        repeat(8) {
            if (rule.onAllNodes(cardMatcher("More 8")).fetchSemanticsNodes().isEmpty()) swipe(y = -.4f)
            rule.onNodeWithContentDescription("Choose host").assert(hasText("Studio"))
        }
        // The last row can be in view without the page being at its end.
        swipe(y = -.4f)
        if (rule.onAllNodesWithText("Laptop").fetchSemanticsNodes().isEmpty()) swipe(y = -.4f)
        assertOn("Laptop", "Page 1 of 2")
        card("First tab").assertIsDisplayed()
    }

    @Test
    fun aSwipeToAnotherHostNamesItAndGoesBackIfLetGoEarly() {
        show()
        val grid = rule.onNodeWithTag("overview-grid")
        grid.performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, -height * .04f), 50) }
        }
        rule.onNodeWithContentDescription("Choose host").assert(hasText("Laptop"))
        grid.performTouchInput { repeat(8) { moveBy(Offset(0f, height * .04f), 50) } }
        rule.onNodeWithContentDescription("Choose host").assert(hasText("Studio"))
        grid.performTouchInput { advanceEventTime(500); up() }
        assertOn("Studio", "Page 1 of 2")
        card("First tab").assert(selected(true)).performClick()
        rule.runOnIdle { assertEquals(current, opened) }
    }

    @Test
    fun aHostSwipeGoesByItsFlingOrElseItsDistance() {
        assertEquals(0, hostSwipeStep(0f, -5_000f, 1_000f, 400f))
        assertEquals(1, hostSwipeStep(-40f, -900f, 1_000f, 400f))
        assertEquals(-1, hostSwipeStep(40f, 900f, 1_000f, 400f))
        assertEquals(0, hostSwipeStep(-600f, 900f, 1_000f, 400f))
        assertEquals(0, hostSwipeStep(-150f, 0f, 1_000f, 400f))
        assertEquals(1, hostSwipeStep(-250f, 0f, 1_000f, 400f))
    }

    @Test
    fun tappingEmptyGridSpaceDismissesButTappingThePageDotsDoesNot() {
        show()
        rule.onNodeWithContentDescription("Page 1 of 2").performTouchInput { click() }
        rule.onNodeWithContentDescription("Choose host").assertIsDisplayed()
        val grid = rule.onNodeWithTag("overview-grid")
        rule.mainClock.autoAdvance = false
        grid.performTouchInput { click(Offset(width * 0.75f, height * 0.8f)) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(112)
        rule.onNodeWithTag("overview-zoom").assertExists()
        rule.onNodeWithContentDescription("Choose host").assertExists()
        rule.mainClock.advanceTimeBy(250)
        rule.onNodeWithContentDescription("Choose host").assertDoesNotExist()
        rule.runOnIdle { assertNull(opened) }
    }

    @Test
    fun closingOnAnotherPageZoomsAtTheCenter() {
        show()
        card("Second tab").performTouchInput { swipeLeft(startX = right - 10f, endX = -width.toFloat()) }
        rule.onNodeWithContentDescription("Page 2 of 2").assertIsDisplayed()
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("Dismiss tab overview").performClick()
        rule.mainClock.advanceTimeBy(112)
        val bounds = rule.onNodeWithTag("overview-zoom").fetchSemanticsNode().boundsInRoot
        assertEquals(root.center.x, bounds.center.x, 1f)
        assertEquals(root.center.y, bounds.center.y, 1f)
        assertTrue(bounds.width < root.width)
        rule.mainClock.advanceTimeBy(250)
        rule.onNodeWithContentDescription("Choose host").assertDoesNotExist()
    }

    @Test
    fun zoomCoversDifferentAspectRatiosWithOneScale() {
        val card = Size(156f, 200f)
        val full = Size(400f, 800f)
        val expands = overviewZoomScale(card, full)
        assertEquals(4f, expands, 0f)
        assertTrue(card.width * expands > full.width)
        assertEquals(full.height, card.height * expands, 0f)
        val shrinks = overviewZoomScale(full, card)
        assertEquals(card.width, full.width * shrinks, 0.001f)
        assertTrue(full.height * shrinks > card.height)
        assertEquals(1f, overviewZoomScale(full, full), 0f)
    }

    @Test
    fun switchingTabsOnThePhoneNeverShowsTheOldTerminalAndWaitsForTheResize() =
        assertOverviewFade(phoneMode = true)

    @Test
    fun switchingSessionsInMirrorModeKeepsThePreviewAcrossNavigation() =
        assertOverviewFade(phoneMode = false, otherSession = true)

    @Test
    fun switchingHostsOnThePhoneKeepsThePreviewAcrossNavigation() =
        assertOverviewFade(phoneMode = true, otherHost = true)

    @Test
    fun reconnectKeepsTheLastFrameAndRevealsTheReadableEarlyDraw() {
        connectHosts()
        val target = current
        val host = checkNotNull(model.connection(target.hostId))
        val writes = recordWrites("b1")
        val original = 0xff602040.toInt()
        val early = 0xff206040.toInt()
        rex.block("b1").screen = "\u001b]11;#602040\u0007Before reconnect"
        model.settings.phoneMode.value = false
        rule.setContent {
            val root = LocalView.current
            SideEffect { overviewView = root }
            RexTheme { TerminalScreen(model, target, onBack = {}) }
        }
        val bounds = rule.onNodeWithTag("terminal-viewport").fetchSemanticsNode().boundsInRoot
        val x = (bounds.left + bounds.width * .75f).toInt()
        val y = bounds.center.y.toInt()
        val bitmap = Bitmap.createBitmap(overviewView.width, overviewView.height, Bitmap.Config.ARGB_8888)
        fun pixel() = rule.runOnIdle {
            overviewView.draw(Canvas(bitmap))
            bitmap.getPixel(x, y)
        }
        try {
            waitUntil { pixel() == original }
            val terminal = checkNotNull(model.cachedTerminal(host, target.sessionId, "b1"))
            rex.resumable = false
            rex.slowSnapshots = true
            rex.block("b1").screen = "\u001b]11;#206040\u0007Early screen while snapshot catches up"
            rule.mainClock.autoAdvance = false
            rule.runOnIdle { terminal.reconnectNow() }
            waitUntil { terminal.syncing.value }
            rule.mainClock.advanceTimeByFrame()
            rule.onNodeWithTag("terminal-cover").assertIsDisplayed()
            assertEquals(original, pixel())
            rule.runOnIdle { typeThroughView(terminal, "during reconnect") }
            waitUntil { writes.joinToString("") == "during reconnect" }
            rule.onNodeWithTag("terminal-cover").assertIsDisplayed()

            waitUntil { terminal.catchingUp.value }
            assertEquals(original, pixel())
            var blended = false
            repeat(16) {
                rule.mainClock.advanceTimeByFrame()
                val color = pixel()
                if (Color.green(color) in (Color.green(original) + 1) until Color.green(early)) blended = true
            }
            assertTrue("No intermediate reconnect blend", blended)
            assertEquals(early, pixel())
            rule.onNodeWithTag("terminal-cover").assertDoesNotExist()
            rule.runOnIdle { assertTrue(terminal.displayAcceptsInput?.invoke() == true) }
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun switchingTabsWithholdsTypingUntilReveal() = assertSwitchInput(timeout = false)

    @Test
    fun switchingTabsWithholdsTypingOnlyUntilTimeout() = assertSwitchInput(timeout = true)

    private fun assertSwitchInput(timeout: Boolean) {
        connectHosts()
        val writes = recordWrites("b2")
        val host = checkNotNull(model.connection(current.hostId))
        model.settings.phoneMode.value = false
        rule.setContent {
            val root = LocalView.current
            SideEffect { overviewView = root }
            RexTheme { TerminalScreen(model, current, onBack = {}) }
        }
        waitUntil { model.cachedTerminal(host, "s1", "b1")?.switchFrame != null }
        rex.slowSnapshots = true
        val streams = rex.datas.toSet()
        rule.onNodeWithContentDescription("More").performClick()
        val tab = rule.onNodeWithText("Second tab").performScrollTo()
        rule.mainClock.autoAdvance = false
        tab.performClick()
        rule.mainClock.advanceTimeBy(320)
        rule.onNodeWithTag("terminal-cover").assertIsDisplayed()
        waitUntil { rex.datas.any { it !in streams } }
        val next = checkNotNull(model.cachedTerminal(host, "s1", "b2"))
        rule.runOnIdle { typeThroughView(next, "hidden") }

        if (timeout) {
            rule.mainClock.advanceTimeBy(1_400)
            rule.onNodeWithTag("terminal-loading").assertIsDisplayed()
            assertNull(next.switchFrame)
        } else {
            rex.datas.single { it !in streams }.endSnapshot()
            waitUntil { next.switchFrame != null }
            val bitmap = Bitmap.createBitmap(overviewView.width, overviewView.height, Bitmap.Config.ARGB_8888)
            try {
                repeat(18) {
                    rule.mainClock.advanceTimeByFrame()
                    rule.runOnIdle { overviewView.draw(Canvas(bitmap)) }
                    shadowOf(Looper.getMainLooper()).idle()
                }
            } finally {
                bitmap.recycle()
            }
            rule.onNodeWithTag("terminal-cover").assertDoesNotExist()
        }
        rule.runOnIdle { typeThroughView(next, "visible") }
        waitUntil { "visible" in writes.joinToString("") }
        assertEquals("visible", writes.joinToString(""))
    }

    private fun typeThroughView(terminal: RemoteTerminal, text: String) {
        val bytes = text.toByteArray()
        checkNotNull(terminal.view?.currentSession).write(bytes, 0, bytes.size)
    }

    private fun recordWrites(block: String): List<String> {
        val writes = CopyOnWriteArrayList<String>()
        val answer = rex.handle
        rex.handle = { method, payload ->
            if (method == "$TERMINAL_CREATOR.write" && payload.str("block_id") == block) {
                payload.obj("args")?.str("data")?.let(writes::add)
            }
            answer(method, payload)
        }
        return writes
    }

    @Test
    fun overviewCoverBoundsNeverReadyAndStaleHandoff() {
        val openedAt = 10_000L
        assertEquals(3_000L, overviewWaitRemaining(openedAt, openedAt))
        assertEquals(1_500L, overviewWaitRemaining(openedAt, openedAt + 1_500))
        assertEquals(0L, overviewWaitRemaining(openedAt, openedAt + 3_000))
        assertTrue(overviewHandoffFresh(openedAt, openedAt + 2_999))
        assertTrue(!overviewHandoffFresh(openedAt, openedAt + 3_000))
        assertTrue(!overviewHandoffFresh(openedAt + 10, openedAt))
    }

    private fun assertOverviewFade(phoneMode: Boolean, otherSession: Boolean = false, otherHost: Boolean = false) {
        connectHosts()
        val old = current
        val next = when {
            otherSession -> Target(old.hostId, "s2", "w4", "b5")
            otherHost -> Target(model.connections.value.first { it.id != old.hostId }.id, "s1", "w2", "b2")
            else -> old.copy(windowId = "w2", blockId = "b2")
        }
        val nextBlock = checkNotNull(next.blockId)
        val nextHost = checkNotNull(model.connection(next.hostId))
        val previewColor = 0xff204080.toInt()
        val liveColor = 0xff20c040.toInt()
        val oldColor = Color.MAGENTA
        rex.block(nextBlock).screen = "\u001b]11;#204080\u0007New preview"
        model.settings.phoneMode.value = phoneMode
        var route by mutableStateOf(old)
        var requested: Target? = null
        rule.setContent {
            val root = LocalView.current
            SideEffect { overviewView = root }
            RexTheme {
                key(route) {
                    TerminalScreen(model, route, onBack = {}, onOpen = { requested = it })
                }
            }
        }
        val oldHost = checkNotNull(model.connection(old.hostId))
        waitUntil { model.cachedTerminal(oldHost, old.sessionId, "b1")?.switchFrame != null }
        val oldTerminal = checkNotNull(model.cachedTerminal(oldHost, old.sessionId, "b1"))
        if (phoneMode) {
            val viewport = checkNotNull(oldTerminal.view?.parent as? TerminalViewport)
            val size = rule.runOnIdle { checkNotNull(viewport.phoneGridSize(viewport.previewGrid(null))) }
            waitUntil { rex.count("$TERMINAL_CREATOR.resize") >= 1 }
            rex.datas.single().message(buildJsonObject {
                put("type", "resize")
                put("cols", size.columns)
                put("rows", size.rows)
            })
            waitUntil { oldTerminal.atRequestedPhoneSize }
        }
        rex.datas.single().output("\u001b]11;#ff00ff\u0007Old terminal".toByteArray())
        waitUntil { (oldTerminal.view?.parent as? TerminalViewport)?.terminalBackground == oldColor }
        val bounds = rule.onNodeWithTag("terminal-viewport").fetchSemanticsNode().boundsInRoot
        val x = (bounds.left + bounds.width * .75f).toInt()
        val y = bounds.center.y.toInt()
        val bitmap = Bitmap.createBitmap(overviewView.width, overviewView.height, Bitmap.Config.ARGB_8888)
        val row = IntArray(bitmap.width)
        fun drawFrame(checkForA: Boolean = true): Int = rule.runOnIdle {
            overviewView.draw(Canvas(bitmap))
            if (checkForA) {
                // Detect A in both its native viewport and its partially faded overview card.
                for (line in 0 until bitmap.height step 12) {
                    bitmap.getPixels(row, 0, row.size, 0, line, row.size, 1)
                    assertTrue("Terminal A at y=$line, frame ${rule.mainClock.currentTime}", (row.indices step 12).none { i ->
                        val color = row[i]
                        Color.red(color) > Color.green(color) + 50 && Color.blue(color) > Color.green(color) + 50
                    })
                }
            }
            bitmap.getPixel(x, y)
        }
        try {
            waitUntil {
                drawFrame(checkForA = false)
                rule.onAllNodesWithTag("terminal-cover").fetchSemanticsNodes().isEmpty()
            }
            assertEquals(oldColor, drawFrame(checkForA = false))
            rule.onNode(hasText("First tab") and hasClickAction()).performClick()
            if (otherSession) card("Second tab").performTouchInput { swipeLeft(startX = right - 10f, endX = -width.toFloat()) }
            if (otherHost) {
                rule.onNodeWithContentDescription("Choose host").performClick()
                rule.onNodeWithText("Laptop").performClick()
            }
            val title = if (otherSession) "Other tab" else "Second tab"
            waitUntil { ThumbnailKey(next.hostId, next.sessionId, nextBlock) in model.tabThumbnails.screens.value }
            if (!otherSession && !otherHost) {
                waitUntil { model.tabThumbnails.screens.value[ThumbnailKey(old.hostId, old.sessionId, "b1")]?.background == oldColor }
            }
            card(title).assertIsDisplayed()
            rex.slowSnapshots = true
            val streams = rex.datas.toSet()
            rule.mainClock.autoAdvance = false
            card(title).performClick()
            repeat(24) {
                rule.mainClock.advanceTimeByFrame()
                drawFrame()
            }
            assertEquals(previewColor, drawFrame())
            if (otherSession || otherHost) {
                rule.runOnIdle {
                    assertEquals(next, requested)
                    route = next
                }
                repeat(4) {
                    rule.mainClock.advanceTimeByFrame()
                    assertEquals(previewColor, drawFrame())
                }
                rule.onNode(hasText(title) and hasClickAction()).assertIsDisplayed()
            }
            waitUntil { rex.datas.any { it !in streams } }
            val data = rex.datas.single { it !in streams }
            val terminal = checkNotNull(model.cachedTerminal(nextHost, next.sessionId, nextBlock))
            rex.block(nextBlock).screen = "\u001b]11;#20c040\u0007Live terminal B"
            data.endSnapshot()
            waitUntil { terminal.switchFrame != null }
            if (phoneMode) {
                // Even after a slow resize, a desktop frame must not replace the neutral cover.
                rule.mainClock.advanceTimeBy(1_680)
                assertEquals(previewColor, drawFrame())
                val size = rule.runOnIdle {
                    val viewport = terminal.view?.parent as TerminalViewport
                    checkNotNull(viewport.phoneGridSize(viewport.previewGrid(null)))
                }
                waitUntil { rex.count("$TERMINAL_CREATOR.resize") >= 2 }
                data.message(buildJsonObject {
                    put("type", "resize")
                    put("cols", size.columns)
                    put("rows", size.rows)
                })
                waitUntil { terminal.atRequestedPhoneSize }
                data.output(rex.block(nextBlock).screen.toByteArray())
                waitUntil { terminal.switchFrame != null }
            }
            var blended = false
            repeat(22) {
                rule.mainClock.advanceTimeByFrame()
                val pixel = drawFrame()
                if (Color.green(pixel) in (Color.green(previewColor) + 1) until Color.green(liveColor) &&
                    Color.blue(pixel) in (Color.blue(liveColor) + 1) until Color.blue(previewColor)) blended = true
            }
            assertTrue("No intermediate preview/live blend", blended)
            assertEquals(liveColor, drawFrame())
        } finally {
            bitmap.recycle()
        }
    }

    private fun card(title: String) = rule.onNode(cardMatcher(title))

    private fun cardMatcher(title: String) = hasText(title) and hasClickAction() and
        SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)

    private fun selected(value: Boolean) = SemanticsMatcher.expectValue(SemanticsProperties.Selected, value)

    private fun connectHosts(chatUrl: String? = null, moreTabs: Int = 0) {
        val sessions = listOf(
            session("s1", "Main session", window("w1", "First tab", "b1"), window("w2", "Second tab", "b2"), window("w3", "Third tab", "b3"),
                *Array(moreTabs) { window("m$it", "More $it", "b3") }),
            session("s2", "Other session", window("w4", "Other tab", "b4", "b5")),
        )
        rex.handle = { method, payload ->
            when (method) {
                "session.list" -> CompletableFuture.completedFuture(RexJson.encodeToJsonElement(SessionList(sessions.map { it.session })))
                "session.bootstrap" -> CompletableFuture.completedFuture(RexJson.encodeToJsonElement(BootstrapResult("c1", sessions)))
                else -> rex.answer(method, payload)
            }
        }
        rex.blocks.forEach { it.screen = "\u001b[33mActual ${it.id}" }
        val studio = model.hostStore.add("Studio", "studio.test").copy(chatFeedUrl = chatUrl)
        if (chatUrl != null) model.hostStore.update(studio)
        model.hostStore.add("Laptop", "laptop.test")
        waitUntil { model.connections.value.size == 2 && model.connection(studio.id)?.config?.chatFeedUrl == chatUrl }
        model.connections.value.forEach { it.connect() }
        waitUntil { model.hostStates.value.size == 2 && model.hostStates.value.all { it.second.status == ConnStatus.ONLINE } }
        current = Target(studio.id, "s1", "w1", "b1")
    }

    private fun show(phoneMode: Boolean = false, chatFeeds: Map<String, PreviewFeed> = emptyMap(), moreTabs: Int = 0) {
        if (chatFeeds.isNotEmpty()) rex.block("b2").statuses = listOf(FakeRex.status("claude", "working"))
        connectHosts(chatUrl = "https://chat.example.test".takeIf { chatFeeds.isNotEmpty() }, moreTabs)
        chatFeeds.keys.forEach { model.paneChats.getOrCreate(current.hostId, it).shown = true }
        // Seed the emulator independently of the fake's control screen.
        live = RemoteTerminal(model.connection(current.hostId)!!, "s1", "b1", rex)
        live.session.setRemoteSize(80, 24)
        val bytes = "Already on screen".toByteArray()
        live.session.feed(bytes, bytes.size)
        rule.setContent {
            val view = LocalView.current
            val viewport = remember {
                TerminalViewport(context, Typeface.MONOSPACE).apply {
                    if (phoneMode) mode = TerminalViewport.Mode.PHONE
                }
            }
            SideEffect { overviewView = view }
            RexTheme {
                if (visible) TabOverview(model, current, live, onOpen = { target, preview ->
                    opened = target
                    openedPreview = preview
                    visible = false
                }, onDismiss = { visible = false }, onMore = {}, onAddHost = { adding = true }, terminalViewport = viewport,
                    openChatFeed = { _, block -> chatFeeds.getValue(block).also { it.opens++ } })
            }
        }
    }

    private fun waitUntil(condition: () -> Boolean) = rule.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        condition()
    }

    private fun session(id: String, label: String, vararg windows: WindowView) =
        AttachedSession(SessionSummary(id, label), SessionView(revision = 1, sessionId = id, windows = windows.toList()))

    private fun window(id: String, label: String, vararg panes: String) = WindowView(
        id, label, focusedBlockId = panes.first(), zoomedBlockId = panes.last(),
        layers = listOf(Layer(blocks = panes.map { BlockInfo(it) })),
    )
}
