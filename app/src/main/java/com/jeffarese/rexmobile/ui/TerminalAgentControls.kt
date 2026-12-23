package com.jeffarese.rexmobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.programOf
import com.jeffarese.rexmobile.rex.StreamState
import com.jeffarese.rexmobile.terminal.AgentScreenReader
import com.jeffarese.rexmobile.terminal.AnswerDelivery
import com.jeffarese.rexmobile.terminal.ChatSendProgress
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.RemoteKey
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import com.jeffarese.rexmobile.terminal.ScreenReader
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.Instant

@Composable
internal fun rememberAgentControls(
    program: String?, terminal: RemoteTerminal?, items: List<ChatItem>, canInput: Boolean, working: Boolean, hasChatDraft: Boolean,
): AgentControls? {
    val agent = chatPaneAgent(program) ?: return null
    if (agent !in controlledAgents || terminal == null) return null
    val latestItems by rememberUpdatedState(items)
    val enabled by rememberUpdatedState(canInput && !hasChatDraft)
    val latestWorking by rememberUpdatedState(working)
    // Keep the sheets live when the terminal's recognized editor or prompt changes.
    val screen by terminal.screenInfo.collectAsState()
    val controller = remember(agent, terminal) { TerminalAgentControls(agent, terminal, { latestItems }, { enabled }, { latestWorking }) }
    SideEffect { controller.observe(screen) }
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

internal fun agentSlashSuggestions(text: String, commands: List<SlashCommand>, efforts: List<AgentOption>): List<Suggestion>? {
    if (commands.isEmpty() || !text.startsWith('/')) return null
    val body = text.drop(1)
    val space = body.indexOfFirst(Char::isWhitespace)
    if (space >= 0) {
        if (body.substring(0, space) != "effort" || commands.none { it.name == "effort" }) return null
        val prefix = body.substring(space).trim().lowercase()
        return efforts.filter { it.id.startsWith(prefix) }.map { Suggestion(it.id, "/effort ${it.id}", true) }
            .takeIf { it.isNotEmpty() }
    }
    val query = body.lowercase()
    return commands.filter { query in it.name }.sortedBy { !it.name.startsWith(query) }.map {
        Suggestion("/${it.name}", "/${it.name}${if (it.takesArgs) " " else ""}", !it.takesArgs, it.description)
    }.takeIf { it.isNotEmpty() }
}

/** A footer change is newer than historical metadata; only a dated, later item can supersede it. */
internal class AgentControlValue {
    private data class Local(val value: String, val since: Instant)
    private var footer by mutableStateOf<String?>(null)
    private var local by mutableStateOf<Local?>(null)

    fun observe(value: String?, now: Instant) {
        if (value == null || value == footer) return
        if (footer != null) confirm(value, now)
        footer = value
    }

    fun confirm(value: String, now: Instant) {
        local = Local(value, now)
    }

    fun current(items: List<ChatItem>, valueOf: (ChatItem) -> String?): String? {
        val observed = local
        for (index in items.indices.reversed()) {
            val item = items[index]
            val value = valueOf(item)?.takeIf(String::isNotBlank) ?: continue
            if (observed == null || item.ts?.let { runCatching { Instant.parse(it).isAfter(observed.since) }.getOrDefault(false) } == true) {
                return value
            }
        }
        return observed?.value ?: footer
    }
}

private val controlledAgents = setOf("codex", "omp", "antigravity")
private val commandsWithArgs = setOf("add-dir", "btw", "cd", "effort", "goal", "mcp", "mention", "model", "open", "rename", "queue", "schedule", "skill:", "title")
private val codexModels = listOf("gpt-6.3-astra", "gpt-6.2-astra", "gpt-6.2-sol", "gpt-6.1-terra", "gpt-6.1-sol", "gpt-6-astra", "gpt-6-sol", "gpt-6-luna")
private val agyModels = listOf("Gemini Helium", "Gemini Hydrogen", "Gemini Carbon", "Gemini Neon", "Claude Opus 5.5", "Claude Sonnet 5.5")
// The app cannot run `omp models` on the host. Supplement feed IDs with a short local catalog.
private val ompModels = listOf(
    "openai-codex/gpt-6.3-astra", "openai-codex/gpt-6.2-sol", "openai-codex/gpt-6.2-astra",
    "openai-codex/gpt-6.1-sol", "openai-codex/gpt-6-luna", "local/Qwen4-35B-A3B",
)
private val codexModes = listOf(AgentOption("ask", "Ask for approval"), AgentOption("approve", "Approve for me"),
    AgentOption("full", "Full Access", warning = true), AgentOption("read-only", "Read Only"), AgentOption("plan", "Plan"))
private val agyModes = listOf(AgentOption("default", "Ask for approval"), AgentOption("accept-edits", "Accept edits"),
    AgentOption("auto", "Auto"), AgentOption("plan", "Plan"))
private val ompModes = listOf(AgentOption("default", "Normal"), AgentOption("plan", "Plan"))
private val modelArg = Regex("[a-zA-Z0-9][a-zA-Z0-9._-]*")
private val providerArg = Regex("[a-zA-Z0-9][a-zA-Z0-9._-]*/[a-zA-Z0-9][a-zA-Z0-9._-]*")
private val gptName = Regex("""(?i)gpt-(\d+(?:\.\d+)?)[- ](sol|astra|terra|luna)""")
private val versionedGeminiLabel = Regex("""Gemini \d+ (?:Helium|Hydrogen|Carbon|Neon)""")
private val geminiName = Regex("""gemini-(\d+)-(helium|hydrogen|carbon|neon)(?:-(low|medium|high|xhigh))?""")
private val codexFooter = Regex(
    """ · (GPT-[^·\r\n]+?) (low|medium|high|xhigh|max|ultra)(?: · |$)""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE),
)
private val codexConfirmation = Regex("""• Model changed to (\S+) (low|medium|high|xhigh|max|ultra)(?: for this session only)?""")
internal fun agentModelLabel(id: String): String {
    val raw = id.substringAfterLast('/')
    gptName.matchEntire(raw)?.let { return "GPT-${it.groupValues[1]} ${it.groupValues[2].lowercase().replaceFirstChar(Char::uppercase)}" }
    geminiName.matchEntire(raw)?.let { return "Gemini ${it.groupValues[1]} ${it.groupValues[2].replaceFirstChar(Char::uppercase)}" }
    return id
}

private fun effortOption(value: String) = AgentOption(value, when (value) { "xhigh" -> "Extra high"; else -> value.replaceFirstChar(Char::uppercase) })

internal class TerminalAgentControls(
    private val agent: String,
    private val terminal: RemoteTerminal,
    private val items: () -> List<ChatItem>,
    private val enabled: () -> Boolean,
    private val working: () -> Boolean = { false },
) : AgentControls {
    private val mutex = Mutex()
    private var lastPermissions by mutableStateOf<AgentOption?>(null)
    private var observedScreen by mutableStateOf(ScreenInfo())
    private val model = AgentControlValue()
    private val effort = AgentControlValue()
    private var mode by mutableStateOf<String?>(null)

    fun observe(screen: ScreenInfo) {
        if (observedScreen == screen) return
        observedScreen = screen
        if (screen.prompt != null || screen.survey != null) return
        val current = editor()
        val codex = if (agent == "codex") codexCurrent(current) else null
        val now = Instant.now()
        model.observe(current?.model?.let { if (agent == "omp") ompModelId(it) else it } ?: codex?.first, now)
        effort.observe(current?.effort ?: codex?.second, now)
        mode = current?.mode
    }

    private fun editor() = terminal.session.emulator?.let { AgentScreenReader.editor(it, agent) }
    private fun screenLines() = terminal.session.emulator?.let(ScreenReader::visibleLines).orEmpty()
    private fun paneReady(starting: Boolean = false): Boolean {
        // Rex may still report a background task as working once agy hides its idle footer.
        if (!enabled() || (starting || agent != "antigravity") && working()) return false
        val state = terminal.host.state.value
        return chatPaneAgent(programOf(state.blocks[terminal.blockId])) == agent &&
            (agent != "antigravity" || state.status == ConnStatus.ONLINE && terminal.streamState.value == StreamState.LIVE &&
                !terminal.syncing.value && !terminal.catchingUp.value)
    }
    private fun idle() = editor()?.let { it.text == "" && !it.working } == true
    private fun freshIdle() = paneReady() && terminal.refreshPromptInfo()?.let { it.prompt == null && it.survey == null } == true && idle()

    override val agentName get() = when (agent) { "codex" -> "Codex"; "omp" -> "oh-my-pi"; else -> "Antigravity" }
    override val canChange get() = paneReady(starting = true) && observedScreen.prompt == null &&
        observedScreen.survey == null && !observedScreen.interruptible && observedScreen.agentInput == ""
    override val modelPersistsGlobally get() = agent == "antigravity"
    override val modes get() = when (agent) { "codex" -> codexModes; "omp" -> ompModes; else -> agyModes }
    override val currentMode: AgentOption? get() {
        val mode = mode ?: return null
        return if (agent == "codex" && mode != "plan") lastPermissions else modes.firstOrNull { it.id == mode }
    }
    private fun codexCurrent(editor: AgentScreenReader.Editor? = editor()) = editor?.let { editor ->
        codexFooterModel(editor.footer)
            ?: screenLines().take(editor.top).takeLast(3).firstNotNullOfOrNull { line ->
                codexConfirmation.matchEntire(line.trim())?.destructured?.let { (model, effort) -> model to effort }
            }
    }
    private fun ompModelId(name: String): String {
        if (name.matches(providerArg)) return name
        val catalog = items().asReversed().asSequence().mapNotNull(ChatItem::model).filter(providerArg::matches) + ompModels.asSequence()
        return catalog.firstOrNull {
            agentModelLabel(it) == name || it.substringAfter('/') == name || "${it.substringAfter('/')} (${it.substringBefore('/')})" == name
        } ?: name
    }

    private fun modelId(id: String): String = when (agent) {
        "omp" -> ompModelId(id)
        "antigravity" -> agyName(id) ?: id
        else -> id
    }

    override val currentModel: AgentOption? get() = model.current(items()) { it.model?.let(::modelId) }
        ?.let { if (agent == "antigravity") modelId(it) else it }?.let { AgentOption(it, agentModelLabel(it)) }
    override val currentEffort: AgentOption? get() = effort.current(items()) {
        it.effort ?: it.model?.let { id -> geminiName.matchEntire(id)?.groupValues?.get(3)?.ifEmpty { null } }
    }?.let(::effortOption)
    override val efforts get() = when (agent) {
        "codex" -> listOf("low", "medium", "high", "xhigh", "max", "ultra")
        "omp" -> listOf("off", "auto", "low", "medium", "high", "xhigh", "max", "persistent")
        else -> listOf("low", "medium", "high", "xhigh")
    }.map(::effortOption)
    override val models get() = when (agent) {
        "codex" -> codexModels
        "omp" -> ompModels
        else -> agyModels
    }.let { catalog ->
        val compatible: (String) -> Boolean = when (agent) {
            "omp" -> providerArg::matches
            "codex" -> modelArg::matches
            else -> { id -> agyName(id) != null }
        }
        buildSet {
            currentModel?.id?.takeIf(compatible)?.let(::add)
            addAll(catalog)
            items().forEach { item ->
                item.model?.takeIf(compatible)?.let { add(if (agent == "antigravity") modelId(it) else it) }
            }
        }
    }.map { AgentOption(it, agentModelLabel(it)) }

    override suspend fun setModel(option: AgentOption): Boolean = change {
        if (option.id !in models.map(AgentOption::id)) return@change false
        val confirmed = when (agent) {
            "codex" -> setCodexModel(option.id, currentEffort?.id ?: return@change false)
            "omp" -> option.id.matches(providerArg) && command("/model ${option.id}", dismissOmpCompletion = true) &&
                waitFor { editor()?.let { state -> state.text == "" && (state.model?.let(::ompModelId) == option.id ||
                    recent(state).any { it.startsWith("Session-only model: ${option.id}. ") }) } == true }
            else -> {
                val name = agyName(option.id) ?: return@change false
                setAgyModel(name)
            }
        }
        if (confirmed) {
            terminal.refreshPromptInfo()?.let(::observe)
            model.confirm(option.id, Instant.now())
        }
        confirmed
    }

    override suspend fun setEffort(option: AgentOption): Boolean = change {
        if (efforts.none { it.id == option.id }) return@change false
        val confirmed = if (agent == "codex") setCodexModel(currentModel?.id ?: return@change false, option.id)
        else command("/effort ${option.id}") && waitFor { editor()?.let { it.text == "" && it.effort == option.id } == true }
        if (confirmed) {
            terminal.refreshPromptInfo()?.let(::observe)
            effort.confirm(option.id, Instant.now())
        }
        confirmed
    }

    override suspend fun setMode(option: AgentOption): Boolean = change {
        if (modes.none { it.id == option.id }) return@change false
        if (agent == "codex" && option.id != "plan") return@change terminal.withCodexPermissions { permissions(option) }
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

    private fun agyMenu(): AgentScreenReader.AgyModelMenu? {
        if (!paneReady() || terminal.refreshPromptInfo()?.let { it.prompt == null && it.survey == null } != true) return null
        val lines = screenLines()
        if (lines.lastOrNull(String::isNotBlank)?.trimStart()?.startsWith("esc to cancel") == true) return null
        return AgentScreenReader.agyModelMenu(lines)
    }

    private suspend fun setAgyModel(name: String): Boolean {
        val intendedEffort = editor()?.effort ?: return false
        val draft = "/model"
        var pasting = false
        var submitting = false
        var confirmed = false
        try {
            if (!command(draft) {
                if (it == ChatSendProgress.PASTING) pasting = true
                if (it == ChatSendProgress.SUBMITTING) submitting = true
            }) return false
            if (!waitFor { agyMenu() != null }) return false
            var menu = agyMenu() ?: return false
            var scanUp = menu.first > 1
            repeat(2 * menu.total + menu.efforts.size + 1) {
                val snapshot = menu
                val modelIndex = menu.models.indexOf(name)
                if (menu.first + menu.selected == 1) scanUp = false
                val effortIndex = menu.efforts.indexOf(intendedEffort)
                val next = when {
                    modelIndex < 0 -> if (scanUp) RemoteKey.UP else RemoteKey.DOWN
                    modelIndex < menu.selected -> RemoteKey.UP
                    modelIndex > menu.selected -> RemoteKey.DOWN
                    effortIndex < 0 -> return false
                    effortIndex < menu.effort -> RemoteKey.LEFT
                    effortIndex > menu.effort -> RemoteKey.RIGHT
                    else -> RemoteKey.ENTER
                }
                if (!key(next) { agyMenu() == snapshot }) return false
                if (next == RemoteKey.ENTER) {
                    confirmed = waitFor {
                        paneReady() && terminal.refreshPromptInfo()?.agentInput == "" &&
                            editor()?.let { !it.working && it.model == name && it.effort == intendedEffort } == true
                    }
                    return confirmed
                }
                if (!waitFor { agyMenu()?.let { it != snapshot } == true }) return false
                menu = agyMenu() ?: return false
            }
            return false
        } finally {
            if (pasting && !confirmed) withContext(NonCancellable) {
                if (submitting) agyMenu()?.let { menu ->
                    if (key(RemoteKey.ESCAPE) { agyMenu() == menu }) {
                        waitFor { AgentScreenReader.agyModelMenu(screenLines()) == null }
                    }
                }
                key(RemoteKey.ctrl('u')) {
                    paneReady() && terminal.refreshPromptInfo()?.let {
                        it.prompt == null && it.survey == null && it.agentInput == draft
                    } == true && editor()?.working != true &&
                        terminal.session.emulator?.let { AgentScreenReader.agyOwnDraft(it, draft) } == true
                }
            }
        }
    }

    private suspend fun setCodexModel(model: String, effort: String): Boolean =
        model.matches(modelArg) && efforts.any { it.id == effort } &&
            command("/model $model --reasoning=$effort") && waitFor { editor()?.text == "" && codexCurrent() == (model to effort) }

    private fun agyName(id: String): String? {
        if (id in agyModels || versionedGeminiLabel.matches(id)) return id
        val match = geminiName.matchEntire(id) ?: return null
        return when (match.groupValues[1] to match.groupValues[2]) {
            "4" to "neon" -> "Gemini Neon"
            "4" to "carbon" -> "Gemini Carbon"
            else -> agentModelLabel(id)
        }
    }

    private fun recent(editor: AgentScreenReader.Editor) = screenLines().take(editor.top).filter(String::isNotBlank).takeLast(2).map(String::trim)

    private suspend fun permissions(option: AgentOption): Boolean {
        if (editor()?.mode == "plan") {
            if (!key(RemoteKey.SHIFT_TAB) { freshIdle() && editor()?.mode == "plan" }) return false
            if (!waitFor { editor()?.let { it.text == "" && it.mode == "default" } == true }) return false
        }
        if (!command("/permissions")) return false
        val first = permissionMenu() ?: return false
        val row = first.options.singleOrNull { it.label == option.label } ?: return false
        if (row.detail == "current") {
            lastPermissions = option
            return closePermissions(first) && editor()?.mode == "default"
        }
        if (terminal.choose(first, row)?.await() != AnswerDelivery.SENT || !waitFor(::idle)) return false
        // Codex does not display the permissions preset on its regular footer. Reopen the same menu
        // and require the explicit current marker; the selected row alone is not confirmation.
        if (!command("/permissions")) return false
        val confirmed = permissionMenu() ?: return false
        if (confirmed.options.singleOrNull { it.detail == "current" }?.label != option.label) return false
        lastPermissions = option
        return closePermissions(confirmed) && editor()?.mode == "default"
    }

    private suspend fun permissionMenu(): ScreenPrompt? {
        var menu: ScreenPrompt? = null
        return if (waitFor { terminal.refreshPromptInfo()?.prompt?.takeIf { it.agentMenu == ScreenPrompt.AgentMenu.CODEX_PERMISSIONS }
                .also { menu = it } != null }) menu else null
    }

    private suspend fun closePermissions(prompt: ScreenPrompt): Boolean = key(RemoteKey.ESCAPE) {
        paneReady() && terminal.refreshPromptInfo()?.prompt?.sameAnswerMenu(prompt) == true
    } && waitFor(::idle)

    private suspend fun command(
        text: String, dismissOmpCompletion: Boolean = false, onProgress: (ChatSendProgress) -> Unit = {},
    ): Boolean {
        if (!freshIdle()) return false
        var completion = false
        return try {
            terminal.sendChat(chatPasteSteps(emptyList(), text, agent), read = { pasted ->
                if (!paneReady()) throw IOException("The pane isn’t ready.")
                val emulator = terminal.session.emulator ?: throw IOException("The pane isn’t ready.")
                val frame = ScreenReader.read(emulator, agent)
                if (frame.prompt != null || frame.survey != null || frame.interruptible || !pasted && frame.agentInput != "") {
                    throw IOException("The agent is not idle.")
                }
                completion = pasted && dismissOmpCompletion && AgentScreenReader.ompModelCompletion(emulator, text)
                if (completion) text else frame.agentInput
            }, onProgress = onProgress, keyAfterPaste = { if (completion) RemoteKey.ESCAPE else RemoteKey.ENTER })
            // Escape leaves the exact typed command in the editor. Enter can now submit it
            // without accepting a completion whose model ID might be clipped.
            fun readyToSubmit() = paneReady() && terminal.refreshPromptInfo()?.let {
                it.prompt == null && it.survey == null && !it.interruptible && it.agentInput == text
            } == true
            !completion || waitFor(::readyToSubmit) && key(RemoteKey.ENTER, ::readyToSubmit)
        } catch (_: IOException) { false }
    }

    private suspend fun key(key: RemoteKey, guard: () -> Boolean): Boolean {
        if (agent == "antigravity" && !paneReady()) return false
        val result = terminal.guardedKey(key, guard) ?: return false
        return try { result.await() } finally { result.cancel() }
    }

    private suspend fun waitFor(confirmed: () -> Boolean): Boolean = withTimeoutOrNull(3_000) {
        while (paneReady()) {
            if (agent == "antigravity") {
                val screen = terminal.refreshPromptInfo()
                if (screen != null) {
                    if (screen.prompt != null || screen.survey != null || editor()?.working == true) return@withTimeoutOrNull false
                    if (confirmed()) return@withTimeoutOrNull true
                }
            } else if (confirmed()) return@withTimeoutOrNull true
            delay(40)
        }
        false
    } == true

    private suspend fun change(block: suspend () -> Boolean): Boolean {
        if (!mutex.tryLock()) return false
        return try { paneReady(starting = true) && freshIdle() && block() } finally { mutex.unlock() }
    }
}

internal fun codexFooterModel(footer: String): Pair<String, String>? =
    codexFooter.find(footer)?.destructured?.let { (model, effort) ->
        model.replace(' ', '-').lowercase() to effort.lowercase()
    }
