package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.chat.ChatTool
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenReader
import org.junit.Assert.*
import org.junit.Test

class ClaudeBackgroundTest {
    // Excerpts from consecutive `rex capture` frames of the same demo Bash(sleep 95) call.
    private val box = listOf("──────────────────────────────────────────────────────────", "❯\u00a0",
        "──────────────────────────────────────────────────────────", "  master · ctx 123.5k/1M (12%) · 5h 5% (4h30m) · Sonnet…")
    private val idleFrame = listOf("● Background test started.", "",
        "✻ Churned for 2s · done 5:29 PM · 1 shell still running", "") + box +
        listOf("  ⏸ manual mode on · 1 shell · ← 1 agent · ↓ to manage", "              Update available · run mise upgrade claude")
    private val activeFrame = listOf("● Bash(sleep 95)", "  ⎿  Running in the background (↓ to manage)", "",
        "* Whatchamacalliting… (2s · ↓ 82 tokens)", "  ⎿  Tip: Use /permissions to pre-approve and pre-deny",
        "     bash, edit, and MCP tools", "") + box +
        listOf("  ⏸ manual mode on · 1 shell · esc to interrupt · ← 1 a…", "              Update available · run mise upgrade claude")
    private val status = ProgramStatus(app = "claude-code", state = "working", msg = "1 shell still running")

    private fun read(frame: List<String>) = ScreenReader.read(frame, frame.indexOf("❯\u00a0"))

    @Test fun backgroundOnlyDoesNotInheritRexWorkingOrItsSyntheticInterruptibleBit() {
        val screen = read(idleFrame).copy(interruptible = true)
        assertEquals("1 running task", backgroundTaskLabel(true, true, screen, status))
        assertFalse(foregroundTurn(true, true, screen, status, fallback = true))
    }

    @Test fun aCompletedTurnSummarySeparatesOldSpinnerTextFromTheCurrentPrompt() {
        val screen = read(listOf("* Perusing… (6s · ↓ 109 tokens)") + idleFrame)
        assertEquals("1 running task", backgroundTaskLabel(true, true, screen, status))
        assertFalse(foregroundTurn(true, true, screen, status, fallback = true))
    }

    @Test fun spinnerAndEscapeHintDistinguishAnActiveTurnEvenIfRexSaysBackground() {
        for (frame in listOf(activeFrame, activeFrame.filterNot { it.startsWith("* ") },
            activeFrame.map { it.replace(" · esc to interrupt", "") })) {
            val screen = read(frame)
            assertEquals("1 running task", backgroundTaskLabel(true, true, screen, status))
            assertTrue(foregroundTurn(true, true, screen, status, fallback = false))
        }
    }

    @Test fun onlyFooterCountsAndOnlyLiveClaudeUsesIt() {
        val plural = read(idleFrame.map { it.replace("on · 1 shell", "on · 2 shells") })
        assertEquals("2 running tasks", backgroundTaskLabel(true, true, plural, status))
        assertNull(backgroundTaskLabel(false, true, plural, status))
        assertNull(backgroundTaskLabel(true, false, plural, status))
        assertTrue(foregroundTurn(true, false, plural, status, fallback = true))
        val noFooter = read(idleFrame.map { it.replace("on · 1 shell", "on") })
        assertTrue(foregroundTurn(true, true, noFooter, status.copy(msg = null), fallback = true))
        assertNull(backgroundTaskLabel(true, true, noFooter, status.copy(state = "done")))
        assertEquals("Running task", backgroundTaskLabel(true, true, noFooter, status))
        assertEquals("Running task", backgroundTaskLabel(true, true, ScreenInfo(), status))
        assertFalse(foregroundTurn(true, true, ScreenInfo(), status, fallback = true))
        assertTrue(foregroundTurn(true, true, ScreenInfo(), status.copy(state = "blocked"), fallback = true))
    }

    @Test fun descriptionsAreSingleToolLabelsAndCommandsStayInDetails() {
        val tool = ChatTool("Bash", input = "sleep 95", status = "running", description = "Wait in the background")
        assertEquals("Wait in the background", toolRowLabel(listOf(tool)))
        assertEquals("Wait in the background", toolRowLabel(listOf(tool.copy(status = "completed"))))
        assertEquals("sleep 95", toolSubject(tool))
        assertEquals("Running", toolRowLabel(listOf(tool.copy(description = null))))
        assertEquals("Ran 2 commands", toolRowLabel(List(2) { tool.copy(status = "completed") }))
    }

    @Test fun glyphMatchesTheApprovalKindOnlyForHomogeneousRows() {
        val bash = ChatTool("Bash", status = "completed")
        assertEquals(ApprovalTool.BASH.glyph, toolRowGlyph(listOf(bash)))
        assertEquals(ApprovalTool.BASH.glyph, toolRowGlyph(listOf(bash, bash.copy(name = "shell"))))
        assertNull(toolRowGlyph(listOf(bash, bash.copy(name = "Read"))))
        assertNull(toolRowGlyph(listOf(bash.copy(name = "Edit"), bash.copy(name = "Write"))))
        assertNull(toolRowGlyph(listOf(bash.copy(name = "mcp__one"), bash.copy(name = "mcp__two"))))
    }
}
