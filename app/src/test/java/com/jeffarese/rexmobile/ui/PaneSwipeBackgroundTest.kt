package com.jeffarese.rexmobile.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.os.Looper
import android.view.View
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.TabThumbnail
import com.jeffarese.rexmobile.model.ThumbnailKey
import com.jeffarese.rexmobile.rex.TERMINAL_CREATOR
import com.jeffarese.rexmobile.terminal.RemoteSize
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.TerminalViewport
import com.jeffarese.rexmobile.terminal.emulator.TerminalColors
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import com.jeffarese.rexmobile.terminal.view.TestSession
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PaneSwipeBackgroundTest {
    @get:Rule val rule = createComposeRule()

    private val rex = FakeRex("b1", "b2", "b3")
    private val context = ApplicationProvider.getApplicationContext<Context>().also {
        it.getSharedPreferences("hosts", Context.MODE_PRIVATE).edit().putString("list", "[]").commit()
    }
    private val model = AppModel(context, rex)
    private val tint = 0xff293e52.toInt()
    private val bgIndex = TextStyle.COLOR_INDEX_BACKGROUND
    private val scheme = TerminalColors.COLOR_SCHEME.mDefaultColors
    private val originalBackground = scheme[bgIndex]
    private val theme = RemoteTerminal.DEFAULT_COLORS.copyOf().also { it[bgIndex] = tint }
    private lateinit var root: View
    private lateinit var viewport: TerminalViewport
    private var block by mutableStateOf("b1")
    private var phoneTerminal: RemoteTerminal? = null
    private val phoneSwitch = PaneSwitchState()
    private val desktopBackground = 0xff86322a.toInt()
    private val resultBackground = 0xff256635.toInt()

    @After
    fun tearDown() {
        phoneTerminal?.close()
        model.connections.value.forEach { it.disconnect() }
        model.scope.cancel()
        RemoteTerminal.themeColors = null
        scheme[bgIndex] = originalBackground
    }

    @Test
    fun aControlReadUsesTheTerminalThemeDuringTheSwipeAndOnTheCover() {
        rex.block("b2").screen = "Preview"
        rex.block("b3").screen = "\u001b]11;#143260\u0007\u001b]4;1;#b42424\u0007\u001b[41m    \u001b[0m"
        show(readScreens = true)

        val node = rule.onNodeWithTag("terminal-viewport")
        val bounds = node.fetchSemanticsNode().boundsInRoot
        val y = bounds.center.y.toInt()
        val center = bounds.center.x.toInt()
        val right = (bounds.right - 2).toInt()
        assertPixels(y, center, right)
        node.performTouchInput {
            down(Offset(width * 0.75f, centerY))
            for (i in 1..10) moveTo(Offset(width * (0.75f - i * 0.05f), centerY), delayMillis = 45)
        }
        assertPixels(y, right)
        node.performTouchInput { up() }
        rule.runOnIdle { assertEquals("b2", block) }
        assertPixels(y, center, right)
        assertTrue(rex.datas.isEmpty())
    }

    @Test
    fun theMovingPaneAndTheExposedRubberBandEdgeMatchTheSettledTerminal() {
        show()
        val node = rule.onNodeWithTag("terminal-viewport")
        val bounds = node.fetchSemanticsNode().boundsInRoot
        val y = bounds.center.y.toInt()
        val left = (bounds.left + 2).toInt()
        val center = bounds.center.x.toInt()
        assertPixels(y, left, center)
        node.performTouchInput {
            down(Offset(width * 0.25f, centerY))
            moveTo(Offset(width * 0.75f, centerY))
        }
        // The drag is toward a missing pane, so the viewport moves but there is no preview at the left.
        assertPixels(y, left, center)
        node.performTouchInput { cancel() }
        rule.runOnIdle { assertEquals("b1", block) }
    }

    @Test
    fun aFreshDesktopCaptureStaysNeutralUntilThePhoneRedrawAndThenFades() {
        val terminal = showPhoneSwitch()
        val stream = rex.datas.single()
        stream.output("\u001b[HDesktop conversation before resize".toByteArray())
        resizeToPhone(terminal)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120))
        assertEquals(tint, phonePixel())

        // Even a late, synchronized redraw must finish before the result can be shown.
        stream.output("\u001b[?2026h\u001b[2J\u001b[HLatest phone result\u001b]11;#256635\u0007".toByteArray())
        waitUntil { terminal.session.isUpdateHeld }
        assertEquals(tint, phonePixel())
        stream.output("\u001b[?2026l".toByteArray())
        waitUntil { terminal.switchFrame != null }
        rule.runOnIdle { assertTrue(terminal.session.emulator!!.screen.transcriptText.contains("Latest phone result")) }
        assertEquals(tint, phonePixel())
        rule.mainClock.advanceTimeByFrame()
        phonePixel() // The second ready draw is quiet.
        shadowOf(Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeBy(64)
        assertBlended(tint, resultBackground)
        rule.mainClock.advanceTimeBy(160)
        assertEquals(resultBackground, phonePixel())
        rule.runOnIdle {
            assertNull(phoneSwitch.cover)
            val preview = viewport.panePreview("b1", terminal, null, "shell", tint)
            assertTrue(preview.screen!!.lines.first().any { it.text.startsWith("Latest phone result") })
            assertEquals(0, preview.cursorRow)
        }
    }

    @Test
    fun anIdleShellFadesAfterTheResizeDeadlineWithoutNewOutput() {
        val terminal = showPhoneSwitch()
        resizeToPhone(terminal)
        val looper = shadowOf(Looper.getMainLooper())
        looper.idleFor(Duration.ofMillis(360))
        assertEquals(tint, phonePixel())
        rule.runOnIdle { assertNull(terminal.switchFrame) }

        val view = shadowOf(viewport.terminalView)
        view.clearWasInvalidated()
        looper.idleFor(Duration.ofMillis(48))
        assertTrue("The resize deadline must invalidate the idle view", view.wasInvalidated())
        assertEquals(tint, phonePixel())
        rule.mainClock.advanceTimeByFrame()
        phonePixel()
        looper.idle()
        rule.mainClock.advanceTimeBy(64)
        assertBlended(tint, desktopBackground)
        rule.mainClock.advanceTimeBy(160)
        assertEquals(desktopBackground, phonePixel())
        rule.runOnIdle { assertNull(phoneSwitch.cover) }
    }

    @Test
    fun anUnacknowledgedResizeFadesToLoadingAndStillWaitsForThePhoneGrid() {
        val terminal = showPhoneSwitch()
        rule.mainClock.advanceTimeBy(1_400)
        assertEquals(tint, phonePixel())
        rule.mainClock.advanceTimeBy(160)
        rule.onNodeWithTag("terminal-loading").assertIsDisplayed()
        val blending = phonePixel()
        rule.mainClock.advanceTimeBy(160)
        val loading = phonePixel()
        assertNotEquals(tint, blending)
        assertNotEquals(loading, blending)
        assertNotEquals(desktopBackground, loading)

        resizeToPhone(terminal)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(420))
        phonePixel()
        rule.mainClock.advanceTimeByFrame()
        phonePixel()
        shadowOf(Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeBy(220)
        assertEquals(desktopBackground, phonePixel())
        rule.onNodeWithTag("terminal-loading").assertDoesNotExist()
    }

    private fun showPhoneSwitch(): RemoteTerminal {
        rex.columns = 200
        rex.rows = 100
        rex.block("b1").screen = "\u001b]11;#86322a\u0007Desktop conversation\u001b[95;1HDesktop footer\u001b[H"
        val config = model.hostStore.add("Studio", "studio.test")
        waitUntil { model.connection(config.id) != null }
        val host = checkNotNull(model.connection(config.id))
        host.connect()
        waitUntil { host.state.value.status == ConnStatus.ONLINE }
        val terminal = RemoteTerminal(host, "s1", "b1", rex).also { phoneTerminal = it; it.start() }
        waitUntil { terminal.switchFrame != null }
        rule.runOnIdle {
            viewport = TerminalViewport(context, Typeface.MONOSPACE).apply {
                mode = TerminalViewport.Mode.PHONE
                attach(terminal.session)
                terminal.view = terminalView
            }
        }
        rule.setContent {
            val view = LocalView.current
            SideEffect { root = view }
            RexTheme {
                PaneSwipe(viewport, "w1", "b1", previous = null, next = null, metas = emptyMap(),
                    model = model, host = host, sessionId = "s1", terminal = terminal,
                    switch = phoneSwitch, selectPane = {})
            }
        }
        runBlocking { model.tabThumbnails.request(host, "s1", listOf("b1")) }
        val thumbnail = model.tabThumbnails.screens.value.getValue(ThumbnailKey(host.id, "s1", "b1"))
        rule.runOnIdle {
            val emulator = terminal.session.emulator!!
            assertEquals(TabThumbnail.capture(emulator).lines, thumbnail.lines)
            assertNotEquals(RemoteSize(thumbnail.columns, thumbnail.rows), viewport.phoneGridSize(viewport.previewGrid(null)))
            phoneSwitch.cover = viewport.panePreview("b1", terminal, thumbnail, "shell", tint).also { assertNull(it.screen) }
            terminal.setPhoneSized(true)
        }
        assertEquals(tint, phonePixel())
        rule.mainClock.autoAdvance = false
        waitUntil { rex.count("$TERMINAL_CREATOR.resize") == 1 }
        return terminal
    }

    private fun resizeToPhone(terminal: RemoteTerminal) {
        val size = rule.runOnIdle { checkNotNull(viewport.phoneGridSize(viewport.previewGrid(null))) }
        rex.datas.single().message(buildJsonObject {
            put("type", "resize")
            put("cols", size.columns)
            put("rows", size.rows)
        })
        waitUntil { terminal.atRequestedPhoneSize }
        rule.runOnIdle { assertNull(terminal.switchFrame) }
    }

    private fun assertBlended(from: Int, to: Int) {
        val pixel = phonePixel()
        assertNotEquals(from, pixel)
        assertNotEquals(to, pixel)
        assertTrue((pixel and 0xff) in (minOf(from and 0xff, to and 0xff) + 1) until maxOf(from and 0xff, to and 0xff))
    }

    private fun phonePixel(): Int = rule.runOnIdle {
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        try {
            root.draw(Canvas(bitmap))
            bitmap.getPixel(root.width * 3 / 4, root.height / 2)
        } finally {
            bitmap.recycle()
        }
    }

    private fun waitUntil(condition: () -> Boolean) = rule.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        condition()
    }

    private fun show(readScreens: Boolean = false) {
        val config = model.hostStore.add("Studio", "studio.test")
        rule.waitUntil(5_000) { model.connection(config.id) != null }
        val host = checkNotNull(model.connection(config.id))
        host.connect()
        rule.waitUntil(5_000) { host.state.value.status == ConnStatus.ONLINE }
        rule.runOnIdle {
            RemoteTerminal.themeColors = theme
            scheme[bgIndex] = 0xff000000.toInt()
            val live = TestSession(80, 24)
            theme.copyInto(live.emulator.mColors.mCurrentColors)
            viewport = TerminalViewport(context, Typeface.MONOSPACE).apply { attach(live.session) }
        }
        if (readScreens) {
            // The temporary emulator starts with black even though the terminal has been themed.
            runBlocking { model.tabThumbnails.request(host, "s1", listOf("b2", "b3")) }
            val screens = model.tabThumbnails.screens.value
            assertEquals(tint, screens.getValue(ThumbnailKey(host.id, "s1", "b2")).background)
            val custom = screens.getValue(ThumbnailKey(host.id, "s1", "b3")).withTheme(RemoteTerminal.DEFAULT_COLORS)
            assertEquals(0xff143260.toInt(), custom.background)
            assertEquals(0xffb42424.toInt(), custom.palette[1])
        }
        rule.setContent {
            val view = LocalView.current
            SideEffect { root = view }
            RexTheme {
                PaneSwipe(viewport, "w1", block, previous = null, next = "b2", metas = emptyMap(),
                    model = model, host = host, sessionId = "s1", terminal = null,
                    switch = remember { PaneSwitchState() }, selectPane = {
                        // A different background underneath makes sure we're seeing the cover.
                        val loading = TestSession(80, 24)
                        loading.emulator.mColors.mCurrentColors[bgIndex] = 0xff000000.toInt()
                        viewport.attach(loading.session)
                        block = it
                    })
            }
        }
    }

    private fun assertPixels(y: Int, vararg xs: Int) = rule.runOnIdle {
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        try {
            root.draw(Canvas(bitmap))
            xs.forEach { x -> assertEquals("Pixel at ($x, $y)", tint, bitmap.getPixel(x, y)) }
        } finally {
            bitmap.recycle()
        }
    }
}
