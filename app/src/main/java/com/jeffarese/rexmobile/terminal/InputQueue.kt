package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.rex.ConnectionClosedException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream

/** The cursor's row and column, and the text of its row. */
internal data class CursorLine(val row: Int, val column: Int, val text: String)

/** SENT includes partial answers whose input was acknowledged. UNKNOWN means an input reply was lost. */
enum class AnswerDelivery { SENT, NOT_SENT, UNKNOWN }

/**
 * A block's input, sent one item at a time in the order it was given.
 *
 * Keys and pastes go as block.event calls, which the server runs one at a time in the order they
 * arrive on a connection. Ordinary keys are pipelined; card answers instead await each RPC so an
 * unsuccessful movement or write cannot be followed by Enter. Typed text goes by terminal.write,
 * which the server may run alongside events, so it waits until earlier events have been answered.
 */
internal class InputQueue(private val link: Link) {
    interface Link {
        /** Sends a block.event and returns once the request is on the connection; the job ends with its answer. */
        suspend fun event(type: String, payload: JsonObject): Job

        /** Types text with terminal.write, returning once that is answered. */
        suspend fun write(text: String)

        /** Open a single connection for a card answer, returning before any of its keys are sent. */
        suspend fun answerLink(): AnswerLink

        /** Waits for the ordered calls sent outside the queue, such as wheel events, to be answered. */
        suspend fun awaitOthers()

        /** Whether the terminal hands input to the program a line at a time; null if the server can't tell. */
        suspend fun canonical(): Boolean?

        /** Whether the program in front passes input on to another terminal, as ssh and tmux do; null if unknown. */
        suspend fun relaysInput(): Boolean?
    }

    interface AnswerLink {
        suspend fun event(type: String, payload: JsonObject)
        suspend fun write(text: String)
    }

    sealed interface AnswerStep {
        class Key(val key: RemoteKey) : AnswerStep
        class Text(val text: String) : AnswerStep
        /** A yes/no answer, entered only if the program reads a whole line. */
        class YesNo(val text: String) : AnswerStep
    }

    data class AnswerFrame(val prompt: ScreenPrompt?, val cursorLine: CursorLine? = null)

    sealed interface Item {
        class Bytes(val data: ByteArray) : Item
        class Paste(val text: String) : Item
        class Key(val key: RemoteKey) : Item
        class GuardedKey(
            val key: RemoteKey,
            val allowed: () -> Boolean,
            val settled: CompletableDeferred<Boolean>,
        ) : Item
        class Chat(
            val steps: List<ChatPasteStep>,
            val read: suspend (Boolean) -> String?,
            val onProgress: (ChatSendProgress) -> Unit,
            val settled: CompletableDeferred<Unit>,
            val visibleMarkerFloor: () -> java.math.BigInteger?,
            val keyAfterPaste: () -> RemoteKey = { RemoteKey.ENTER },
        ) : Item
        class Answer(
            val read: suspend () -> AnswerFrame?,
            val prepare: (ScreenPrompt) -> List<AnswerStep>?,
            val settled: CompletableDeferred<AnswerDelivery>,
        ) : Item
    }

    private val items = Channel<Item>(Channel.UNLIMITED, onUndeliveredElement = {
        if (it is Item.Answer) it.settled.complete(AnswerDelivery.NOT_SENT)
        if (it is Item.Chat) it.settled.completeExceptionally(java.io.IOException("The pane isn’t ready."))
        if (it is Item.GuardedKey) it.settled.complete(false)
    })
    /** The last event sent; once it is answered, so are the ones before it. */
    private var lastEvent: Job? = null

    fun offer(item: Item): Boolean = items.trySend(item).isSuccess

    /** Null when the input queue no longer accepts work. */
    fun offerAnswer(read: suspend () -> AnswerFrame?, prepare: (ScreenPrompt) -> List<AnswerStep>?): Deferred<AnswerDelivery>? {
        val settled = CompletableDeferred<AnswerDelivery>()
        return settled.takeIf { offer(Item.Answer(read, prepare, it)) }
    }

    /** Sends the items as they come, until cancelled. */
    suspend fun run() = try {
        drain()
    } finally {
        items.cancel()
    }

    private suspend fun drain() {
        val leftover = ByteArrayOutputStream()
        for (first in items) {
            var next: Item? = first
            // Coalesce typed bytes that are already waiting, sending them before any item behind them.
            while (next != null) {
                when (val item: Item = next) {
                    is Item.Bytes -> leftover.write(item.data)
                    is Item.Paste -> {
                        sendText(leftover)
                        event("paste", buildJsonObject { put("text", item.text) })
                        // Let the program finish taking the paste before keys that follow it, such as Enter.
                        lastEvent?.join()
                        delay(60)
                    }
                    is Item.Key -> {
                        sendText(leftover)
                        key(item.key)
                    }
                    is Item.GuardedKey -> try {
                        sendText(leftover)
                        awaitEvents()
                        val wire = link.answerLink()
                        withContext(Dispatchers.Main.immediate) {
                            if (item.settled.isActive && item.allowed()) {
                                wire.key(item.key)
                                item.settled.complete(true)
                            }
                        }
                    } catch (_: Exception) {
                        currentCoroutineContext().ensureActive()
                    } finally {
                        item.settled.complete(false)
                    }
                    is Item.Chat -> try {
                        sendText(leftover)
                        sendChat(item)
                    } finally {
                        item.settled.completeExceptionally(java.io.IOException("Lost the pane before confirming the send."))
                    }
                    is Item.Answer -> try {
                        try {
                            sendText(leftover)
                        } catch (e: Exception) {
                            item.settled.complete(AnswerDelivery.NOT_SENT)
                            throw e
                        }
                        sendAnswer(item)
                    } finally {
                        // If the pump was cancelled mid-answer, never start its retry timer.
                        item.settled.cancel()
                    }
                }
                next = items.tryReceive().getOrNull()
            }
            sendText(leftover)
        }
    }

    /**
     * Press, then release without waiting for either answer. Claude Code's keyboard mode doesn't
     * ask for releases, so the server drops them; a program that asks gets them in order.
     */
    private suspend fun key(key: RemoteKey) {
        event("key", keyPayload(key, "press"))
        event("key", keyPayload(key, "release"))
    }

    private suspend fun event(type: String, payload: JsonObject) {
        runCatching { link.event(type, payload) }.onSuccess { lastEvent = it }
    }

    /** Waits until every event sent so far, here or elsewhere, has been answered. */
    private suspend fun awaitEvents() {
        link.awaitOthers()
        lastEvent?.join()
    }

    private suspend fun sendText(buf: ByteArrayOutputStream) {
        if (buf.size() == 0) return
        val bytes = buf.toByteArray()
        val complete = RemoteTerminal.completeUtf8Length(bytes)
        buf.reset()
        if (complete < bytes.size) buf.write(bytes, complete, bytes.size - complete)
        if (complete == 0) return
        write(String(bytes, 0, complete, Charsets.UTF_8))
    }

    private suspend fun write(text: String) {
        awaitEvents()
        runCatching { link.write(text) }
    }

    private suspend fun sendChat(item: Item.Chat) {
        try {
            awaitEvents()
            if (!item.settled.isActive) return
            val wire = link.answerLink()
            withContext(Dispatchers.Main.immediate) {
                sendChatSequence(item.steps, read = { allowPasted ->
                    if (!item.settled.isActive) throw java.io.IOException("Chat send cancelled.")
                    item.read(allowPasted)
                }, onProgress = item.onProgress, paste = { text ->
                    wire.event("paste", buildJsonObject { put("text", text) })
                }, enter = {
                    // A single press is the submission; don’t send a follow-up event to the new screen.
                    val key = item.keyAfterPaste()
                    if (key == RemoteKey.ENTER) wire.event("key", keyPayload(key, "press")) else wire.key(key)
                }, visibleMarkerFloor = item.visibleMarkerFloor)
                item.settled.complete(Unit)
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            item.settled.completeExceptionally(e)
        }
    }

    private suspend fun sendAnswer(item: Item.Answer) {
        var attempt: AnswerAttempt? = null
        var agentMenu = false
        var submitting = false
        try {
            awaitEvents()
            val answerLink = link.answerLink()
            val start = item.read()
            val prompt = start?.prompt
            val steps = prompt?.let(item.prepare)
            if (start != null && prompt != null && !steps.isNullOrEmpty()) {
                val wire = AnswerAttempt(answerLink)
                attempt = wire
                agentMenu = prompt.agentMenu != null
                var expected: ScreenPrompt = prompt
                for ((index, step) in steps.withIndex()) {
                    if (prompt.agentMenu != null && item.read()?.prompt != expected) break
                    when (step) {
                        is AnswerStep.Key -> {
                            submitting = index == steps.lastIndex
                            wire.key(step.key)
                        }
                        is AnswerStep.Text -> wire.write(step.text)
                        is AnswerStep.YesNo -> answer(wire, step.text, start, item.read)
                    }
                    if (index < steps.lastIndex) {
                        expected = expected.afterStep(step) ?: break
                        if (!awaitMenu(expected, step is AnswerStep.Text, item.read)) break
                    }
                }
            }
        } catch (_: Exception) {
            if (attempt != null) currentCoroutineContext().ensureActive()
        }
        item.settled.complete(if (agentMenu && !submitting) AnswerDelivery.NOT_SENT
            else attempt?.delivery ?: AnswerDelivery.NOT_SENT)
    }

    private class AnswerAttempt(private val wire: AnswerLink) : AnswerLink {
        var delivery = AnswerDelivery.NOT_SENT
            private set

        override suspend fun event(type: String, payload: JsonObject) = track { wire.event(type, payload) }
        override suspend fun write(text: String) = track { wire.write(text) }

        private inline fun track(send: () -> Unit) {
            try {
                send()
                delivery = AnswerDelivery.SENT
            } catch (e: Exception) {
                if (e is TimeoutCancellationException || e is ConnectionClosedException) delivery = AnswerDelivery.UNKNOWN
                throw e
            }
        }
    }

    /** An RPC reply can precede its redraw on the stream. Wait for that redraw, not for a new menu. */
    private suspend fun awaitMenu(expected: ScreenPrompt, typing: Boolean, read: suspend () -> AnswerFrame?): Boolean {
        val highlight = expected.options.map { it.selected }
        val own = if (typing) expected.options.indexOfFirst { it.selected && it.role == PromptOption.Role.OWN } else -1
        fun matches(frame: AnswerFrame): Boolean? {
            val current = frame.prompt ?: return false
            if (current.sameAnswerMenu(expected)) return true.takeIf { current.options.map { it.selected } == highlight }
            // The input field may still show its old value or a partial echo. Only that
            // label may change while typing, and Enter still requires the exact new value.
            val sameWhileTyping = own >= 0 && current.options.getOrNull(own)?.role == PromptOption.Role.OWN &&
                current.copy(options = current.options.mapIndexed { index, option ->
                    if (index == own) option.copy(label = expected.options[own].label) else option
                }).sameAnswerMenu(expected)
            return false.takeUnless { sameWhileTyping }
        }
        return withTimeoutOrNull(MENU_REDRAW_MS) {
            var result = read()?.let(::matches)
            while (result == null) {
                delay(MENU_POLL_MS)
                result = read()?.let(::matches)
            }
            result
        } == true
    }

    /** Predict only the menu changes that our own keys are supposed to make. */
    private fun ScreenPrompt.afterStep(step: AnswerStep): ScreenPrompt? {
        val from = options.indexOfFirst { it.selected }
        return when (step) {
            is AnswerStep.Key -> {
                val to = when (step.key) {
                    RemoteKey.UP -> if (from >= 0) from - 1 else return null
                    RemoteKey.DOWN -> if (from >= 0) from + 1 else return null
                    // A digit before a write can only be answerOwn highlighting its empty field.
                    else -> options.indexOfFirst { option ->
                        option.role == PromptOption.Role.OWN && option.number?.takeIf { it in 1..9 }?.let(RemoteKey::digit) == step.key
                    }
                }
                if (to !in options.indices) return null
                copy(options = options.mapIndexed { i, option -> option.copy(selected = i == to) })
            }
            is AnswerStep.Text -> {
                if (options.getOrNull(from)?.role != PromptOption.Role.OWN) return null
                copy(options = options.mapIndexed { i, option -> if (i == from) option.copy(label = step.text.trimStart('\u007f')) else option })
            }
            is AnswerStep.YesNo -> null
        }
    }

    private suspend fun AnswerLink.key(key: RemoteKey) {
        event("key", keyPayload(key, "press"))
        event("key", keyPayload(key, "release"))
    }

    /**
     * Types a yes/no answer, then Enter only if the program reads a whole line. A program that reads
     * a single key, as zsh's `read -q` or bash's `read -n 1`, takes the answer alone, and an Enter
     * after it would answer whatever reads next, such as the next question.
     *
     * The terminal's mode tells them apart: line by line (canonical) or key by key. It is read
     * before the answer, while the program waits on it, because once a single-key read has its
     * answer the shell puts the terminal back in line mode for the commands after it. The mode after
     * the answer must agree. When the server can't tell, as on Windows, the screen decides.
     */
    private suspend fun answer(wire: AnswerLink, text: String, start: AnswerFrame, read: suspend () -> AnswerFrame?) {
        val before = mode()
        // Behind ssh, tmux and the like the question is read on the far side, so the terminal here
        // is raw whatever that side does: only the screen can tell.
        val relayed = before == false && runCatching { link.relaysInput() }.getOrNull() == true
        val question = read()?.takeIf { it == start } ?: return
        val lineBefore = question.cursorLine ?: return
        wire.write(text)
        val after = if (before == true) mode() else null
        val modeNeedsEnter = if (relayed) null else AnswerEnter.fromMode(before, after)
        if (modeNeedsEnter == false) return
        if (modeNeedsEnter == null) delay(ECHO_WAIT_MS)
        val live = read() ?: return
        // An echo can make the yes/no parser stop recognizing the prompt. In that case the
        // original cursor line plus our exact answer is the evidence that it hasn't changed.
        if (live.prompt != null && live.prompt != question.prompt) return
        val echoed = AnswerEnter.fromScreen(lineBefore, live.cursorLine, text)
        if (echoed || (modeNeedsEnter == true && live == question)) wire.key(RemoteKey.ENTER)
    }

    private suspend fun mode() = runCatching { link.canonical() }.getOrNull()

    companion object {
        private const val MENU_REDRAW_MS = 1500L
        private const val MENU_POLL_MS = 40L

        /** How long a program has to echo an answer, when the screen must tell whether it waits for Enter. */
        const val ECHO_WAIT_MS = 250L

        fun keyPayload(key: RemoteKey, action: String) = buildJsonObject {
            put("key", key.key)
            put("mods", key.mods)
            put("consumed_mods", "")
            put("text", key.text)
            put("unshifted_codepoint", key.codepoint)
            put("composing", false)
            put("action", action)
        }
    }
}

/** Whether a yes/no answer that was just typed still needs Enter. See [InputQueue]. */
internal object AnswerEnter {
    /**
     * From whether the terminal read input a line at a time before the answer and, for a line read,
     * after it, each null if the server couldn't tell: only a line read needs Enter. An unknown
     * mode before or during a line read needs screen evidence. The mode after alone can't tell
     * a line read from a single-key read whose shell has gone back to line mode.
     */
    fun fromMode(before: Boolean?, after: Boolean?): Boolean? = when (before) {
        null -> null
        false -> false
        true -> after
    }

    /**
     * From the screen before and after the answer: a line read echoes it and keeps the cursor just
     * after it on the question's row, where a single-key read takes it and moves on, or doesn't
     * echo it. Bash's `read -n 1` echoes it and waits for the script to go on, so it looks like a
     * line read for a while; only the terminal's mode tells those apart.
     */
    fun fromScreen(before: CursorLine?, after: CursorLine?, answer: String): Boolean {
        if (before == null || after == null) return false
        return after.row == before.row && after.column == before.column + answer.length &&
            after.text.endsWith(answer) && after.text.removeSuffix(answer).trimEnd() == before.text.trimEnd()
    }
}
