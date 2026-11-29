package com.jeffarese.rexmobile.ui

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class CommandPaletteUiTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun resultsCrossFadeAndCommandActionRunsOnlyAfterExit() {
        var shown by mutableStateOf(true)
        var dismissed = false
        var actionRan = false
        val commands = listOf(
            PaletteCommand("settings", "Settings") { actionRan = true },
            PaletteCommand("reconnect", "Reconnect hosts") {},
        )
        rule.mainClock.autoAdvance = false
        rule.setContent {
            RexTheme {
                val visibility = remember { MutableTransitionState(false) }
                if (shown || visibility.currentState || visibility.targetState) {
                    CommandPalette(
                        commands = commands,
                        shown = shown,
                        visibility = visibility,
                        onDismiss = {
                            dismissed = true
                            shown = false
                        },
                    )
                }
            }
        }
        // Enter animation is in flight before ENTER_MS elapses.
        rule.mainClock.advanceTimeBy(Motion.ENTER_MS / 2L)
        rule.onNodeWithText("Settings").assertExists()
        rule.mainClock.advanceTimeBy(Motion.ENTER_MS.toLong())
        rule.onNodeWithText("Settings").assertIsDisplayed()

        // Filtering to an empty list cross-fades results -> "No matches".
        rule.onNode(hasSetTextAction()).performTextInput("zzz")
        rule.mainClock.advanceTimeBy(Motion.FADE_MS / 2L)
        rule.onNodeWithText("Settings").assertExists()
        rule.onNodeWithText("No matches").assertExists()
        rule.mainClock.advanceTimeBy(Motion.SIZE_MS.toLong())
        rule.onNodeWithText("Settings").assertDoesNotExist()
        rule.onNodeWithText("No matches").assertIsDisplayed()

        // Selecting a command waits for the 160ms exit animation before invoking onDismiss and the action.
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.mainClock.advanceTimeBy(Motion.SIZE_MS.toLong())
        rule.onNodeWithText("Settings").performClick()
        rule.mainClock.advanceTimeBy(Motion.FADE_MS / 2L)
        assertFalse(dismissed)
        assertFalse(actionRan)
        rule.onNodeWithText("Settings").assertExists()

        rule.mainClock.advanceTimeBy(Motion.FADE_MS.toLong())
        rule.waitForIdle()
        assertTrue(dismissed)
        assertTrue(actionRan)
        rule.onNodeWithText("Settings").assertDoesNotExist()
    }
}
