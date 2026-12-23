package com.jeffarese.rexmobile.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.jeffarese.rexmobile.chat.ChatFeedState
import com.jeffarese.rexmobile.chat.ChatFeedStatus
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.chat.ChatFeeds
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.Settings
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.ScreenInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 31)
class GlassChatTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    // Opt in to captures of individual frames in addition to the live transition test.
    private val captureFrames = InstrumentationRegistry.getArguments().getString("captureGlassFrames") == "true"
    private val shown = mutableStateOf(false)
    private val pausedFrame = mutableStateOf<ChatModeMotion?>(null)
    private val original = Rex.palette
    private lateinit var activity: ComponentActivity
    private lateinit var terminal: FakeTerminal
    private lateinit var motion: ChatModeMotion

    @Test
    fun liveAndroidViewStaysInPlaceAndReceivesNoChatTaps() {
        val context = test.targetContext
        activity = test.startActivitySync(Intent(context, ComponentActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
        try {
            test.runOnMainSync { mount() }
            await { terminal.width > 0 }
            val width = onMain { terminal.width }
            val height = onMain { terminal.height }
            val position = onMain { IntArray(2).also(terminal::getLocationOnScreen) }
            val x = position[0] + width / 2
            val y = position[1] + height / 14
            val xEdge = position[0] + width / 2 - 1
            val taps = onMain { terminal.taps }
            val atRest = captureWhen { it.getPixel(xEdge, y) == Palette.Default.text.toArgb() }
            save(atRest, "terminal-rest")
            assertEquals(0f, onMain { motion.progress.value })
            tap(x, y)
            assertEquals(taps + 1, onMain { terminal.taps })

            onMain { shown.value = true }
            await { motion.progress.value == 1f }
            presentFrame()
            val chat = capture("chat-dark")
            assertNotEquals(atRest.getPixel(xEdge, y), chat.getPixel(xEdge, y))
            assertTrue("The AndroidView must still supply pixels to the glass",
                chat.getPixel(xEdge, y) != Palette.Default.bg.toArgb())

            tap(x, y)
            assertEquals(taps + 1, onMain { terminal.taps })
            onMain { terminal.updated = true }
            await { terminal.renderedUpdate }
            val update = captureWhen { it.getPixel(xEdge, y) != chat.getPixel(xEdge, y) }
            assertNotEquals("New terminal output must reach the screen under the glass",
                chat.getPixel(xEdge, y), update.getPixel(xEdge, y))
            update.recycle()
            onMain { terminal.updated = false }
            await { !terminal.renderedUpdate }
            assertEquals(width to height, onMain { terminal.width to terminal.height })
            assertTrue(position.contentEquals(onMain { IntArray(2).also(terminal::getLocationOnScreen) }))

            onMain { shown.value = false }
            await { !motion.mounted }
            val restored = captureWhen { it.getPixel(xEdge, y) == atRest.getPixel(xEdge, y) }
            assertEquals("The sharp edge must be restored at rest",
                atRest.getPixel(xEdge, y), restored.getPixel(xEdge, y))
            assertEquals(width to height, onMain { terminal.width to terminal.height })
            chat.recycle()
            atRest.recycle()
            restored.recycle()

            onMain {
                Rex.wear(lightPalette)
                activity.enableEdgeToEdge(SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
                shown.value = true
            }
            await { motion.progress.value == 1f }
            presentFrame()
            capture("chat-light").recycle()
            if (captureFrames) {
                onMain {
                    Rex.wear(Palette.Default)
                    activity.enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
                }
                captureFrame("mid-enter", opening = true, elapsed = 235)
                captureFrame("mid-exit", opening = false, elapsed = 120)
            }
        } finally {
            onMain {
                Rex.wear(original)
                activity.finish()
            }
        }
    }

    @Test
    fun captureChatFeedScenarios() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("captureChatFeed") == "true")
        val context = test.targetContext
        val settings = Settings(context, context.getSharedPreferences("capture-chat", Context.MODE_PRIVATE))
        settings.blurredChatBackground.value = false
        val scope = CoroutineScope(Dispatchers.IO)
        val feeds = ChatFeeds(scope, OkHttpClient())
        val host = HostConfig(label = "Fixture", url = "http://127.0.0.1:47390", chatFeedUrl = "http://127.0.0.1:47390")
        val scenario = mutableStateOf("idle")
        val settingsPage = mutableStateOf<AgentPage?>(null)
        val sources = listOf("idle", "thinking", "running", "mixed", "notice", "code", "approval", "queued", "working", "questions")
            .associateWith { feeds.open(host, it) }
        activity = test.startActivitySync(Intent(context, ComponentActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
        try {
            onMain {
                shown.value = true
                Rex.wear(Palette.Default)
                activity.enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
                activity.setContent {
                    RexTheme {
                        val name = scenario.value
                        val source = sources.getValue(name)
                        val feed by source.state.collectOnMain()
                        val blurred by settings.blurredChatBackground.flow.collectOnMain()
                        val bounds = remember { ChatModeBounds() }
                        val mode = rememberChatModeMotion(shown.value, true, bounds)
                        val pane = remember { PaneChatState().apply { shown = true } }
                        val screen = remember(name) { mutableStateOf(ScreenInfo(
                            claudeSpinnerStatus = if (name == "thinking") "(7s · thinking)" else null,
                        )) }
                        val working = name in listOf("thinking", "running", "mixed", "approval", "queued", "working", "questions")
                        val options = remember { CaptureAgentControls() }
                        val queued = if (name == "queued") listOf(QueuedChatMessage(1, feed.generation,
                            feed.items.mapTo(mutableSetOf()) { it.id }, "테스트 결과도 같이 알려 줘.", false)) else emptyList()
                        val bg = Rex.bg
                        val ink = Rex.text
                        SideEffect { motion = mode }
                        ChatCurtainLayout(shown.value, Modifier.fillMaxSize().background(bg).statusBarsPadding(),
                            mode = mode, blurredChat = blurred, terminal = {
                                AndroidView(
                                    factory = { FakeTerminal(it).also { view -> terminal = view } },
                                    modifier = Modifier.fillMaxSize().padding(top = terminalBarHeight()).terminalCurtain(shown.value, bounds),
                                    update = { it.bg = bg.toArgb(); it.ink = ink.toArgb(); it.invalidate() },
                                )
                            },
                            input = { Box(Modifier.height(112.dp)) },
                            curtain = {
                                ChatModeLayer(shown.value, bounds, mode = mode, blurredChat = blurred, composer = {
                                    ChatComposer(pane, enabled = true, working = working, stopEnabled = working,
                                        onStop = {}, controls = options, connectorCommand = "/mcp", glass = blurred)
                                }) {
                                    ChatCardLayout(Modifier.fillMaxSize(), transcript = { cardBelow ->
                                        ChatView(feed, rememberLazyListState(), working, {}, null, Modifier.fillMaxSize(),
                                            screen = screen, glass = blurred, composerUnderlay = !cardBelow,
                                            controls = options, pendingMessages = queued,
                                            images = feeds.imagesFor(host, name), awaitingApproval = name == "approval",
                                            backgroundTask = "1 running task".takeIf { name == "thinking" })
                                    }, card = {
                                        if (name == "approval") {
                                            val approval = ChatApproval("Bash wants to run:", "./gradlew test", listOf(
                                                ChatApproval.Action("Allow once", PromptOption(1, "Yes"), primary = true),
                                                ChatApproval.Action("Allow for this session", PromptOption(2, "Always allow")),
                                                ChatApproval.Action("Deny", PromptOption(3, "No")),
                                            ))
                                            ChatApprovalCard(approval, approval, {}, onReviewInTerminal = {}, onCollapse = {})
                                        }
                                    })
                                }
                            },
                            topBar = {
                                TerminalTopBar("Session recovery", "Local fixture", "claude", {}, {}, null, {},
                                    chat = shown.value, chatProgress = mode.progress.asState(),
                                    gauge = AgentGauge(68, 28, "28", false, false, "Usage"),
                                    chatToggle = chatViewCommand(shown.value, null) { shown.value = !shown.value })
                            },
                        )
                        settingsPage.value?.let { page ->
                            AgentPickerSheet(options, page, true, { settingsPage.value = it }, { settingsPage.value = null })
                        }
                    }
                }
            }
            for ((name, source) in sources) {
                await { source.state.value.synced && motion.progress.value == 1f }
                onMain { scenario.value = name }
                SystemClock.sleep(420)
                presentFrame()
                capture(name).recycle()
                if (name == "mixed") {
                    val before = capture()
                    tapFixture(before, 0.20f, 0.303f)
                    SystemClock.sleep(600)
                    val sheet = capture()
                    val sampleX = sheet.width / 2
                    val sampleY = (sheet.height * 0.9f).toInt()
                    if (before.getPixel(sampleX, sampleY) != sheet.getPixel(sampleX, sampleY)) {
                        save(sheet, "sheet")
                        closeFixturePopup()
                        SystemClock.sleep(450)
                    }
                    before.recycle()
                    sheet.recycle()
                }
            }
            onMain { scenario.value = "working" }
            for ((page, name) in mapOf(
                AgentPage.MODE to "mode-sheet", AgentPage.MODEL to "model-sheet-main",
                AgentPage.EFFORT to "effort-sheet", AgentPage.MORE to "more-models",
            )) {
                onMain { settingsPage.value = page }
                SystemClock.sleep(550)
                capture(name).recycle()
            }
            onMain { settingsPage.value = null }
            SystemClock.sleep(350)
            val composer = capture()
            tapFixture(composer, 0.09f, 0.924f)
            SystemClock.sleep(450)
            val menu = capture()
            val menuX = (menu.width * 0.16f).toInt()
            val menuY = (menu.height * 0.77f).toInt()
            if (menu.getPixel(menuX, menuY) != composer.getPixel(menuX, menuY)) {
                save(menu, "plus-menu")
                closeFixturePopup()
                SystemClock.sleep(450)
            }
            menu.recycle()
            tapFixture(composer, 0.79f, 0.924f)
            SystemClock.sleep(300)
            val dictation = capture()
            val addX = (dictation.width * 0.09f).toInt()
            val addY = (dictation.height * 0.924f).toInt()
            if (dictation.getPixel(addX, addY) != composer.getPixel(addX, addY) && activity.hasWindowFocus()) {
                save(dictation, "dictation")
                tapFixture(dictation, 0.09f, 0.924f)
            } else if (!activity.hasWindowFocus()) {
                closeFixturePopup()
            }
            composer.recycle()
            dictation.recycle()
            onMain { scenario.value = "idle" }
            SystemClock.sleep(350)
            val point = onMain {
                val position = IntArray(2).also(terminal::getLocationOnScreen)
                (position[0] + terminal.width * 2 / 3) to (position[1] + terminal.height / 14)
            }
            val solid = capture()
            onMain { terminal.updated = true }
            presentFrame()
            val unchanged = capture()
            assertEquals("Solid chat hides live terminal updates", solid.getPixel(point.first, point.second),
                unchanged.getPixel(point.first, point.second))
            solid.recycle()
            unchanged.recycle()
            onMain {
                terminal.updated = false
                settings.blurredChatBackground.value = true
            }
            SystemClock.sleep(350)
            val blurred = capture("blurred-backdrop")
            val beforeUpdate = blurred.getPixel(point.first, point.second)
            blurred.recycle()
            onMain { terminal.updated = true }
            captureWhen { it.getPixel(point.first, point.second) != beforeUpdate }.recycle()
            onMain {
                settings.blurredChatBackground.value = false
                Rex.wear(lightPalette)
                activity.enableEdgeToEdge(SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
            }
            SystemClock.sleep(350)
            capture("light-theme").recycle()
        } finally {
            scope.cancel()
            onMain {
                Rex.wear(original)
                activity.finish()
            }
        }
    }

    private fun mount() {
        Rex.wear(Palette.Default)
        activity.enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        activity.setContent {
            RexTheme {
                val bounds = remember { ChatModeBounds() }
                val pane = remember { PaneChatState() }
                val liveMotion = rememberChatModeMotion(shown.value, false, bounds)
                val mode = pausedFrame.value ?: liveMotion
                val bg = Rex.bg
                val ink = Rex.text
                SideEffect { motion = mode }
                ChatCurtainLayout(shown.value, Modifier.fillMaxSize().background(bg).statusBarsPadding(), mode = mode, blurredChat = true,
                    terminal = {
                        AndroidView(
                            factory = { FakeTerminal(it).also { view -> terminal = view } },
                            modifier = Modifier.fillMaxSize().padding(top = terminalBarHeight()).terminalCurtain(shown.value, bounds),
                            update = { it.bg = bg.toArgb(); it.ink = ink.toArgb(); it.invalidate() },
                        )
                    },
                    input = {
                        Box(Modifier.fillMaxWidth().height(112.dp).background(Rex.surface).padding(16.dp)) {
                            Text("Esc     Tab     Ctrl     ↑     ↓", color = Rex.text)
                        }
                    },
                    curtain = {
                        ChatModeLayer(shown.value, bounds, mode = mode, blurredChat = true, composer = {
                            ChatComposer(pane, enabled = true, working = false, stopEnabled = false, onStop = {}, glass = true)
                        }) {
                            ChatView(feed, rememberLazyListState(), working = false, onTerminal = { shown.value = false },
                                onHostSettings = {}, modifier = Modifier.fillMaxSize(), glass = true, openingElapsed = it)
                        }
                    },
                    topBar = {
                        TerminalTopBar("xer · main", "Local demo", "claude", {}, {}, null, {},
                            chat = shown.value, chatProgress = mode.progress.asState(),
                            chatToggle = chatViewCommand(shown.value, null) { shown.value = !shown.value })
                    },
                )
            }
        }
    }

    private fun captureFrame(name: String, opening: Boolean, elapsed: Int) {
        // Evaluate the production tweens at a fixed frame so a slow emulator can't miss it.
        val frame = ChatModeMotion(true)
        val focus = Motion.chatFocus(opening)
        val fade = if (opening) Motion.chatReveal(true) else Motion.chatDismiss()
        val progress = focus.easing.transform(elapsed.toFloat() / focus.durationMillis)
        val fadeDelay = if (opening) Motion.CHAT_REVEAL_MS else 0
        val fadeFraction = ((elapsed - fadeDelay).toFloat() / fade.durationMillis).coerceIn(0f, 1f)
        val reveal = fade.easing.transform(fadeFraction)
        runBlocking {
            frame.progress.snapTo(if (opening) progress else 1f - progress)
            frame.reveal.snapTo(if (opening) reveal else 1f - reveal)
            frame.elapsed.snapTo(if (opening) elapsed.toFloat() else Motion.CHAT_OPEN_MS.toFloat())
        }
        onMain {
            pausedFrame.value = frame
            shown.value = opening
        }
        await { motion === frame }
        presentFrame()
        presentFrame()
        capture(name).recycle()
    }

    private fun presentFrame() {
        val committed = CountDownLatch(1)
        onMain {
            val decor = activity.window.decorView
            decor.viewTreeObserver.registerFrameCommitCallback { committed.countDown() }
            decor.postInvalidateOnAnimation()
        }
        assertTrue("The window must submit a frame", committed.await(5, TimeUnit.SECONDS))
    }

    private fun captureWhen(condition: (Bitmap) -> Boolean): Bitmap {
        repeat(12) {
            presentFrame()
            val screenshot = capture()
            if (condition(screenshot)) return screenshot
            screenshot.recycle()
        }
        error("The expected terminal pixels never reached the display")
    }

    private fun capture(name: String? = null): Bitmap =
        checkNotNull(test.uiAutomation.takeScreenshot()).also { if (name != null) save(it, name) }

    private fun save(screenshot: Bitmap, name: String) {
        val dir = checkNotNull(test.targetContext.getExternalFilesDir("glass-chat"))
        dir.resolve("$name.png").outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tapFixture(image: Bitmap, x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, down, action, image.width * x, image.height * y, 0)
            try {
                event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                test.uiAutomation.injectInputEvent(event, false)
            } finally {
                event.recycle()
            }
        }
    }

    private fun closeFixturePopup() {
        for (action in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) {
            test.uiAutomation.injectInputEvent(android.view.KeyEvent(action, android.view.KeyEvent.KEYCODE_BACK), false)
        }
    }

    private fun tap(x: Int, y: Int) {
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
            try {
                test.sendPointerSync(event)
            } finally {
                event.recycle()
            }
        }
        test.waitForIdleSync()
    }

    private fun await(condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5000
        while (SystemClock.uptimeMillis() < deadline) {
            if (onMain { ::terminal.isInitialized && ::motion.isInitialized && condition() }) return
            SystemClock.sleep(5)
        }
        error("Timed out waiting for the frame (progress ${onMain { motion.progress.value }})")
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        test.runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    private class FakeTerminal(context: Context) : View(context) {
        var bg = 0
        var ink = 0
        var taps = 0
        var renderedUpdate = false
        var updated = false
            set(value) { field = value; invalidate() }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f * resources.displayMetrics.density
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(bg)
            val line = paint.textSize * 1.6f
            repeat((height / line).toInt()) { row ->
                paint.color = if (row % 4 == 0) Color(0xFF64B890).toArgb() else ink
                canvas.drawText(lines[row % lines.size], paint.textSize, line * (row + 1), paint)
            }
            // A high-contrast edge makes blur and live invalidation measurable in real GPU output.
            paint.color = if (updated) android.graphics.Color.RED else ink
            canvas.drawRect(width / 2f - 5, height / 20f, width * 0.78f, height / 10f, paint)
            renderedUpdate = updated
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action == MotionEvent.ACTION_UP) performClick()
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            taps++
            return true
        }
    }

    private companion object {
        val lines = listOf(
            "❯ ./gradlew :app:assembleDebug", "> Task :app:compileDebugKotlin", "  Resolving pane state…",
            "  Found 4 active panes", "  1  main  claude  running", "  2  build terminal ready",
            "  Terminal frame received", "  git status --short", " M app/src/main/java/ChatView.kt",
            "  Working tree ready", "❯ git diff --stat", "  4 files changed, 52 insertions(+)",
        )
        val feed = ChatFeedState(status = ChatFeedStatus.Live, agent = "claude", items = listOf(
            ChatItem("1", role = "user", text = "Keep the terminal visible behind chat.", turn = "1"),
            ChatItem("2", role = "assistant", text = """
                The same terminal stays in place as you switch views. Its output keeps updating while you're reading.

                The foreground fades away when you go back to the terminal.

                ```text
                terminal → glass → terminal
                ```
            """.trimIndent(), turn = "1"),
        ))
        val lightPalette = Palette.Default.copy(dark = false, bg = Color(0xFFF5F4F0),
            surface = Color(0xFFE8E6E0), surfaceHigh = Color(0xFFDAD8D2), divider = Color(0xFFB6B4AC),
            text = Color(0xFF252424), textDim = Color(0xFF4F4D48), textFaint = Color(0xFF626059))
    }
}

private class CaptureAgentControls : AgentControls {
    override val agentName = "Claude"
    override val modes = listOf(
        AgentOption("manual", "Manual", "Ask before making changes"),
        AgentOption("edits", "Accept edits", "Automatically accept file edits"),
        AgentOption("plan", "Plan", "Create a plan before making changes"),
        AgentOption("auto", "Auto", "Claude handles permission decisions"),
        AgentOption("bypass", "Bypass checks", "Claude skips permission checks", warning = true),
    )
    override val currentMode = modes.last()
    override val models = listOf(
        AgentOption("opus", "Opus 5.6", "For complex work and everyday tasks"),
        AgentOption("sonnet", "Sonnet 5.6", "Most efficient for simpler tasks"),
        AgentOption("fable", "Fable 5.2", "For your toughest challenges", "Requires usage credits"),
        AgentOption("haiku", "Haiku 5.5", "Fastest for quick answers"),
        AgentOption("opus5", "Opus 5.5", primary = false),
        AgentOption("sonnet5", "Sonnet 5.5", primary = false),
        AgentOption("fable5", "Fable 5.1", primary = false),
        AgentOption("haiku4", "Haiku 4.5", primary = false),
    )
    override val currentModel = models.first()
    override val efforts = listOf("Low", "Medium", "High", "Extra", "Max").map {
        AgentOption(it.lowercase(), it, note = "Recommended".takeIf { _ -> it == "Medium" }, warning = it == "Max")
    }
    override val currentEffort = efforts[1]
    override val modelPersistsGlobally = false
    override val canChange = true
    override suspend fun setMode(option: AgentOption) = false
    override suspend fun setModel(option: AgentOption) = false
    override suspend fun setEffort(option: AgentOption) = false
}
