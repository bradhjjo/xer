package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.rex.StreamState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val REPLY_TIMEOUT_MS = 180_000L
/** Claude's panel is indented by four columns and keeps two free on the right. */
private const val PANEL_MARGIN = 6

/** Claude folds a longer paste into a placeholder. */
private const val MAX_PROMPT = 700

/** A side question. [earlier] is its chat so far, when Claude no longer has it; [fresh] when Claude should drop other chats. */
internal data class SideAsk(val text: String, val earlier: List<Pair<String, String>> = emptyList(), val fresh: Boolean = false) {
    /** What to type after /btw: the question, after as much of [earlier] as fits. */
    val prompt: String get() {
        val kept = ArrayDeque<String>()
        var room = MAX_PROMPT - text.length - CONTEXT_LEAD.length - QUESTION_LEAD.length
        for ((question, reply) in earlier.asReversed()) {
            val turn = "Q: ${question.oneLine(120)} A: ${reply.oneLine(240)} "
            if (turn.length > room) break
            room -= turn.length
            kept.addFirst(turn)
        }
        return if (kept.isEmpty()) text else CONTEXT_LEAD + kept.joinToString("") + QUESTION_LEAD + text
    }

    private fun String.oneLine(max: Int) = replace(Regex("""\s+"""), " ").trim().let { if (it.length > max) it.take(max - 1) + "…" else it }

    private companion object {
        const val CONTEXT_LEAD = "Earlier in this side chat: "
        const val QUESTION_LEAD = "New question: "
    }
}

/**
 * Asks Claude [question] with /btw and reads its reply off the panel it opens, as Markdown. [submit] types
 * the command and presses Enter, or throws with the reason it can't. The panel covers Claude's prompt, so it
 * is closed again however this ends, cancelled included; Escape is only pressed while the panel is up, as it
 * would interrupt Claude's turn otherwise.
 *
 * Claude answers with its earlier /btw questions in mind. [fresh] makes it forget them once this is answered.
 */
internal suspend fun RemoteTerminal.askSideQuestion(
    question: String, fresh: Boolean = false, submit: suspend (command: String) -> Unit = ::pasteSideQuestion,
): Result<String> {
    try {
        submit("/btw $question")
    } catch (e: java.io.IOException) {
        return sideChatError(e.message ?: "The pane isn't ready.")
    } catch (e: CancellationException) {
        // Enter may already be on its way.
        withContext(NonCancellable) { closeSideChat(question) }
        if (e is TimeoutCancellationException) return sideChatError("Sending the question timed out.")
        throw e
    }
    try {
        val reply = withTimeoutOrNull(REPLY_TIMEOUT_MS) { readSideReply(question) }
            ?: return sideChatError("Claude took too long to answer.")
        if (fresh && reply.isSuccess) forgetEarlierQuestions(question)
        return reply
    } finally {
        withContext(NonCancellable) { closeSideChat(question) }
    }
}

private suspend fun RemoteTerminal.pasteSideQuestion(command: String) {
    val emulator = session.emulator
    if (emulator == null || !canReadSideChat()) throw java.io.IOException("The pane isn't ready.")
    val prompt = ScreenReader.read(emulator)
    if (prompt.claudeInput != "" || prompt.prompt != null || prompt.survey != null) {
        throw java.io.IOException("Clear Claude's input or close its overlay before sending.")
    }
    paste(command)
    sendKey(RemoteKey.ENTER)
}

private suspend fun RemoteTerminal.readSideReply(question: String): Result<String> {
    var screen = readSideChat(question)
    while (screen == null) {
        delay(150)
        screen = readSideChat(question)
    }
    val marksMore = screen.more
    var current: SideChatScreen = screen
    val rows = current.rows.toMutableList()
    while (if (marksMore) current.more else current.scrollable) {
        val before = current
        sendKey(RemoteKey.DOWN)
        // Without a ↓ mark the scroll hint stays at the bottom too, and no change means Claude is at the end.
        val after = withTimeoutOrNull(if (marksMore) 5_000 else 1_500) {
            var next: SideChatScreen?
            do {
                delay(if (marksMore) 40 else 150)
                next = readSideChat(question)
            } while (next == null || next.rows == before.rows)
            next
        } ?: if (marksMore) return sideChatError("Couldn't read all of Claude's side reply.") else break
        rows += sideChatNewRows(before.rows, after.rows)
            ?: return sideChatError("Couldn't follow Claude's side reply.")
        current = after
    }
    val columns = session.emulator?.mColumns ?: return sideChatError("The pane isn't ready.")
    return Result.success(sideChatMarkdown(rows, columns - PANEL_MARGIN))
}

private suspend fun RemoteTerminal.forgetEarlierQuestions(question: String) {
    fun offered() = session.emulator?.let { sideChatHasHistory(ScreenReader.visibleLines(it), question) } == true
    if (!offered()) return
    val pressed = guardedKey(RemoteKey.letter('x')) { canReadSideChat() && offered() } ?: return
    withTimeoutOrNull(2_000) {
        if (pressed.await()) while (offered()) delay(50)
    }
}

/** The panel may still be on its way when a question is stopped right after it was sent. */
private suspend fun RemoteTerminal.closeSideChat(question: String) {
    fun open() = session.emulator?.let { sideChatOpenFor(ScreenReader.visibleLines(it), question) } == true
    withTimeoutOrNull(2_000) { while (!open()) delay(50) } ?: return
    val pressed = guardedKey(RemoteKey.ESCAPE) { canReadSideChat() && open() } ?: return
    // Claude's prompt has to be back before the chat can send again.
    withTimeoutOrNull(3_000) {
        if (pressed.await()) while (open()) delay(50)
    }
}

private fun RemoteTerminal.canReadSideChat() = streamState.value == StreamState.LIVE &&
    !syncing.value && !catchingUp.value && !session.isUpdateHeld

private fun RemoteTerminal.readSideChat(question: String): SideChatScreen? {
    if (!canReadSideChat()) return null
    return readSideChatScreen(session.emulator ?: return null, question)
}

private fun sideChatError(message: String): Result<String> = Result.failure(IllegalStateException(message))
