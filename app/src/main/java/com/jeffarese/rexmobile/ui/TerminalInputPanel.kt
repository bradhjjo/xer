package com.jeffarese.rexmobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenPrompt

/**
 * Where the input panel puts its panel of every command: over the bottom of the terminal, which
 * keeps its size, rather than in the panel, which would push the terminal up and resize it.
 */
internal class CommandsOverlay {
    var content by mutableStateOf<(@Composable () -> Unit)?>(null)
}

/**
 * The controls under the terminal: Claude's strip or command suggestions, the key bar, and the
 * message box. With an [overlay] to show it in, the strip can open every command at once, and
 * suggestions for a command being typed show there while the strip is hidden.
 *
 * @param waiting why input waits, such as the screen not being known to be current: what would be
 *   sent could land on a menu that turned up meanwhile, or be lost. Send and the keys are then
 *   dimmed and inert, and the message box keeps its text. Null when input goes through.
 * @param shell the pane runs a shell, so the keyboard leaves case and spelling alone.
 * @param composerFocus focuses the message box, as when leaving direct typing.
 * @param onTyped is told of each change to the message box, as the user being there.
 */
@Composable
internal fun InputPanel(
    blockId: String?,
    model: AppModel,
    controls: TerminalControls,
    info: State<ScreenInfo>,
    isClaude: Boolean,
    working: Boolean,
    directTyping: Boolean,
    hint: String,
    onPaste: () -> Unit,
    onToggleTyping: () -> Unit,
    overlay: CommandsOverlay? = null,
    waiting: String? = null,
    shell: Boolean = false,
    composerFocus: FocusRequester? = null,
    onTyped: () -> Unit = {},
    claudePicker: ClaudePickerState = rememberClaudePicker(model, blockId, info, isClaude),
    covered: Boolean = false,
    modeBounds: ChatModeBounds? = null,
) {
    var draft by remember(blockId) {
        val saved = blockId?.let { model.drafts[it] }.orEmpty()
        mutableStateOf(TextFieldValue(saved, TextRange(saved.length)))
    }
    fun updateDraft(v: TextFieldValue) {
        if (v.text != draft.text) onTyped()
        draft = v
        if (blockId != null) {
            if (v.text.isEmpty()) model.drafts.remove(blockId) else model.drafts[blockId] = v.text
        }
    }
    // While a menu is on screen its Enter (and Shift+Tab) answers it, so what would send them waits,
    // except when the highlighted option is one the user answers in words, such as "Type something.".
    val menuOpen by remember(info) {
        derivedStateOf { info.value.prompt?.let { it.kind == ScreenPrompt.Kind.MENU && !it.awaitsText() } == true }
    }
    // Keep Claude’s last permission mode while a dialog hides its footer.
    var lastMode by remember(blockId) { mutableStateOf(blockId?.let { model.modes[it] }) }
    LaunchedEffect(blockId, info) {
        snapshotFlow { info.value }.collect { i ->
            if (i.prompt != null) return@collect
            i.claudeMode?.let { m ->
                lastMode = m
                if (blockId != null) model.modes[blockId] = m
            }
        }
    }
    val ready = !covered && waiting == null
    /** Paste [text] and press Enter, unless a menu would take that Enter as its answer. True if it was sent. */
    fun send(text: String): Boolean {
        if (!ready || (text.isNotEmpty() && menuOpen)) return false
        controls.submit(text)
        if (isClaude) claudePicker.sent(text)
        return true
    }
    // A command that ends the conversation, or Claude itself, waiting for the user to confirm it, and
    // whether it was picked from what the box suggested, which empties the box once it is sent. One
    // picked from every command leaves a message being written where it is.
    var confirming by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val stripShown by model.settings.claudeStripShown.flow.collectOnMain()
    val stripItems by model.settings.stripItems.flow.collectOnMain()
    val strip = remember(stripItems) { stripItems?.filter { it in STRIP_IDS } ?: DEFAULT_STRIP }
    var allCommands by remember(blockId) { mutableStateOf(false) }
    val suggestions = if (isClaude && !directTyping) slashSuggestions(draft.text) else null
    // A command being typed brings its suggestions up even while the strip is hidden.
    val commandsShown = allCommands && isClaude && !directTyping && (stripShown || suggestions != null)
    BackHandler(!covered && commandsShown) { allCommands = false }
    LaunchedEffect(covered) {
        if (covered) {
            allCommands = false
            confirming = null
        }
    }
    val sendEnabled = !menuOpen && ready
    fun command(text: String) {
        if (text in CONFIRMED_COMMANDS) confirming = text to false else send(text)
    }
    fun pick(s: Suggestion) {
        val typed = suggestions != null
        if (!s.send) updateDraft(TextFieldValue(s.text, TextRange(s.text.length)))
        else if (s.text in CONFIRMED_COMMANDS) confirming = s.text to typed
        else if (send(s.text) && typed) updateDraft(TextFieldValue())
    }
    val toggleCommands = if (overlay == null) null else ({ allCommands = !allCommands })
    // With the strip hidden, suggestions show over the terminal: a row turning up in this panel would
    // shrink a terminal sized to the phone, and make the program redraw for every "/" typed.
    val suggestionsOver = suggestions != null && !stripShown && overlay != null

    if (overlay != null) {
        val panel: (@Composable () -> Unit)? = if (!commandsShown && !suggestionsOver) null else {
            {
                Column {
                    if (commandsShown) CommandPanel(suggestions ?: ALL_COMMANDS, sendEnabled = sendEnabled, onPick = { s ->
                        allCommands = false
                        pick(s)
                    })
                    if (suggestionsOver && suggestions != null) {
                        Column(Modifier.fillMaxWidth().background(Rex.surface)) {
                            HorizontalDivider(thickness = 0.5.dp, color = Rex.divider)
                            SlashSuggestions(suggestions, sendEnabled = sendEnabled, expanded = commandsShown, onExpand = toggleCommands, onPick = ::pick)
                        }
                    }
                }
            }
        }
        SideEffect { overlay.content = panel }
        DisposableEffect(overlay) { onDispose { overlay.content = null } }
    }

    Column(Modifier.fillMaxWidth().background(Rex.surface)
        .windowInsetsPadding(terminalInputIme(covered, modeBounds)).navigationBarsPadding()
        .then(if (covered) Modifier.focusProperties { canFocus = false }
            .clearAndSetSemantics { invisibleToUser() }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            } else Modifier),
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = Rex.divider)
        if (suggestions != null && !suggestionsOver) {
            SlashSuggestions(suggestions, sendEnabled = sendEnabled, expanded = commandsShown, onExpand = toggleCommands, onPick = ::pick)
        } else if (isClaude && stripShown) {
            val covered = info.value.prompt != null
            ClaudeBar(
                mode = stripValue(info.value.claudeMode, lastMode, covered),
                effort = claudePicker.effort,
                onCycleMode = { if (sendEnabled) controls.cycleMode() },
                onEffort = { send("/effort $it") },
                onCommand = ::command,
                enabled = sendEnabled,
                disabledReason = waiting,
                expanded = commandsShown,
                onExpand = toggleCommands,
                items = strip,
            )
        }
        // The strip's mode chip sends Shift+Tab for Claude, so while it shows the bar keeps its room for other keys.
        // Taken off the strip, the mode is back to the bar's Shift+Tab.
        val hiddenKeys by model.settings.hiddenKeys.flow.collectOnMain()
        val keyOrder by model.settings.keyOrder.flow.collectOnMain()
        val keys = remember(hiddenKeys, keyOrder) { model.settings.shownKeys(KEY_BAR_IDS) }
        KeyBar(
            controls, directTyping, onPaste, onToggleTyping, shiftTab = !(isClaude && stripShown && STRIP_MODE in strip), keys = keys,
            stripShown = stripShown,
            onToggleStrip = if (isClaude) ({ model.settings.claudeStripShown.value = !stripShown }) else null,
            enabled = ready,
        )
        if (!directTyping) {
            Composer(
                draft, ::updateDraft,
                when {
                    waiting != null -> waiting
                    menuOpen -> "Pick an option above"
                    else -> hint
                },
                working, controls,
                onSend = { text -> if (send(text)) updateDraft(TextFieldValue()) },
                menuOpen = menuOpen,
                enabled = ready,
                shell = shell,
                focusRequester = composerFocus.takeUnless { covered },
                inputEnabled = !covered,
            )
        }
    }

    confirming?.takeUnless { covered }?.let { (cmd, picked) ->
        val (title, body, action) = when (cmd) {
            "/exit" -> Triple("Quit Claude?", "Claude ends here. If it wasn't started from a shell, the pane closes.", "Quit")
            else -> Triple("Clear the conversation?", "Claude starts a new conversation. /resume can bring this one back.", "Clear")
        }
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = {
                TextButton(enabled = sendEnabled, onClick = {
                    confirming = null
                    if (send(cmd) && picked) updateDraft(TextFieldValue())
                }) { Text(action, color = if (sendEnabled) Rex.error else Rex.textDim) }
            },
            dismissButton = { TextButton(onClick = { confirming = null }) { Text("Cancel") } },
        )
    }
}

private class TerminalInputIme {
    var bottom: Int? = null
    var held = false
}

/** In chat only the upper sheet follows the keyboard, not the terminal panel underneath. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun terminalInputIme(covered: Boolean, bounds: ChatModeBounds?): WindowInsets {
    val ime = WindowInsets.ime
    val target = WindowInsets.imeAnimationTarget
    val last = remember { TerminalInputIme() }
    return remember(ime, target, covered, bounds) {
        object : WindowInsets by ime {
            override fun getBottom(density: Density): Int {
                val bottom = ime.getBottom(density)
                last.held = covered || bounds?.curtainVisible == true ||
                    (last.held && bottom != target.getBottom(density))
                return (if (last.held) last.bottom ?: bottom else bottom).also { last.bottom = it }
            }
        }
    }
}

/** Commands that end the conversation, or Claude itself, so a stray tap asks first. */
private val CONFIRMED_COMMANDS = setOf("/clear", "/exit")
