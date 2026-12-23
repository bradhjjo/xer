package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.chat.ChatTool
import org.junit.Assert.assertEquals
import org.junit.Test

class ToolRowLabelTest {
    private fun labels(vararg tools: String) = toolRowLabel(tools.map { ChatTool(it, status = "completed") })

    @Test fun `commands and edits use their own counts`() {
        assertEquals("Ran 5 commands", labels("Bash", "PowerShell", "Bash", "exec_command", "Bash"))
        assertEquals("Edited 2 files", labels("Write", "NotebookEdit"))
    }

    @Test fun `search fetch and agent calls are not collapsed into unknown tools`() {
        assertEquals("Ran 2 searches, used 2 agents, used a tool, ran 2 web searches, fetched a page",
            labels("mcp__custom", "Task", "WebSearch", "WebFetch", "Grep", "Agent", "Glob", "web_search"))
    }

    @Test fun `running call takes precedence over a denied call`() {
        val denied = ChatTool("Read", input = "/repo/config.json", status = "denied")
        assertEquals("Read a file (1 denied)", toolRowLabel(listOf(denied)))
        assertEquals("Read a file", labels("Read"))
        assertEquals("Editing a file", toolRowLabel(listOf(denied, ChatTool("Edit", status = "running"))))
    }

    @Test fun `explicit kinds override lookup and changes use signed counts`() {
        val edit = ChatTool("custom", kind = "edit", status = "completed", addedLines = 52, removedLines = 18)
        val command = ChatTool("Bash", status = "completed")
        assertEquals("Edited a file, ran a command +52 −18", toolRowLabel(listOf(edit, command)))
        assertEquals("Ran 2 commands (1 failed)", toolRowLabel(listOf(command, command.copy(status = "failed"))))
        assertEquals("Read package.json", toolRowLabel(listOf(edit.copy(
            kind = "read", input = "/app/package.json", addedLines = null, removedLines = null,
        ))))
    }
}
