package com.jeffarese.rexmobile.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Output held for a snapshot or a redraw comes back in stream order, with the resizes between it. */
class HeldOutputTest {
    private val held = HeldOutput()
    private val got = mutableListOf<String>()
    private fun drain(from: Int = 0, atFrom: () -> Unit = {}) =
        held.drain(from, { c, r -> got += "resize ${c}x$r" }, { got += "out ${String(it)}" }, atFrom)

    @Test
    fun outputAndResizesComeBackInOrder() {
        held.write("a".toByteArray())
        held.write("b".toByteArray())
        held.resize(40, 20)
        held.write("c".toByteArray())
        drain()
        assertEquals(listOf("out ab", "resize 40x20", "out c"), got)
        assertFalse(held.hasOutput)
    }

    @Test
    fun beforeTheMarkOnlyTheLastSizeCounts() {
        held.write("old".toByteArray())
        held.resize(40, 20)
        held.resize(50, 20)
        held.write("also old".toByteArray())
        val mark = held.mark()
        held.write("new".toByteArray())
        held.resize(60, 20)
        drain(mark) { got += "redraw" }
        assertEquals(listOf("resize 50x20", "redraw", "out new", "resize 60x20"), got)
    }

    @Test
    fun aFreshStreamKeepsTheSizeAndDropsTheOutput() {
        held.write("old".toByteArray())
        held.resize(40, 20)
        assertTrue(held.hasOutput)
        drain(Int.MAX_VALUE)
        assertEquals(listOf("resize 40x20"), got)
    }
}
