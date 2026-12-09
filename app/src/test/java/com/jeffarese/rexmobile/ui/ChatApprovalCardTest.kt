package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import com.jeffarese.rexmobile.terminal.AnswerDelivery
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.QuestionTab
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import com.jeffarese.rexmobile.terminal.ScreenReader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val ONCE = "Allow once"
private const val ALWAYS = "Always allow for this session"
private const val DENY = "Deny"
private const val AUTO = "Yes, and switch to auto mode · auto mode handles these prompts for you"
private const val NO = "No, and tell Claude what to do differently (esc)"

private fun permission(vararg labels: String, context: List<String> = listOf("Bash command", "npm test")) = ScreenPrompt(
    ScreenPrompt.Kind.MENU, "Do you want to proceed?",
    labels.mapIndexed { index, label -> PromptOption(index + 1, label, selected = index == 0) }, context,
)

class ChatApprovalMappingTest {
    @Test
    fun oneTimeApprovalAndDenialFollowMeaningWithoutReordering() {
        val p = permission(AUTO, NO, "Yes", ALWAYS)
        val a = chatApproval(p, null)!!
        assertEquals(listOf(AUTO, DENY, ONCE, ALWAYS), a.actions.map { it.label })
        assertEquals(p.options, a.actions.map { it.option })
        assertEquals(listOf(false, false, true, false), a.actions.map { it.primary })
    }

    @Test
    fun aSinglePersistentChoiceRetainsItsOwnLabelAndPosition() {
        val persistent = "Yes, and don't ask again for npm commands in /tmp/project"
        val p = permission("Yes", persistent, AUTO, "No")
        val a = chatApproval(p, null)!!
        assertEquals(listOf(ONCE, persistent, AUTO, DENY), a.actions.map { it.label })
        assertEquals(p.options, a.actions.map { it.option })
        assertEquals(false, a.actions[1].primary)
    }

    @Test
    fun neverRelabelModeChangesOrProjectAccess() {
        val editMode = "Yes, and switch to accept edits for this session"
        val access = "Yes, and always allow access to /tmp from this project"
        val a = chatApproval(permission("Yes", editMode, access, AUTO, "No"), null)!!
        assertEquals(listOf(ONCE, editMode, access, AUTO, DENY), a.actions.map { it.label })
    }

    @Test
    fun unsafeInferenceFallsBackToTheTerminalMenu() {
        val p = permission("Yes", "No")
        assertNull(chatApproval(p.copy(kind = ScreenPrompt.Kind.YES_NO), null))
        assertNull(chatApproval(p.copy(tabs = listOf(QuestionTab("Pick", QuestionTab.State.OPEN))), null))
        assertNull(chatApproval(p.copy(question = "Pick one"), null))
        assertNull(chatApproval(permission("Yes", "Yes, allow once", "No"), null))
        assertNull(chatApproval(permission("Yes please", "No thanks"), null))
        assertNull(chatApproval(p.copy(options = listOf(p.options.first(), p.options.last().copy(hidden = true))), null))
        assertNull(chatApproval(p.copy(context = emptyList()), null))
    }

    @Test
    fun toolSpecificSubjectKeepsBothPathAndBody() {
        val p = permission("Yes", "No")
        for ((header, title) in listOf(
            "Edit file" to "Edit wants to change:", "Create file" to "Write wants to create:",
            "Fetch URL" to "Web Fetch wants to open:",
        )) {
            val a = chatApproval(p.copy(context = listOf(header, "test.txt", "1 file contents")), null)!!
            assertEquals(title, a.title)
            assertEquals("test.txt", a.subject)
            assertEquals("1 file contents", a.additionalContext)
        }
        val a = chatApproval(p.copy(context = listOf("MCP tool", "search")), "MCP")!!
        assertEquals("Tool wants approval:", a.title)
        assertEquals("search", a.subject)
    }

    @Test
    fun missingOrElidedScreenContextFallsBackEvenWithAKnownRunningTool() {
        val contexts = listOf(
            emptyList(), listOf("Bash command"), listOf("Bash command", " "),
            listOf("Bash command", "npm test", "…"), listOf("Bash command", "npm test && …"),
            listOf("Bash command", "npm test && ..."), listOf("Edit file", "/work/…/test.txt"),
            listOf("Create file", "test.txt", "…"),
        )
        for (context in contexts) assertNull(context.toString(), chatApproval(permission("Yes", "No", context = context), "Bash"))
    }

    @Test
    fun noApprovalWhenOptionLabelOrDetailIsElidedOrContextStartsOffScreen() {
        val p = permission("Yes", "Always allow npm …", "No")
        assertNull(chatApproval(p, null))
        val full = permission("Yes", "Always allow npm", "No")
        assertNull(chatApproval(full.copy(options = full.options.map { it.copy(detail = "for /work/…") }), null))
        val dashed = "╌".repeat(58)
        val cropped = ScreenReader.read(listOf(" Bash command", dashed, " npm test", dashed,
            " Do you want to proceed?", " ❯ 1. Yes", "   2. No", "", " Esc to cancel"), -1).prompt!!
        assertFalse(cropped.contextHasTopRule)
        assertNull(chatApproval(cropped, null))
    }

    @Test
    fun recoversBashContextFromRiskNoticeOnlyForTheSameMenu() {
        val rule = "─".repeat(58)
        val dashed = "╌".repeat(58)
        val lines = listOf(rule, " Bash command", " Run tests", dashed, " npm test", dashed,
            " This command requires approval", "", " Do you want to proceed?", " ❯ 1. Yes", "   2. No", "", " Esc to cancel")
        val raw = ScreenReader.read(lines, -1).prompt!!
        assertEquals(emptyList<String>(), raw.context)
        assertEquals(listOf("Bash command", "npm test"), ScreenReader.approvalContext(raw, lines))
        assertEquals(emptyList<String>(), ScreenReader.approvalContext(raw.copy(options = raw.options.reversed()), lines))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class ChatApprovalCardTest {
    @get:Rule val rule = createComposeRule()

    private val p = permission("Yes", AUTO, "No")
    private val info = mutableStateOf(ScreenInfo(prompt = p))
    private val live = mutableStateOf(true)
    private var immediatelyLive = true
    private var accept = true
    private var attempts = 0
    private var reviews = 0
    private var terminalTaps = 0
    private val chosen = mutableListOf<PromptOption>()

    private fun show() {
        rule.setContent {
            RexTheme {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { terminalTaps++ } })
                    ChatCardLayout(Modifier.fillMaxSize(), transcript = { Box(Modifier.fillMaxSize()) }, card = {
                        BottomOverlay(info, live.value, null, { false }, {}, { prompt, o ->
                            attempts++
                            if (accept && prompt.menuKeys(prompt.options.indexOf(o)) != null) {
                                chosen.add(o)
                                CompletableDeferred(AnswerDelivery.SENT)
                            } else null
                        }, mode = BottomOverlayMode.ChatLowerApproval, claudeApprovals = true, chatToolName = "Bash",
                            chatCanChoose = { immediatelyLive }, onReviewInTerminal = { reviews++ },
                            chatWorkingDirectory = "file://studio/home/dev/work/xer")
                    })
                }
            }
        }
        rule.mainClock.advanceTimeBy(650)
    }

    @Test
    fun aQuickDoubleTapSendsOnceAndALostAnswerCanRetryOnTheSameMenu() {
        show()
        rule.onNodeWithText("Bash wants to run:").assertIsDisplayed()
        rule.onNodeWithText("~/work/xer").assertIsDisplayed()
        rule.onNodeWithText("npm test").assertIsDisplayed()
        rule.onNodeWithText(ALWAYS).assertDoesNotExist()
        rule.onNodeWithText(AUTO).assertIsDisplayed()
        val deny = rule.onNodeWithText(DENY)
        val tap = deny.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        rule.runOnIdle { tap(); tap() }
        assertEquals(listOf(p.options.last()), chosen)
        deny.assertIsNotEnabled()
        rule.mainClock.advanceTimeBy(1600)
        deny.assertIsEnabled().performClick()
        assertEquals(listOf(p.options.last(), p.options.last()), chosen)
        val q = permission("No", "Yes", context = listOf("Bash command", "ls"))
        info.value = ScreenInfo(prompt = q)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(650)
        deny.performClick()
        assertEquals(listOf(p.options.last(), p.options.last(), q.options.first()), chosen)
    }

    @Test
    fun bothOverlaysBlockTheSameAnswerUntilDeliveryThenTheFullRetryDelay() {
        val chat = mutableStateOf(true)
        val delivery = CompletableDeferred<AnswerDelivery>()
        rule.setContent { RexTheme {
            val shared = rememberPromptAnswers(info)
            val choose: (ScreenPrompt, PromptOption) -> Deferred<AnswerDelivery> = { _, option -> chosen.add(option); delivery }
            if (chat.value) {
                BottomOverlay(info, true, null, { false }, {}, choose, claudeApprovals = true,
                    answers = shared, onReviewInTerminal = {})
            } else {
                BottomOverlay(info, true, null, { false }, {}, choose, answers = shared)
            }
        } }
        val deny = rule.onNodeWithText(DENY)
        val no = rule.onNodeWithText("No")
        rule.mainClock.advanceTimeBy(600)
        deny.performClick()
        rule.runOnIdle { chat.value = false }
        rule.mainClock.advanceTimeBy(3200)
        no.assertDoesNotExist()
        rule.runOnIdle { chat.value = true }
        deny.assertIsNotEnabled()
        rule.runOnIdle { delivery.complete(AnswerDelivery.SENT); chat.value = false }
        rule.mainClock.advanceTimeBy(1300)
        no.assertDoesNotExist()
        rule.mainClock.advanceTimeBy(650)
        no.assertIsDisplayed().performClick()
        rule.runOnIdle { chat.value = true }
        deny.assertIsNotEnabled()
        assertEquals(listOf(p.options.last(), p.options.last()), chosen)
    }

    @Test
    fun staleCallbacksAndNonLiveTapsNeverChoose() {
        show()
        val deny = rule.onNodeWithText(DENY)
        val oldTap = deny.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        rule.runOnIdle {
            immediatelyLive = false
            oldTap()
            immediatelyLive = true
            info.value = ScreenInfo(prompt = p.copy(context = listOf("Bash command", "ls")))
            oldTap()
        }
        assertEquals(emptyList<PromptOption>(), chosen)
        rule.mainClock.advanceTimeBy(650)
        rule.runOnIdle { oldTap() }
        assertEquals(emptyList<PromptOption>(), chosen)
        live.value = false
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(650)
        deny.assertDoesNotExist()
    }

    @Test
    fun missingOrElidedMaterialOnlyOffersReviewAndAnUnambiguousDenial() {
        info.value = ScreenInfo(prompt = p.copy(context = emptyList()))
        show()
        val review = rule.onNodeWithText("Review in Terminal")
        for (prompt in listOf(info.value.prompt!!, p.copy(context = listOf("Bash command", "npm test", "…")),
            p.copy(options = p.options.map { it.copy(detail = "Very long scope…") }), p.copy(question = "Pick one"))) {
            rule.runOnIdle { info.value = ScreenInfo(prompt = prompt) }
            rule.mainClock.advanceTimeBy(650)
            review.assertIsDisplayed().performClick()
            rule.onNodeWithText(DENY).assertIsDisplayed()
            for (label in listOf(ONCE, "Yes", AUTO)) rule.onNodeWithText(label).assertDoesNotExist()
        }
        assertEquals(4, reviews)
        rule.runOnIdle { info.value = ScreenInfo(prompt = p.copy(context = emptyList(), options = p.options.dropLast(1))) }
        review.assertIsDisplayed()
        rule.onNodeWithText(DENY).assertDoesNotExist()
    }

    @Test
    fun reviewOnlyRejectsAnApprovalEvenIfItIsAccidentallyIncludedInTheFallback() {
        val fallback = unreadableChatApproval(p)
        rule.setContent { RexTheme {
            ChatApprovalCard(null, fallback.copy(actions = fallback.actions + ChatApproval.Action(ONCE, p.options.first())),
                onChoose = { chosen.add(it) }, onReviewInTerminal = { reviews++ }, onCollapse = {})
        } }
        rule.onNodeWithText(ONCE).assertDoesNotExist()
        rule.onNodeWithText("Review in Terminal").performClick()
        rule.onNodeWithText(DENY).performClick()
        assertEquals(1, reviews)
        assertEquals(listOf(p.options.last()), chosen)
    }

    @Test
    fun fullCommandAndLongOptionDetailAreScrollableWithoutTextClipping() {
        val command = "npm test\n".repeat(60) + "COMMAND_END"
        val label = "Always allow in directory ".repeat(10) + "LABEL_END"
        val detail = "Scope: workspace and children ".repeat(10) + "DETAIL_END"
        info.value = ScreenInfo(prompt = permission("Yes", label, "No", context = listOf("Bash command", command)).let {
            it.copy(options = it.options.map { option -> if (option.label == label) option.copy(detail = detail) else option })
        })
        show()
        for (text in listOf(command, label, detail)) {
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText(text, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertFalse("${text.takeLast(20)}: width=${layout.didOverflowWidth}, height=${layout.didOverflowHeight}, " +
                "${layout.size}, ${layout.layoutInput.constraints}, ${layout.lineCount} lines", layout.hasVisualOverflow)
        }
        rule.onNodeWithText(DENY).performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf("No"), chosen.map { it.label })
    }

    @Test
    fun anUnsendableMenuDoesNotBecomeAnsweredAndCanRecoverOnTheSameCard() {
        val unsendable = p.copy(options = p.options.map { it.copy(number = null, selected = false) })
        info.value = ScreenInfo(prompt = unsendable)
        show()
        val deny = rule.onNodeWithText(DENY)
        deny.performClick().assertIsEnabled()
        assertEquals(1, attempts)
        assertEquals(emptyList<PromptOption>(), chosen)
        rule.runOnIdle { info.value = ScreenInfo(prompt = unsendable.copy(options = unsendable.options.map {
            it.copy(selected = it.label == "Yes")
        })) }
        // Rejected enqueue also leaves the same menu available for a later tap.
        accept = false
        deny.performClick().assertIsEnabled()
        accept = true
        deny.performClick().assertIsNotEnabled()
        assertEquals(listOf(unsendable.options.last()), chosen)
    }

    @Test
    fun collapsedCardShieldsTheEntireBottomBandFromTerminalTouches() {
        show()
        rule.onNodeWithContentDescription("Hide the answers").performClick()
        rule.mainClock.advanceTimeBy(650)
        val chip = rule.onNodeWithContentDescription("Show the answers").getUnclippedBoundsInRoot()
        val y = with(rule.density) { ((chip.top + chip.bottom) / 2).toPx() }
        rule.onRoot().performTouchInput {
            click(Offset(2f, y))
            click(Offset(width - 2f, y))
        }
        assertEquals(0, terminalTaps)
        rule.onNodeWithText(DENY).assertDoesNotExist()
        rule.onNodeWithText("Do you want to proceed?").performClick()
        rule.onNodeWithText(DENY).assertIsDisplayed()
    }
}
