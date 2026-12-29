package com.jeffarese.rexmobile.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import android.speech.RecognizerIntent
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.chat.MarkdownBlock
import com.jeffarese.rexmobile.chat.markdownBlocks
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.RexMobileApp
import com.jeffarese.rexmobile.chat.ChatEvent
import com.jeffarese.rexmobile.chat.ChatFeed
import com.jeffarese.rexmobile.chat.ChatFeedState
import com.jeffarese.rexmobile.chat.ChatFeedStatus
import com.jeffarese.rexmobile.chat.ChatImage
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.chat.ChatSseEvent
import com.jeffarese.rexmobile.chat.ChatTimeline
import com.jeffarese.rexmobile.chat.ChatTool
import com.jeffarese.rexmobile.chat.decode
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.model.programOf
import com.jeffarese.rexmobile.rex.StreamState
import com.jeffarese.rexmobile.rex.obj
import com.jeffarese.rexmobile.rex.str
import com.jeffarese.rexmobile.terminal.RemoteKey
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CompletableFuture
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class ChatViewTest {
    @get:Rule val rule = createComposeRule()

    private class Feed(agent: String) : ChatFeed {
        override val state = MutableStateFlow(ChatFeedState(ChatFeedStatus.Live, agent = agent, items = listOf(
            ChatItem("older", role = "user", text = "An earlier message"),
            ChatItem("hello", role = "assistant", text = "From the live feed"),
        )))
        var closes = 0
        override fun close() { closes++ }
    }

    private class TerminalFixture(val model: AppModel, val rex: FakeRex, val feed: Feed) {
        lateinit var terminal: RemoteTerminal
        lateinit var openPalette: () -> Unit
        var routeActive by mutableStateOf(true)
        var opens = 0
    }

    private fun withTerminal(
        screen: String = "", agent: String = "claude", program: String = agent,
        chatUrl: String? = "https://chat.example.test", active: Boolean = true, columns: Int = 80,
        missingChatSocket: Boolean = false, test: (TerminalFixture) -> Unit,
    ) {
        val rex = FakeRex().apply {
            this.columns = columns
            this.missingChatSocket = missingChatSocket
        }
        rex.block("b1").apply { this.screen = screen; process = program }
        val model = AppModel(ApplicationProvider.getApplicationContext<RexMobileApp>(), rex)
        val host = model.hostStore.add("Studio", "studio.test").copy(chatFeedUrl = chatUrl)
        model.hostStore.update(host)
        val fixture = TerminalFixture(model, rex, Feed(agent)).apply { routeActive = active }
        try {
            waitUntil { model.connection(host.id)?.config?.let { it.chatFeedUrl == chatUrl } == true }
            val conn = checkNotNull(model.connection(host.id))
            conn.connect()
            waitUntil { conn.state.value.status == ConnStatus.ONLINE }
            model.settings.phoneMode.value = false
            rule.setContent { RexTheme {
                TerminalScreen(model, Target(host.id, "s1", "w1", "b1"), onBack = {},
                    registerPaletteShortcut = { if (it != null) fixture.openPalette = it },
                    routeActive = fixture.routeActive,
                    openChatFeed = if (missingChatSocket) null else { _, _ -> fixture.opens++; fixture.feed })
            } }
            waitUntil { programOf(conn.state.value.blocks["b1"]) == program }
            if (active) {
                waitUntil { model.cachedTerminal(conn, "s1", "b1")?.let {
                    it.view != null && it.streamState.value == StreamState.LIVE && !it.syncing.value
                } == true }
                fixture.terminal = checkNotNull(model.cachedTerminal(conn, "s1", "b1"))
            }
            test(fixture)
        } finally {
            model.connections.value.forEach { it.disconnect() }
            model.scope.cancel()
        }
    }

    private fun waitUntil(condition: () -> Boolean) = rule.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
        condition()
    }

    /** The Claude verb the working line shows, which starts at random. */
    private fun shownVerb(): String =
        CLAUDE_VERBS.map { "$it…" }.first { rule.onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun menuAndPaletteShareTheChatAndPreserveTheViewportAndDraft() = withTerminal { fixture ->
        val remote = fixture.terminal
        val viewport = checkNotNull(remote.view)
        val attachment = checkNotNull(remote.beforeFrameReplacement)
        val connections = fixture.rex.datas.size
        rule.runOnIdle { fixture.openPalette() }
        rule.onNodeWithText("Chat view").performClick()
        rule.onNodeWithText("From the live feed").assertIsDisplayed()
        rule.onNodeWithContentDescription("Escape").assertDoesNotExist()
        rule.onNode(hasSetTextAction()).performTextInput("Unsent chat draft")
        rule.runOnIdle {
            assertSame(viewport, remote.view)
            assertSame(remote.session, viewport.currentSession)
            assertSame(attachment, remote.beforeFrameReplacement)
            fixture.openPalette()
        }
        rule.onNodeWithText("Terminal view").performClick()
        rule.onNodeWithContentDescription("Escape").assertIsDisplayed()
        rule.onNodeWithText("From the live feed").assertDoesNotExist()
        rule.runOnIdle {
            assertSame(viewport, remote.view)
            assertSame(attachment, remote.beforeFrameReplacement)
            assertEquals(connections, fixture.rex.datas.size)
            assertEquals(1, fixture.opens)
            assertEquals(0, fixture.feed.closes)
        }
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Chat view").performClick()
        rule.onNodeWithText("From the live feed").assertIsDisplayed()
        rule.onNodeWithText("Unsent chat draft").assertIsDisplayed()
        rule.onNodeWithContentDescription("Escape").assertDoesNotExist()
    }

    @Test
    fun overviewZoomsFromChatAndSelectingTheCurrentCardReturnsToChat() = withTerminal { fixture ->
        rule.onNodeWithContentDescription("Chat view").performClick()
        rule.onNodeWithTag("chat-transcript").assertIsDisplayed()
        val openOverview = rule.onNode(SemanticsMatcher("Opens tab overview") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open tab overview"
        })
        val zoomAnswer = rule.onNode(hasText("From the live feed") and hasAnyAncestor(hasTestTag("overview-zoom")),
            useUnmergedTree = true)
        val pane = checkNotNull(fixture.model.paneChats.find(fixture.terminal.host.id, "b1"))
        val full = rule.runOnIdle { checkNotNull(pane.preview.bounds) }
        val bar = rule.onNodeWithTag("terminal-top-bar").fetchSemanticsNode().boundsInWindow
        assertEquals(bar.bottom, full.top, 1f)
        fun firstZoomFrame(): androidx.compose.ui.geometry.Rect {
            repeat(5) {
                rule.mainClock.advanceTimeByFrame()
                rule.onAllNodes(hasTestTag("overview-zoom"), useUnmergedTree = true).fetchSemanticsNodes()
                    .singleOrNull()?.let { return it.boundsInWindow }
            }
            error("Zoom was not laid out")
        }
        rule.mainClock.autoAdvance = false
        openOverview.performClick()
        val firstFrame = firstZoomFrame()
        assertEquals(full.top, firstFrame.top, 1f)
        assertEquals(full.bottom, firstFrame.bottom, 1f)
        rule.mainClock.advanceTimeBy(80)
        zoomAnswer.assertIsDisplayed()
        rule.mainClock.advanceTimeBy(250)
        val card = rule.onNodeWithTag("overview-card-preview", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        rule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true) and hasClickAction() and
            hasAnyDescendant(hasTestTag("overview-card-preview")), useUnmergedTree = true).performClick()
        val returnFrame = firstZoomFrame()
        assertEquals(card.top, returnFrame.top, 1f)
        assertEquals(card.bottom, returnFrame.bottom, 1f)
        // The short transcript starts above the card's crop and enters view as the zoom expands.
        rule.mainClock.advanceTimeBy(224)
        zoomAnswer.assertIsDisplayed()
        rule.mainClock.advanceTimeBy(250)
        rule.onNodeWithTag("overview-grid").assertDoesNotExist()
        rule.onNodeWithTag("chat-transcript").assertIsDisplayed()
        rule.onNodeWithText("From the live feed").assertIsDisplayed()
        rule.runOnIdle {
            // The current card uses the already-open live feed, not a second subscription.
            assertEquals(1, fixture.opens)
            assertEquals(0, fixture.feed.closes)
        }
    }

    @Test
    fun warmTranscriptOpensWithoutReopeningFeedAndStaggersLatestRowFirst() = withTerminal { fixture ->
        rule.onNodeWithTag("chat-transcript").assertDoesNotExist()
        rule.runOnIdle { assertEquals(1, fixture.opens) }
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("Chat view").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(192)
        rule.onNodeWithText("Connecting to chat…").assertDoesNotExist()
        fun rowGap() = rule.onNodeWithText("From the live feed").getUnclippedBoundsInRoot().top -
            rule.onNodeWithText("An earlier message").getUnclippedBoundsInRoot().top
        val enteringGap = rowGap()
        rule.mainClock.advanceTimeBy(Motion.CHAT_OPEN_MS.toLong())
        assertTrue("The older row should be further down during the stagger", enteringGap < rowGap())
        rule.runOnIdle {
            assertEquals(1, fixture.opens)
            assertEquals(0, fixture.feed.closes)
        }
    }

    @Test
    fun unsupportedTerminalPaneDoesNotOpenFeed() = withTerminal(program = "zsh") { fixture ->
        rule.onNodeWithContentDescription("Chat view").assertIsNotEnabled()
        rule.runOnIdle { assertEquals(0, fixture.opens) }
    }

    @Test
    fun terminalPaneWithoutChatUrlDoesNotOfferSetupForAShell() = withTerminal(program = "zsh", chatUrl = null) { fixture ->
        rule.onNodeWithContentDescription("Set up chat").assertDoesNotExist()
        rule.onNodeWithContentDescription("Chat view").assertIsNotEnabled()
        rule.runOnIdle { assertEquals(0, fixture.opens) }
    }

    @Test
    fun openingChatWithoutAFeedInstallsItOnce() =
        withTerminal(program = "agent-wrapper", chatUrl = null, missingChatSocket = true) { fixture ->
            rule.onNodeWithContentDescription("Chat view").assertIsNotEnabled()
            rule.onNodeWithContentDescription("More").performClick()
            rule.onNodeWithText("No supported agent detected").assertExists()
            rule.onNodeWithText("Chat view").assertIsEnabled().performClick()
            waitUntil {
                fixture.rex.count("session.new_window") == 1
            }
            rule.onNodeWithText(CHAT_INSTALL_COMMAND).assertExists()
            rule.waitForIdle()
            assertEquals(1, fixture.rex.count("session.new_window"))
        }

    @Test
    fun aHostThatIsNotLinuxIsToldSoAndNeverSetUpAgain() =
        withTerminal(program = "agent-wrapper", chatUrl = null, missingChatSocket = true) { fixture ->
            val commands = CopyOnWriteArrayList<String>()
            val closed = CopyOnWriteArrayList<String>()
            fixture.rex.handle = { method, payload ->
                val block = (payload["block_id"] as? JsonPrimitive)?.content
                when {
                    method == "session.new_window" -> {
                        commands += payload.toString()
                        CompletableFuture.completedFuture(buildJsonObject { putJsonArray("block_ids") { add(JsonPrimitive("install")) } })
                    }
                    method.endsWith(".process") && block == "install" -> CompletableFuture.completedFuture(
                        buildJsonObject { putJsonObject("last_exit") { put("exit_code", CHAT_UNSUPPORTED_EXIT) } })
                    method == "block.close" -> {
                        closed += block.orEmpty()
                        CompletableFuture.completedFuture(JsonObject(emptyMap()))
                    }
                    else -> fixture.rex.answer(method, payload)
                }
            }
            rule.onNodeWithContentDescription("More").performClick()
            rule.onNodeWithText("Chat view").performClick()
            waitUntil { fixture.model.hostStore.hosts.value.single().chatUnsupported }
            waitUntil { closed.isNotEmpty() }
            assertEquals(listOf("install"), closed)
            assertTrue(commands.single(), "uname -s" in commands.single())
            // In the sheet, and in the chat behind it, with nothing to tap.
            waitUntil { rule.onAllNodesWithText(CHAT_LINUX_ONLY).fetchSemanticsNodes().size == 2 }
            rule.onNodeWithText("Retry on Studio").assertDoesNotExist()
            rule.onNodeWithText("Set up chat").assertExists()  // The sheet's title.
            rule.onNodeWithText(CHAT_INSTALL_COMMAND).assertDoesNotExist()

            // A new connection object doesn't try either, but a new address does.
            rule.runOnIdle { fixture.model.connections.value.single().chatSetupOffered = false }
            rule.waitForIdle()
            assertEquals(1, commands.size)
            val host = fixture.model.hostStore.hosts.value.single()
            assertFalse(host.copy(url = "https://other.test").chatUnsupported)
        }

    @Test
    fun terminalPaneOpensFeedOnlyWhileActive() = withTerminal(active = false) { fixture ->
        rule.runOnIdle {
            assertEquals(0, fixture.opens)
            fixture.routeActive = true
        }
        rule.runOnIdle {
            assertEquals(1, fixture.opens)
            fixture.routeActive = false
        }
        rule.runOnIdle { assertEquals(1, fixture.feed.closes) }
    }

    @Test
    fun modeButtonTogglesChatAndTerminalOnlyWhenAvailable() {
        var chat by mutableStateOf(false)
        var showCommand by mutableStateOf(false)
        var unavailable by mutableStateOf<String?>("No supported agent detected")
        rule.setContent { RexTheme {
            TerminalTopBar("Session title", "Desk", "claude", {}, {}, null, {}, chat = chat,
                chatToggle = if (showCommand) chatViewCommand(chat, unavailable) { chat = !chat } else null)
        } }
        rule.onNodeWithContentDescription("Chat view").assertDoesNotExist()
        rule.runOnIdle { showCommand = true }
        rule.onNodeWithContentDescription("Chat view").assertIsNotEnabled()
        rule.runOnIdle { unavailable = null }
        rule.onNodeWithContentDescription("Chat view").assertIsEnabled().performClick()
        rule.onNodeWithContentDescription("Terminal view").assertIsEnabled().performClick()
        rule.onNodeWithContentDescription("Chat view").assertIsEnabled()
    }

    @Test
    fun initialHistoryStaysHiddenUntilSyncedAndReconnectKeepsItVisible() {
        fun line(seq: Long) = ChatEvent.Item(ChatItem("id$seq", role = "user", text = "Message $seq", seq = seq))
        val loading = ChatTimeline().reduce(listOf(ChatEvent.Hello("pi", 1)) + (1L..79L).map(::line))
        var state by mutableStateOf(loading.state)
        val scroll = LazyListState(firstVisibleItemIndex = 10)
        rule.setContent { RexTheme {
            ChatView(state, scroll, false, {}, null, Modifier.fillMaxSize())
        } }
        rule.onNodeWithText("Connecting to chat…").assertIsDisplayed()
        rule.onNodeWithTag("chat-transcript").assertDoesNotExist()
        val ready = loading.reduce(listOf(line(80), ChatEvent.Synced(1, 80)))
        rule.runOnIdle { state = ready.state }
        rule.onNodeWithText("Message 80").assertIsDisplayed()
        rule.runOnIdle { assertEquals(0, scroll.firstVisibleItemIndex) }
        rule.runOnIdle { state = ready.reduce(ChatEvent.Hello("pi", 1)).state }
        rule.onNodeWithText("Connecting to chat…").assertDoesNotExist()
        rule.onNodeWithText("Message 80").assertIsDisplayed()
        rule.runOnIdle { state = ready.reduce(listOf(ChatEvent.Reset(2), line(1))).state }
        rule.onNodeWithText("Connecting to chat…").assertIsDisplayed()
        rule.onNodeWithTag("chat-transcript").assertDoesNotExist()
    }

    @Test
    fun thinkingStatusUpdateDoesNotMoveTranscript() = checkThinkingCounter(backgroundTask = null)

    @Test
    fun answerAndToolLabelAlignToTheTranscriptGutter() {
        val state = ChatFeedState(ChatFeedStatus.Live, items = listOf(
            ChatItem("a", role = "assistant", text = "The test finished."),
            ChatItem("t", role = "tool", tool = ChatTool(name = "Bash", status = "completed", description = "Checked the output")),
        ))
        rule.setContent { RexTheme {
            ChatView(state, LazyListState(), false, {}, null, Modifier.fillMaxSize())
        } }
        val transcriptLeft = rule.onNodeWithTag("chat-transcript").getUnclippedBoundsInRoot().left
        assertEquals(20.dp, rule.onNodeWithText("The test finished.").getUnclippedBoundsInRoot().left - transcriptLeft)
        assertEquals(48.dp, rule.onNodeWithText("Checked the output", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().left - transcriptLeft)
    }

    @Test
    fun thinkingStatusUpdateStaysOnBackgroundTaskLine() = checkThinkingCounter(backgroundTask = "1 running task")

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun modelPillFitsCommonLabelsAndKeepsEffortAtBothPhoneWidths() {
        var width by mutableStateOf(384.dp)
        var model by mutableStateOf("Sonnet 5.6")
        val mode = AgentOption("manual", "Manual")
        val effort = AgentOption("medium", "Medium")
        val controls = object : AgentControls by TestAgentControls() {
            override val modes = listOf(mode)
            override val currentMode = mode
            override val currentModel get() = AgentOption("test", model)
            override val efforts = listOf(effort)
            override val currentEffort = effort
        }
        val pane = PaneChatState()
        rule.setContent { RexTheme {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                ChatComposer(pane, true, false, false, {}, controls = controls, readOnly = true,
                    modifier = Modifier.width(width))
            }
        } }
        fun layout(label: String): TextLayoutResult {
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText(label, substring = true).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.single()
        }
        val models = listOf("Sonnet 5.6", "GPT-6.2 Sol", "Gemini Neon", "A much longer model label than the pill can hold")
        for (dp in listOf(384.dp, 411.dp)) {
            for ((index, name) in models.withIndex()) {
                rule.runOnIdle { width = dp; model = name }
                assertFalse("$name effort at $dp", layout("Medium").isLineEllipsized(0))
                assertEquals("$name model at $dp", index == models.lastIndex, layout(name).isLineEllipsized(0))
            }
        }
    }

    private fun checkThinkingCounter(backgroundTask: String?) {
        val screen = mutableStateOf(ScreenInfo(claudeSpinnerStatus = "(7s · thinking)"))
        val scroll = LazyListState()
        val state = ChatFeedState(ChatFeedStatus.Live, agent = "claude", items = (1..60).map {
            ChatItem("prompt$it", role = "user", text = "Prompt $it")
        })
        rule.setContent { RexTheme {
            ChatView(state, scroll, working = true, onTerminal = {}, onHostSettings = null,
                modifier = Modifier.fillMaxSize(), screen = screen, backgroundTask = backgroundTask)
        } }
        fun bounds(text: String) = rule.onNodeWithText(text).getUnclippedBoundsInRoot()
        fun geometry() = rule.runOnIdle {
            val footer = scroll.layoutInfo.visibleItemsInfo.single { it.key == 0 }
            listOf(footer.size, scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset)
        } to bounds("Prompt 60").top
        val before = geometry()
        val beforeTop = bounds("Thinking…").top
        fun checkTaskLine(label: String) {
            if (backgroundTask == null) return
            val thinking = bounds(label)
            val dot = bounds("·")
            val task = bounds(backgroundTask)
            assertTrue("The thinking label and separator stay aligned within pixel rounding",
                (dot.top - thinking.top) in (-1).dp..1.dp)
            // The task label uses a slightly smaller font, but shares the same baseline.
            assertTrue("Thinking $thinking and task $task should share a line", (task.top - thinking.top) in (-2).dp..2.dp)
        }

        checkTaskLine("Thinking…")
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { screen.value = ScreenInfo(claudeSpinnerStatus = "(8s · thinking)") }
        // Advance through the terminal status update.
        repeat(4) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
        repeat(3) {
            rule.mainClock.advanceTimeBy(48)
            assertEquals("Footer height and transcript scroll position after the status update", before, geometry())
            assertEquals("Stable thinking label top after the status update", beforeTop, bounds("Thinking…").top)
            checkTaskLine("Thinking…")
        }
        rule.mainClock.advanceTimeBy(300)
        assertEquals(before, geometry())
        checkTaskLine("Thinking…")
    }

    @Test
    fun shortTranscriptStartsAtTheTopAndDoesNotOfferJump() {
        rule.setContent { RexTheme {
            ChatView(ChatFeedState(ChatFeedStatus.Live, items = listOf(
                ChatItem("prompt", role = "user", text = "First prompt"),
            )), LazyListState(), working = false, onTerminal = {}, onHostSettings = null,
                modifier = Modifier.fillMaxSize())
        } }
        val transcript = rule.onNodeWithTag("chat-transcript").getUnclippedBoundsInRoot()
        val prompt = rule.onNodeWithText("First prompt").getUnclippedBoundsInRoot()
        assertTrue(prompt.top - transcript.top in 20.dp..40.dp)
        rule.onNodeWithContentDescription("Jump to latest").assertDoesNotExist()
    }

    @Test
    fun offlineBannerShiftsOnlyTheShortHistoryAndRestoresTheLivePanelGeometry() {
        val reason = "Retrying the feed\nCheck your connection"
        var state by mutableStateOf(userPromptState("First prompt"))
        val scroll = LazyListState()
        rule.setContent { RexTheme {
            ChatView(state, scroll, false, {}, null, Modifier.fillMaxSize().testTag("chat-panel"))
        } }

        val panel = rule.onNodeWithTag("chat-panel").getUnclippedBoundsInRoot()
        val transcript = rule.onNodeWithTag("chat-transcript")
        val bubble = rule.onNodeWithTag("chat-user-bubble", useUnmergedTree = true)
        val banner = rule.onNodeWithText("Chat offline · $reason")
        val before = bubble.assertIsDisplayed().getUnclippedBoundsInRoot()
        // 7234f17: the list fills the entire panel and starts with 20 dp of top padding.
        assertEquals(panel, transcript.getUnclippedBoundsInRoot())
        assertEquals(panel.top + 20.dp, before.top)
        assertEquals(panel.right - 20.dp, before.right)
        banner.assertDoesNotExist()
        rule.runOnIdle { state = state.copy(status = ChatFeedStatus.Offline(reason)) }
        val bannerBottom = banner.assertIsDisplayed().getUnclippedBoundsInRoot().bottom
        val offline = bubble.assertIsDisplayed().getUnclippedBoundsInRoot()
        assertEquals(panel, transcript.getUnclippedBoundsInRoot())
        assertEquals(bannerBottom + 20.dp, offline.top)
        rule.runOnIdle { state = state.copy(status = ChatFeedStatus.Live) }
        banner.assertDoesNotExist()
        assertEquals(panel, transcript.getUnclippedBoundsInRoot())
        assertEquals(before, bubble.assertIsDisplayed().getUnclippedBoundsInRoot())
    }

    @Test
    fun offlineBannerKeepsTheMiddleAndLatestInPlaceButClearsTheOldestBubble() {
        var state by mutableStateOf(ChatFeedState(ChatFeedStatus.Live, items = (1..60).map {
            ChatItem("prompt$it", role = "user", text = "Prompt $it")
        }))
        val scroll = LazyListState()
        rule.setContent { RexTheme {
            ChatView(state, scroll, false, {}, null, Modifier.fillMaxSize())
        } }

        val transcript = rule.onNodeWithTag("chat-transcript")
        val viewport = transcript.getUnclippedBoundsInRoot()
        val banner = rule.onNodeWithText("Chat offline · retrying")
        for ((index, label) in listOf(0 to "Prompt 60", 30 to "Prompt 30")) {
            transcript.performScrollToIndex(index)
            val prompt = rule.onNodeWithText(label)
            fun position() = prompt.assertIsDisplayed().getUnclippedBoundsInRoot() to rule.runOnIdle {
                scroll.firstVisibleItemIndex to scroll.firstVisibleItemScrollOffset
            }
            val before = position()
            rule.runOnIdle { state = state.copy(status = ChatFeedStatus.Offline("retrying")) }
            banner.assertIsDisplayed()
            assertEquals(viewport, transcript.getUnclippedBoundsInRoot())
            assertEquals(before, position())
            rule.runOnIdle { state = state.copy(status = ChatFeedStatus.Live) }
            banner.assertDoesNotExist()
            assertEquals(before, position())
        }

        transcript.performScrollToIndex(59)
        val oldest = rule.onNodeWithText("Prompt 1")
        val before = oldest.assertIsDisplayed().getUnclippedBoundsInRoot()
        rule.runOnIdle { state = state.copy(status = ChatFeedStatus.Offline("retrying")) }
        val strip = banner.assertIsDisplayed().getUnclippedBoundsInRoot().bottom - viewport.top
        assertEquals(before.top + strip, oldest.assertIsDisplayed().getUnclippedBoundsInRoot().top)
        rule.runOnIdle { assertFalse(scroll.canScrollForward) }
        rule.runOnIdle { state = state.copy(status = ChatFeedStatus.Live) }
        assertEquals(before, oldest.assertIsDisplayed().getUnclippedBoundsInRoot())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun liveUserBubblesPreserveLiteralTextAndFitAtTheTranscriptEnd() {
        var prompt by mutableStateOf("First prompt")
        val scroll = LazyListState()
        rule.setContent { RexTheme {
            ChatView(userPromptState(prompt), scroll, false, {}, null, Modifier.fillMaxSize())
        } }
        assertUserPromptBubbles { prompt = it }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun overviewUserBubblesMatchTheLiveTranscript() {
        var prompt by mutableStateOf("First prompt")
        rule.setContent { RexTheme {
            OverviewChatCanvas(OverviewChat(userPromptState(prompt), ChatPreviewInputs(working = false), bounds = null))
        } }
        assertUserPromptBubbles { prompt = it }
    }

    private fun userPromptState(prompt: String) = ChatFeedState(ChatFeedStatus.Live,
        items = listOf(ChatItem("prompt", role = "user", text = prompt)))

    private fun assertUserPromptBubbles(updatePrompt: (String) -> Unit) {
        val prompts = listOf(
            "First prompt" to 1,
            "1. 재동기화해, 2. 버려" to 1,
            "- x" to 1,
            "첫 줄\n\n  Second line" to 3,
            "# Heading" to 1,
            "```sh\necho hi\n```" to 3,
            "A long prompt that wraps across several lines. ".repeat(4).trimEnd() to null,
            "long_unbroken_word".repeat(7) to null,
        )
        val transcript = rule.onNodeWithTag("chat-transcript").getUnclippedBoundsInRoot()
        val bubble = rule.onNodeWithTag("chat-user-bubble", useUnmergedTree = true)
        for ((prompt, lineCount) in prompts) {
            rule.runOnIdle { updatePrompt(prompt) }
            val bounds = bubble.getUnclippedBoundsInRoot()
            assertEquals(prompt, transcript.right - 20.dp, bounds.right)
            val maxWidthStart = transcript.left + 20.dp + (transcript.right - transcript.left - 40.dp) * 0.25f
            if (lineCount == null) {
                assertEquals(prompt, maxWidthStart.value, bounds.left.value, 0.5f)
            } else {
                assertTrue(prompt, bounds.left > maxWidthStart)
            }

            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText(prompt, useUnmergedTree = true).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            if (lineCount == null) {
                assertTrue(prompt, layout.lineCount > 1)
            } else {
                assertEquals(prompt, lineCount, layout.lineCount)
                val widestLine = (0 until layout.lineCount).maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
                val expectedWidth = with(rule.density) { widestLine.toDp() } + 28.dp
                assertEquals(prompt, expectedWidth.value, (bounds.right - bounds.left).value, 1f)
            }
            for (line in 0 until layout.lineCount) {
                assertEquals(prompt, 0f, layout.getLineLeft(line), 0.5f)
            }
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun userBubblesFitTheirTextAndAlignWithAttachmentsAtTheTranscriptEnd() {
        val shortPrompt = "First prompt"
        val longPrompt = "A long prompt that wraps across several lines. ".repeat(4).trimEnd()
        rule.setContent { RexTheme {
            ChatView(ChatFeedState(ChatFeedStatus.Live, items = listOf(
                ChatItem("short", role = "user", text = shortPrompt),
                ChatItem("long", role = "user", text = longPrompt),
                ChatItem("image", role = "user", text = "[Image #1]", images = listOf(ChatImage("image", "image/png"))),
            )), LazyListState(), working = false, onTerminal = {}, onHostSettings = null,
                modifier = Modifier.fillMaxSize())
        } }
        val transcript = rule.onNodeWithTag("chat-transcript").getUnclippedBoundsInRoot()
        val contentEnd = transcript.right - 20.dp
        fun bubble(text: String) = rule.onNode(hasTestTag("chat-user-bubble") and hasAnyDescendant(hasText(text)),
            useUnmergedTree = true).getUnclippedBoundsInRoot()
        val short = bubble(shortPrompt)
        val long = bubble(longPrompt)
        assertTrue(short.right - short.left < long.right - long.left)
        assertEquals(contentEnd, short.right)
        assertEquals(contentEnd, long.right)
        assertEquals((transcript.left + 20.dp + (transcript.right - transcript.left - 40.dp) * 0.25f).value, long.left.value, 0.5f)

        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(longPrompt).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertTrue(layout.lineCount > 1)
        assertEquals(0f, layout.getLineLeft(layout.lineCount - 1), 0.5f)

        val attachment = rule.onNode(hasClickAction() and hasAnyDescendant(hasContentDescription("Image attachment 1")),
            useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(contentEnd, attachment.right)
    }

    @Test
    fun queuedClaudePromptPrecedesBothAnswersWithoutRepeatingEither() {
        val events = javaClass.classLoader!!.getResource("queued-claude-items.jsonl")!!.readText()
            .lineSequence().filter(String::isNotBlank).map { ChatSseEvent("item", it).decode() as ChatEvent.Item }.toList()
        val early = ChatTimeline().reduce(ChatEvent.Hello("claude", 1)).reduce(events.take(3)).reduce(ChatEvent.Synced(1, 3))
        var state by mutableStateOf(early.state)
        rule.setContent { RexTheme {
            ChatView(state, LazyListState(), working = false, onTerminal = {}, onHostSettings = null,
                modifier = Modifier.fillMaxSize())
        } }
        rule.onNodeWithText(events[1].item.text).assertIsDisplayed()
        rule.runOnIdle { state = early.reduce(events).reduce(events).reduce(ChatEvent.Synced(1, 7)).state }

        val texts = listOf(events[0].item.text, "이것도 참고해.", events[1].item.text, "Read comparison.txt", "두 번째 비교도 마쳤어.")
        val bounds = texts.map { text ->
            rule.onAllNodesWithText(text).assertCountEquals(1)
            rule.onNodeWithText(text).assertIsDisplayed().getUnclippedBoundsInRoot()
        }
        bounds.zipWithNext().forEach { (previous, next) -> assertTrue(previous.bottom <= next.top) }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun wideTableStacksOnPhoneAndFitsAsGridWhenThereIsRoom() {
        var width by mutableStateOf(220.dp)
        val left = "MMMMMM LEFT"
        val right = "MMMMMM RIGHT"
        rule.setContent { RexTheme {
            Column(Modifier.width(width)) {
                ChatMarkdown("항목 | xer | Claude 앱\n--- | --- | ---\n상태 | $left | $right")
                ChatMarkdown("이름 | 값\n--- | ---\n두 열 | 줄바꿈이 필요한 훨씬 더 긴 두 번째 열을 끝까지 표시해.")
            }
        } }
        fun bounds(text: String) = rule.onNodeWithText(text).assertIsDisplayed().getUnclippedBoundsInRoot()
        val label = bounds("상태")
        val leftCell = bounds(left)
        val rightCell = bounds(right)
        assertTrue("phone row title $label is not above the cell $leftCell", label.bottom <= leftCell.top)
        // Each column gets a line of its own, after its name.
        assertTrue(leftCell.bottom <= rightCell.top)
        assertEquals(leftCell.left, rightCell.left)
        for ((name, cell) in listOf("xer" to leftCell, "Claude 앱" to rightCell)) {
            assertEquals(bounds(name).top, cell.top)
            assertTrue(bounds(name).right <= cell.left)
        }
        assertTrue(rightCell.right <= label.left + 220.dp)
        val longValue = bounds("줄바꿈이 필요한 훨씬 더 긴 두 번째 열을 끝까지 표시해.")
        assertEquals(bounds("두 열").top, longValue.top)
        assertTrue(longValue.right <= label.left + 220.dp)

        rule.runOnIdle { width = 410.dp }
        assertEquals(bounds("상태").top, bounds(right).top)
        assertTrue(bounds("상태").right <= bounds(left).left)
    }

    @Test
    fun composerUnderlayIsZeroWithAnyLowerCardIncludingDuringExit() {
        var showCard by mutableStateOf(false)
        val scroll = LazyListState()
        val state = ChatFeedState(ChatFeedStatus.Live, items = listOf(ChatItem("prompt", role = "user", text = "Prompt")))
        rule.setContent { RexTheme {
            ChatCardLayout(Modifier.fillMaxSize(), transcript = { cardBelow ->
                ChatView(state, scroll, false, {}, null, Modifier.fillMaxSize(), composerUnderlay = !cardBelow)
            }, card = {
                AnimatedVisibility(showCard, exit = fadeOut(tween(300))) { Box(Modifier.height(100.dp)) }
            })
        } }
        val full = rule.runOnIdle { scroll.layoutInfo.viewportSize.height }
        val density = rule.density
        val reserved = full - with(density) { 112.dp.roundToPx() + 100.dp.roundToPx() }
        rule.runOnIdle { showCard = true }
        rule.runOnIdle { assertEquals(reserved, scroll.layoutInfo.viewportSize.height) }
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { showCard = false }
        rule.mainClock.advanceTimeBy(100)
        rule.runOnIdle { assertEquals(reserved, scroll.layoutInfo.viewportSize.height) }
        rule.mainClock.advanceTimeBy(400)
        rule.runOnIdle { assertEquals(full, scroll.layoutInfo.viewportSize.height) }
    }

    @Test
    fun latestMessageClearsTheGrowingComposerPillWithAndWithoutIme() {
        val pane = PaneChatState()
        val state = ChatFeedState(ChatFeedStatus.Live, items = (1..40).map { ChatItem("$it", role = "user", text = "Prompt $it") })
        lateinit var root: View
        rule.setContent { RexTheme {
            val view = LocalView.current
            SideEffect { root = view }
            Column(Modifier.fillMaxSize().testTag("composer-test-surface")) {
                ChatView(state, pane.scroll, false, {}, null, Modifier.weight(1f).fillMaxWidth(), composerUnderlay = true)
                ChatComposer(pane, true, false, false, {})
            }
        } }
        fun bounds(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val pillTag = "chat-composer-pill"
        val jump = rule.onNodeWithContentDescription("Jump to latest")
        fun verify(gap: Float): Float {
            val surface = bounds("composer-test-surface")
            val pill = bounds(pillTag)
            val latest = rule.onNodeWithText("Prompt 40").assertIsDisplayed().getUnclippedBoundsInRoot()
            assertEquals(gap, (surface.bottom - pill.bottom).value, 0.5f)
            assertEquals(16f, (pill.left - surface.left).value, 0.5f)
            assertEquals(16f, (surface.right - pill.right).value, 0.5f)
            assertTrue(pill.top - latest.bottom >= 11.dp)
            jump.assertDoesNotExist()
            return (pill.top - latest.bottom).value
        }
        val navigationBarPx = 72
        val closedGap = 16f + with(rule.density) { navigationBarPx.toDp().value }
        setComposerIme(root, false, navigationBarPx)
        val clearance = verify(closedGap)
        val emptyHeight = bounds(pillTag).let { it.bottom - it.top }
        rule.runOnIdle { pane.draft = "line\n".repeat(6) }
        assertTrue(bounds(pillTag).let { it.bottom - it.top } > emptyHeight)
        assertEquals(clearance, verify(closedGap), 0.5f)
        setComposerIme(root, true, navigationBarPx, imeHeightPx = navigationBarPx)
        assertEquals(clearance, verify(closedGap), 0.5f)
        setComposerIme(root, true, navigationBarPx, imeHeightPx = 150)
        assertEquals(clearance, verify(8f + with(rule.density) { 150.toDp().value }), 0.5f)
        setComposerIme(root, true, navigationBarPx)
        val openGap = 8f + with(rule.density) { 300.toDp().value }
        assertEquals(clearance, verify(openGap), 0.5f)
        rule.onNodeWithTag("chat-transcript").performScrollToIndex(30)
        assertTrue(jump.assertIsDisplayed().getUnclippedBoundsInRoot().bottom < bounds(pillTag).top)
        jump.performClick()
        assertEquals(clearance, verify(openGap), 0.5f)
        setComposerIme(root, false, navigationBarPx)
        assertEquals(clearance, verify(closedGap), 0.5f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun sendButtonUsesNeutralColorsUntilThereIsADraft() {
        val pane = PaneChatState()
        lateinit var root: View
        rule.setContent { RexTheme {
            val view = LocalView.current
            SideEffect { root = view }
            ChatComposer(pane, true, false, false, {})
        } }
        val send = rule.onNodeWithContentDescription("Send chat message")
        fun colors(): Set<Int> {
            val bounds = send.fetchSemanticsNode().boundsInRoot
            return rule.runOnIdle {
                val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                root.draw(Canvas(image))
                buildSet {
                    for (y in bounds.top.toInt() until bounds.bottom.toInt()) {
                        for (x in bounds.left.toInt() until bounds.right.toInt()) add(image.getPixel(x, y))
                    }
                }
            }
        }
        fun verifyColors(fill: Color, arrow: Color) {
            val pixels = colors()
            assertTrue(fill.toArgb() in pixels)
            assertTrue(arrow.toArgb() in pixels)
        }
        send.assertIsNotEnabled()
        verifyColors(ChatLook.disabledFill, ChatLook.sendDisabled)
        rule.runOnIdle { pane.draft = "Hello" }
        send.assertIsEnabled()
        verifyColors(ChatLook.actionFill, ChatLook.actionInk)
        rule.runOnIdle { pane.draft = "" }
        send.assertIsNotEnabled()
        verifyColors(ChatLook.disabledFill, ChatLook.sendDisabled)
    }

    @Test
    fun terminalAndChatTitlesKeepBaseInkAndWorkingSemanticsWithAnimationsOff() {
        val resolver = ApplicationProvider.getApplicationContext<RexMobileApp>().contentResolver
        val key = Settings.Global.ANIMATOR_DURATION_SCALE
        val original = Settings.Global.getString(resolver, key)
        val accent = Color(0xffd97757)
        var chat by mutableStateOf(false)
        var workingColor by mutableStateOf<Color?>(accent)
        Settings.Global.putFloat(resolver, key, 0f)
        try {
            rule.setContent { RexTheme {
                TerminalTopBar("Session title", "Desk", "claude", {}, {}, null, {},
                    workingColor = workingColor, chat = chat)
            } }
            fun titleColor(): Color {
                val layouts = mutableListOf<TextLayoutResult>()
                rule.onNodeWithText("Session title", useUnmergedTree = true)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                return layouts.single().layoutInput.style.color
            }
            fun assertWorking() {
                rule.onNodeWithText("Session title")
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Working"))
            }
            assertEquals(Rex.palette.text, titleColor())
            assertWorking()
            rule.runOnIdle { chat = true }
            assertEquals(ChatLook.text, titleColor())
            assertWorking()
            rule.runOnIdle { workingColor = null }
            assertEquals(ChatLook.text, titleColor())
        } finally {
            Settings.Global.putString(resolver, key, original)
        }
    }

    @Test
    fun portraitChatHeaderKeepsItsTitleInPlaceWhenPanesStack() = checkMultiPaneChatHeader()

    @Test
    @Config(sdk = [34], qualifiers = "w832dp-h384dp-land-xxhdpi")
    fun landscapeChatHeaderKeepsItsTitleInPlaceWhenPanesStack() = checkMultiPaneChatHeader()

    private fun checkMultiPaneChatHeader() {
        var paneCount by mutableStateOf(1)
        var opened = 0
        rule.setContent { RexTheme {
            TerminalTopBar("Session title", "Desk", "claude", {}, { opened++ }, null, {},
                chat = true, paneCount = paneCount)
        } }
        val title = rule.onNodeWithText("Session title", useUnmergedTree = true)
        val session = rule.onNodeWithText("Desk", useUnmergedTree = true)
        val program = rule.onNodeWithTag("top-bar-program-claude", useUnmergedTree = true)
        val before = title.getUnclippedBoundsInRoot()
        program.assertDoesNotExist()
        val paneHint = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "3 panes")
        rule.onNode(paneHint).assertDoesNotExist()
        rule.runOnIdle { paneCount = 3 }
        val after = title.getUnclippedBoundsInRoot()
        assertEquals(before, after)
        program.assertDoesNotExist()
        assertTrue(session.getUnclippedBoundsInRoot().top >= after.bottom)
        rule.onNode(hasText("Session title") and paneHint).performClick()
        assertEquals(1, opened)
        rule.runOnIdle { paneCount = 1 }
        assertEquals(before, title.getUnclippedBoundsInRoot())
    }

    @Test
    @Config(sdk = [34], qualifiers = "w832dp-h384dp-land-xxhdpi")
    fun landscapeAtDoubleFontSizeKeepsTheTranscriptBelowTheBarAndTheComposerAvailable() {
        val pixelDensity = rule.density.density
        val imeHeight = with(rule.density) { 300.toDp() }
        lateinit var root: View
        val pane = PaneChatState().apply {
            draft = "Several\nlines\nof draft"
            error = "The message wasn't sent."
        }
        var state by mutableStateOf(ChatFeedState(ChatFeedStatus.Live, items = listOf(
            ChatItem("reply", role = "assistant", text = "Transcript message"),
        )))
        rule.setContent { RexTheme {
            val view = LocalView.current
            SideEffect { root = view }
            CompositionLocalProvider(LocalDensity provides Density(pixelDensity, 2f)) {
                // Leave 108 dp between the landscape status bar and IME.
                Column(Modifier.fillMaxWidth().height(108.dp + imeHeight).testTag("landscape-chat-surface")) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        ChatView(state, pane.scroll, false, {}, null,
                            Modifier.fillMaxSize().padding(top = terminalBarHeight()), composerUnderlay = true)
                        TerminalTopBar("Permission safety", "Demo", "claude", {}, {}, null, {}, chat = true)
                    }
                    ChatComposer(pane, enabled = true, working = false,
                        stopEnabled = false, onStop = {})
                }
            }
        } }
        fun bottomGap(): Float {
            val surface = rule.onNodeWithTag("landscape-chat-surface").getUnclippedBoundsInRoot()
            val pill = rule.onNodeWithTag("chat-composer-pill").getUnclippedBoundsInRoot()
            return (surface.bottom - pill.bottom).value
        }
        val navigationBarPx = 72
        setComposerIme(root, false, navigationBarPx)
        assertEquals(with(rule.density) { navigationBarPx.toDp().value }, bottomGap(), 0.5f)
        setComposerIme(root, true, navigationBarPx)
        assertEquals(imeHeight.value, bottomGap(), 0.5f)
        val transcript = rule.onNodeWithTag("chat-transcript").getUnclippedBoundsInRoot()
        val bar = rule.onNodeWithTag("terminal-top-bar").getUnclippedBoundsInRoot()
        assertEquals(TERMINAL_BAR_HEIGHT, bar.bottom - bar.top)
        assertEquals(bar.bottom, transcript.top)
        assertTrue("visible transcript: $transcript", transcript.bottom > transcript.top)
        rule.runOnIdle { state = state.copy(status = ChatFeedStatus.Offline("retrying")) }
        rule.onNodeWithText("Chat offline · retrying").assertDoesNotExist()
        assertEquals(transcript, rule.onNodeWithTag("chat-transcript").getUnclippedBoundsInRoot())
        rule.onNodeWithContentDescription("Send chat message").assertIsDisplayed()
        rule.onNodeWithText("The message wasn't sent.").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w832dp-h384dp-land-xxhdpi")
    fun landscapeCommandsAndModelPickerKeepTheDraftEditableWithImeInsets() {
        val pane = PaneChatState().apply { shown = true; draft = "/mo" }
        val model = AppModel(ApplicationProvider.getApplicationContext<RexMobileApp>(), FakeRex())
        try {
            val picker = TestAgentControls()
            lateinit var root: View
            rule.setContent { RexTheme {
                val view = LocalView.current
                SideEffect { root = view }
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    Box(Modifier.height(210.dp)) {
                        ChatComposer(pane, true, false, false, {}, suggestion = "Try the next step",
                            controls = picker, isClaude = true)
                    }
                }
            } }
            val field = rule.onNode(hasSetTextAction())
            field.performClick()
            setComposerIme(root, true)
            rule.onNodeWithContentDescription("Show Claude slash commands").assertIsDisplayed().performClick()
            rule.onNodeWithText("Claude slash commands").assertIsDisplayed()
            rule.onNodeWithText("/model").performClick()
            rule.runOnIdle { assertTrue(pane.draft.startsWith("/model")) }
            rule.onNodeWithContentDescription("Model and effort").performClick()
            rule.onNodeWithText("Opus").assertIsDisplayed()
            rule.onNodeWithContentDescription("Close").performClick()
            field.performTextReplacement("")
            rule.onNodeWithContentDescription("Use suggestion: Try the next step").assertIsDisplayed().performClick()
            rule.runOnIdle { assertEquals("Try the next step", pane.draft) }
            field.performTextReplacement("Draft stays editable")
            rule.runOnIdle { assertEquals("Draft stays editable", pane.draft) }
        } finally {
            model.scope.cancel()
        }
    }

    @Test
    fun theSuggestedPromptShowsGreyAndItsArrowTypesItIn() {
        val pane = PaneChatState()
        rule.setContent { RexTheme {
            ChatComposer(pane, enabled = true, working = false, stopEnabled = false, onStop = {}, suggestion = "Commit the fix")
        } }
        rule.onNodeWithText("Commit the fix", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithContentDescription("Use suggestion: Commit the fix").performClick()
        rule.runOnIdle { assertEquals("Commit the fix", pane.draft) }
        rule.onNodeWithContentDescription("Use suggestion: Commit the fix").assertDoesNotExist()
    }

    @Test
    fun dictationAppendsToAnEditableDraftAndIgnoresCanceledOrRetiredResults() {
        val store = PaneChatStore()
        val first = store.getOrCreate("demo", "first").apply { shown = true; draft = "First draft  " }
        val second = store.getOrCreate("demo", "second").apply { shown = true; draft = "Second draft" }
        var pane by mutableStateOf(first)
        lateinit var root: View
        rule.setContent { RexTheme {
            val view = LocalView.current
            SideEffect { root = view }
            ChatComposer(pane, true, false, false, {})
        } }
        val mic = rule.onNodeWithContentDescription("Dictate message")
        val send = rule.onNodeWithContentDescription("Send chat message")
        fun launch(): Int {
            mic.performClick()
            send.assertIsNotEnabled()
            return rule.runOnIdle {
                val launched = shadowOf(root.context as Activity).nextStartedActivityForResult
                assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, launched.intent.action)
                launched.requestCode
            }
        }
        fun result(request: Int, code: Int, text: String) = rule.runOnIdle {
            (root.context as ComponentActivity).activityResultRegistry.dispatchResult(request, code, Intent()
                .putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf(text)))
        }
        result(launch(), Activity.RESULT_CANCELED, "Must not appear")
        rule.runOnIdle { assertEquals("First draft  ", first.draft) }
        val retired = launch()
        rule.runOnIdle { pane = second }
        mic.assertIsEnabled()
        val newer = launch()
        result(retired, Activity.RESULT_OK, "Must not appear in either pane")
        mic.assertIsNotEnabled()
        result(newer, Activity.RESULT_CANCELED, "Must not appear")
        rule.runOnIdle {
            assertEquals("Second draft", second.draft)
            pane = first
        }
        result(launch(), Activity.RESULT_OK, " spoken words ")
        rule.onNodeWithText("First draft  spoken words").assertIsDisplayed()
        send.assertIsEnabled()
        rule.onNode(hasSetTextAction()).performTextReplacement("Edited dictation")
        rule.runOnIdle { assertEquals("Edited dictation", first.draft) }
    }

    @Test
    fun unavailableDictationShowsFeedbackAndLeavesTheDraftEditable() {
        val pane = PaneChatState().apply { draft = "An unsent draft" }
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I,
                    options: ActivityOptionsCompat?) {
                    throw ActivityNotFoundException()
                }
            }
        }
        rule.setContent { RexTheme {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                ChatComposer(pane, true, false, false, {})
            }
        } }
        rule.onNodeWithContentDescription("Dictate message").performClick().assertIsEnabled()
        rule.onNodeWithText("Dictation isn’t available on this device. You can still type your message.").assertIsDisplayed()
        rule.onNodeWithText("An unsent draft").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextReplacement("Still typing")
        rule.runOnIdle { assertEquals("Still typing", pane.draft) }
    }

    @Test
    fun attachmentManagerShowsFullNamesAndCountsAndRetiresAPickerAcrossPanes() {
        val first = PaneChatState().apply { shown = true; draft = "Keep my draft" }
        val second = PaneChatState().apply { shown = true }
        val name = "A long synthetic attachment name with a distinct filename ending in appendix.txt"
        val file = ChatAttachment(Uri.parse("content://test/one"), name, 10L, image = false)
        val retained = ChatAttachment(Uri.parse("content://test/two"), "keep.txt", 20L, image = false)
        first.attachments.add(file)
        first.attachments.add(retained)
        var pane by mutableStateOf(first)
        lateinit var root: View
        rule.setContent { RexTheme {
            val view = LocalView.current
            SideEffect { root = view }
            ChatComposer(pane, true, false, false, {})
        } }
        rule.onNodeWithContentDescription("Attachments, 2 of 10 added").performClick()
        rule.onNodeWithText("8 of 10 slots left · 25 MB each").assertDoesNotExist()
        rule.onNodeWithText("Manage attachments (2)").performClick()
        rule.onNodeWithText("Attachments (2/10)").assertIsDisplayed()
        // Use the dialog's removal action, not the identically named action on the background chip.
        val inDetails = hasAnyAncestor(hasAnyDescendant(hasText("Attachments (2/10)")))
        rule.onNode(hasText(name) and inDetails).assertIsDisplayed()
        rule.onNode(hasContentDescription("Remove $name") and inDetails).performClick()
        rule.onNodeWithText("Attachments (1/10)").assertIsDisplayed()
        rule.onNodeWithText("Done").performClick()
        rule.onNodeWithContentDescription("Attachments, 1 of 10 added").performClick()
        rule.onNodeWithText("Files").performClick()
        fun requestCode() = rule.runOnIdle { shadowOf(root.context as Activity).nextStartedActivityForResult.requestCode }
        val request = requestCode()
        rule.runOnIdle { pane = second }
        val add = rule.onNodeWithContentDescription("Add attachments")
        add.assertIsEnabled().performClick()
        rule.onNodeWithText("Files").performClick()
        val newer = requestCode()
        rule.runOnIdle {
            (root.context as ComponentActivity).activityResultRegistry.dispatchResult(request, Activity.RESULT_OK,
                Intent().setData(Uri.parse("content://test/stale")))
        }
        add.assertIsNotEnabled()
        rule.runOnIdle {
            (root.context as ComponentActivity).activityResultRegistry.dispatchResult(newer, Activity.RESULT_CANCELED, null)
            assertTrue(second.attachments.files.isEmpty())
            assertEquals(null, second.error)
            pane = first
        }
        rule.onNodeWithText("Keep my draft").assertIsDisplayed()
        rule.onNodeWithContentDescription("Attachments, 1 of 10 added").assertIsEnabled()
        rule.runOnIdle {
            assertEquals(listOf(retained), first.attachments.files)
            assertEquals(null, first.error)
        }
    }

    @Test
    fun narrowComposerAtLargeFontGivesTheDraftItsOwnRow() {
        val pane = PaneChatState().apply { draft = "Keep editing on narrow windows" }
        rule.setContent { RexTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                Box(Modifier.width(280.dp)) { ChatComposer(pane, true, false, false, {}) }
            }
        } }
        val field = rule.onNode(hasSetTextAction())
        val send = rule.onNodeWithContentDescription("Send chat message")
        val fieldBounds = field.getUnclippedBoundsInRoot()
        assertTrue("draft width: $fieldBounds", fieldBounds.right - fieldBounds.left > 200.dp)
        assertTrue(fieldBounds.bottom <= send.getUnclippedBoundsInRoot().top)
        field.performTextReplacement("Still editable")
        rule.runOnIdle { assertEquals("Still editable", pane.draft) }
    }

    @Test
    fun workingAndIdleComposersKeepTheSamePosition() {
        var working by mutableStateOf(false)
        val pane = PaneChatState()
        rule.setContent { RexTheme {
            ChatComposer(pane, enabled = true, working = working,
                stopEnabled = true, onStop = {})
        } }
        val add = rule.onNodeWithContentDescription("Add attachments")
        val idleAdd = add.getUnclippedBoundsInRoot()
        val idleAction = rule.onNodeWithContentDescription("Send chat message").getUnclippedBoundsInRoot()
        rule.runOnIdle { working = true }
        assertEquals(idleAdd, add.getUnclippedBoundsInRoot())
        assertEquals(idleAction, rule.onNodeWithContentDescription("Stop").getUnclippedBoundsInRoot())
    }

    @Test
    fun attachmentMenuKeepsTheFocusedOneRowComposerAndDraftWithImeClosed() {
        val pane = PaneChatState().apply { draft = "Unsent message" }
        lateinit var root: View
        rule.setContent { RexTheme {
            val view = LocalView.current
            SideEffect { root = view }
            ChatComposer(pane, enabled = true, working = false,
                stopEnabled = false, onStop = {}, modifier = Modifier.testTag("composer"))
        } }
        val field = rule.onNode(hasSetTextAction()).performClick().assertIsFocused()
        setComposerIme(root, false)
        val composer = rule.onNodeWithTag("composer")
        val add = rule.onNodeWithContentDescription("Add attachments")
        val layout = listOf(composer, field, add)
        val bounds = layout.map { it.getUnclippedBoundsInRoot() }
        add.performClick()
        assertAttachmentMenuOrder()
        field.assertIsFocused()
        assertEquals(bounds, layout.map { it.getUnclippedBoundsInRoot() })
        rule.runOnIdle {
            assertEquals("Unsent message", pane.draft)
            (root.context as ComponentActivity).onBackPressedDispatcher.onBackPressed()
        }
        rule.onNodeWithText("Photos").assertDoesNotExist()
        field.assertIsFocused()
    }

    @Test
    fun attachmentMenuKeepsTheFocusedTwoRowComposerAndTranscriptWithImeOpen() {
        val pane = PaneChatState().apply { shown = true }
        val model = AppModel(ApplicationProvider.getApplicationContext<RexMobileApp>(), FakeRex())
        try {
            val picker = TestAgentControls()
            val feed = Feed("claude")
            lateinit var root: View
            rule.setContent { RexTheme {
                val view = LocalView.current
                SideEffect { root = view }
                Column(Modifier.fillMaxSize()) {
                    ChatView(feed.state.value, pane.scroll, true, {}, null, Modifier.weight(1f))
                    ChatComposer(pane, enabled = true, working = false, stopEnabled = false, onStop = {},
                        controls = picker, modifier = Modifier.testTag("composer"))
                }
            } }
            val field = rule.onNode(hasSetTextAction())
            val add = rule.onNodeWithContentDescription("Add attachments")
            val photos = rule.onNodeWithText("Photos")
            val modelPill = rule.onNodeWithText("Model")
            modelPill.assertIsDisplayed()
            field.performClick().assertIsFocused()
            setComposerIme(root, true)
            modelPill.assertIsDisplayed()
            val layout = listOf(rule.onNodeWithTag("composer"), rule.onNodeWithTag("chat-transcript"), field, add, modelPill)
            val bounds = layout.map { it.getUnclippedBoundsInRoot() }

            add.performClick()
            assertAttachmentMenuOrder()
            field.assertIsFocused()
            assertEquals(bounds, layout.map { it.getUnclippedBoundsInRoot() })
            dismissAttachmentPopup()
            photos.assertDoesNotExist()
            field.assertIsFocused()
            assertEquals(bounds, layout.map { it.getUnclippedBoundsInRoot() })

            add.performClick()
            rule.onNodeWithText("Files").performClick()
            photos.assertDoesNotExist()
            add.assertIsNotEnabled()
            rule.runOnIdle {
                val activity = shadowOf(root.context as Activity)
                val pickerIntent = activity.nextStartedActivityForResult.intent
                assertEquals(Intent.ACTION_OPEN_DOCUMENT, pickerIntent.action)
                activity.receiveResult(pickerIntent, Activity.RESULT_CANCELED, null)
            }
            add.assertIsEnabled()
        } finally {
            model.scope.cancel()
        }
    }

    private fun assertAttachmentMenuOrder() {
        val items = listOf("Camera", "Photos", "Files").map {
            rule.onNodeWithText(it).assertIsDisplayed().getUnclippedBoundsInRoot()
        }
        assertTrue(items.zipWithNext().all { (above, below) -> above.bottom <= below.top })
    }

    private fun setComposerIme(
        root: View, visible: Boolean, navigationBarPx: Int = 0, imeHeightPx: Int = 300,
    ) = rule.runOnIdle {
        val type = WindowInsetsCompat.Type.ime()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(type, Insets.of(0, 0, 0, if (visible) imeHeightPx else 0))
            .setVisible(type, visible)
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navigationBarPx))
            .setVisible(WindowInsetsCompat.Type.navigationBars(), navigationBarPx > 0)
            .build()
        ViewCompat.dispatchApplyWindowInsets(root, insets)
    }

    private fun dismissAttachmentPopup() = rule.runOnIdle {
        val popup = WindowInspector.getGlobalWindowViews().single {
            (it.layoutParams as? WindowManager.LayoutParams)?.type == WindowManager.LayoutParams.TYPE_APPLICATION_SUB_PANEL
        }
        val outside = MotionEvent.obtain(0, 0, MotionEvent.ACTION_OUTSIDE, -1f, -1f, 0)
        try {
            popup.dispatchTouchEvent(outside)
        } finally {
            outside.recycle()
        }
    }

    @Test
    fun rendersEveryRoleAndToolStatusAndKeepsTheTranscriptOffline() {
        var state by mutableStateOf(ChatFeedState(ChatFeedStatus.Live, agent = "claude", items = listOf(
            ChatItem("user", role = "user", text = "A **bold** question"),
            ChatItem("assistant", role = "assistant", text = "Some `code` and a [link](https://example.com)\n\n- Bullet\n1. First\n\n```sh\necho hi\n```"),
            ChatItem("running", role = "tool", tool = ChatTool("Search", status = "running")),
            ChatItem("completed", role = "tool", tool = ChatTool("Read", "file.txt", "File contents", "completed")),
            ChatItem("error", role = "tool", tool = ChatTool("Write", status = "error")),
            ChatItem("denied", role = "tool", tool = ChatTool("Edit", status = "denied")),
            ChatItem("notice", role = "notice", text = "Agent notice"),
        )))
        val scroll = LazyListState()
        rule.setContent { RexTheme { ChatView(state, scroll, true, {}, null, Modifier.fillMaxSize()) } }
        listOf("A **bold** question", "Bullet", "First", "echo hi", "Agent notice").forEach {
            rule.onNodeWithText(it).assertIsDisplayed()
        }
        rule.onNodeWithText(shownVerb()).assertIsDisplayed()
        rule.onNodeWithText("and a link", substring = true).assertIsDisplayed()
        val runningRow = rule.onNode(hasText("Searching") and hasClickAction())
        runningRow.performClick()
        rule.onNode(hasText("Searching") and !hasClickAction()).assertIsDisplayed()
        listOf("Read file.txt").forEach {
            rule.onNodeWithText(it).assertIsDisplayed()
        }
        rule.onNodeWithText("File contents").assertDoesNotExist()
        rule.onNode(hasText("Read file.txt") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("File contents").assertIsDisplayed()
        val detail = hasAnyAncestor(hasAnyDescendant(hasText("File contents")))
        rule.onNode(hasContentDescription("Close tool sheet") and detail).performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("File contents").assertDoesNotExist()
        rule.onNodeWithContentDescription("Close tool sheet").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNode(hasText("Searching") and !hasClickAction()).assertDoesNotExist()
        rule.runOnIdle { state = state.copy(status = ChatFeedStatus.Offline("retrying")) }
        rule.onNodeWithText("Chat offline · retrying").assertIsDisplayed()
        rule.onNodeWithText("Agent notice").assertIsDisplayed()
        runningRow.performSemanticsAction(SemanticsActions.OnClick)
        rule.onNode(hasText("Searching") and !hasClickAction()).assertIsDisplayed()
    }

    @Test
    fun readSheetRendersThePathAndNumberedOutputAndCanBeClosed() {
        var open by mutableStateOf(true)
        val path = "/nested/project/folder/file.json"
        val contents = """{"test":"echo hi"}"""
        rule.setContent { RexTheme {
            if (open) ToolDetailSheet(ChatTool("Read", path, "1 $contents 2", "completed")) { open = false }
        } }
        listOf("Read", "Completed", path, "1", contents, "2").forEach { rule.onNodeWithText(it).assertIsDisplayed() }
        rule.onNodeWithContentDescription("Close tool sheet").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText(contents).assertDoesNotExist()
    }

    @Test
    fun commandSheetUpdatesFromRunningToFailedAndKeepsTheOutput() {
        var tool by mutableStateOf(ChatTool("Bash", input = "echo one\necho two", status = "running"))
        rule.setContent { RexTheme { ToolDetailSheet(tool) {} } }
        rule.onNodeWithText("Running").assertIsDisplayed()
        rule.onNodeWithText("echo one").assertIsDisplayed()
        rule.onNodeWithText("echo two").assertIsDisplayed()
        rule.runOnIdle { tool = tool.copy(status = "error", output = "first line\nsecond line") }
        rule.onNodeWithText("Running").assertDoesNotExist()
        rule.onNodeWithText("Error").assertIsDisplayed()
        rule.onNodeWithText("echo two").assertIsDisplayed()
        rule.onNodeWithText("first line").assertIsDisplayed()
        rule.onNodeWithText("second line").assertIsDisplayed()
    }

    @Test
    fun oversizedTableShowsTheWholeRawSourceInScrollableCode() {
        val rows = (1..40).map { row -> (1..13).joinToString("|") { col -> "R${row}C$col" } }
        val text = (listOf(rows.first(), List(13) { "---" }.joinToString("|")) + rows).joinToString("\n")
        rule.setContent { RexTheme { ChatMarkdown(text) } }
        rule.onNodeWithContentDescription("Wrap lines").assertIsDisplayed()
        rule.onNodeWithText(text).assertIsDisplayed()
    }

    @Test
    fun singleRunningSheetStaysOnTheSameToolAsTheRowGrowsAndBackClosesIt() {
        val first = ChatItem("a", role = "tool", tool = ChatTool("Bash", "echo first", status = "running"))
        val second = ChatItem("b", role = "tool", tool = ChatTool("Read", "second.txt", status = "completed"))
        var state by mutableStateOf(ChatFeedState(ChatFeedStatus.Live, items = listOf(first)))
        val scroll = LazyListState()
        rule.setContent { RexTheme { ChatView(state, scroll, true, {}, null, Modifier.fillMaxSize()) } }
        rule.onNode(hasText("Running a command") and hasClickAction()).performClick()
        rule.onNode(hasText("echo first") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Bash").assertIsDisplayed()
        val dialog = checkNotNull(ShadowDialog.getLatestDialog())
        rule.runOnIdle {
            val completed = first.copy(tool = first.tool!!.copy(status = "completed", output = "first result"))
            state = state.copy(items = listOf(completed, second))
        }
        rule.onNodeWithText("first result").assertIsDisplayed()
        rule.runOnIdle {
            assertSame(dialog, ShadowDialog.getLatestDialog())
            @Suppress("DEPRECATION")
            dialog.onBackPressed()
        }
        rule.onNodeWithText("first result").assertDoesNotExist()
        rule.onNode(hasText("Read a file, ran a command") and !hasClickAction()).assertIsDisplayed()
        rule.onNodeWithText("Read second.txt").assertIsDisplayed()
    }

    @Test
    fun answeredQuestionsBreakUpGroupedToolsWithoutReplacingPendingOrDeclinedRows() {
        val pending = ChatItem("question", role = "tool", tool = ChatTool(
            "AskUserQuestion", inputDetail = """{"questions":[{"question":"Pick a colour?"}]}""", status = "running",
        ))
        val before = ChatItem("read", role = "tool", tool = ChatTool("Read", "palette.txt", status = "completed"))
        val after = ChatItem("edit", role = "tool", tool = ChatTool("Edit", "theme.kt", status = "completed"))
        var state by mutableStateOf(ChatFeedState(ChatFeedStatus.Live, items = listOf(before, pending, after)))
        val scroll = LazyListState()
        rule.setContent { RexTheme { ChatView(state, scroll, false, {}, null, Modifier.fillMaxSize()) } }
        rule.onNodeWithText("Asking a question").assertIsDisplayed()
        rule.onNodeWithText("Questions").assertDoesNotExist()

        rule.runOnIdle {
            val answered = pending.tool!!.copy(status = "completed",
                outputDetail = """User has answered your questions: "Pick a colour?"="Blue" user notes: Use it for text.""")
            state = state.copy(items = listOf(before, pending.copy(tool = answered), after))
        }
        val labels = listOf("palette.txt", "Questions", "Pick a colour?", "Blue", "Use it for text.", "Edited a file")
        val tops = labels.map { rule.onNodeWithText(it, substring = true).assertIsDisplayed().getUnclippedBoundsInRoot().top }
        assertTrue(tops.zipWithNext().all { (a, b) -> a < b })
        rule.onNodeWithText("Asking a question").assertDoesNotExist()

        rule.runOnIdle {
            state = state.copy(items = listOf(pending.copy(tool = pending.tool!!.copy(status = "denied"))))
        }
        rule.onNode(hasText("Asked a question (1 denied)") and hasClickAction()).assertIsDisplayed()
        rule.onNodeWithText("Questions").assertDoesNotExist()
    }

    @Test
    fun oldFeedStaysTextOnlyAndMissingImagesCanBeOpenedAndDismissed() {
        fun item(frame: String) = (ChatSseEvent("item", frame).decode() as ChatEvent.Item).item
        val old = item("""{"id":"old","role":"user","text":"Text only","seq":1}""")
        val modern = item("""{"id":"new","role":"user","text":"Two attachments","seq":2,"imageCount":2,
            "images":[{"id":"one","mediaType":"image/png"},{"id":"two","mediaType":"image/jpeg"}]}""")
        var items by mutableStateOf(listOf(old))
        rule.setContent {
            RexTheme {
                ChatView(ChatFeedState(ChatFeedStatus.Live, items = items), LazyListState(), false, {}, null, Modifier.fillMaxSize())
            }
        }
        rule.onNodeWithText("Text only").assertIsDisplayed()
        rule.onNodeWithContentDescription("Image attachment 1").assertDoesNotExist()
        rule.runOnIdle { items = listOf(old, modern) }
        val first = rule.onNodeWithContentDescription("Image attachment 1")
        val second = rule.onNodeWithContentDescription("Image attachment 2")
        val firstBounds = first.getUnclippedBoundsInRoot()
        val secondBounds = second.getUnclippedBoundsInRoot()
        assertEquals(firstBounds.top, secondBounds.top)
        assertTrue(firstBounds.right < secondBounds.left)
        assertTrue(firstBounds.bottom < rule.onNodeWithText("Two attachments").getUnclippedBoundsInRoot().top)
        first.performClick()
        rule.onNodeWithContentDescription("Full-size image").assertIsDisplayed()
        rule.onNodeWithContentDescription("Close image").performClick()
        rule.onNodeWithContentDescription("Full-size image").assertDoesNotExist()
    }

    @Test
    fun sessionDividersSeparateGroupedToolsAndFailuresAreVisibleBeforeOpeningDetails() {
        fun tool(id: String, name: String, status: String = "completed") =
            ChatItem(id, role = "tool", tool = ChatTool(name, status = status))
        val state = ChatFeedState(ChatFeedStatus.Live, agent = "claude", items = listOf(
            ChatItem("clear", role = "notice", text = "Context cleared", noticeKind = "context_cleared"),
            tool("c1", "Bash"), tool("c2", "PowerShell"), tool("r1", "Read"), tool("r2", "Read"),
            ChatItem("compact", role = "notice", text = "Compacted conversation · saved 319.8k tokens", noticeKind = "context_compacted"),
            tool("e1", "Edit"), tool("e2", "Write", "error"),
            ChatItem("stop", role = "notice", text = "[Request interrupted by user]"),
        ))
        rule.setContent { RexTheme { ChatView(state, LazyListState(), false, {}, null, Modifier.fillMaxSize()) } }
        for (text in listOf("Context cleared", "Read 2 files, ran 2 commands", "Compacted conversation · saved 319.8k tokens",
            "Edited 2 files (1 failed)", "Turn interrupted")) {
            rule.onNodeWithText(text).assertIsDisplayed()
        }
        rule.onNodeWithText("[Request interrupted by user]").assertDoesNotExist()
    }

    @Test
    fun claudeLineCyclesVerbsShowsThinkingAndGivesWayToLoggedTiming() {
        val screen = mutableStateOf(ScreenInfo(claudeSpinnerVerb = "Zzzing…"))
        val scroll = LazyListState()
        var agent by mutableStateOf("claude")
        var working by mutableStateOf(true)
        var awaitingApproval by mutableStateOf(false)
        val items = listOf(ChatItem("u", role = "user", text = "Hello", durationMs = 39000, thinkingDurationMs = 6000))
        rule.setContent { RexTheme {
            ChatView(ChatFeedState(ChatFeedStatus.Live, agent = agent, items = items), scroll, working,
                {}, null, Modifier.fillMaxSize(), screen = screen, awaitingApproval = awaitingApproval)
        } }
        // The app's own verbs, not the terminal's.
        rule.onNodeWithText("Zzzing…").assertDoesNotExist()
        rule.onNodeWithText(shownVerb()).assertIsDisplayed()
        rule.onNodeWithText("Worked 39s · thought for 6s", substring = true).assertDoesNotExist()
        rule.runOnIdle { screen.value = ScreenInfo(claudeSpinnerStatus = "(1m 26s · ↓ 2.1k tokens · thinking)") }
        rule.onNodeWithText("Thinking…").assertIsDisplayed()
        rule.runOnIdle { screen.value = ScreenInfo(claudeSpinnerStatus = "(1m 27s · thought for 1s)") }
        rule.onNodeWithText(shownVerb()).assertIsDisplayed()
        rule.runOnIdle { agent = "codex"; screen.value = ScreenInfo() }
        rule.onNodeWithText(shownVerb()).assertIsDisplayed()
        rule.runOnIdle {
            working = false
            awaitingApproval = true
        }
        rule.onNodeWithText("Working…").assertDoesNotExist()
        rule.onNodeWithText("Worked 39s · thought for 6s", substring = true).assertDoesNotExist()
        rule.runOnIdle { awaitingApproval = false }
        rule.onNodeWithText("Worked 39s · thought for 6s", substring = true).assertIsDisplayed()
    }

    @Test
    fun backgroundTaskStaysVisibleWhenForegroundWorkEndsAndOpensItsSheet() {
        var working by mutableStateOf(true)
        var task by mutableStateOf<String?>("1 running task")
        var openedTerminal = false
        val screen = mutableStateOf(ScreenInfo(claudeSpinnerVerb = "Perusing…"))
        val state = ChatFeedState(ChatFeedStatus.Live, agent = "claude",
            items = listOf(ChatItem("shell", role = "tool", tool = ChatTool("Bash", "sleep 95", "Command running in background",
                "completed", description = "Wait for the build", background = "running")),
                ChatItem("reply", role = "assistant", text = "The shell is in the background.")))
        val scroll = LazyListState()
        rule.setContent { RexTheme {
            ChatView(state, scroll, working, { openedTerminal = true }, null, Modifier.fillMaxSize(),
                screen = screen, backgroundTask = task)
        } }

        val verb = shownVerb()
        rule.onNodeWithText("1 running task").assertIsDisplayed()
        rule.runOnIdle { working = false }
        rule.onNodeWithText(verb).assertDoesNotExist()
        rule.onNodeWithText("1 running task").assertIsDisplayed().performClick()
        rule.onNodeWithText("Running tasks").assertIsDisplayed()
        // The transcript's own row has the same label; the sheet's comes last.
        rule.onAllNodesWithText("Wait for the build").onLast().performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Running").assertIsDisplayed()
        rule.onNodeWithText("sleep 95").assertIsDisplayed()
        rule.onNodeWithText("Command running in background").assertDoesNotExist()
        rule.runOnIdle { task = null }
        rule.onNodeWithText("1 running task").assertDoesNotExist()
        rule.onNodeWithText("No tasks are running.").assertIsDisplayed()
        rule.runOnIdle { assertFalse(openedTerminal) }
    }

    @Test
    fun backgroundTaskWithoutDetailsOffersTheTerminal() {
        var openedTerminal = false
        val state = ChatFeedState(ChatFeedStatus.Live, agent = "antigravity",
            items = listOf(ChatItem("reply", role = "assistant", text = "Started.")))
        rule.setContent { RexTheme {
            ChatView(state, LazyListState(), false, { openedTerminal = true }, null, Modifier.fillMaxSize(),
                backgroundTask = "1 running task")
        } }
        rule.onNodeWithText("1 running task").performClick()
        rule.runOnIdle { assertFalse(openedTerminal) }
        rule.onNodeWithText("Terminal view").performSemanticsAction(SemanticsActions.OnClick)
        rule.runOnIdle { assertTrue(openedTerminal) }
        rule.onNodeWithText("Running tasks").assertDoesNotExist()
    }

    @Test
    fun followsTheLatestUntilTheReaderScrollsBack() {
        fun line(number: Int) = ChatItem("$number", role = "notice", text = "Message $number")
        var state by mutableStateOf(ChatFeedState(ChatFeedStatus.Live, items = (0..79).map(::line)))
        val scroll = LazyListState()
        rule.setContent { RexTheme { ChatView(state, scroll, false, {}, null, Modifier.fillMaxSize()) } }
        val jump = rule.onNodeWithContentDescription("Jump to latest")
        rule.onNodeWithText("Message 79").assertIsDisplayed()
        rule.runOnIdle { state = state.copy(items = state.items + line(80)) }
        rule.onNodeWithText("Message 80").assertIsDisplayed()
        jump.assertDoesNotExist()

        rule.onNodeWithTag("chat-transcript").performScrollToIndex(55)
        rule.onNodeWithText("Message 25").assertIsDisplayed()
        jump.assertIsDisplayed()
        rule.runOnIdle { state = state.copy(items = state.items + line(81)) }
        rule.onNodeWithText("Message 25").assertIsDisplayed()
        rule.onNodeWithText("Message 81").assertDoesNotExist()
        jump.performClick()
        rule.onNodeWithText("Message 81").assertIsDisplayed()
        jump.assertDoesNotExist()
    }

    private fun recordInput(
        fixture: TerminalFixture,
        echo: (String) -> Unit = {},
        enterReply: java.util.concurrent.CompletableFuture<kotlinx.serialization.json.JsonElement>? = null,
        pasteReply: java.util.concurrent.CompletableFuture<kotlinx.serialization.json.JsonElement>? = null,
        onKeyPress: (String?) -> Unit = {},
    ): List<String> {
        val events = CopyOnWriteArrayList<String>()
        fixture.rex.handle = { method, payload ->
            if (method == "block.event") {
                val event = payload.obj("event")
                val details = event?.obj("payload")
                when (event?.str("type")) {
                    "paste" -> details?.str("text")?.let { text ->
                        events.add("paste:$text")
                        echo(text)
                    }
                    "key" -> {
                        events.add("${details?.str("action")}:${details?.str("key")}")
                        if (details?.str("action") == "press") onKeyPress(details.str("key"))
                    }
                }
            }
            if (enterReply != null && method == "block.event" &&
                payload.obj("event")?.obj("payload")?.str("key") == RemoteKey.ENTER.key
            ) enterReply else if (pasteReply != null && method == "block.event" && payload.obj("event")?.str("type") == "paste") {
                pasteReply
            } else fixture.rex.answer(method, payload)
        }
        return events
    }

    @Test
    fun theSameMenuSharesOnePendingAnswerAcrossChatAndTerminal() = withTerminal { fixture ->
        val events = recordInput(fixture)
        fixture.rex.datas.last().output(("\u001b[2J\u001b[H" + listOf(
            "─".repeat(42), " Bash command", "╌".repeat(42), " npm test", "╌".repeat(42), "",
            " Do you want to proceed?", " ❯ 1. Yes", "   2. No", "", " Esc to cancel",
        ).joinToString("\r\n")).toByteArray())
        waitUntil { fixture.terminal.screenInfo.value.prompt != null }
        fun switchTo(view: String) {
            rule.onNodeWithContentDescription("More").performClick()
            rule.mainClock.advanceTimeByFrame()
            rule.onNodeWithText(view).performClick()
            rule.mainClock.advanceTimeByFrame()
        }
        switchTo("Chat view")
        rule.mainClock.advanceTimeBy(550)
        rule.onNodeWithText("Deny").assertIsEnabled().performClick()
        val digit = RemoteKey.digit(2).key
        waitUntil { events.size >= 2 }
        assertEquals(listOf("press:$digit", "release:$digit"), events.toList())

        // Switch back and forth within the retry window while the server leaves the menu on screen.
        rule.mainClock.autoAdvance = false
        try {
            switchTo("Terminal view")
            rule.onNodeWithText("No").assertDoesNotExist()
            switchTo("Chat view")
            rule.mainClock.advanceTimeBy(320)
            rule.onNodeWithText("Deny").assertIsNotEnabled()
            assertEquals(2, events.size)
        } finally {
            rule.mainClock.autoAdvance = true
        }

    }

    @Test
    fun unconfirmedChatSendNeedsReviewEvenAfterTheDesktopInputClears() = withTerminal(agent = "codex") { fixture ->
        fun drawEditor(content: String) {
            val frame = "\u001b[2J\u001b[H\u001b[1m›\u001b[0m $content\r\n\r\n  ? for shortcuts\u001b[1;3H\u001b[?25h"
            fixture.rex.datas.last().output(frame.toByteArray())
        }
        val enterReply = java.util.concurrent.CompletableFuture<kotlinx.serialization.json.JsonElement>()
        val events = recordInput(fixture, echo = ::drawEditor, enterReply = enterReply)
        val placeholder = "\u001b[2mAsk Codex to do anything\u001b[0m"
        drawEditor(placeholder)
        waitUntil { fixture.terminal.session.emulator?.let(ScreenReader::codexChatInput) == "" }
        fun openChat() {
            rule.onNodeWithContentDescription("More").performClick()
            rule.onNodeWithText("Chat view").performClick()
        }
        openChat()
        rule.onNodeWithContentDescription("Chat message").performTextInput("Send only once")
        val send = rule.onNodeWithContentDescription("Send chat message")
        val click = send.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        rule.runOnIdle { click(); click() }
        waitUntil { events.size >= 2 }
        send.assertIsNotEnabled()
        rule.onNodeWithText("Sending…").assertIsDisplayed()

        drawEditor(placeholder)
        waitUntil { fixture.terminal.session.emulator?.let(ScreenReader::codexChatInput) == "" }
        enterReply.completeExceptionally(java.io.IOException("Lost Enter reply"))
        val warning = rule.onNodeWithText("Couldn’t confirm delivery.", substring = true)
        waitUntil { warning.isDisplayed() }
        warning.assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, androidx.compose.ui.semantics.LiveRegionMode.Polite))
        send.assertIsNotEnabled()
        rule.onNodeWithText("Send only once").assertIsDisplayed()

        rule.onNodeWithText("Review in Terminal view").performClick()
        openChat()
        warning.assertIsDisplayed()
        send.assertIsNotEnabled()
        rule.onNodeWithText("I checked — enable sending").performClick()
        warning.assertDoesNotExist()
        send.assertIsEnabled()
        rule.onNodeWithText("Send only once").assertIsDisplayed()
        assertEquals(listOf("paste:Send only once", "press:${RemoteKey.ENTER.key}"), events.toList())
    }

    @Test
    fun idleClaudeOffersComposerAndPickersUntilItsTranscriptArrives() = withTerminal { fixture ->
        val waiting = "Rex has not identified the active Claude transcript. You can send a message to start it."
        fixture.feed.state.value = ChatFeedState(ChatFeedStatus.WaitingForClaude(waiting), agent = "claude")
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Chat view").performClick()
        rule.onNodeWithText(waiting).assertIsDisplayed()
        rule.onNode(hasSetTextAction()).assertIsDisplayed()

        rule.onNodeWithContentDescription("Model and effort").performClick()
        rule.onNodeWithText("Opus").assertIsDisplayed()
        rule.onNodeWithContentDescription("Close").performClick()
        rule.onNodeWithContentDescription("Permission mode:", substring = true).performClick()
        rule.onNodeWithText("Select mode").assertIsDisplayed()
        rule.onNodeWithContentDescription("Close").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("/cle")
        rule.onNodeWithText("/clear").assertIsDisplayed()

        fixture.feed.state.value = ChatFeedState(ChatFeedStatus.Live, agent = "claude", generation = 1,
            items = listOf(ChatItem("u", role = "user", text = "First fixture message")))
        waitUntil { rule.onAllNodesWithText(waiting).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("First fixture message").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).assertIsDisplayed()
        assertEquals(1, fixture.opens)
    }

    @Test
    fun codexChatCanSendFirstMessageOnlyFromAnEmptyDesktopComposer() = withTerminal(agent = "codex") { fixture ->
        val waiting = "Send a message to start the Codex transcript."
        fixture.feed.state.value = ChatFeedState(ChatFeedStatus.WaitingForCodex(waiting), agent = "codex")
        fun drawEditor(content: String) {
            val border = "─".repeat(24)
            val frame = "\u001b[2J\u001b[H$border\r\n\u001b[1m›\u001b[0m $content\r\n$border\r\n  Context 0% used\u001b[2;3H\u001b[?25h"
            fixture.rex.datas.last().output(frame.toByteArray())
        }
        fun showEditor(content: String, draft: String) {
            drawEditor(content)
            waitUntil { fixture.terminal.session.emulator?.let(ScreenReader::codexChatInput) == draft }
        }
        val enterReply = java.util.concurrent.CompletableFuture<kotlinx.serialization.json.JsonElement>()
        val events = recordInput(fixture, echo = ::drawEditor, enterReply = enterReply)
        showEditor("draft on desktop", "draft on desktop")
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Chat view").performClick()
        rule.onNodeWithText(waiting).assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextInput("Explain your next step")
        val send = rule.onNodeWithContentDescription("Send chat message")
        send.performClick()
        rule.onNodeWithText("Clear the draft in Terminal view before sending.").assertIsDisplayed()
        assertEquals(emptyList<String>(), events.toList())

        showEditor("\u001b[2mAsk Codex to do anything\u001b[0m", "")
        send.performClick()
        waitUntil { events.size >= 2 }
        assertEquals(listOf("paste:Explain your next step", "press:${RemoteKey.ENTER.key}"), events.toList())
        rule.onNodeWithText("Explain your next step").assertIsDisplayed()
        enterReply.complete(kotlinx.serialization.json.JsonObject(emptyMap()))
        waitUntil { rule.onAllNodesWithText("Explain your next step").fetchSemanticsNodes().isEmpty() }
        fixture.feed.state.value = ChatFeedState(ChatFeedStatus.Live, agent = "codex", generation = 1,
            items = listOf(ChatItem("u", role = "user", text = "Explain your next step")))
        waitUntil { rule.onAllNodesWithText(waiting).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Explain your next step").assertIsDisplayed()
    }

    private fun modelCapture(agent: String, name: String): String =
        "\u001b[2J\u001b[H" + checkNotNull(javaClass.getResource("/agent-screens/$agent/$name.capture"))
            .readText().trimEnd('\n').replace("\n", "\r\n") + "\u001b[?25h\u001b[?2004h"

    private fun agyBackgroundCapture(name: String = "1-idle-58") = modelCapture("agy/background-width", name)

    @Test
    fun antigravityBackgroundTaskDoesNotKeepChatWorkingBetweenTurns() =
        withTerminal(screen = agyBackgroundCapture(), program = "agy", agent = "antigravity", columns = 58) { fixture ->
            fixture.rex.controls.last().blockEvent("b1", "program_status_changed", buildJsonObject {
                put("record", buildJsonObject { put("app", "agy"); put("state", "working") })
            })
            fun status() = fixture.model.connections.value.single().state.value.blocks["b1"]?.status
            waitUntil { status()?.state == "working" }
            rule.onNodeWithContentDescription("More").performClick()
            rule.onNodeWithText("Chat view").performClick()
            val stop = rule.onNodeWithContentDescription("Stop")
            rule.onNodeWithText("Reply").assertIsDisplayed()
            stop.assertDoesNotExist()
            rule.onNodeWithContentDescription("Send chat message").assertExists()
            rule.onNodeWithText("1 running task").assertIsDisplayed()
            fun canChangeSettings() = rule.runOnIdle {
                val screen = fixture.terminal.screenInfo.value
                val status = status()
                val working = foregroundTurn(true, false, screen, status, agentWorking(true, status?.state, screen.interruptible))
                TerminalAgentControls("antigravity", fixture.terminal, { emptyList() }, { !working }).run {
                    observe(screen)
                    canChange
                }
            }
            assertTrue(canChangeSettings())

            fixture.rex.datas.last().output(agyBackgroundCapture("1-active-58").toByteArray())
            waitUntil { fixture.terminal.screenInfo.value.interruptible }
            rule.onNodeWithText("Queue a message").assertIsDisplayed()
            stop.assertIsEnabled()
            assertFalse(canChangeSettings())
        }

    @Test
    fun antigravityBackgroundTaskAllowsSendingFromChatAt58Columns() =
        withTerminal(screen = agyBackgroundCapture(), program = "agy", agent = "antigravity", columns = 58) { fixture ->
            val events = recordInput(fixture, echo = { text ->
                val draft = agyBackgroundCapture().replace("\r\n>\r\n", "\r\n> $text\r\n")
                    .replace("\u001b[2;3H", "\u001b[2;${text.length + 3}H")
                    // Agy drops the shortcuts hint while the editor holds text.
                    .replace("? for shortcuts", " ".repeat("? for shortcuts".length))
                fixture.rex.datas.last().output(draft.toByteArray())
            })
            rule.onNodeWithContentDescription("More").performClick()
            rule.onNodeWithText("Chat view").performClick()
            rule.onNode(hasSetTextAction()).performTextInput("Still here")
            rule.onNodeWithContentDescription("Send chat message").performClick()
            rule.onNodeWithText("Can’t verify the agent’s input. Use Terminal view to send.").assertDoesNotExist()
            waitUntil { events.size >= 2 }
            assertEquals(listOf("paste:Still here", "press:enter"), events)
        }

    private fun withAgyBackground(test: (TerminalFixture, TerminalAgentControls) -> Unit) =
        withTerminal(screen = agyBackgroundCapture(), program = "agy", agent = "antigravity", columns = 58) { fixture ->
            val host = fixture.terminal.host
            fixture.rex.controls.last().blockEvent("b1", "program_status_changed", buildJsonObject {
                put("record", buildJsonObject { put("app", "agy"); put("state", "working") })
            })
            waitUntil { host.state.value.blocks["b1"]?.status?.state == "working" &&
                fixture.terminal.screenInfo.value.agyBackgroundOnly }
            val controls = TerminalAgentControls("antigravity", fixture.terminal, { emptyList() }, {
                host.state.value.status == ConnStatus.ONLINE && fixture.terminal.streamState.value == StreamState.LIVE &&
                    !fixture.terminal.syncing.value && !fixture.terminal.catchingUp.value
            }, {
                val screen = fixture.terminal.screenInfo.value
                val status = host.state.value.blocks["b1"]?.status
                foregroundTurn(true, false, screen, status, agentWorking(true, status?.state, screen.interruptible))
            })
            test(fixture, controls)
        }

    private fun TerminalFixture.drawAgy(frame: String) = rex.datas.last().output(frame.toByteArray())

    private fun TerminalFixture.startAgyChange(change: suspend () -> Boolean): () -> Boolean? {
        var result: Boolean? = null
        rule.runOnIdle { model.scope.launch(Dispatchers.Main.immediate) { result = change() } }
        return { result }
    }

    private val agyCarbon = AgentOption("Gemini Carbon", "Gemini Carbon")
    private val agyModelStart = listOf("paste:/model", "press:enter")
    private val agyModelMove = agyModelStart + listOf("press:arrow_down", "release:arrow_down")

    private fun agyDefectMenu() = "\u001b[2J\u001b[H" + checkNotNull(javaClass.getResource(
        "/agent-screens/agy/background-width/defect-agy-bg-model.vt")).readText().replace("\n", "\r\n")

    private fun agyMovedMenu() = "\u001b[2J\u001b[H" + checkNotNull(javaClass.getResource(
        "/agent-screens/width/agy-menu-58.vt")).readText().lines().drop(1).dropWhile(String::isBlank)
        .joinToString("\r\n").replace("> Gemini Neon", "  Gemini Neon").replace("  Gemini Carbon", "> Gemini Carbon")
        .replace("auto · Gemini Neon · medium", "auto · Gemini Neon · medium · 1 task(s) · /tasks")
        .replace("                               auto", "          auto") + "\u001b[?25l"

    @Test
    fun antigravityBackgroundTaskAllowsChangingModelAt58Columns() = withAgyBackground { fixture, controls ->
        var enters = 0
        val events = recordInput(fixture, echo = { fixture.drawAgy(agyBackgroundCapture("model-slash")) }, onKeyPress = { key ->
            when (key) {
                RemoteKey.ENTER.key -> fixture.drawAgy(if (enters++ == 0) agyDefectMenu() else agyBackgroundCapture("model-carbon"))
                RemoteKey.DOWN.key -> fixture.drawAgy(agyMovedMenu())
            }
        })
        val result = fixture.startAgyChange { controls.setModel(agyCarbon) }
        waitUntil { result() != null }
        assertEquals(events.toString(), true, result())
        assertEquals(agyModelMove + listOf("press:enter", "release:enter"), events)
        assertEquals(agyCarbon, controls.currentModel)
    }

    @Test
    fun failedAntigravityModelChangeClosesItsMenuAndClearsItsDraft() = withAgyBackground { fixture, controls ->
        val events = recordInput(fixture, echo = { fixture.drawAgy(agyBackgroundCapture("model-slash")) }, onKeyPress = { key ->
            when (key) {
                RemoteKey.ENTER.key -> fixture.drawAgy(agyDefectMenu())
                RemoteKey.ESCAPE.key -> fixture.drawAgy(agyBackgroundCapture("model-slash"))
                RemoteKey.ctrl('u').key -> fixture.drawAgy(agyBackgroundCapture())
            }
        })
        val result = fixture.startAgyChange { controls.setModel(agyCarbon) }
        waitUntil { result() != null }
        assertEquals(false, result())
        val clear = RemoteKey.ctrl('u').key
        assertEquals(agyModelMove + listOf("press:escape", "release:escape", "press:$clear", "release:$clear"), events)
        waitUntil { fixture.terminal.screenInfo.value.agyBackgroundOnly }
        assertEquals("", fixture.terminal.screenInfo.value.agentInput)
    }

    @Test
    fun antigravityTurnStartingDuringModelChangeStopsFurtherKeys() = withAgyBackground { fixture, controls ->
        val events = recordInput(fixture, echo = { fixture.drawAgy(agyBackgroundCapture("model-slash")) }, onKeyPress = { key ->
            when (key) {
                RemoteKey.ENTER.key -> fixture.drawAgy(agyDefectMenu())
                RemoteKey.DOWN.key -> fixture.drawAgy(agyBackgroundCapture("1-active-58").replace("\r\n>\r\n", "\r\n> /model\r\n")
                    .replace("\u001b[2;3H", "\u001b[2;9H"))
            }
        })
        val result = fixture.startAgyChange { controls.setModel(agyCarbon) }
        waitUntil { result() != null }
        assertEquals(false, result())
        assertEquals(agyModelMove, events)
    }

    @Test
    fun antigravityModelChangeCannotStartDuringARealTurn() = withAgyBackground { fixture, controls ->
        val events = recordInput(fixture)
        fixture.drawAgy(agyBackgroundCapture("1-active-58"))
        waitUntil { fixture.terminal.screenInfo.value.interruptible }
        val result = fixture.startAgyChange { controls.setModel(agyCarbon) }
        waitUntil { result() != null }
        assertEquals(false, result())
        assertTrue(events.isEmpty())
    }

    @Test
    fun disconnectDuringAntigravityModelChangeStopsFurtherKeys() = withAgyBackground { fixture, controls ->
        val events = recordInput(fixture, echo = { fixture.drawAgy(agyBackgroundCapture("model-slash")) }, onKeyPress = { key ->
            if (key == RemoteKey.ENTER.key) fixture.drawAgy(agyDefectMenu())
        })
        val result = fixture.startAgyChange { controls.setModel(agyCarbon) }
        waitUntil { events == agyModelMove }
        fixture.rex.refuses = { !it.encodedPath.endsWith("/api/control") }
        fixture.rex.datas.last().drop()
        waitUntil { result() != null }
        assertEquals(false, result())
        assertEquals(agyModelMove, events)
    }

    @Test
    fun antigravityBackgroundTaskAllowsChangingEffortAt58Columns() = withAgyBackground { fixture, controls ->
        val pasteReply = java.util.concurrent.CompletableFuture<kotlinx.serialization.json.JsonElement>()
        val events = recordInput(fixture, pasteReply = pasteReply, echo = { text ->
            fixture.drawAgy(agyBackgroundCapture().replace("\r\n>\r\n", "\r\n> $text\r\n")
                .replace("\u001b[2;3H", "\u001b[2;${text.length + 3}H").replace("? for shortcuts", "               "))
        }, onKeyPress = { key ->
            if (key == RemoteKey.ENTER.key) fixture.drawAgy(agyBackgroundCapture().replace("· medium", "· high"))
        })
        val result = fixture.startAgyChange { controls.setEffort(AgentOption("high", "High")) }
        waitUntil { fixture.terminal.screenInfo.value.interruptible }
        pasteReply.complete(buildJsonObject {})
        waitUntil { result() != null }
        assertEquals(events.toString(), true, result())
        assertEquals(listOf("paste:/effort high", "press:enter"), events)
        assertEquals("high", controls.currentEffort?.id)
    }

    @Test
    fun antigravityBackgroundTaskAllowsChangingModeAt58Columns() = withAgyBackground { fixture, controls ->
        val shiftTab = RemoteKey.SHIFT_TAB.key
        val events = recordInput(fixture, onKeyPress = { key ->
            if (key == shiftTab) fixture.drawAgy(agyBackgroundCapture().replace("? for shortcuts", "               "))
        })
        val result = fixture.startAgyChange { controls.setMode(AgentOption("plan", "Plan")) }
        waitUntil { fixture.terminal.screenInfo.value.interruptible }
        fixture.drawAgy(agyBackgroundCapture().replace("auto · Gemini Neon", "plan · Gemini Neon"))
        waitUntil { result() != null }
        assertEquals(events.toString(), true, result())
        assertEquals(listOf("press:$shiftTab", "release:$shiftTab"), events)
    }

    @Test
    fun codexUltraPromptAllowsSendingFromChat() =
        withTerminal(screen = modelCapture("codex", "ultra-empty"), agent = "codex", columns = 58) { fixture ->
            val events = recordInput(fixture, echo = {
                fixture.rex.datas.last().output(modelCapture("codex", "ultra-draft").toByteArray())
            })
            rule.onNodeWithContentDescription("More").performClick()
            rule.onNodeWithText("Chat view").performClick()
            rule.onNode(hasSetTextAction()).performTextInput("hello from phone")
            rule.onNodeWithContentDescription("Send chat message").performClick()
            waitUntil { events.size >= 2 }
            assertEquals(listOf("paste:hello from phone", "press:enter"), events)
        }

    @Test
    fun codexExtraHighAsksForXhighFromUltra() =
        withTerminal(screen = modelCapture("codex", "ultra-empty"), agent = "codex", columns = 58) { fixture ->
            // Until the screen is read, the controls don't know the model and refuse.
            waitUntil { fixture.terminal.screenInfo.value.agentInput == "" }
            val command = "/model gpt-6.2-sol --reasoning=xhigh"
            val events = recordInput(fixture, echo = { text ->
                val draft = modelCapture("codex", "ultra-draft").replace("hello from phone", text)
                    .replace(";19H", ";${text.length + 3}H")
                fixture.rex.datas.last().output(draft.toByteArray())
            }, onKeyPress = {
                fixture.rex.datas.last().output(modelCapture("codex", "xhigh-empty").toByteArray())
            })
            var result: Boolean? = null
            rule.runOnIdle {
                val controls = TerminalAgentControls("codex", fixture.terminal, { emptyList() }, { true })
                controls.observe(fixture.terminal.screenInfo.value)
                val extraHigh = controls.efforts.single { it.label == "Extra high" }
                fixture.model.scope.launch(Dispatchers.Main.immediate) { result = controls.setEffort(extraHigh) }
            }
            waitUntil { result != null }
            assertEquals(events.toString(), true, result)
            assertEquals("paste:$command", events.first())
        }

    @Test
    fun claudeModelSheetConfirmsItsOwnCapturedSwitchAndWaitsForTheResult() = withTerminal { fixture ->
        val data = fixture.rex.datas.last()
        fun show(frame: String) = data.output(frame.toByteArray())
        fun editor(draft: String) {
            val border = "─".repeat(24)
            show("\u001b[2J\u001b[H  ⎿ Set model to Sonnet 5.6\r\n$border\r\n❯ $draft\r\n$border")
        }
        val yes = RemoteKey.digit(1).key
        val events = recordInput(fixture, echo = ::editor, onKeyPress = { key ->
            if (key == RemoteKey.ENTER.key) show(modelCapture("claude", "switch-model"))
        })
        editor("")
        waitUntil { fixture.terminal.screenInfo.value.claudeInput == "" }
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Chat view").performClick()
        rule.onNodeWithContentDescription("Model and effort").performClick()
        rule.onNodeWithText("Haiku").assertIsDisplayed().assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        waitUntil { events.size >= 4 }
        assertEquals(listOf("paste:/model haiku", "press:enter", "press:$yes", "release:$yes"), events)
        rule.onAllNodesWithText("Haiku 5.5").assertCountEquals(0)
        show(modelCapture("claude", "switch-model-confirmed"))
        waitUntil { fixture.terminal.screenInfo.value.claudeModel == "Haiku 5.5" }
        rule.onNodeWithContentDescription("Model and effort").performClick()
        waitUntil { rule.onAllNodesWithText("Haiku 5.5").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun antigravityModelSelectionUsesTheHighlightedModelAndPreservesEffort() =
        withTerminal(screen = modelCapture("agy", "restored"), program = "agy", agent = "antigravity") { fixture ->
            fun draw(name: String) = fixture.rex.datas.last().output(modelCapture("agy", name).toByteArray())
            var enters = 0
            val events = recordInput(fixture, echo = { command ->
                draw(if (command == "/model") "bare-model" else "carbon-popup")
            }, onKeyPress = { key ->
                when (key) {
                    RemoteKey.ENTER.key -> draw(if (enters++ == 0) "model-menu" else "persistent-carbon")
                    RemoteKey.DOWN.key -> draw("menu-carbon")
                }
            })
            var result: Boolean? = null
            rule.runOnIdle {
                val controls = TerminalAgentControls("antigravity", fixture.terminal, { emptyList() }, { true })
                fixture.model.scope.launch(Dispatchers.Main.immediate) { result = controls.setModel(AgentOption("Gemini Carbon", "Gemini Carbon")) }
            }
            waitUntil { events.isNotEmpty() || result != null }
            assertEquals("paste:/model", events.firstOrNull())
            waitUntil { result != null }
            assertEquals(true, result)
            assertEquals(listOf("paste:/model", "press:enter", "press:arrow_down", "release:arrow_down", "press:enter", "release:enter"), events)
        }

    @Test
    fun ompModelSelectionDismissesCompletionBeforeEnteringTheOriginalCommand() =
        withTerminal(screen = modelCapture("omp", "model_sol"), agent = "omp") { fixture ->
            fun draw(name: String) = fixture.rex.datas.last().output(modelCapture("omp", name).toByteArray())
            val events = recordInput(fixture, echo = { draw("model_popup") }, onKeyPress = { key ->
                when (key) {
                    RemoteKey.ESCAPE.key -> draw("model_after_escape")
                    RemoteKey.ENTER.key -> draw("model_astra")
                }
            })
            var result: Boolean? = null
            rule.runOnIdle {
                val controls = TerminalAgentControls("omp", fixture.terminal, { emptyList() }, { true })
                fixture.model.scope.launch(Dispatchers.Main.immediate) {
                    result = controls.setModel(AgentOption("openai-codex/gpt-6.3-astra", "GPT-6.3 Astra"))
                }
            }
            rule.waitUntil(12_000) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
                result != null
            }
            assertEquals(events.toString(), true, result)
            assertEquals(listOf("paste:/model openai-codex/gpt-6.3-astra", "press:escape", "release:escape",
                "press:enter", "release:enter"), events)
        }

    @Test
    fun codexModelSelectionStillSubmitsTheFullCommandAndChecksTheFooter() =
        withTerminal(screen = modelCapture("codex", "model_footer"), agent = "codex") { fixture ->
            waitUntil { fixture.terminal.screenInfo.value.agentInput == "" }
            val idle = modelCapture("codex", "model_footer")
            fun draw(frame: String) = fixture.rex.datas.last().output(frame.toByteArray())
            val events = recordInput(fixture, echo = { text ->
                draw(idle.replace("\u001b[2mAsk Codex to do anything", text)
                    .replace("\u001b[18;3H", "\u001b[18;${text.length + 3}H"))
            }, onKeyPress = { key ->
                if (key == RemoteKey.ENTER.key) draw(idle.replace("GPT-6.2-Sol", "GPT-6.3-Astra"))
            })
            var result: Boolean? = null
            rule.runOnIdle {
                val controls = TerminalAgentControls("codex", fixture.terminal, { emptyList() }, { true })
                controls.observe(fixture.terminal.screenInfo.value)
                fixture.model.scope.launch(Dispatchers.Main.immediate) {
                    result = controls.setModel(AgentOption("gpt-6.3-astra", "GPT-6.3 Astra"))
                }
            }
            waitUntil { result != null }
            assertEquals(events.toString(), true, result)
            assertEquals(listOf("paste:/model gpt-6.3-astra --reasoning=medium", "press:enter"), events)
        }

    private fun openModelSheet(fixture: TerminalFixture) {
        waitUntil { fixture.terminal.screenInfo.value.agentInput == "" }
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Chat view").performClick()
        rule.onNodeWithContentDescription("Model and effort").performClick()
    }

    @Test
    fun antigravityCurrentModelUsesTheTerminalNameForTheTranscriptId() =
        withTerminal(screen = modelCapture("agy", "restored"), program = "agy", agent = "antigravity") { fixture ->
            fixture.feed.state.value = ChatFeedState(ChatFeedStatus.Live, agent = "antigravity", generation = 1,
                items = listOf(ChatItem("a", role = "assistant", text = "ok", model = "gemini-5-neon-medium"),
                    ChatItem("b", role = "assistant", text = "ok", model = "gemini-4-neon-medium")))
            openModelSheet(fixture)
            rule.onNodeWithText("Gemini 4 Neon").assertDoesNotExist()
            rule.onNode(hasText("Gemini Neon") and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
                .assertIsDisplayed()
            rule.onNodeWithText("Gemini 5 Neon").assertIsDisplayed()
        }

    @Test
    fun antigravityChatSendsFirstMessageAfterClearAndShowsTheNewTranscript() = withTerminal(program = "agy", agent = "antigravity") { fixture ->
        val waiting = "Send a message to start the Antigravity conversation."
        fixture.feed.state.value = ChatFeedState(ChatFeedStatus.WaitingForAntigravity(waiting), agent = "antigravity")
        fun drawEditor(content: String) {
            val border = "─".repeat(24)
            fixture.rex.datas.last().output("\u001b[2J\u001b[H$border\r\n> $content\r\n$border\r\n  Gemini Neon · medium\u001b[2;3H\u001b[?25h".toByteArray())
        }
        val events = recordInput(fixture, echo = ::drawEditor)
        drawEditor("")
        waitUntil { fixture.terminal.screenInfo.value.agentInput == "" }
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Chat view").performClick()
        rule.onNodeWithText(waiting).assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextInput("Start the new conversation")
        rule.onNodeWithContentDescription("Send chat message").performClick()
        waitUntil { events.size >= 2 }
        assertEquals(listOf("paste:Start the new conversation", "press:${RemoteKey.ENTER.key}"), events.toList())
        fixture.feed.state.value = ChatFeedState(ChatFeedStatus.Live, agent = "antigravity", generation = 2,
            items = listOf(ChatItem("u", role = "user", text = "Start the new conversation")))
        waitUntil { rule.onAllNodesWithText(waiting).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Start the new conversation").assertIsDisplayed()
    }

    @Test
    fun approvalAndDesktopDraftBlockSendingUntilTheWorkingComposerIsSafe() = withTerminal { fixture ->
        fun drawEditor(draft: String) {
            fixture.rex.datas.last().output("\u001b[2J\u001b[H✶ Musing… (3s · thinking with high effort)\r\n${"─".repeat(40)}\r\n❯ $draft\r\n${"─".repeat(40)}".toByteArray())
        }
        val events = recordInput(fixture, echo = ::drawEditor)
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Chat view").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("Explain your next step")
        val send = rule.onNodeWithContentDescription("Send chat message")
        val pill = rule.onNodeWithTag("chat-composer-pill")
        val pane = checkNotNull(fixture.model.paneChats.find(fixture.terminal.host.id, "b1"))
        val attachment = ChatAttachment(Uri.parse("content://test/notes"), "notes.txt", 32, false)
        rule.runOnIdle {
            pane.attachments.add(attachment)
            pane.queueChatMessage(fixture.feed.state.value, "Earlier queued message", false)
        }
        val bottom = pill.getUnclippedBoundsInRoot().bottom
        val staleSend = checkNotNull(send.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        fixture.rex.datas.last().output("\u001b[2J\u001b[HAllow this action? [y/N]".toByteArray())
        waitUntil { fixture.terminal.screenInfo.value.prompt != null }
        rule.onNodeWithText("Allow this action?").assertIsDisplayed()
        rule.onNodeWithText("Review in Terminal").assertIsDisplayed()
        val card = rule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Allow this action?"))
        assertEquals(bottom, card.getUnclippedBoundsInRoot().bottom)
        pill.assertDoesNotExist()
        send.assertDoesNotExist()
        rule.onNodeWithText("Earlier queued message").assertIsDisplayed()
        rule.runOnIdle { staleSend() }
        assertEquals(emptyList<String>(), events.toList())

        fun showEditor(draft: String) {
            drawEditor(draft)
            waitUntil { fixture.terminal.screenInfo.value.let { it.prompt == null && it.interruptible && it.claudeInput == draft } }
        }
        showEditor("draft on desktop")
        rule.onNodeWithText("Explain your next step").assertIsDisplayed()
        rule.onNodeWithText("notes.txt").assertIsDisplayed()
        rule.onNodeWithText("Earlier queued message").assertIsDisplayed()
        assertEquals(bottom, pill.getUnclippedBoundsInRoot().bottom)
        rule.runOnIdle { pane.attachments.remove(attachment) }
        rule.onNodeWithContentDescription("Stop").assertDoesNotExist()
        send.performClick()
        rule.onNodeWithText("Clear the draft in Terminal view before sending.").assertIsDisplayed()
        showEditor("")
        assertEquals(emptyList<String>(), events.toList())
        send.performClick()
        waitUntil { events.size >= 2 }
        assertEquals(listOf("paste:Explain your next step", "press:${RemoteKey.ENTER.key}"), events.toList())
        val queued = hasText("Explain your next step") and
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Queued")
        rule.onNode(queued).assertIsDisplayed()
        rule.runOnIdle {
            val previous = fixture.feed.state.value
            fixture.feed.state.value = previous.copy(items = previous.items +
                ChatItem("accepted", role = "user", text = "Explain your next step"))
        }
        rule.onNode(queued).assertDoesNotExist()
        rule.onNodeWithText("Explain your next step").assertIsDisplayed()
    }

    @Test
    fun workingComposerStopsOnlyInTheLiveChatWithoutAPrompt() = withTerminal { fixture ->
        val events = recordInput(fixture)
        val remote = fixture.terminal
        val data = fixture.rex.datas.last()
        fun show(frame: String) = data.output("\u001b[2J\u001b[H$frame".toByteArray())
        fun open(view: String) {
            rule.onNodeWithContentDescription("More").performClick()
            rule.onNodeWithText(view).performClick()
        }
        val spinner = "✶ Musing… (3s · thinking with high effort)\r\n\r\n❯ "
        val stop = rule.onNodeWithContentDescription("Stop")
        open("Chat view")
        rule.onNodeWithText("Reply").assertIsDisplayed()
        stop.assertDoesNotExist()
        show(spinner)
        waitUntil { remote.screenInfo.value.interruptible }
        rule.onNodeWithText("Queue a message").assertIsDisplayed()
        rule.onNodeWithContentDescription("Send chat message").assertDoesNotExist()
        val staleTap = checkNotNull(stop.fetchSemanticsNode().config[SemanticsActions.OnClick].action)

        show("Allow this action? [y/N]")
        waitUntil { remote.screenInfo.value.prompt != null }
        rule.onNodeWithText("Allow this action?").assertIsDisplayed()
        stop.assertDoesNotExist()
        rule.runOnIdle { staleTap() }

        show(spinner)
        waitUntil { remote.screenInfo.value.let { it.prompt == null && it.interruptible } }
        open("Terminal view")
        rule.onNodeWithText("Queue a message").assertDoesNotExist()
        rule.runOnIdle { staleTap() }

        open("Chat view")
        stop.performClick()
        waitUntil { events.size >= 2 }
        val escape = RemoteKey.ESCAPE.key
        assertEquals(listOf("press:$escape", "release:$escape"), events.toList())

        fixture.rex.refuses = { !it.encodedPath.endsWith("/api/control") }
        data.drop()
        waitUntil { remote.streamState.value != StreamState.LIVE }
        rule.onNodeWithText("Reply").assertIsDisplayed()
        stop.assertDoesNotExist()
        rule.runOnIdle { staleTap() }
        assertEquals(listOf("press:$escape", "release:$escape"), events.toList())
    }

    @Test
    fun codexStopSendsOneEscapeOnlyWhileTheCapturedTurnIsRunning() =
        withTerminal(agent = "codex", columns = 120) { fixture ->
            val events = recordInput(fixture)
            val terminal = fixture.terminal
            fun show(name: String) = fixture.rex.datas.last().output(modelCapture("codex", name).toByteArray())
            rule.onNodeWithContentDescription("More").performClick()
            rule.onNodeWithText("Chat view").performClick()
            show("wide")
            waitUntil { terminal.screenInfo.value.interruptible }
            val stop = rule.onNodeWithContentDescription("Stop")
            val tap = checkNotNull(stop.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
            show("wide-after")
            waitUntil { !terminal.screenInfo.value.interruptible }
            rule.runOnIdle { tap() }
            assertTrue(events.isEmpty())

            show("wide")
            waitUntil { terminal.screenInfo.value.interruptible }
            stop.performClick()
            rule.runOnIdle { tap() }
            waitUntil { events.size >= 2 }
            assertEquals(listOf("press:escape", "release:escape"), events)
        }

    @Test
    fun oneEscapePerStopTapUntilTheTurnEnds() = withTerminal { fixture ->
        val events = recordInput(fixture)
        val remote = fixture.terminal
        val data = fixture.rex.datas.last()
        fun show(frame: String) = data.output("\u001b[2J\u001b[H$frame".toByteArray())
        fun open(view: String) {
            rule.onNodeWithContentDescription("More").performClick()
            rule.onNodeWithText(view).performClick()
        }
        val spinner = "✶ Musing… (3s · thinking with high effort)\r\n\r\n❯ "
        val escape = listOf("press:${RemoteKey.ESCAPE.key}", "release:${RemoteKey.ESCAPE.key}")
        open("Chat view")
        show(spinner)
        waitUntil { remote.screenInfo.value.interruptible }
        val stop = rule.onNodeWithContentDescription("Stop")
        val staleTap = checkNotNull(stop.fetchSemanticsNode().config[SemanticsActions.OnClick].action)

        stop.performClick()
        waitUntil { events.size >= 2 }
        assertEquals(escape, events.toList())
        // Dimmed and disabled while the interrupt settles: a tap already in flight sends nothing.
        stop.assertIsNotEnabled()
        rule.runOnIdle { staleTap() }
        assertEquals(escape, events.toList())

        // Switching views and back doesn't reset the guard.
        open("Terminal view")
        rule.runOnIdle { staleTap() }
        open("Chat view")
        stop.assertIsNotEnabled()
        rule.runOnIdle { staleTap() }
        assertEquals(escape, events.toList())

        // The turn ends: the guard clears at once, and Stop gives way to Send.
        show("❯ ")
        waitUntil { !remote.screenInfo.value.interruptible }
        rule.onNodeWithContentDescription("Stop").assertDoesNotExist()
        rule.onNodeWithText("Reply").assertIsDisplayed()

        // A later turn gets its own single Escape.
        show(spinner)
        waitUntil { remote.screenInfo.value.interruptible }
        rule.onNodeWithContentDescription("Stop").assertIsEnabled().performClick()
        waitUntil { events.size >= 4 }
        assertEquals(escape + escape, events.toList())
    }

    @Test
    fun stopGuardLapsesAfterThreeSecondsWithoutTheTurnEnding() = withTerminal { fixture ->
        val events = recordInput(fixture)
        val remote = fixture.terminal
        val data = fixture.rex.datas.last()
        val spinner = "✶ Musing… (3s · thinking with high effort)\r\n\r\n❯ "
        val escape = listOf("press:${RemoteKey.ESCAPE.key}", "release:${RemoteKey.ESCAPE.key}")
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Chat view").performClick()
        data.output("\u001b[2J\u001b[H$spinner".toByteArray())
        waitUntil { remote.screenInfo.value.interruptible }
        rule.onNodeWithContentDescription("Stop").performClick()
        rule.waitForIdle()

        // The turn is still running: the guard holds the button dimmed until its time is up.
        rule.onNodeWithContentDescription("Stop").assertIsNotEnabled()
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(STOP_GUARD_MS + 100)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Stop").assertIsEnabled().performClick()
        waitUntil { events.size >= 4 }
        assertEquals(escape + escape, events.toList())
    }

    @Test
    fun oldStopGuardExpiryDoesNotEnableStopForANewerEscape() {
        val pane = PaneChatState()
        val firstSentAt = 1L
        val latestSentAt = firstSentAt + 100L

        pane.markStopSent(firstSentAt)
        pane.clearStopGuardIfCurrent(firstSentAt)
        pane.markStopSent(latestSentAt)
        pane.clearStopGuardIfCurrent(firstSentAt)
        assertTrue(pane.stopGuardActive)

        pane.clearStopGuardIfCurrent(latestSentAt)
        assertFalse(pane.stopGuardActive)
    }

    @Test
    fun atxHeadingsBreakParagraphsWithoutEatingCodeOrHashtags() {
        val headings = (1..6).joinToString("\n") { "${"#".repeat(it)} Level $it ###" }
        val blocks = markdownBlocks(
            "Opening\n$headings\n#tag ####### Literal\n`## Inline` is literal\n\n" +
                "```sh\n## Fenced\n```\n   ### Keep #inside and `#code` ##",
        )
        assertEquals(
            listOf(MarkdownBlock.Paragraph("Opening")) +
                (1..6).map { MarkdownBlock.Heading("Level $it", it) } +
                listOf(
                    MarkdownBlock.Paragraph("#tag ####### Literal `## Inline` is literal"),
                    MarkdownBlock.Code("sh", "## Fenced"),
                    MarkdownBlock.Heading("Keep #inside and `#code`", 3),
                ),
            blocks,
        )
    }
}

private class TestAgentControls : AgentControls {
    override val agentName = "Claude"
    override val modes = emptyList<AgentOption>()
    override val currentMode = null
    override val models = listOf(AgentOption("opus", "Opus"))
    override val currentModel = null
    override val efforts = emptyList<AgentOption>()
    override val currentEffort = null
    override val modelPersistsGlobally = false
    override val canChange = true
    override suspend fun setMode(option: AgentOption) = false
    override suspend fun setModel(option: AgentOption) = false
    override suspend fun setEffort(option: AgentOption) = false
}
