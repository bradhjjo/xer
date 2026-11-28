package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.rex.WindowView
import org.junit.Assert.assertEquals
import org.junit.Test

class WindowTitleTest {
    private val claude = ProgramStatus(state = "working", app = "claude-code")
    private fun meta(vararg statuses: ProgramStatus, title: String = "✳ Claude Code") =
        BlockMeta("s", title = title, statuses = statuses.toList())

    @Test
    fun aNameGivenToTheTabWinsOverWhatRunsInIt() {
        val m = meta(claude.copy(title = "Fix the login test"), title = "✳ Reviewing the diff")
        assertEquals("Xer 앱 개발", windowTitle(WindowView("w", label = "Xer 앱 개발"), m))
    }

    @Test
    fun aDefaultLabelGivesWayToTheAgentsTask() {
        val m = meta(claude.copy(title = "Fix the login test"))
        assertEquals("Fix the login test", windowTitle(WindowView("w", label = "Window 70dd987b"), m))
        assertEquals("Fix the login test", windowTitle(WindowView("w", label = null), m))
    }

    @Test
    fun aNamedTabKeepsItsNameWhileABackgroundTaskReportsATitle() {
        // Claude Code reports each background task as its own record beside its root one.
        val m = meta(claude, claude.copy(id = "b49v7428z", title = "Wait for codex palette worker"))
        assertEquals("Xer 앱 개발", windowTitle(WindowView("w", label = "Xer 앱 개발"), m))
    }

    @Test
    fun nothingKnownIsATerminal() {
        assertEquals("Terminal", windowTitle(WindowView("w"), null))
    }
}
