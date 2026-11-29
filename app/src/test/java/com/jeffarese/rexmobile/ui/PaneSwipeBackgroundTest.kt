package com.jeffarese.rexmobile.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.view.View
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.ThumbnailKey
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.TerminalViewport
import com.jeffarese.rexmobile.terminal.emulator.TerminalColors
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import com.jeffarese.rexmobile.terminal.view.TestSession
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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

    @After
    fun tearDown() {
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
                    model = model, host = host, sessionId = "s1", terminal = null, phoneMode = false,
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
