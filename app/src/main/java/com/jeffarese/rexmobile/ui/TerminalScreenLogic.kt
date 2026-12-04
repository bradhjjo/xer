package com.jeffarese.rexmobile.ui

import android.view.KeyEvent
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.rex.StreamState
import com.jeffarese.rexmobile.rex.WindowView
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.RemoteKey
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.ScreenPrompt

/** True when the menu's highlighted option takes a typed answer, as Claude's "Type something." does: the message box fills it. */
internal fun ScreenPrompt.awaitsText(): Boolean =
    options.firstOrNull { it.selected }?.let { it.role == PromptOption.Role.OWN || it.label.startsWith("Type something", ignoreCase = true) } == true

/**
 * Esc and Shift+Tab go to the server as key events, which it encodes for the program's keyboard
 * mode (Claude Code turns on the Kitty protocol). As typed bytes, an Esc could also run into the
 * next bytes typed and be read as Alt plus that key. Other keys stay as bytes, which batch better.
 */
internal fun remoteKey(code: Int, ctrl: Boolean, alt: Boolean, shift: Boolean): RemoteKey? {
    val base = when {
        code == KeyEvent.KEYCODE_ESCAPE -> RemoteKey.ESCAPE
        code == KeyEvent.KEYCODE_TAB && shift -> RemoteKey.TAB
        else -> return null
    }
    val mods = listOfNotNull("shift".takeIf { shift }, "ctrl".takeIf { ctrl }, "alt".takeIf { alt }).joinToString("+")
    return base.copy(mods = mods, text = if (mods.isEmpty()) base.text else "")
}

/** Links in the terminal's text and history, newest first. */
internal fun screenLinks(terminal: RemoteTerminal): List<String> {
    val emu = terminal.session.emulator ?: return emptyList()
    val screen = emu.screen
    val text = screen.getSelectedText(0, -screen.activeTranscriptRows, emu.mColumns, emu.mRows, true, false)
    return findLinks(text.lines(), emu.mColumns)
}

/**
 * Whether the pane's program is busy, which keeps the screen on and turns Send into Stop: it says
 * it is working, or the screen offers to interrupt it. Only while [live] (host online, stream live):
 * after a drop the last status and screen read stay, and would keep the screen on until the user left.
 */
internal fun agentWorking(live: Boolean, state: String?, interruptible: Boolean): Boolean =
    live && (state == "working" || interruptible)

/**
 * What the Claude strip shows for its mode or effort: the value [read] from the screen, else the
 * [last] known one. While a prompt [covered] Claude's footer the last known one comes first, as the
 * only effort left on screen then may be the welcome banner's, from before any change.
 */
internal fun stripValue(read: String?, last: String?, covered: Boolean): String? =
    if (covered) last ?: read else read ?: last

/** Whether the screen on show is out of date because its host or stream is reconnecting. */
internal fun screenFaded(host: ConnStatus, stream: StreamState?): Boolean =
    host != ConnStatus.ONLINE || stream == StreamState.RECONNECTING

/** The terminal a tab opens to: its zoomed one, else its focused one, else its first. */
internal fun shownBlock(w: WindowView): String? {
    val ids = w.terminalBlocks.map { it.blockId }
    return w.zoomedBlockId?.takeIf { it in ids } ?: w.focusedBlockId?.takeIf { it in ids } ?: ids.firstOrNull()
}

/** The text of the rows shown from [topRow], as the screen has them. */
internal fun visibleText(terminal: RemoteTerminal, topRow: Int): String {
    val emu = terminal.session.emulator ?: return ""
    return emu.screen.getSelectedText(0, topRow, emu.mColumns, topRow + emu.mRows - 1, true, true).trimEnd()
}
