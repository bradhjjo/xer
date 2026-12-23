package com.jeffarese.rexmobile.ui

/** One choice in the chat's mode, model or effort sheet. */
internal data class AgentOption(
    val id: String,
    val label: String,
    val description: String? = null,
    /** A small chip beside the label, such as "Recommended". */
    val note: String? = null,
    val warning: Boolean = false,
    /** False puts a model on the "More models" page. */
    val primary: Boolean = true,
)

/** What the chat composer can show and change for the agent in a pane. An empty list hides that control. */
internal interface AgentControls {
    val agentName: String
    val modes: List<AgentOption>
    val currentMode: AgentOption?
    val models: List<AgentOption>
    val currentModel: AgentOption?
    val efforts: List<AgentOption>
    val currentEffort: AgentOption?
    /** Choosing a model changes the agent's settings for every session, not only this one. */
    val modelPersistsGlobally: Boolean
    /** The pane can take a control command now: no draft, menu, question or approval is open. */
    val canChange: Boolean
    /** Each returns true only after the agent's screen confirms the change. */
    suspend fun setMode(option: AgentOption): Boolean
    suspend fun setModel(option: AgentOption): Boolean
    suspend fun setEffort(option: AgentOption): Boolean
}
