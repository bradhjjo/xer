package com.jeffarese.rexmobile.chat

internal data class ChatSseEvent(val name: String, val data: String, val oversized: Boolean = false)

/** The reader decodes UTF-8; chunks can end anywhere, including between CR and LF. */
internal class ChatSseParser {
    private var eventBytes = 0
    private var highSurrogate = false
    private var line = StringBuilder()
    private var data = StringBuilder()
    private var name = ""
    private var first = true
    private var afterCr = false
    // At the exact limit a final CR is valid by itself, but an ensuing LF makes it oversized.
    private var atCrLimit: ChatSseEvent? = null
    private var dropping = false
    private var oversizedItem = false
    private var nonemptyLine = false

    fun feed(chars: CharArray, size: Int = chars.size): List<ChatSseEvent> = buildList {
        for (i in 0 until size) {
            val char = chars[i]
            if (first) {
                first = false
                if (char == '\uFEFF') continue
            }
            val pairedLf = afterCr && char == '\n'
            afterCr = char == '\r'
            atCrLimit?.let { event ->
                if (!pairedLf) add(event) else if (event.name == "item") add(oversizeNotice())
                atCrLimit = null
            }
            if (pairedLf && eventBytes == 0 && !dropping) continue // LF of the frame delimiter
            val newline = char == '\n' || afterCr
            if (!dropping) {
                eventBytes += when {
                    char.code < 0x80 -> 1
                    char.code < 0x800 -> 2
                    char.isLowSurrogate() && highSurrogate -> 1 // 3 + 1 bytes for the pair
                    else -> 3
                }
                highSurrogate = char.isHighSurrogate()
                // The feed puts `event: item` before its data. Keep only that fact once
                // the frame crosses the budget, and consume through its blank line.
                if (eventBytes > MAX_EVENT_BYTES) {
                    dropping = true
                    oversizedItem = name == "item"
                    nonemptyLine = line.isNotEmpty()
                    line = StringBuilder()
                    resetEvent()
                }
            }
            if (pairedLf) continue
            if (dropping) {
                if (newline && !nonemptyLine) {
                    dropping = false
                    if (oversizedItem) add(oversizeNotice())
                }
                nonemptyLine = !newline
            } else if (newline) {
                val atLimit = afterCr && eventBytes == MAX_EVENT_BYTES
                finishLine()?.let { if (atLimit) atCrLimit = it else add(it) }
                line.clear()
            } else line.append(char)
        }
    }

    fun endOfStream(): ChatSseEvent? = atCrLimit.also { atCrLimit = null }

    private fun oversizeNotice() = ChatSseEvent("item", "", oversized = true)

    private fun finishLine(): ChatSseEvent? {
        if (line.isEmpty()) {
            val event = if (data.isEmpty()) null else ChatSseEvent(name.ifEmpty { "message" }, data.substring(0, data.length - 1))
            if (line.capacity() > RETAIN_CHARS) line = StringBuilder()
            resetEvent()
            return event
        }
        val colon = line.indexOf(':')
        val fieldEnd = if (colon < 0) line.length else colon
        val start = when {
            colon < 0 -> line.length
            line.getOrNull(colon + 1) == ' ' -> colon + 2
            else -> colon + 1
        }
        when {
            fieldEnd == 5 && line.startsWith("event") -> name = line.substring(start)
            fieldEnd == 4 && line.startsWith("data") -> data.append(line, start, line.length).append('\n')
        }
        return null
    }

    private fun resetEvent() {
        eventBytes = 0
        highSurrogate = false
        name = ""
        if (data.capacity() > RETAIN_CHARS) data = StringBuilder() else data.clear()
    }

    companion object {
        internal const val MAX_EVENT_BYTES = 4 * 1024 * 1024
        private const val RETAIN_CHARS = 32 * 1024
    }
}
