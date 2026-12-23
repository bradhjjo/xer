package com.jeffarese.rexmobile.model

import com.jeffarese.rexmobile.ui.PaneChatState
import com.jeffarese.rexmobile.ui.chatPaneAgent
import com.jeffarese.rexmobile.ui.chatUnavailable
import com.jeffarese.rexmobile.ui.displayProgram
import com.jeffarese.rexmobile.ui.glyphName
import com.jeffarese.rexmobile.ui.usageAgentId
import org.junit.Assert.assertEquals
import org.junit.Test

class AgentProgramTest {
    private data class Case(
        val program: String?,
        val display: String,
        val glyph: String?,
        val usage: String?,
        val chat: String? = null,
        val readsPrompt: Boolean = false,
    )

    private val cases = listOf(
        Case("claude", "Claude", "claude", "claude", chat = "claude", readsPrompt = true),
        Case("claude-code", "Claude", "claude", "claude", chat = "claude", readsPrompt = true),
        Case("Claude", "Claude", "claude", "claude", chat = "claude", readsPrompt = true),
        Case("claude-CLI", "Claude", "claude", "claude", chat = "claude", readsPrompt = true),
        Case("codex", "Codex", "codex", "codex", chat = "codex"),
        Case("codex-cli", "Codex", null, "codex", chat = "codex"),
        Case("codex-CLI", "Codex", null, "codex", chat = "codex"),
        Case("Codex", "Codex", null, "codex", chat = "codex"),
        Case("pi", "pi", "pi", "pi", chat = "pi"),
        Case("PI", "pi", null, "pi", chat = "pi"),
        Case("omp", "omp", "omp", "omp", chat = "omp"),
        Case("oh-my-pi", "oh-my-pi", "omp", "omp", chat = "omp"),
        Case("Oh-My-Pi", "oh-my-pi", "omp", "omp", chat = "omp"),
        Case("agy", "agy", null, "antigravity", chat = "antigravity"),
        Case("antigravity", "antigravity", "antigravity", "antigravity", chat = "antigravity"),
        Case("hermes", "hermes", "hermes", null),
        Case("hermes-agent", "hermes-agent", "hermes", null),
        Case("nvim", "Neovim", "neovim", null),
        Case("python3", "Python", "python", null),
        Case("shell", "shell", "terminal", null),
        Case("zsh", "zsh", "terminal", null),
        Case(" claude", " claude", null, null),
        Case("", "", null, null),
        Case(null, "", null, null),
    )

    @Test
    fun classifierRecognizesFamiliesAndAliases() {
        val families = mapOf(
            AgentProgram.CLAUDE to listOf("claude", "Claude-Code", "claude-cli"),
            AgentProgram.CODEX to listOf("codex", "Codex-CLI"),
            AgentProgram.PI to listOf("PI"),
            AgentProgram.OMP to listOf("omp", "Oh-My-Pi"),
            AgentProgram.ANTIGRAVITY to listOf("antigravity", "AGY"),
        )
        for ((agent, names) in families) {
            for (name in names) assertEquals(name, agent, agentProgramOf(name))
        }
        for (name in listOf("hermes", "", " claude", null)) assertEquals(name, null, agentProgramOf(name))
    }

    @Test
    fun chatAvailabilityStillRequiresFeedSupportOrAChatAgent() {
        val host = HostConfig(label = "Studio", url = "https://studio.test", chatFeedUrl = "https://chat.test")
        val pane = PaneChatState()
        for (program in listOf("codex", "codex-cli", "pi", "omp", "oh-my-pi", "agy", "antigravity", "")) {
            assertEquals(program, null, chatUnavailable(pane, host, program, isClaude = false))
        }
        assertEquals("No supported agent detected", chatUnavailable(pane, host, "zsh", isClaude = false))
        assertEquals(null, chatUnavailable(pane, host, "claude", isClaude = true))
        pane.unsupportedFor = host.chatFeedUrl to "codex"
        assertEquals("No supported agent in this pane", chatUnavailable(pane, host, "codex", isClaude = false))
    }

    @Test
    fun callersUseTheSharedAgentClassification() {
        for (case in cases) {
            val program = case.program
            val meta = program?.let { BlockMeta(sessionId = "s", title = "", process = it) }
            assertEquals("display: $program", case.display, displayProgram(meta))
            assertEquals("glyph: $program", case.glyph, glyphName(program.orEmpty()))
            assertEquals("usage: $program", case.usage, usageAgentId(program.orEmpty()))
            assertEquals("chat: $program", case.chat, chatPaneAgent(program))
            assertEquals("Claude prompt: $program", case.readsPrompt, meta.runsClaude())
        }
    }
}
