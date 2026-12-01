package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.QuestionTab
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import com.jeffarese.rexmobile.terminal.ScreenReader
import org.junit.Assert.assertEquals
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
    fun toolSpecificSubjectShowsPathInsteadOfDiff() {
        val p = permission("Yes", "No")
        for ((header, title) in listOf(
            "Edit file" to "Edit wants to change:", "Create file" to "Write wants to create:",
            "Fetch URL" to "Web Fetch wants to open:",
        )) {
            val a = chatApproval(p.copy(context = listOf(header, "test.txt", "1 file contents")), null)!!
            assertEquals(title, a.title)
            assertEquals("test.txt", a.subject)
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
    fun recoversBashContextFromRiskNoticeOnlyForTheSameMenu() {
        val rule = "─".repeat(58)
        val dashed = "╌".repeat(58)
        val lines = listOf(rule, " Bash command", " Run tests", dashed, " npm test", dashed,
            " This command requires approval", "", " Do you want to proceed?", " ❯ 1. Yes", "   2. No", "", " Esc to cancel")
        val raw = ScreenReader.read(lines, -1).prompt!!
        assertEquals(emptyList<String>(), raw.context)
        assertEquals(listOf("Bash command", "npm test"), approvalContext(raw, lines))
        assertEquals(emptyList<String>(), approvalContext(raw.copy(options = raw.options.reversed()), lines))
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
    private val chosen = mutableListOf<PromptOption>()

    private fun show() {
        rule.setContent {
            RexTheme {
                Box(Modifier.fillMaxSize()) {
                    BottomOverlay(info, live.value, null, { false }, {}, { _, o -> chosen += o },
                        promptsOnly = true, chatApprovalsOnly = true, claudeApprovals = true, chatToolName = "Bash",
                        chatCanChoose = { immediatelyLive })
                }
            }
        }
        rule.mainClock.advanceTimeBy(650)
    }

    @Test
    fun showsExtraPillAndBecomesSingleUseUntilPromptChanges() {
        show()
        rule.onNodeWithText("Bash wants to run:").assertIsDisplayed()
        rule.onNodeWithText("npm test").assertIsDisplayed()
        rule.onNodeWithText(ALWAYS).assertDoesNotExist()
        rule.onNodeWithText(AUTO).assertIsDisplayed()
        val deny = rule.onNodeWithText(DENY)
        deny.performClick()
        rule.mainClock.advanceTimeBy(2000)
        deny.performClick()
        assertEquals(listOf(p.options.last()), chosen)
        val q = permission("No", "Yes", context = listOf("Bash command", "ls"))
        info.value = ScreenInfo(prompt = q)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(650)
        deny.performClick()
        assertEquals(listOf(p.options.last(), q.options.first()), chosen)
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
    fun missingOrElidedContextUsesPromptCard() {
        info.value = ScreenInfo(prompt = p.copy(context = emptyList()))
        show()
        rule.onNodeWithText("Do you want to proceed?").assertIsDisplayed()
        rule.onNodeWithText(ONCE).assertDoesNotExist()
        info.value = ScreenInfo(prompt = p.copy(context = listOf("Bash command", "npm test", "…")))
        rule.waitForIdle()
        rule.onNodeWithText("Do you want to proceed?").assertIsDisplayed()
        rule.onNodeWithText(ONCE).assertDoesNotExist()
    }

    @Test
    fun unrecognizedMenusKeepTheirOriginalOptions() {
        info.value = ScreenInfo(prompt = p.copy(question = "Pick one"))
        show()
        rule.onNodeWithText("Pick one").assertIsDisplayed()
        rule.onNodeWithText(DENY).assertDoesNotExist()
        rule.onNodeWithText("No").performClick()
        assertEquals(listOf(p.options.last()), chosen)
    }
}
