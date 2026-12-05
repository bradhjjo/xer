package com.jeffarese.rexmobile.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class SideChatSheetTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun sendsOneQuestionShowsTheReplyAndCloses() {
        val questionText = "1. 재동기화해, 2. 버려"
        val submitted = AtomicReference<String>()
        val answer = CompletableDeferred<String>()
        rule.setContent {
            RexTheme {
                val scope = rememberCoroutineScope()
                val state = remember { SideChatState(scope).apply { open = true } }
                if (state.open) SideChatSheet(state, enabled = true) {
                    state.send { question ->
                        submitted.set(question)
                        Result.success(answer.await())
                    }
                }
            }
        }
        rule.onNodeWithText("Side chat").assertIsDisplayed()
        rule.onNodeWithText("Ask about this without adding to the session.").assertIsDisplayed()
        val send = rule.onNodeWithContentDescription("Send side question")
        send.assertIsNotEnabled()
        rule.onNodeWithText("Type or hold to talk").performTextInput(questionText)
        send.assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        waitUntil { submitted.get() != null }
        assertEquals(questionText, submitted.get())
        rule.onNodeWithText("Waiting for Claude…").assertIsDisplayed()
        val text = rule.onNodeWithText(questionText).assertIsDisplayed().getUnclippedBoundsInRoot()
        val bubble = rule.onNodeWithTag("side-chat-user-bubble").getUnclippedBoundsInRoot()
        val conversation = rule.onNodeWithTag("side-chat-conversation").getUnclippedBoundsInRoot()
        assertEquals(text.right - text.left + 20.dp, bubble.right - bubble.left)
        assertEquals(conversation.right - 16.dp, bubble.right)
        assertTrue(bubble.left > conversation.left + 16.dp)
        send.assertIsNotEnabled()
        answer.complete("2야.")
        waitUntil { rule.onAllNodesWithText("2야.").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("2야.").assertIsDisplayed()
        rule.onNodeWithContentDescription("Close side chat").performSemanticsAction(SemanticsActions.OnClick)
        waitUntil { rule.onAllNodesWithText("Side chat").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun emptyWaitingAndReplyCrossFadeMidTransition() {
        val answer = CompletableDeferred<String>()
        rule.setContent {
            RexTheme {
                val scope = rememberCoroutineScope()
                val state = remember { SideChatState(scope).apply { open = true } }
                if (state.open) SideChatSheet(state, enabled = true) {
                    state.send { Result.success(answer.await()) }
                }
            }
        }
        rule.onNodeWithText("Ask about this without adding to the session.").assertIsDisplayed()
        val send = rule.onNodeWithContentDescription("Send side question")
        rule.onNodeWithText("Type or hold to talk").performTextInput("what is 1+1")
        send.assertIsEnabled()

        rule.mainClock.autoAdvance = false
        send.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(Motion.FADE_MS / 2L)
        rule.onNodeWithText("Ask about this without adding to the session.").assertExists()
        rule.onNodeWithText("Waiting for Claude…").assertExists()

        rule.mainClock.advanceTimeBy(Motion.SIZE_MS + 64L)
        rule.onNodeWithText("Ask about this without adding to the session.").assertDoesNotExist()
        rule.onNodeWithText("Waiting for Claude…").assertExists()

        answer.complete("2야.")
        shadowOf(Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(Motion.FADE_MS / 2L)
        rule.onNodeWithText("Waiting for Claude…").assertExists()
        rule.onNodeWithText("2야.").assertExists()

        rule.mainClock.advanceTimeBy(Motion.SIZE_MS + 64L)
        rule.onNodeWithText("Waiting for Claude…").assertDoesNotExist()
        rule.onNodeWithText("2야.").assertExists()
    }

    private fun waitUntil(condition: () -> Boolean) = rule.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }
}
