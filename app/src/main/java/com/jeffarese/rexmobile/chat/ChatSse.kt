package com.jeffarese.rexmobile.chat

internal data class ChatSseEvent(val name: String, val data: String)

/** The reader decodes UTF-8; chunks can end anywhere, including between CR and LF. */
internal class ChatSseParser {
    private val line = StringBuilder()
    private val data = StringBuilder()
    private var name = ""
    private var first = true
    private var afterCr = false

    fun feed(chars: CharArray, size: Int = chars.size): List<ChatSseEvent> = buildList {
        for (i in 0 until size) {
            val char = chars[i]
            if (first) {
                first = false
                if (char == '\uFEFF') continue
            }
            if (afterCr && char == '\n') {
                afterCr = false
                continue
            }
            afterCr = char == '\r'
            if (char == '\n' || afterCr) {
                finishLine()?.let { add(it) }
                line.clear()
            } else line.append(char)
        }
    }

    private fun finishLine(): ChatSseEvent? {
        if (line.isEmpty()) {
            val event = if (data.isEmpty()) null else ChatSseEvent(name.ifEmpty { "message" }, data.dropLast(1).toString())
            name = ""
            data.clear()
            return event
        }
        val colon = line.indexOf(':')
        if (colon == 0) return null
        val field = if (colon < 0) line.toString() else line.substring(0, colon)
        val value = if (colon < 0) "" else line.substring(colon + 1).removePrefix(" ")
        when (field) {
            "event" -> name = value
            "data" -> data.append(value).append('\n')
        }
        return null
    }
}
