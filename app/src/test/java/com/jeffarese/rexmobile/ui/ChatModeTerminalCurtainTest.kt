package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class ChatModeTerminalCurtainTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun gridNeverResizesDuringModeSwitchesOrComposerGrowth() = assertCurtain(terminalHeightChanges = false)

    @Test
    fun changedTerminalHeightAppliesOnceAfterCurtainExit() = assertCurtain(terminalHeightChanges = true)

    private fun assertCurtain(terminalHeightChanges: Boolean) {
        val chatShown = mutableStateOf(false)
        val composer = mutableStateOf(144.dp)
        val input = mutableStateOf(80.dp)
        val heights = mutableListOf<Int>()
        var availableHeight = 0
        rule.setContent {
            val bounds = remember { ChatModeBounds() }
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { availableHeight = it.height }) {
                    Box(Modifier.fillMaxSize().terminalCurtain(chatShown.value, bounds)) {
                        // Measure inside the curtain modifier, where PaneSwipe lays out its viewport.
                        Spacer(Modifier.fillMaxSize().onSizeChanged { heights += it.height })
                    }
                    ChatModeLayer(chatShown.value, bounds) { }
                }
                AnimatedContent(chatShown.value, transitionSpec = chatInputTransition()) { shown ->
                    Spacer(Modifier.fillMaxWidth().height(if (shown) composer.value else input.value))
                }
            }
        }

        rule.mainClock.autoAdvance = false
        val initial = rule.runOnIdle {
            heights.last().also {
                heights.clear()
                heights += it
            }
        }
        fun assertUnchangedFor(frames: Int) {
            repeat(frames) {
                rule.mainClock.advanceTimeByFrame()
                rule.runOnIdle { assertEquals(listOf(initial), heights) }
            }
        }

        rule.runOnIdle { chatShown.value = true }
        assertUnchangedFor(40)
        rule.runOnIdle {
            assertTrue(availableHeight < initial)
            composer.value = 216.dp
            if (terminalHeightChanges) input.value = 112.dp
        }
        assertUnchangedFor(4)
        rule.runOnIdle { chatShown.value = false }
        if (!terminalHeightChanges) {
            assertUnchangedFor(30)
            rule.runOnIdle { input.value = 112.dp }
            repeat(4) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() }
        } else {
            assertUnchangedFor(Motion.CHAT_CLOSE_MS / 16)
            repeat(10) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() }
        }
        rule.runOnIdle {
            assertTrue(availableHeight < initial)
            assertEquals(listOf(initial, availableHeight), heights)
        }
    }
}
