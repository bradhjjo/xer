package com.jeffarese.rexmobile.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import com.jeffarese.rexmobile.chat.ChatAvailability
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w384dp-h832dp-495dpi")
class ChatSetupSheetTest {
    @get:Rule val rule = createComposeRule()

    @Test fun explicitInstallOpensOneTabAndHealthAdvancesToChat() {
        var attempts = 0
        var ready = false
        rule.setContent {
            RexTheme {
                ChatSetupSheet("Studio", check = {
                    if (attempts > 0) ChatAvailability.Ready else ChatAvailability.NotInstalled
                }, install = { attempts++; "install-pane" }, exited = { false }, onReady = { ready = true }, onDismiss = {})
            }
        }
        rule.onNodeWithText(CHAT_INSTALL_COMMAND).assertIsDisplayed()
        rule.onNodeWithText("Copy command").assertIsDisplayed()
        rule.runOnIdle { assertEquals(0, attempts) }
        rule.onNodeWithText("Install on Studio").performSemanticsAction(SemanticsActions.OnClick)
        rule.runOnIdle {
            assertEquals(1, attempts)
            assertTrue(ready)
        }
    }

    @Test fun aTabFailureOffersRetry() {
        var attempts = 0
        rule.setContent {
            RexTheme {
                ChatSetupSheet("Studio", check = { ChatAvailability.NotInstalled }, install = {
                    attempts++
                    if (attempts == 1) error("Couldn’t open the install tab.")
                    "install-pane"
                }, exited = { false }, onReady = {}, onDismiss = {})
            }
        }
        rule.onNodeWithText("Install on Studio").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Couldn’t open the install tab.").assertExists()
        rule.onNodeWithText("Retry on Studio").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Waiting for chat…").assertIsNotEnabled()
        rule.runOnIdle { assertEquals(2, attempts) }
    }

    @Test fun oldRexShowsUpdateWithoutEnablingInstall() {
        rule.setContent {
            RexTheme {
                ChatSetupSheet("Studio", check = { ChatAvailability.UpdateRex }, install = { error("Install unavailable") },
                    exited = { false }, onReady = {}, onDismiss = {})
            }
        }
        rule.onNodeWithText("Update Rex on this host to use chat.").assertIsDisplayed()
        rule.onNodeWithText("Install on Studio").assertIsNotEnabled()
    }

    @Test fun exitedTabAllowsHealthToSettleThenReportsFailure() = runBlocking {
        var checks = 0
        assertFalse(awaitChatInstall({ checks++; ChatAvailability.NotInstalled }, { true }, {}))
        assertEquals(3, checks)
        checks = 0
        assertTrue(awaitChatInstall({
            if (++checks == 2) ChatAvailability.Ready else ChatAvailability.NotInstalled
        }, { true }, {}))
    }
}
