package com.jeffarese.rexmobile.ui

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsetsController
import android.view.inspector.WindowInspector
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
import com.jeffarese.rexmobile.tts.AndroidSpeechFocus
import com.jeffarese.rexmobile.tts.ReadAloudController
import com.jeffarese.rexmobile.tts.SystemSpeech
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
        val speechScope = CoroutineScope(Dispatchers.Main)
        val systemVoice = SystemSpeech(context)
        val speech = ReadAloudController(speechScope, AndroidSpeechFocus(context),
            systemVoice, systemVoice, preferSynthetic = { false })
        val speechOwner = Any()
        val host = HostConfig(label = "Fixture", url = "http://127.0.0.1:47390", chatFeedUrl = "http://127.0.0.1:47390")
        val scenario = mutableStateOf("idle")
        val settingsPage = mutableStateOf<AgentPage?>(null)
        val manualMode = mutableStateOf(false)
        val navigationErrors = mutableListOf<String>()
        val manualScreen = com.jeffarese.rexmobile.terminal.ScreenReader.read(listOf(
            "──────────────────────────────────────────", "❯",
            "──────────────────────────────────────────", "  Local │ Haiku 5.5@medium │ 0%",
        ), cursorRow = 1)
        val manual = checkNotNull(claudeModeOption(manualScreen))
        val fixturePane = PaneChatState().apply { shown = true }
        val sources = listOf("idle", "thinking", "running", "mixed", "notice", "code", "approval", "queued", "working", "questions")
            .associateWith { feeds.open(host, it) }
        activity = test.startActivitySync(Intent(context, ComponentActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
        try {
            onMain {
                shown.value = true
                Rex.wear(Palette.Default)
                activity.enableEdgeToEdge(
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                )
                activity.setContent {
                    RexTheme {
                        val name = scenario.value
                        val source = sources.getValue(name)
                        val feed by source.state.collectOnMain()
                        val blurred by settings.blurredChatBackground.flow.collectOnMain()
                        val bounds = remember { ChatModeBounds() }
                        val mode = rememberChatModeMotion(shown.value, true, bounds)
                        val pane = fixturePane
                        val screen = remember(name) { mutableStateOf(ScreenInfo(
                            claudeSpinnerStatus = if (name == "thinking") "(7s · thinking)" else null,
                        )) }
                        val working = name in listOf("thinking", "running", "mixed", "approval", "queued", "working", "questions")
                        val options = remember { CaptureAgentControls { manual.takeIf { manualMode.value } } }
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
                                    ChatCardLayout(Modifier.fillMaxSize(), glass = blurred, transcript = { cardBelow ->
                                        ChatView(feed, rememberLazyListState(), working, {}, null, Modifier.fillMaxSize(),
                                            screen = screen, glass = blurred, composerUnderlay = !cardBelow,
                                            controls = options, pendingMessages = queued,
                                            readAloud = speech, speechOwner = speechOwner,
                                            images = feeds.imagesFor(host, name), awaitingApproval = name == "approval",
                                            backgroundTask = "1 running task".takeIf { name == "thinking" })
                                    }, card = {
                                        if (name == "approval") {
                                            val approval = ChatApproval("Bash wants to run:", "./gradlew test", listOf(
                                                ChatApproval.Action("Allow once", PromptOption(1, "Yes"), primary = true),
                                                ChatApproval.Action("Always allow for this session", PromptOption(2, "Always allow")),
                                                ChatApproval.Action("Deny", PromptOption(3, "No")),
                                            ))
                                            ChatApprovalCard(approval, approval, {},
                                                modifier = Modifier.padding(bottom = 8.dp),
                                                onReviewInTerminal = {})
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
            if (InstrumentationRegistry.getArguments().getString("captureDictationOnly") == "true") {
                await { sources.getValue("thinking").state.value.synced && motion.progress.value == 1f }
                onMain { scenario.value = "thinking" }
                test.waitForIdleSync()
                SystemClock.sleep(900)
                val chat = capture()
                tapFixture(chat, 0.76f, 0.89f)
                chat.recycle()
                SystemClock.sleep(650)
                capture("dictation").recycle()
                return
            }
            for ((name, source) in sources) {
                await { source.state.value.synced && motion.progress.value == 1f }
                onMain { scenario.value = name }
                SystemClock.sleep(420)
                presentFrame()
                if (name == "approval") assertApprovalPanel(name) else capture(name).recycle()
                if (name == "idle") capture("play").recycle()

            }
            onMain { scenario.value = "working" }
            for ((page, name) in mapOf(
                AgentPage.MODE to "mode-sheet", AgentPage.MODEL to "model-sheet-main",
                AgentPage.EFFORT to "effort-sheet", AgentPage.MORE to "more-models",
            )) {
                onMain { settingsPage.value = null }
                test.waitForIdleSync()
                onMain { settingsPage.value = page }
                waitForFixtureLabel(page.title)
                navigationErrors += checkChatSheetNavigation(name, ChatLook.sheet.toArgb(), dark = true)
            }
            onMain {
                manualMode.value = true
                settingsPage.value = AgentPage.MODE
            }
            waitForFixtureLabel("Manual")
            capture("manual-mode").recycle()
            onMain {
                manualMode.value = false
                settingsPage.value = null
            }
            test.waitForIdleSync()
            SystemClock.sleep(550)
            onMain { fixturePane.attachments.menu = true }
            waitForFixtureLabel("Camera")
            capture("plus-menu").recycle()
            onMain { fixturePane.attachments.menu = false }
            SystemClock.sleep(450)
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
            onMain { terminal.updated = false }
            presentFrame()
            val blurredPanel = capture()
            onMain { scenario.value = "approval" }
            SystemClock.sleep(420)
            presentFrame()
            val blurredApproval = capture("approval-blurred")
            try {
                val x = blurredApproval.width / 50
                val y = blurredApproval.height * 3 / 4
                assertEquals("Approval leaves the blurred panel visible", blurredPanel.getPixel(x, y),
                    blurredApproval.getPixel(x, y))
            } finally {
                blurredPanel.recycle()
                blurredApproval.recycle()
            }
            onMain {
                settings.blurredChatBackground.value = false
                Rex.wear(lightPalette)
                activity.enableEdgeToEdge(SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
            }
            SystemClock.sleep(350)
            assertApprovalPanel("approval-light")
            onMain { scenario.value = "idle" }
            presentFrame()
            capture("light-theme").recycle()
            onMain { scenario.value = "working" }
            SystemClock.sleep(420)
            presentFrame()
            capture("light-working").recycle()
            for ((page, name) in mapOf(
                AgentPage.MODE to "light-mode-sheet", AgentPage.MODEL to "light-model-sheet",
                AgentPage.EFFORT to "light-effort-sheet", AgentPage.MORE to "light-more-models",
            )) {
                onMain { settingsPage.value = null }
                test.waitForIdleSync()
                onMain { settingsPage.value = page }
                waitForFixtureLabel(page.title)
                navigationErrors += checkChatSheetNavigation(name, ChatLook.sheet.toArgb(), dark = false)
            }
            onMain {
                settingsPage.value = null
                Rex.wear(Palette.Default)
                activity.enableEdgeToEdge(
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                )
                scenario.value = "mixed"
            }
            SystemClock.sleep(750)
            val mixed = capture()
            val row = test.uiAutomation.rootInActiveWindow
                ?.findAccessibilityNodeInfosByText("Read 3 files")?.firstOrNull()
            val bounds = row?.let { android.graphics.Rect().also(it::getBoundsInScreen) }
            tapFixture(mixed, bounds?.centerX()?.toFloat()?.div(mixed.width) ?: 0.20f,
                bounds?.centerY()?.toFloat()?.div(mixed.height) ?: 0.482f)
            waitForFixtureLabel("Read 3 files, ran 2 commands")
            navigationErrors += checkChatSheetNavigation("sheet", ChatLook.sheet.toArgb(), dark = true)
            mixed.recycle()
            assertTrue(navigationErrors.joinToString("\n"), navigationErrors.isEmpty())
        } finally {
            scope.cancel()
            speechScope.cancel()
            onMain {
                Rex.wear(original)
                activity.finish()
            }
        }
    }

    private fun assertApprovalPanel(name: String) {
        val shot = capture(name)
        try {
            val x = shot.width / 50
            assertEquals("The approval gutter in $name continues the transcript panel",
                shot.getPixel(x, shot.height / 3), shot.getPixel(x, shot.height * 3 / 4))
        } finally {
            shot.recycle()
        }
    }

    private fun checkChatSheetNavigation(name: String, color: Int, dark: Boolean): List<String> {
        val shot = capture(name)
        return try {
            val errors = mutableListOf<String>()
            val navigationY = shot.height - 16
            val background = shot.getPixel(shot.width / 2, navigationY)
            if (background != color) errors += "Navigation background in $name was %08x, expected %08x".format(background, color)
            val appearance = onMain {
                WindowInspector.getGlobalWindowViews().singleOrNull { it.hasWindowFocus() && it !== activity.window.decorView }
                    ?.windowInsetsController?.systemBarsAppearance
            }
            val lightFlag = appearance?.let { it and WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS != 0 }
            if (lightFlag != !dark) errors += "Navigation appearance flag in $name: light=$lightFlag, expected ${!dark}"
            val systemDark = test.targetContext.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            // The API 35 launcher Taskbar overrides the app's icon colour with the system theme's.
            if (systemDark == dark) {
                val center = shot.width / 2
                val iconFound = (shot.height - 105 until shot.height - 25).any { y ->
                    (center - 28..center + 28).any { x ->
                        val pixel = shot.getPixel(x, y)
                        if (dark) android.graphics.Color.red(pixel) > 180 else android.graphics.Color.red(pixel) < 80
                    }
                }
                if (!iconFound) errors += "Navigation icon appearance in $name"
            }
            errors
        } finally {
            shot.recycle()
        }
    }

    private fun waitForFixtureLabel(label: String) {
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < deadline) {
            val found = test.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(label)
                ?.any { it.isVisibleToUser && (it.text?.toString() == label || it.contentDescription?.toString() == label) } == true
            if (found) {
                SystemClock.sleep(500)
                return
            }
            SystemClock.sleep(100)
        }
        // Accessibility may be behind the compositor on a busy emulator.
        SystemClock.sleep(500)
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

private class CaptureAgentControls(private val observedMode: () -> AgentOption?) : AgentControls {
    override val agentName = "Claude"
    override val modes = listOf(
        AgentOption("manual", "Manual", "Always ask before making changes"),
        AgentOption("accept edits", "Accept edits", "Automatically accept all file edits"),
        AgentOption("plan", "Plan", "Create a plan before making changes"),
        AgentOption("auto", "Auto", "Claude handles permission decisions"),
        AgentOption("bypass permissions", "Bypass checks", "Claude never pauses, even for unsafe actions.", warning = true),
    )
    override val currentMode get() = observedMode() ?: modes.last()
    override val models = listOf(
        AgentOption("opus", "Opus 5.6", "For complex work and everyday tasks"),
        AgentOption("sonnet", "Sonnet 5.6", "Most efficient for simpler tasks"),
        AgentOption("fable", "Fable 5.2", "For your toughest challenges\nFable runs on usage credits, billed separately from your plan.", "Requires usage credits"),
        AgentOption("haiku", "Haiku 5.5", "Fastest for quick answers"),
        AgentOption("opus5", "Opus 5.5", primary = false),
        AgentOption("sonnet5", "Sonnet 5.5", primary = false),
        AgentOption("fable5", "Fable 5.1", "Fable runs on usage credits, billed separately from your plan.", "Requires usage credits", primary = false),
        AgentOption("haiku4", "Haiku 4.5", primary = false),
        AgentOption("sonnet-old", "Sonnet 5", primary = false),
        AgentOption("opus50", "Opus 5", primary = false),
        AgentOption("fable4", "Fable 5", "Fable runs on usage credits, billed separately from your plan.", "Requires usage credits", primary = false),
        AgentOption("opus48", "Opus 4.8", primary = false),
        AgentOption("opus47", "Opus 4.7", primary = false),
        AgentOption("opus46", "Opus 4.6", primary = false),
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
