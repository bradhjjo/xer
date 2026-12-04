package com.jeffarese.rexmobile.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.ui.chatPaneAgent
import com.jeffarese.rexmobile.ui.displayProgram
import com.jeffarese.rexmobile.ui.glyphName
import com.jeffarese.rexmobile.ui.readsBoardPrompt
import com.jeffarese.rexmobile.ui.usageAgentId
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AgentProgramTest {
    private data class Case(
        val program: String?,
        val display: String,
        val glyph: String?,
        val usage: String?,
        val chat: String = "claude",
        val readsPrompt: Boolean = false,
    )

    private val cases = listOf(
        Case("claude", "Claude", "claude", "claude", readsPrompt = true),
        Case("claude-code", "Claude", "claude", "claude", readsPrompt = true),
        Case("Claude", "Claude", null, "claude", readsPrompt = true),
        Case("claude-CLI", "claude-cli", "claude", "claude", readsPrompt = true),
        Case("codex", "Codex", "codex", "codex", chat = "codex"),
        Case("codex-cli", "codex-cli", null, null, chat = "codex"),
        Case("codex-CLI", "codex-cli", null, null, chat = "codex"),
        Case("Codex", "Codex", null, "codex"),
        Case("pi", "pi", "pi", "pi", chat = "pi"),
        Case("PI", "pi", null, "pi"),
        Case("omp", "omp", "omp", "omp"),
        Case("oh-my-pi", "oh-my-pi", "omp", "omp"),
        Case("Oh-My-Pi", "oh-my-pi", null, "omp"),
        Case("agy", "agy", null, "antigravity"),
        Case("antigravity", "antigravity", "antigravity", "antigravity"),
        Case("hermes", "hermes", "hermes", null),
        Case("hermes-agent", "hermes-agent", "hermes", null),
        Case("nvim", "Neovim", "neovim", null),
        Case("python3", "Python", "python", null),
        Case("shell", "shell", "terminal", null),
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
    fun callersKeepTheirOwnProgramPolicies() {
        val context = ApplicationProvider.getApplicationContext<Context>().also {
            it.getSharedPreferences("hosts", Context.MODE_PRIVATE).edit().putString("list", "[]").commit()
        }
        val model = AppModel(context, FakeRex())
        try {
            for (case in cases) {
                val program = case.program
                val meta = program?.let { BlockMeta(sessionId = "s", title = "", process = it) }
                assertEquals("display: $program", case.display, displayProgram(meta))
                assertEquals("glyph: $program", case.glyph, glyphName(program.orEmpty()))
                assertEquals("usage: $program", case.usage, usageAgentId(program.orEmpty()))
                assertEquals("chat: $program", case.chat, chatPaneAgent(program))
                assertEquals("board prompt: $program", case.readsPrompt, readsBoardPrompt(meta))
                assertEquals("away prompt: $program", case.readsPrompt, model.readsAwayPrompt(meta))
            }
        } finally {
            model.scope.cancel()
        }
    }
}
