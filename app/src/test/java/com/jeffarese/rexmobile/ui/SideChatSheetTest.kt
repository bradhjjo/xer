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
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.terminal.SideAsk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
                        submitted.set(question.text)
                        Result.success(answer.await())
                    }
                }
            }
        }
        rule.onNodeWithText("Side chat").assertIsDisplayed()
        rule.onNodeWithText("Ask about this without adding to the session.").assertIsDisplayed()
        val send = rule.onNodeWithContentDescription("Send side question")
        send.assertIsNotEnabled()
        rule.onNode(hasSetTextAction()).performTextInput(questionText)
        send.assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        waitUntil { submitted.get() != null }
        assertEquals(questionText, submitted.get())
        rule.onNodeWithContentDescription("Waiting for Claude…").assertIsDisplayed()
        val text = rule.onNodeWithText(questionText).assertIsDisplayed().getUnclippedBoundsInRoot()
        val bubble = rule.onNodeWithTag("side-chat-user-bubble").getUnclippedBoundsInRoot()
        val conversation = rule.onNodeWithTag("side-chat-conversation").getUnclippedBoundsInRoot()
        assertEquals(text.right - text.left + 28.dp, bubble.right - bubble.left)
        assertEquals(conversation.right - 16.dp, bubble.right)
        assertTrue(bubble.left > conversation.left + 16.dp)
        rule.onNodeWithContentDescription("Stop side question").assertIsDisplayed()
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
        rule.onNode(hasSetTextAction()).performTextInput("what is 1+1")
        send.assertIsEnabled()

        rule.mainClock.autoAdvance = false
        send.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(Motion.FADE_MS / 2L)
        rule.onNodeWithText("Ask about this without adding to the session.").assertExists()
        rule.onNodeWithContentDescription("Waiting for Claude…").assertExists()

        rule.mainClock.advanceTimeBy(Motion.SIZE_MS + 64L)
        rule.onNodeWithText("Ask about this without adding to the session.").assertDoesNotExist()
        rule.onNodeWithContentDescription("Waiting for Claude…").assertExists()

        answer.complete("2야.")
        shadowOf(Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(Motion.FADE_MS / 2L)
        rule.onNodeWithContentDescription("Waiting for Claude…").assertExists()
        rule.onNodeWithText("2야.").assertExists()

        rule.mainClock.advanceTimeBy(Motion.SIZE_MS + 64L)
        rule.onNodeWithContentDescription("Waiting for Claude…").assertDoesNotExist()
        rule.onNodeWithText("2야.").assertExists()
    }

    @Test
    fun aBtwMessageInChatOpensTheSideChatInsteadOfBeingSent() {
        val pane = PaneChatState().apply { draft = "/btw 왜 테스트해?" }
        val host = HostConfig(label = "fake", url = "https://fake.test")
        val scope = CoroutineScope(SupervisorJob())
        val input = ChatPaneInput(null, HostConnection(host, FakeRex(), scope) {}, pane, true, PaneSwitchState(), "claude") {}
        val answer = CompletableDeferred<String>()
        lateinit var side: SideChatState
        rule.setContent {
            RexTheme {
                val asking = rememberCoroutineScope()
                side = remember { SideChatState(asking) }
                ChatComposer(pane, enabled = true, working = true, stopEnabled = false, onStop = {}, input = input, isClaude = true,
                    onSideQuestion = { side.start(it) { Result.success(answer.await()) } })
                if (side.open) SideChatSheet(side, enabled = true) {}
            }
        }
        rule.onNodeWithContentDescription("Send chat message").performSemanticsAction(SemanticsActions.OnClick)
        waitUntil { rule.onAllNodesWithText("Side chat").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("왜 테스트해?").assertIsDisplayed()
        assertEquals("", pane.draft)
        assertEquals(null, pane.error)
        assertTrue(pane.queuedMessages.isEmpty())
        answer.complete("이유는 **둘**이야.")
        waitUntil { rule.onAllNodesWithText("이유는 둘이야.").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Copy side reply").assertIsDisplayed()
        scope.cancel()
    }

    @Test
    fun onlyABtwCommandIsASideQuestion() {
        assertEquals("why?", sideQuestion("/btw why?"))
        assertEquals("a\nb", sideQuestion(" /btw\na\nb "))
        assertEquals("", sideQuestion("/btw"))
        assertEquals(null, sideQuestion("/btwx why?"))
        assertEquals(null, sideQuestion("what does /btw do?"))
    }

    @Test
    fun stoppingAnswersTheQuestionAndAllowsTheNext() {
        lateinit var state: SideChatState
        rule.setContent {
            val scope = rememberCoroutineScope()
            state = remember { SideChatState(scope) }
        }
        rule.runOnIdle { assertTrue(state.start("one") { CompletableDeferred<Result<String>>().await() }) }
        rule.runOnIdle { assertEquals(false, state.start("two") { Result.success("no") }) }
        rule.runOnIdle { state.stop() }
        waitUntil { !state.pending }
        assertEquals("Stopped.", state.messages.single().reply?.exceptionOrNull()?.message)
        rule.runOnIdle { assertTrue(state.start("two") { Result.success("yes") }) }
    }

    @Test
    fun theMenuStartsSwitchesAndDeletesSideChats() {
        val asked = mutableListOf<SideAsk>()
        lateinit var state: SideChatState
        rule.setContent {
            RexTheme {
                val scope = rememberCoroutineScope()
                state = remember { SideChatState(scope).apply { open = true } }
                SideChatSheet(state, enabled = true) {}
            }
        }
        fun ask(question: String) {
            rule.runOnIdle { state.start(question) { asked += it; Result.success("re: $question") } }
            waitUntil { !state.pending }
        }
        fun menu(item: String) {
            rule.onNodeWithContentDescription("Side chat menu").performSemanticsAction(SemanticsActions.OnClick)
            rule.onNode(hasText(item) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
            rule.waitForIdle()
        }
        ask("first")
        ask("second")
        menu("New side chat")
        rule.onNodeWithText("Ask about this without adding to the session.").assertIsDisplayed()
        ask("other")
        rule.onNodeWithText("re: first").assertDoesNotExist()
        menu("first")
        rule.onNodeWithText("re: first").assertIsDisplayed()
        ask("third")
        assertEquals(listOf(
            SideAsk("first", fresh = true), SideAsk("second"), SideAsk("other", fresh = true),
            // Claude forgot this chat when the other one began.
            SideAsk("third", listOf("first" to "re: first", "second" to "re: second"), fresh = true),
        ), asked)
        menu("Delete side chat")
        rule.onNodeWithText("re: other").assertIsDisplayed()
        menu("Delete side chat")
        assertTrue(state.chats.all.isEmpty())
        rule.onNodeWithText("Ask about this without adding to the session.").assertIsDisplayed()
    }

    @Test
    fun aReplyLandsInItsOwnSideChat() {
        val answer = CompletableDeferred<String>()
        lateinit var state: SideChatState
        rule.setContent {
            val scope = rememberCoroutineScope()
            state = remember { SideChatState(scope) }
        }
        rule.runOnIdle {
            state.start("slow") { Result.success(answer.await()) }
            state.new()
            assertEquals(false, state.start("early") { Result.success("no") })
        }
        answer.complete("done")
        waitUntil { !state.pending }
        assertTrue(state.messages.isEmpty())
        assertEquals("done", state.chats.all.single().messages.single().reply?.getOrNull())
    }

    private fun waitUntil(condition: () -> Boolean) = rule.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }
}
