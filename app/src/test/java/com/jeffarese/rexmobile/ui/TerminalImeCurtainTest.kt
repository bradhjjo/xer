package com.jeffarese.rexmobile.ui

import android.graphics.Insets
import android.graphics.Typeface
import android.view.View
import android.view.WindowInsets as AndroidInsets
import android.view.WindowInsetsAnimation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.terminal.RemoteSize
import com.jeffarese.rexmobile.terminal.TerminalViewport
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
class TerminalImeCurtainTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun nativeViewportResizesOnceAndFollowsTheInputInBothDirections() {
        val heights = mutableListOf<Int>()
        lateinit var root: View
        lateinit var pane: LayoutCoordinates
        lateinit var panel: LayoutCoordinates
        rule.setContent {
            root = LocalView.current
            ChatCurtainLayout(false, terminal = {
                AndroidView(
                    factory = { context ->
                        object : View(context) {
                            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                                heights += h
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize().terminalCurtain(false, null)
                        .onGloballyPositioned { pane = it },
                )
            }, input = {
                Box(Modifier.fillMaxWidth().onGloballyPositioned { panel = it }.imePadding().navigationBarsPadding()) {
                    Spacer(Modifier.height(64.dp))
                }
            }, curtain = {})
        }

        val ime = AndroidInsets.Type.ime()
        val nav = AndroidInsets.Type.navigationBars()
        val navBottom = 48
        val keyboardBottom = 600
        fun insets(bottom: Int) = AndroidInsets.Builder()
            .setInsets(ime, Insets.of(0, 0, 0, bottom)).setVisible(ime, bottom > 0)
            .setInsets(nav, Insets.of(0, 0, 0, navBottom)).setVisible(nav, true)
            .build()

        rule.runOnIdle { root.dispatchApplyWindowInsets(insets(0)) }
        val closedHeight = rule.runOnIdle { heights.last().also { heights.clear() } }
        val openHeight = closedHeight - (keyboardBottom - navBottom)

        fun animate(target: Int, frames: List<Int>, committedHeight: Int) {
            val animation = WindowInsetsAnimation(ime, null, 240L)
            rule.runOnIdle {
                root.dispatchWindowInsetsAnimationPrepare(animation)
                root.dispatchApplyWindowInsets(insets(target))
                root.dispatchWindowInsetsAnimationStart(animation,
                    WindowInsetsAnimation.Bounds(Insets.NONE, Insets.of(0, 0, 0, keyboardBottom)))
            }
            frames.forEachIndexed { index, bottom ->
                rule.runOnIdle {
                    animation.fraction = (index + 1f) / frames.size
                    root.dispatchWindowInsetsAnimationProgress(insets(bottom), listOf(animation))
                }
                rule.runOnIdle {
                    assertEquals("IME inset $bottom", listOf(committedHeight), heights)
                    val paneBottom = pane.localToRoot(Offset(0f, pane.size.height.toFloat())).y
                    assertEquals(panel.localToRoot(Offset.Zero).y, paneBottom, 0.1f)
                    assertEquals(closedHeight - (maxOf(bottom, navBottom) - navBottom),
                        panel.localToRoot(Offset.Zero).y.toInt())
                }
            }
            rule.runOnIdle { root.dispatchWindowInsetsAnimationEnd(animation) }
            rule.runOnIdle {
                assertEquals(listOf(committedHeight), heights)
                assertEquals(0f, pane.localToRoot(Offset.Zero).y, 0.1f)
                heights.clear()
            }
        }

        animate(keyboardBottom, listOf(20, 180, 400, keyboardBottom), openHeight)
        animate(0, listOf(460, 220, 75, 20, 0), closedHeight)

        rule.runOnIdle { root.dispatchApplyWindowInsets(insets(300)) }
        rule.runOnIdle {
            assertEquals(listOf(closedHeight - (300 - navBottom)), heights)
            assertEquals(0f, pane.localToRoot(Offset.Zero).y, 0.1f)
        }
    }

    @Test
    fun saturatedSlotWaitsForMeasurableSpace() {
        assertEquals(0, terminalImeHeightDelta(0, 600, 0, 48))
        assertEquals(452, terminalImeHeightDelta(20, 500, 0, 48))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun mirrorKeepsItsTopAlignmentUntilTheKeyboardReachesTheGrid() {
        val viewport = TerminalViewport(ApplicationProvider.getApplicationContext(), Typeface.MONOSPACE)
        viewport.remoteSize = RemoteSize(80, 24)
        val paneWidth = 1200
        val paneHeight = 5000
        assertEquals(0, viewport.imePaneOffset(4000, paneWidth, paneHeight))
        assertEquals(0, viewport.imePaneOffset(6000, paneWidth, paneHeight))
        val offset = viewport.imePaneOffset(1, paneWidth, paneHeight)
        assertTrue(offset < 0)
        assertEquals(offset + 1, viewport.imePaneOffset(2, paneWidth, paneHeight))
    }
}
