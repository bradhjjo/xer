package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.terminal.view.TestSession
import com.jeffarese.rexmobile.ui.AgentOption
import com.jeffarese.rexmobile.ui.chatApproval
import com.jeffarese.rexmobile.ui.claudeModelSwitchTarget
import org.junit.Assert.*
import org.junit.Test

class ClaudeModelSwitchTest {
    private fun capture(name: String): String =
        checkNotNull(javaClass.getResource("/agent-screens/claude/$name.capture")).readText()

    private fun read(frame: String): ScreenInfo = TestSession(80, 24).run {
        print(frame.trimEnd('\n').replace("\n", "\r\n"))
        ScreenReader.read(emulator, "claude")
    }

    @Test fun recognizesTheModelConfirmationOpenedByTheCommandOnScreen() {
        val prompt = checkNotNull(read(capture("switch-model")).prompt)
        assertEquals(listOf("/model haiku", "Haiku 5.5"), prompt.agentIdentity)
        assertEquals("Haiku 5.5", claudeModelSwitchTarget(prompt, AgentOption("haiku", "Haiku")))
        assertNull(chatApproval(prompt, null))
    }

    @Test fun rejectsAValidMenuThatNamesADifferentModelOrCommand() {
        val menu = capture("switch-model")
        val haiku = AgentOption("haiku", "Haiku")
        val wrongModel = checkNotNull(read(menu.replace("Haiku 5.5", "Sonnet 5.6")).prompt)
        assertNull(claudeModelSwitchTarget(wrongModel, haiku))
        val wrongCommand = checkNotNull(read(menu.replace("/model haiku", "/model sonnet")).prompt)
        assertNull(claudeModelSwitchTarget(wrongCommand, haiku))
    }

    @Test fun unknownOrIncompleteMenuRemainsUnverified() {
        val menu = capture("switch-model")
        for (frame in listOf(
            menu.replace("/model haiku", "/other"),
            menu.replace("No, go back", "No, cancel"),
            menu.replace("Yes, switch to Haiku 5.5", "Yes, switch to Haiku 5…"),
            menu.replace("Yes, switch to Haiku 5.5", "Yes, switch to Sonnet 5.6"),
            menu.replace("enter to confirm", "enter to continue"),
        )) {
            assertTrue(read(frame).prompt?.agentIdentity.isNullOrEmpty())
        }
    }

    @Test fun recognizesTheModelFromTheScreenAfterConfirmation() {
        val screen = read(capture("switch-model-confirmed"))
        assertNull(screen.prompt)
        assertEquals("Haiku 5.5", screen.claudeModel)
        assertEquals("", screen.claudeInput)
    }
}
