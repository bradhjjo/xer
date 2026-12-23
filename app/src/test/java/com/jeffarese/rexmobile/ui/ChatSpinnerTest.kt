package com.jeffarese.rexmobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class ChatSpinnerTest {
    @Test
    fun workingIsFourDotsOnTheCornersAndThinkingThreeOnALine() {
        val square = spinnerDots(line = false, ms = 0)
        assertEquals(4, square.size)
        square.forEach { assertEquals(1f, abs(it.x), 0.06f); assertEquals(1f, abs(it.y), 0.06f) }
        val line = spinnerDots(line = true, ms = 0)
        assertEquals(3, line.size)
        line.forEach { assertEquals(0f, it.y, 1e-3f) }
    }

    @Test
    fun cornersSwapInTurnWithoutPullingBack() {
        fun moved(ms: Long, dot: Int) = spinnerDots(line = false, ms)[dot].let { hypot(it.x, it.y) to it.x }
        val first = (0L..745L).map { moved(it, 0).second }
        assertEquals(-1f, first.first(), 1e-3f)
        assertEquals(1f, first.last(), 1e-3f)
        assertTrue("never turns back", first.zipWithNext().all { (a, b) -> b >= a - 1e-4f })
        // Each pair rests on its corners after its swap; the next one starts 625 ms after the last.
        assertEquals(1f, moved(1_249, 0).second, 1e-3f)
        assertEquals(1f, moved(625, 2).second, 1e-3f)
        assertTrue(moved(1_000, 2).second < 0.5f)
    }

    @Test
    fun lineMovesOvershootAndSettle() {
        assertEquals(0f, inertia(0f), 1e-6f)
        assertEquals(1f, inertia(1f), 1e-6f)
        val samples = (0..1000).map { inertia(it / 1000f) }
        assertTrue("runs past the target", samples.max() in 1.02f..1.12f)
        assertTrue("barely pulls back", samples.min() in -0.12f..0f)
        // Slow at both ends, fast in the middle.
        assertTrue(inertia(0.55f) - inertia(0.45f) > 5 * (inertia(0.05f) - inertia(0f)))
    }

    @Test
    fun noDotJumpsAcrossLoops() {
        for (line in listOf(false, true)) {
            var prev = spinnerDots(line, 0)
            for (ms in 1L..8_000L) {
                val dots = spinnerDots(line, ms)
                for (dot in dots) {
                    val d = prev.minOf { hypot(dot.x - it.x, dot.y - it.y) }
                    assertTrue("$dot jumps $d at $ms ms", d < 0.15f)
                }
                prev = dots
            }
        }
    }

    @Test
    fun thinkingLabelComesFromClaudeCodesSpinnerStatus() {
        assertEquals("1m 26s · thinking…", claudeThinkingLabel("(1m 26s · ↓ 2.1k tokens · thinking)"))
        assertEquals("1s · thinking…", claudeThinkingLabel("(1s · thinking with medium effort)"))
        assertEquals("10m 48s · thought for 3s", claudeThinkingLabel("(10m 48s · ↓ 31.3k tokens · thought for 3s)"))
        assertEquals("2s · thinking…", claudeThinkingLabel("(running Stop hook · 2s · thinking"))
        assertNull(claudeThinkingLabel("(1s · ↓ 4 tokens)"))
        assertNull(claudeThinkingLabel(null))
    }

    @Test
    fun verbsMoveOnEverySixSecondsAndWrapAround() {
        assertEquals(5, claudeVerbIndex(5, 5_999))
        assertEquals(6, claudeVerbIndex(5, 6_000))
        assertEquals(0, claudeVerbIndex(CLAUDE_VERBS.lastIndex, 6_000))
    }

    @Test
    fun verbsAreClaudeCodesWithTheAppsScheming() {
        assertEquals(188, CLAUDE_VERBS.size)
        assertTrue("Scheming" in CLAUDE_VERBS)
        assertEquals(CLAUDE_VERBS.indexOf("Schlepping") - 1, CLAUDE_VERBS.indexOf("Scheming"))
    }
}
