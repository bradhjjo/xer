package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.chat.ChatTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ToolRowLabelTest {
    private fun labels(vararg tools: String) = toolRowLabel(tools.map { ChatTool(it, status = "completed") })

    @Test fun `commands and edits use their own counts`() {
        assertEquals("Ran 5 commands", labels("Bash", "PowerShell", "Bash", "exec_command", "Bash"))
        assertEquals("Edited 2 files", labels("Write", "NotebookEdit"))
    }

    @Test fun `search fetch and agent calls are not collapsed into unknown tools`() {
        assertEquals("Searched 2 patterns, ran 2 web searches, fetched 1 page, ran 2 agents, used 1 tool",
            labels("mcp__custom", "Task", "WebSearch", "WebFetch", "Grep", "Agent", "Glob", "web_search"))
    }

    @Test fun `a failed single tool keeps its subject and a running row keeps its active label`() {
        val denied = ChatTool("Read", input = "/repo/config.json", status = "denied")
        assertEquals("Read · denied: config.json", toolRowLabel(listOf(denied)))
        assertNull(labels("Read"))
        assertEquals("Running", toolRowLabel(listOf(denied, ChatTool("Edit", status = "running"))))
    }
}
