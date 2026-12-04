package com.jeffarese.rexmobile.model

import com.jeffarese.rexmobile.ui.programOf

internal enum class AgentProgram(val usageId: String) {
    CLAUDE("claude"),
    CODEX("codex"),
    PI("pi"),
    OMP("omp"),
    ANTIGRAVITY("antigravity"),
}

/** Identifies the agent family; callers can still restrict which names they display or handle. */
internal fun agentProgramOf(program: String?): AgentProgram? {
    val name = program?.lowercase() ?: return null
    return when {
        name.startsWith(AgentProgram.CLAUDE.usageId) -> AgentProgram.CLAUDE
        name.startsWith(AgentProgram.CODEX.usageId) -> AgentProgram.CODEX
        name == AgentProgram.PI.usageId -> AgentProgram.PI
        name == AgentProgram.OMP.usageId || name == "oh-my-pi" -> AgentProgram.OMP
        name == AgentProgram.ANTIGRAVITY.usageId || name == "agy" -> AgentProgram.ANTIGRAVITY
        else -> null
    }
}

internal fun BlockMeta?.runsClaude(): Boolean = agentProgramOf(programOf(this)) == AgentProgram.CLAUDE
