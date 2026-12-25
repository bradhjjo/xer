package com.jeffarese.rexmobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first

/** The last visible Claude settings, shared by the terminal strip and chat composer. */
internal class ClaudePickerState(private val pane: PaneChatState?) {
    var model by mutableStateOf(pane?.claudeModel)
        private set
    var effort by mutableStateOf(pane?.claudeEffort)
        private set
    var ultracode by mutableStateOf(false)
        private set
    /** Held here, not in the pill, so the sheet stays open when the composer folds to one row behind it. */
    var sheetOpen by mutableStateOf(false)

    private var observedModel: String? = null
    private var observedEffort: String? = null
    private var answeredModel: String? = null
    private var answeredEffort: String? = null

    fun observe(screen: ScreenInfo) {
        if (screen.prompt != null) return
        screen.claudeModel?.takeIf { it != observedModel }?.let {
            observedModel = it
            rememberModel(it)
        }
        screen.claudeEffort?.takeIf { it != observedEffort }?.let {
            observedEffort = it
            rememberEffort(it)
        }
    }

    /** The model and effort of the session's latest answer, for when the status line is cut off. */
    fun observeFeed(items: List<ChatItem>) {
        val latest = items.lastOrNull { it.model != null || it.effort != null } ?: return
        latest.model?.let(::claudeModelName)?.takeIf { it != answeredModel }?.let {
            answeredModel = it
            rememberModel(it)
        }
        latest.effort?.takeIf { it in EFFORT_LEVELS && it != answeredEffort }?.let {
            answeredEffort = it
            rememberEffort(it)
        }
    }

    fun sent(command: String) {
        modelSetBy(command)?.let { if (model?.substringBefore(' ') != it) rememberModel(it) }
        effortSetBy(command)?.let(::rememberEffort)
        when (command.trim()) {
            "/effort ultracode on" -> ultracode = true
            "/effort ultracode off" -> ultracode = false
        }
    }

    private fun rememberModel(value: String) {
        model = value
        pane?.claudeModel = value
    }

    private fun rememberEffort(value: String) {
        effort = value
        pane?.claudeEffort = value
    }
}

@Composable
internal fun rememberClaudePicker(
    pane: PaneChatState?, info: State<ScreenInfo>, isClaude: Boolean, feed: List<ChatItem>? = null,
): ClaudePickerState {
    val picker = remember(pane) { ClaudePickerState(pane) }
    LaunchedEffect(picker, info, isClaude) {
        if (isClaude) snapshotFlow { info.value }.collect(picker::observe)
    }
    LaunchedEffect(picker, feed, isClaude) {
        if (isClaude && feed != null) picker.observeFeed(feed)
    }
    return picker
}

private val CLAUDE_MODEL_ID = Regex("""claude-(opus|sonnet|haiku|fable)-(\d+)(?:-(\d{1,2}))?(?:-\d{8})?(?:\[[^]]*])?""")

/** "Opus 5.5" for an API model id such as "claude-opus-5-5", or null for one it doesn't know. */
internal fun claudeModelName(id: String): String? = CLAUDE_MODEL_ID.matchEntire(id)?.destructured?.let { (family, major, minor) ->
    family.replaceFirstChar { it.uppercaseChar() } + " " + major + minor.takeIf { it.isNotEmpty() }?.let { ".$it" }.orEmpty()
}

internal fun claudeModelSwitchTarget(prompt: ScreenPrompt, option: AgentOption): String? {
    if (prompt.agentMenu != ScreenPrompt.AgentMenu.CLAUDE_MODEL_SWITCH) return null
    val (command, model) = prompt.agentIdentity
    return model.takeIf {
        command == "/model ${option.id}" && if (option.primary) model.substringBefore(' ').equals(option.id, ignoreCase = true)
        else model == option.label
    }
}

private fun effortLabel(level: String): String =
    if (level == "xhigh") "Extra" else level.replaceFirstChar { it.uppercaseChar() }


private val claudeOlderModels = listOf(
    "claude-opus-5-5", "claude-sonnet-5-5", "claude-fable-5-1", "claude-haiku-4-5",
    "claude-sonnet-5", "claude-opus-5", "claude-opus-4-8", "claude-opus-4-7", "claude-opus-4-6",
).map {
    val fable = it.startsWith("claude-fable-")
    AgentOption(it, checkNotNull(claudeModelName(it)),
        description = "Fable runs on usage credits, billed separately from your plan.".takeIf { fable },
        note = "Requires usage credits".takeIf { fable }, primary = false)
}

private val claudeModes = listOf(
    AgentOption("manual", "Manual", "Always ask before making changes"),
    AgentOption("accept edits", "Accept edits", "Automatically accept all file edits"),
    AgentOption("plan", "Plan", "Create a plan before making changes"),
    AgentOption("auto", "Auto", "Claude handles permission decisions"),
    AgentOption("bypass permissions", "Bypass checks", "Claude never pauses, even for unsafe actions.", warning = true),
)

internal fun claudeModeOption(screen: ScreenInfo): AgentOption? {
    val id = when (val mode = screen.claudeMode) {
        "bypass checks" -> "bypass permissions"
        "manual mode", "plan mode", "auto mode" -> mode.removeSuffix(" mode")
        else -> mode
    }
    return claudeModes.firstOrNull { it.id == id }
}

@Composable
internal fun rememberClaudeAgentControls(
    picker: ClaudePickerState,
    screen: State<ScreenInfo>,
    pane: PaneChatState?,
    input: ChatPaneInput,
    available: Boolean,
    cycleMode: () -> Unit,
): AgentControls {
    val active by androidx.compose.runtime.rememberUpdatedState(available)
    val cycle by androidx.compose.runtime.rememberUpdatedState(cycleMode)
    val liveInput by androidx.compose.runtime.rememberUpdatedState(input)
    val paneScope = rememberCoroutineScope()
    return remember(picker, screen, pane) {
        object : AgentControls {
            private var confirmedMode by mutableStateOf<AgentOption?>(null)
            private var switchingMode by mutableStateOf(false)

            override val agentName = "Claude"
            override val modes = claudeModes
            override val currentMode get() = if (switchingMode) confirmedMode else claudeModeOption(screen.value) ?: confirmedMode
            override val models get() = CLAUDE_MODELS.map { (name, description) ->
                val label = picker.model?.takeUnless { actual -> claudeOlderModels.any { it.label == actual } }
                    ?.takeIf { it.substringBefore(' ').equals(name, ignoreCase = true) } ?: name
                val fable = name == "Fable"
                AgentOption(name.lowercase(), label,
                    if (fable) "$description\nFable runs on usage credits, billed separately from your plan." else description,
                    note = "Requires usage credits".takeIf { fable })
            } + claudeOlderModels
            override val currentModel get() = claudeOlderModels.firstOrNull { it.label == picker.model }
                ?: models.firstOrNull { it.id.equals(picker.model?.substringBefore(' '), ignoreCase = true) }
            override val efforts = EFFORT_LEVELS.map {
                AgentOption(it, effortLabel(it), note = if (it == "medium") "Recommended" else null, warning = it == "max")
            }
            override val currentEffort get() = efforts.firstOrNull { it.id == picker.effort }
            override val modelPersistsGlobally = false
            override val canChange get() = active && pane?.shown == true && pane.draft.isEmpty() &&
                pane.attachments.files.isEmpty() && !pane.attachments.uploading && !pane.attachments.picking &&
                !pane.attachments.menu && !pane.attachments.submissionUnconfirmed &&
                screen.value.claudeInput?.isBlank() == true && liveInput.canStop(screen.value)

            override suspend fun setMode(option: AgentOption): Boolean {
                if (option !in modes || !canChange || switchingMode) return false
                var previous = claudeModeOption(screen.value) ?: return false
                confirmedMode = previous
                switchingMode = true
                val seen = mutableSetOf<String>()
                try {
                    while (previous.id != option.id && seen.add(previous.id)) {
                        if (!canChange || liveInput.sendProblem() != null) return false
                        cycle()
                        previous = kotlinx.coroutines.withTimeoutOrNull(2_000L) {
                            snapshotFlow { claudeModeOption(screen.value) }.first { it != null && it != previous }
                        } ?: return false
                    }
                    if (previous.id != option.id) return false
                    confirmedMode = previous
                    return true
                } finally {
                    switchingMode = false
                }
            }

            override suspend fun setModel(option: AgentOption): Boolean {
                if (models.none { it.id == option.id }) return false
                val previous = screen.value.claudeModel
                // A live prompt covers the composer and dismisses its sheet. Keep the
                // submitted model change in the pane's scope until it can read the outcome.
                return paneScope.async {
                    submit("/model ${option.id}", option) { info ->
                        val observed = info.claudeModel
                        observed != previous && info.claudeInput == "" &&
                            if (option.primary) observed?.substringBefore(' ').equals(option.id, ignoreCase = true)
                            else observed.equals(option.label, ignoreCase = true)
                    }
                }.await()
            }

            override suspend fun setEffort(option: AgentOption): Boolean {
                if (option !in efforts) return false
                return submit("/effort ${option.id}") { it.claudeEffort == option.id }
            }

            private suspend fun submit(
                command: String, modelOption: AgentOption? = null, confirmed: (ScreenInfo) -> Boolean,
            ): Boolean {
                val target = liveInput
                if (!canChange || pane == null) return false
                fun stillActive() = active && liveInput.samePane(target)
                val sent = pane.attachments.send(pane, check = target::sendProblem, command = command, awaitReady = target::awaitReady) { _, text, progress ->
                    target.send(emptyList(), text, progress, ::stillActive)
                }
                if (!sent) return false
                val result = withTimeoutOrNull(5_000L) {
                    val first = snapshotFlow { screen.value }.first {
                        if (it.prompt == null) confirmed(it) else modelOption != null
                    }
                    val prompt = first.prompt ?: return@withTimeoutOrNull first
                    val model = claudeModelSwitchTarget(prompt, modelOption ?: return@withTimeoutOrNull null)
                        ?: return@withTimeoutOrNull null
                    if (!target.confirmClaudeModelSwitch(prompt, ::stillActive)) return@withTimeoutOrNull null
                    snapshotFlow { screen.value }.first { it.prompt == null && it.claudeInput == "" && it.claudeModel == model }
                } ?: return false
                if (!stillActive()) return false
                picker.observe(result)
                return true
            }
        }
    }
}
