package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class ChatModeTransitionTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun closingChatSettlesTheTerminalHeightBeforeATallerComposerExits() =
        assertTerminalHeightSettlesEarly(chatHeight = 144.dp, inputHeight = 80.dp)

    @Test
    fun outgoingComposerCanShrinkWithoutAddingATerminalRow() =
        assertTerminalHeightSettlesEarly(chatHeight = 80.dp, inputHeight = 80.dp, outgoingHeight = 32.dp)

    private fun assertTerminalHeightSettlesEarly(chatHeight: Dp, inputHeight: Dp, outgoingHeight: Dp = chatHeight) {
        val chatShown = mutableStateOf(true)
        rule.setContent {
            // Same weighted sibling layout as TerminalScreen, with fixed content and insets.
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth().testTag("terminal-area"))
                AnimatedContent(chatShown.value, transitionSpec = chatInputTransition()) { shown ->
                    val height = if (!shown) inputHeight else if (chatShown.value) chatHeight else outgoingHeight
                    Spacer(Modifier.fillMaxWidth().height(height))
                }
            }
        }
        fun terminalHeight() = rule.onNodeWithTag("terminal-area").getUnclippedBoundsInRoot().height

        rule.mainClock.autoAdvance = false
        val initial = terminalHeight()
        val target = initial + chatHeight - inputHeight
        rule.runOnIdle { chatShown.value = false }
        val heights = buildList {
            add(initial)
            // Sample past the 360 ms morph and the disposal of the outgoing input content.
            repeat(30) {
                rule.mainClock.advanceTimeByFrame()
                add(terminalHeight())
            }
        }

        assertEquals("Viewport must reach its final height before the input fade ends", target, heights[4])
        val final = heights.last()
        assertEquals(target, final)
        assertTrue("Viewport must never grow beyond its final height: $heights", heights.all { it <= final })
        val changes = heights.zipWithNext().count { (a, b) -> a != b }
        assertTrue("Viewport must resize at most once: $heights", changes <= 1)
    }
}
