package com.jeffarese.rexmobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.model.programOf
import com.jeffarese.rexmobile.terminal.AgentScreenReader
import com.jeffarese.rexmobile.terminal.AnswerDelivery
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.RemoteKey
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import com.jeffarese.rexmobile.terminal.ScreenReader
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

@Composable
internal fun rememberAgentControls(
    program: String?, terminal: RemoteTerminal?, items: List<ChatItem>, canInput: Boolean, hasChatDraft: Boolean,
): AgentControls? {
    val agent = chatPaneAgent(program) ?: return null
    if (agent !in controlledAgents || terminal == null) return null
    val latestItems by rememberUpdatedState(items)
    val enabled by rememberUpdatedState(canInput && !hasChatDraft)
    // Keep the sheets live when the terminal's recognized editor or prompt changes.
    val screen by terminal.screenInfo.collectAsState()
    val controller = remember(agent, terminal) { TerminalAgentControls(agent, terminal, { latestItems }, { enabled }) }
    controller.observedScreen = screen
    return controller
}

@Composable
internal fun rememberAgentSlashCommands(program: String?): List<SlashCommand> {
    val agent = chatPaneAgent(program)
    val assets = LocalContext.current.assets
    return remember(agent, assets) {
        if (agent !in controlledAgents) emptyList() else assets.open("agent-commands/$agent.tsv").bufferedReader().useLines { lines ->
            lines.map { line ->
                val name = line.substringBefore('\t').removePrefix("/")
                SlashCommand(name, takesArgs = name in commandsWithArgs, description = line.substringAfter('\t', ""))
            }.toList()
        }
    }
}

private val controlledAgents = setOf("codex", "omp", "antigravity")
private val commandsWithArgs = setOf("add-dir", "btw", "cd", "effort", "goal", "mcp", "mention", "model", "open", "rename", "queue", "schedule", "skill:", "title")
private val codexModels = listOf("gpt-6.3-astra", "gpt-6.2-astra", "gpt-6.2-sol", "gpt-6.1-terra", "gpt-6.1-sol", "gpt-6-astra", "gpt-6-sol", "gpt-6-luna")
private val agyModels = listOf("Gemini Helium", "Gemini Hydrogen", "Gemini Carbon", "Gemini Neon", "Claude Opus 5.5", "Claude Sonnet 5.5")
private val codexModes = listOf(AgentOption("ask", "Ask for approval"), AgentOption("approve", "Approve for me"),
    AgentOption("full", "Full Access", warning = true), AgentOption("read-only", "Read Only"), AgentOption("plan", "Plan"))
private val agyModes = listOf(AgentOption("default", "Ask for approval"), AgentOption("accept-edits", "Accept edits"),
    AgentOption("auto", "Auto"), AgentOption("plan", "Plan"))
private val ompModes = listOf(AgentOption("default", "Normal"), AgentOption("plan", "Plan"))
private val modelArg = Regex("[a-zA-Z0-9][a-zA-Z0-9._-]*")
private val providerArg = Regex("[a-zA-Z0-9][a-zA-Z0-9._-]*/[a-zA-Z0-9][a-zA-Z0-9._-]*")
private val gptName = Regex("""(?i)gpt-(\d+(?:\.\d+)?)[- ](sol|astra|terra|luna)""")
private val geminiName = Regex("""gemini-(\d+)-(helium|hydrogen|carbon|neon)(?:-(low|medium|high|xhigh))?""")
private val codexFooter = Regex(""" · (GPT-[^·]+?) (low|medium|high|xhigh|max|ultra)(?: · |$)""", RegexOption.IGNORE_CASE)
private val codexConfirmation = Regex("""• Model changed to (\S+) (low|medium|high|xhigh|max|ultra)(?: for this session only)?""")
internal fun agentModelLabel(id: String): String {
    val raw = id.substringAfterLast('/')
    gptName.matchEntire(raw)?.let { return "GPT-${it.groupValues[1]} ${it.groupValues[2].lowercase().replaceFirstChar(Char::uppercase)}" }
    geminiName.matchEntire(raw)?.let { return "Gemini ${it.groupValues[1]} ${it.groupValues[2].replaceFirstChar(Char::uppercase)}" }
    return id
}

private fun effortOption(value: String) = AgentOption(value, when (value) { "xhigh" -> "Extra high"; else -> value.replaceFirstChar(Char::uppercase) })

private class TerminalAgentControls(
    private val agent: String,
    private val terminal: RemoteTerminal,
    private val items: () -> List<ChatItem>,
    private val enabled: () -> Boolean,
) : AgentControls {
    private val mutex = Mutex()
    private var lastPermissions by mutableStateOf<AgentOption?>(null)
    var observedScreen = ScreenInfo()

    private fun editor() = terminal.session.emulator?.let { AgentScreenReader.editor(it, agent) }
    private fun screenLines() = terminal.session.emulator?.let(ScreenReader::visibleLines).orEmpty()
    private fun paneReady() = enabled() && chatPaneAgent(programOf(terminal.host.state.value.blocks[terminal.blockId])) == agent
    private fun idle() = editor()?.let { it.text == "" && !it.working } == true
    private fun freshIdle() = paneReady() && terminal.refreshPromptInfo()?.let { it.prompt == null && it.survey == null } == true && idle()

    override val agentName get() = when (agent) { "codex" -> "Codex"; "omp" -> "oh-my-pi"; else -> "Antigravity" }
    override val canChange get() = paneReady() && observedScreen.prompt == null &&
        !observedScreen.interruptible && observedScreen.agentInput == ""
    override val modelPersistsGlobally get() = agent == "antigravity"
    override val modes get() = when (agent) { "codex" -> codexModes; "omp" -> ompModes; else -> agyModes }
    override val currentMode: AgentOption? get() {
        val mode = editor()?.mode ?: return null
        return if (agent == "codex" && mode != "plan") lastPermissions else modes.firstOrNull { it.id == mode }
    }
    private val feedModel get() = items().lastOrNull { !it.model.isNullOrBlank() }?.model
    private val feedEffort get() = items().lastOrNull { !it.effort.isNullOrBlank() }?.effort
    private fun codexCurrent() = editor()?.let { editor ->
        codexFooter.find(editor.footer)?.destructured?.let { (model, effort) -> model.replace(' ', '-').lowercase() to effort.lowercase() }
            ?: screenLines().take(editor.top).takeLast(3).firstNotNullOfOrNull { line ->
                codexConfirmation.matchEntire(line.trim())?.destructured?.let { (model, effort) -> model to effort }
            }
    }
    override val currentModel: AgentOption? get() = (feedModel ?: editor()?.model ?: codexCurrent()?.first)?.let { AgentOption(it, agentModelLabel(it)) }
    override val currentEffort: AgentOption? get() = (feedEffort ?: feedModel?.let { geminiName.matchEntire(it)?.groupValues?.get(3)?.ifEmpty { null } }
        ?: editor()?.effort ?: codexCurrent()?.second)?.let(::effortOption)
    override val efforts get() = when (agent) {
        "codex" -> listOf("low", "medium", "high", "xhigh", "max", "ultra")
        "omp" -> listOf("off", "auto", "low", "medium", "high", "xhigh", "max", "persistent")
        else -> listOf("low", "medium", "high", "xhigh")
    }.map(::effortOption)
    override val models get() = when (agent) {
        "codex" -> codexModels
        "omp" -> listOf("openai-codex/gpt-6.3-astra")
        else -> agyModels
    }.let { catalog -> (listOfNotNull(feedModel) + catalog).distinct() }.map { AgentOption(it, agentModelLabel(it)) }

    override suspend fun setModel(option: AgentOption): Boolean = change {
        if (option.id !in models.map(AgentOption::id)) return@change false
        when (agent) {
            "codex" -> setCodexModel(option.id, currentEffort?.id ?: return@change false)
            "omp" -> option.id.matches(providerArg) && command("/model ${option.id}") &&
                waitFor { editor()?.let { state -> state.text == "" &&
                    recent(state).any { it.startsWith("Session-only model: ${option.id}. ") } } == true }
            else -> {
                val model = agyName(option.id) ?: return@change false
                command("/model $model") && waitFor { editor()?.let { it.text == "" && it.model == model } == true }
            }
        }
    }

    override suspend fun setEffort(option: AgentOption): Boolean = change {
        if (efforts.none { it.id == option.id }) return@change false
        if (agent == "codex") setCodexModel(currentModel?.id ?: return@change false, option.id)
        else command("/effort ${option.id}") && waitFor { editor()?.let { it.text == "" && it.effort == option.id } == true }
    }

    override suspend fun setMode(option: AgentOption): Boolean = change {
        if (modes.none { it.id == option.id }) return@change false
        if (agent == "codex" && option.id != "plan") return@change permissions(option)
        var before = editor()?.mode ?: return@change false
        if (before == option.id) return@change true
        if (agent == "omp") return@change command("/plan") && waitFor { editor()?.mode == option.id }
        repeat(if (agent == "codex") 1 else agyModes.size - 1) {
            if (!key(RemoteKey.SHIFT_TAB) { freshIdle() && editor()?.mode == before }) return@change false
            if (!waitFor { editor()?.let { it.text == "" && it.mode != null && it.mode != before } == true }) return@change false
            before = editor()?.mode ?: return@change false
            if (before == option.id) return@change true
        }
        false
    }

    private suspend fun setCodexModel(model: String, effort: String): Boolean =
        model.matches(modelArg) && efforts.any { it.id == effort } &&
            command("/model $model --reasoning=$effort") && waitFor { editor()?.text == "" && codexCurrent() == (model to effort) }

    private fun agyName(id: String): String? = if (id in agyModels) id else geminiName.matchEntire(id)?.let {
        "Gemini ${it.groupValues[2].replaceFirstChar(Char::uppercase)}".takeIf(agyModels::contains)
    }

    private fun recent(editor: AgentScreenReader.Editor) = screenLines().take(editor.top).filter(String::isNotBlank).takeLast(2).map(String::trim)

    private suspend fun permissions(option: AgentOption): Boolean {
        if (!command("/permissions")) return false
        val first = permissionMenu() ?: return false
        val row = first.options.singleOrNull { it.label == option.label } ?: return false
        if (row.detail == "current") {
            lastPermissions = option
            return closePermissions(first)
        }
        if (terminal.choose(first, row)?.await() != AnswerDelivery.SENT || !waitFor(::idle)) return false
        // Codex does not display the permissions preset on its regular footer. Reopen the same menu
        // and require the explicit current marker; the selected row alone is not confirmation.
        if (!command("/permissions")) return false
        val confirmed = permissionMenu() ?: return false
        if (confirmed.options.singleOrNull { it.detail == "current" }?.label != option.label) return false
        lastPermissions = option
        return closePermissions(confirmed)
    }

    private suspend fun permissionMenu(): ScreenPrompt? {
        var menu: ScreenPrompt? = null
        return if (waitFor { terminal.refreshPromptInfo()?.prompt?.takeIf { it.agentMenu == ScreenPrompt.AgentMenu.CODEX_PERMISSIONS }
                .also { menu = it } != null }) menu else null
    }

    private suspend fun closePermissions(prompt: ScreenPrompt): Boolean = key(RemoteKey.ESCAPE) {
        paneReady() && terminal.refreshPromptInfo()?.prompt?.sameAnswerMenu(prompt) == true
    } && waitFor(::idle)

    private suspend fun command(text: String): Boolean {
        if (!freshIdle()) return false
        return try {
            terminal.sendChat(chatPasteSteps(emptyList(), text, agent), read = { pasted ->
                if (!paneReady()) throw IOException("The pane isn’t ready.")
                val emulator = terminal.session.emulator ?: throw IOException("The pane isn’t ready.")
                val frame = ScreenReader.read(emulator, agent)
                if (frame.prompt != null || frame.survey != null || frame.interruptible || !pasted && frame.agentInput != "") {
                    throw IOException("The agent is not idle.")
                }
                frame.agentInput
            }, onProgress = {})
            true
        } catch (_: IOException) { false }
    }

    private suspend fun key(key: RemoteKey, guard: () -> Boolean): Boolean {
        val result = terminal.guardedKey(key, guard) ?: return false
        return try { result.await() } finally { result.cancel() }
    }

    private suspend fun waitFor(confirmed: () -> Boolean): Boolean = withTimeoutOrNull(3_000) {
        while (paneReady()) {
            if (confirmed()) return@withTimeoutOrNull true
            delay(40)
        }
        false
    } == true

    private suspend fun change(block: suspend () -> Boolean): Boolean {
        if (!mutex.tryLock()) return false
        return try { freshIdle() && block() } finally { mutex.unlock() }
    }
}
