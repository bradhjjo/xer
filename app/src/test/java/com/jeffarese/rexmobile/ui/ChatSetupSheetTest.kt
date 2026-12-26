package com.jeffarese.rexmobile.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.chat.ChatAvailability
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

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

    @Test fun failedChildThenNullForegroundOffersRetryWithinThreeHealthChecks() {
        val rex = FakeRex("install")
        rex.block("install").process = "bash"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val host = HostConnection(HostConfig(label = "Studio", url = "https://studio.test"), rex, scope) {}
        val checks = AtomicInteger()
        try {
            host.connect()
            rule.waitUntil(5_000) { host.state.value.blocks["install"]?.process == "bash" }
            rule.setContent {
                RexTheme {
                    ChatSetupSheet("Studio", check = {
                        checks.incrementAndGet()
                        ChatAvailability.NotInstalled
                    }, install = { "install" },
                        exited = { host.state.value.blocks[it]?.exited == true },
                        onReady = { error("The feed is still missing") }, onDismiss = {})
                }
            }
            rule.onNodeWithText("Install on Studio").performSemanticsAction(SemanticsActions.OnClick)
            rule.onNodeWithText("Waiting for chat…").assertIsNotEnabled()

            val control = rex.controls.single()
            control.blockEvent("install", "child_exited", buildJsonObject {
                put("exit_code", 7)
                put("error", "exit status 7")
            })
            control.blockEvent("install", "process_changed", buildJsonObject {
                put("generation", 2)
                put("foreground", JsonNull)
            })
            rule.waitUntil(5_000) { host.state.value.blocks.getValue("install").process == null }
            val checksAtExit = checks.get()
            rule.mainClock.advanceTimeBy(6_500)
            rule.onNodeWithText("Retry on Studio").assertIsEnabled()
            assertTrue(checks.get() - checksAtExit in 1..3)

            control.blockEvent("install", "process_changed", buildJsonObject {
                put("generation", 3)
                putJsonObject("foreground") { put("name", "sh"); put("pid", 2) }
            })
            rule.waitUntil(5_000) { host.state.value.blocks.getValue("install").process == "sh" }
            assertFalse(host.state.value.blocks.getValue("install").exited)
        } finally {
            host.disconnect()
            scope.cancel()
        }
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
