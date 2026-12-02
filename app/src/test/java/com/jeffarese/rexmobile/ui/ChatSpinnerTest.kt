package com.jeffarese.rexmobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class ChatSpinnerTest {
    private val figures = spinnerPlan().filter { it != "fold" }

    @Test
    fun startsAsFourDotsOnTheCorners() {
        val dots = spinnerDots(0f)
        assertEquals(4, dots.size)
        dots.forEach { assertEquals(1f, abs(it.x), 1e-3f); assertEquals(1f, abs(it.y), 1e-3f) }
    }

    @Test
    fun figuresComeInAShuffledOrderWithAFoldBetweenEach() {
        val plan = spinnerPlan()
        assertTrue(plan.first().startsWith("square"))
        plan.forEachIndexed { i, step -> assertEquals("step $i", i % 2 == 1, step == "fold") }
        figures.zipWithNext().forEach { (a, b) -> assertNotEquals(a.substringBefore(' '), b.substringBefore(' ')) }
        assertNotEquals(figures.first().substringBefore(' '), figures.last().substringBefore(' '))
        for (kind in listOf("square", "line", "triangle")) assertTrue(kind, figures.count { it.startsWith(kind) } >= 3)
        // Not a fixed three-step loop, and repeat counts vary.
        assertTrue(figures.windowed(3).map { it.joinToString { f -> f.substringBefore(' ') } }.toSet().size > 1)
        assertTrue(figures.filter { it.startsWith("square") }.toSet().size > 2)
        assertTrue(SPINNER_CYCLE_MS in 90_000..130_000)
    }

    @Test
    fun movesOvershootAndSettle() {
        assertEquals(0f, inertia(0f), 1e-6f)
        assertEquals(1f, inertia(1f), 1e-6f)
        val samples = (0..1000).map { inertia(it / 1000f) }
        assertTrue("runs past the target", samples.max() in 1.02f..1.12f)
        assertTrue("barely pulls back", samples.min() in -0.12f..0f)
        // Slow at both ends, fast in the middle.
        assertTrue(inertia(0.55f) - inertia(0.45f) > 5 * (inertia(0.05f) - inertia(0f)))
    }

    @Test
    fun showsEveryFigureAndTheFoldDot() {
        val counts = (0 until 20_000).map { spinnerDots(it / 20_000f).size }.toSet()
        assertEquals(setOf(1, 3, 4), counts)
    }

    @Test
    fun noDotJumps() {
        val n = 60_000
        var prev = spinnerDots(0f)
        for (i in 1..n) {
            val dots = spinnerDots(i.toFloat() / n)
            if (dots.size == prev.size) {
                // Dots are drawn alike, so match each one to the nearest dot of the previous frame.
                for (dot in dots) {
                    val d = prev.minOf { hypot(dot.x - it.x, dot.y - it.y) }
                    assertTrue("$dot jumps $d at ${i.toFloat() / n}", d < 0.15f)
                }
            }
            prev = dots
        }
    }
}
