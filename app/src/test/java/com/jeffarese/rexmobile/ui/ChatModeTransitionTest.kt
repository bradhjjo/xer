package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
@OptIn(ExperimentalTestApi::class)
class ChatModeTransitionTest {
    private val durationScale = mutableFloatStateOf(1f)
    @get:Rule val rule = createComposeRule(effectContext = object : MotionDurationScale {
        override val scaleFactor get() = durationScale.floatValue
    })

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
    fun focusPullReversesFromItsCurrentProgressAndSettlesAtBothEnds() {
        lateinit var mode: ChatModeMotion
        rule.setContent {
            val motion = rememberChatModeMotion(chatShown.value, false)
            SideEffect { mode = motion }
            Box(Modifier.fillMaxSize().terminalControlsFade(motion.progress))
        }
        rule.mainClock.autoAdvance = false
        fun progress() = rule.runOnIdle { mode.progress.value }
        fun toggle(shown: Boolean) = rule.runOnIdle {
            chatShown.value = shown
            Snapshot.sendApplyNotifications()
        }
        fun advanceFrames(count: Int) {
            repeat(count) {
                rule.mainClock.advanceTimeByFrame()
                rule.waitForIdle()
            }
        }

        assertEquals(0f, progress())
        toggle(true)
        advanceFrames(10)
        val opening = progress()
        assertTrue("Opening progress was $opening", opening > 0f && opening < 1f)

        toggle(false)
        advanceFrames(2)
        assertEquals(opening, progress(), 0.12f)
        advanceFrames(9)
        val closing = progress()
        assertTrue("Closing progress was $closing after opening to $opening", closing > 0f && closing < opening)

        toggle(true)
        advanceFrames(2)
        assertEquals(closing, progress(), 0.12f)
        advanceFrames(Motion.CHAT_OPEN_MS / 16 + 6)
        assertEquals(1f, progress())

        toggle(false)
        advanceFrames(Motion.CHAT_CLOSE_MS / 16 + 6)
        assertEquals(0f, progress())
        assertTrue(rule.runOnIdle { !mode.mounted })
    }

    @Test
    fun disabledAnimationsSwitchWithoutIntermediateProgress() {
        durationScale.floatValue = 0f
        lateinit var mode: ChatModeMotion
        rule.setContent {
            val motion = rememberChatModeMotion(chatShown.value, false)
            SideEffect { mode = motion }
            Box(Modifier.fillMaxSize().terminalControlsFade(motion.progress))
        }
        rule.runOnIdle { chatShown.value = true }
        rule.runOnIdle {
            assertEquals(1f, mode.progress.value)
            assertEquals(1f, mode.reveal.value)
        }
        rule.runOnIdle { chatShown.value = false }
        rule.runOnIdle {
            assertEquals(0f, mode.progress.value)
            assertEquals(0f, mode.reveal.value)
            assertTrue(!mode.mounted)
        }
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
                val bounds = remember { ChatModeBounds() }
                val controls = remember { TerminalControls(sink, StickyModifiers()) }
                ChatCurtainLayout(chatShown.value, terminal = {
                    Box(Modifier.fillMaxSize().testTag("terminal-area"))
                }, input = {
                    Box(Modifier.testTag("terminal-input")) {
                        InputPanel(
                            pane = null, model = model, controls = controls, info = info,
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
