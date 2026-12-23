package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.terminal.view.TestSession
import com.jeffarese.rexmobile.ui.codexFooterModel
import org.junit.Assert.*
import org.junit.Test

class PhoneWidthScreenReaderTest {
    private fun terminal(name: String): TestSession {
        val frame = checkNotNull(javaClass.getResource("/agent-screens/width/$name.vt")).readText().lines()
        val (width, height, x, y, visible) = frame.first().split(' ').map(String::toInt)
        return TestSession(width, height).apply {
            print(buildString {
                frame.drop(1).take(height).forEachIndexed { i, row ->
                    append("\u001b[${i + 1};1H\u001b[0m").append(row)
                }
                append("\u001b[${y + 1};${minOf(x + 1, width)}H\u001b[0m\u001b[?25")
                append(if (visible == 1) 'h' else 'l')
            })
        }
    }

    private fun read(name: String, agent: String) = ScreenReader.read(terminal(name).emulator, agent)

    @Test fun agyModelMenuReadsItsWrappedKeyboardHintAndShortList() {
        for (width in listOf(40, 48, 58, 80, 120)) {
            for (height in listOf(20, 45)) {
                val lines = ScreenReader.visibleLines(terminal("agy-carbon-${width}x$height").emulator)
                val menu = checkNotNull(AgentScreenReader.agyModelMenu(lines)) { "${width}x$height" }
                assertEquals("Gemini Carbon", menu.models[menu.selected])
                assertEquals("medium", menu.efforts[menu.effort])
                assertEquals(1, menu.first)
                assertEquals(7, menu.total)
                assertEquals(if (height == 20) 3 else 7, menu.models.size)
                assertNull(AgentScreenReader.agyModelMenu(lines.map { it.replace("esc Go Back", "esc Cancel") }))
            }
        }
    }

    @Test fun agyModelMenuStillReadsTheNeonEffortSliderAt48And58() {
        for (width in listOf(48, 58)) {
            val lines = ScreenReader.visibleLines(terminal("agy-menu-$width").emulator)
            val menu = checkNotNull(AgentScreenReader.agyModelMenu(lines))
            assertEquals(listOf("low", "medium", "high", "xhigh"), menu.efforts)
        }
    }

    @Test fun agySlashAndApprovalOptionsStayVerifiableAtPhoneWidth() {
        for (width in listOf(48, 58)) {
            assertEquals("/model", read("agy-slash-$width", "antigravity").agentInput)
            val prompt = checkNotNull(read("agy-approval-$width", "antigravity").prompt)
            assertEquals(ScreenPrompt.AgentMenu.AGY_APPROVAL, prompt.agentMenu)
            assertEquals(listOf(RemoteKey.DOWN, RemoteKey.DOWN, RemoteKey.DOWN, RemoteKey.ENTER), prompt.menuKeys(3))
            assertTrue(prompt.options[1].label.endsWith("'bash -c \"echo xer-width-approval > xer-width-probe.txt\"'"))
        }
    }

    @Test fun ompRecognizesItsExactDraftEvenWithAClippedCompletionId() {
        for (width in listOf(48, 58)) {
            val emulator = terminal("omp-exact-$width").emulator
            assertTrue(AgentScreenReader.ompModelCompletion(emulator, "/model openai-codex/gpt-6.2-sol"))
            assertFalse(AgentScreenReader.ompModelCompletion(emulator, "/model openai-codex/gpt-6.3-sol"))
        }
    }

    @Test fun ompOnlyIgnoresWrappedSuggestionsWhileEveryTextCellHasTheSuggestionStyle() {
        for (width in listOf(48, 58)) {
            val session = TestSession(width, 12)
            val rule = "─".repeat(width)
            session.print("$rule\r\n❯ \u001b[38;2;151;134;166mCheck for hidden files using ls -a, then tell\r\n" +
                "  me which files you found.\u001b[0m\r\n$rule\r\n π · ⬢ GPT-6.3 Astra · ◑ med\u001b[2;3H")
            assertEquals("", ScreenReader.read(session.emulator, "omp").agentInput)
            session.print("\u001b[3;3Hme\u001b[2;3H")
            assertTrue(ScreenReader.read(session.emulator, "omp").agentInput.orEmpty().startsWith("Check for"))
        }
    }

    @Test fun codexPermissionsAndStatusPreserveOnlyVisibleInformation() {
        for (width in listOf(48, 58)) {
            assertEquals(ScreenPrompt.AgentMenu.CODEX_PERMISSIONS, read("codex-menu-$width", "codex").prompt?.agentMenu)
            assertEquals("/permissions", read("codex-slash-$width", "codex").agentInput)
            val screen = read("codex-status-$width", "codex")
            assertEquals("", screen.agentInput)
            assertEquals(if (width == 58) "gpt-6.2-sol" to "medium" else null,
                codexFooterModel(checkNotNull(screen.agentFooter)))
        }
    }

    @Test fun claudeKeepsItsExactModelSwitchIdentityWithWrappedBody() {
        for (width in listOf(48, 58)) {
            val prompt = checkNotNull(read("claude-menu-$width", "claude").prompt)
            assertEquals(ScreenPrompt.AgentMenu.CLAUDE_MODEL_SWITCH, prompt.agentMenu)
            assertEquals(listOf("/model haiku", "Haiku 5.5"), prompt.agentIdentity)
        }
    }
}
