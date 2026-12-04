package com.jeffarese.rexmobile.terminal

import java.io.ByteArrayOutputStream

/**
 * Output held back while a snapshot or a redraw is on its way, with the resizes that came between
 * it, in stream order: output is drawn at the size it was written for. Main thread only.
 */
internal class HeldOutput {
    private sealed interface Part
    private class Bytes : Part { val out = ByteArrayOutputStream() }
    private class Resize(val columns: Int, val rows: Int) : Part

    private val parts = ArrayList<Part>()
    /** The part output is added to, until a resize or a [mark] starts another. */
    private var open: Bytes? = null

    val hasOutput get() = parts.any { it is Bytes && it.out.size() > 0 }

    fun write(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val part = open ?: Bytes().also { parts += it; open = it }
        part.out.write(bytes)
    }

    fun resize(columns: Int, rows: Int) {
        open = null
        parts += Resize(columns, rows)
    }

    /** Where the held output is now, for [drain] to start from. */
    fun mark(): Int {
        open = null
        return parts.size
    }

    /**
     * Hand all of it over and empty it. Before [from] only the last size counts, for what replaces that
     * output, which [atFrom] draws; from there it goes in order.
     */
    fun drain(from: Int, resize: (Int, Int) -> Unit, feed: (ByteArray) -> Unit = {}, atFrom: () -> Unit = {}) {
        val split = from.coerceIn(0, parts.size)
        (parts.subList(0, split).lastOrNull { it is Resize } as Resize?)?.let { resize(it.columns, it.rows) }
        atFrom()
        for (part in parts.subList(split, parts.size)) {
            when (part) {
                is Resize -> resize(part.columns, part.rows)
                is Bytes -> if (part.out.size() > 0) feed(part.out.toByteArray())
            }
        }
        parts.clear()
        open = null
    }
}
