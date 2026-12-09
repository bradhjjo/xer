package com.jeffarese.rexmobile.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.RexMobileApp
import com.jeffarese.rexmobile.terminal.ScreenInfo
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
class ChatModeTransitionTest {
    @get:Rule val rule = createComposeRule()

    private val chatShown = mutableStateOf(false)
    private val inputFocus = FocusRequester()
    private val chatFocus = FocusRequester()
    private lateinit var composer: LayoutCoordinates
    private lateinit var curtain: LayoutCoordinates

    @Test
    fun terminalInputDoesNotMoveAndTheComposerLeavesWithTheCurtain() {
        setContent()
        rule.mainClock.autoAdvance = false
        val input = rule.onNodeWithTag("terminal-input")
        val viewport = rule.onNodeWithTag("terminal-area")
        val initialInput = input.getUnclippedBoundsInRoot()
        val initialViewport = viewport.getUnclippedBoundsInRoot()
        fun checkFrame() {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            assertEquals(initialInput, input.getUnclippedBoundsInRoot())
            assertEquals(initialViewport, viewport.getUnclippedBoundsInRoot())
        }

        rule.runOnIdle { chatShown.value = true }
        repeat(Motion.CHAT_OPEN_MS / 16 + 6) { checkFrame() }
        rule.onNodeWithTag("chat-composer", useUnmergedTree = true)
            .assert(hasAnyAncestor(hasTestTag("chat-curtain")))
            .assertExists()

        rule.runOnIdle { chatShown.value = false }
        repeat(6) { checkFrame() }
        rule.runOnIdle {
            val layer = curtain.boundsInRoot()
            val bottom = composer.boundsInRoot()
            assertTrue("Composer is still laid out inside the closing sheet", composer.isAttached &&
                bottom.width > 0f && bottom.height > 0f && bottom.left >= layer.left && bottom.top >= layer.top &&
                bottom.right <= layer.right && bottom.bottom == layer.bottom)
        }
        repeat(Motion.CHAT_CLOSE_MS / 16 + 6) { checkFrame() }
        rule.onNodeWithTag("chat-curtain").assertDoesNotExist()
        rule.onNodeWithTag("chat-composer", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun chatHidesTerminalInputSemanticsAndKeepsTheKeyboardFocus() {
        setContent()
        rule.runOnIdle { inputFocus.requestFocus() }
        rule.onNodeWithContentDescription("Message").assertIsFocused()

        rule.runOnIdle { chatShown.value = true }
        rule.onNodeWithContentDescription("Message").assertDoesNotExist()
        rule.onNodeWithText("Chat view is open").assertDoesNotExist()
        rule.runOnIdle {
            chatFocus.requestFocus()
            runCatching { inputFocus.requestFocus() }
        }
        rule.onNodeWithTag("chat-field").assertIsFocused()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun morphDoesNotCoverTheTerminalBeforeChatIsVisible() {
        lateinit var root: View
        rule.setContent {
            val view = LocalView.current
            SideEffect { root = view }
            Box(Modifier.fillMaxSize().background(Color.Green)) {
                val bounds = remember { ChatModeBounds().apply { anchor = Rect(0f, 0f, 48f, 48f) } }
                ChatModeLayer(chatShown.value, bounds) { Box(Modifier.fillMaxSize().background(Color.Blue)) }
            }
        }
        fun center(): Color = rule.runOnIdle {
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            Color(bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)).also { bitmap.recycle() }
        }
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { chatShown.value = true }
        rule.mainClock.advanceTimeBy(128)
        assertTrue("Terminal remains visible while the curtain expands", center().green > 0.35f)
        rule.mainClock.advanceTimeBy(480)
        assertEquals(Color.Blue, center())
        rule.runOnIdle { chatShown.value = false }
        rule.mainClock.advanceTimeBy(224)
        assertTrue("Terminal is visible once the chat fades out", center().green > 0.35f)
    }

    private fun setContent() {
        val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
        val info = mutableStateOf(ScreenInfo())
        val sink = object : TerminalSink {
            override fun key(code: Int, ctrl: Boolean, alt: Boolean, shift: Boolean) = Unit
            override fun bytes(bytes: ByteArray) = Unit
            override fun paste(text: String) = Unit
        }
        rule.setContent {
            RexTheme {
                val bounds = remember { ChatModeBounds().apply { anchor = Rect(0f, 0f, 48f, 48f) } }
                val controls = remember { TerminalControls(sink, StickyModifiers()) }
                ChatCurtainLayout(chatShown.value, terminal = {
                    Box(Modifier.fillMaxSize().testTag("terminal-area"))
                }, input = {
                    Box(Modifier.testTag("terminal-input")) {
                        InputPanel(
                            blockId = null, model = model, controls = controls, info = info,
                            isClaude = false, working = false, directTyping = false, hint = "Run a command…",
                            onPaste = {}, onToggleTyping = {}, composerFocus = inputFocus,
                            waiting = "Chat view is open".takeIf { chatShown.value },
                            covered = chatShown.value, modeBounds = bounds,
                        )
                    }
                }, curtain = {
                    ChatModeLayer(chatShown.value, bounds,
                        modifier = Modifier.testTag("chat-curtain").onGloballyPositioned { curtain = it },
                        composer = {
                            Box(Modifier.fillMaxWidth().height(144.dp).testTag("chat-composer")
                                .onGloballyPositioned { composer = it }) {
                                BasicTextField("", {}, Modifier.focusRequester(chatFocus).testTag("chat-field"),
                                    enabled = chatShown.value)
                            }
                        },
                    ) { }
                })
            }
        }
    }
}
