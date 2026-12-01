package com.jeffarese.rexmobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleShimmerTest {
    @Test
    fun sweepsCrossBothShortAndLongTitlesInTheSameTime() {
        val reverse = SHIMMER_SWEEP_MS + SHIMMER_PAUSE_MS
        for (chars in listOf(3, 30)) {
            val length = chars.toFloat()
            fun at(t: Long) = titleShimmerStep(t, chars).frame.centre!!
            assertEquals(length + 2.5f, at(0), 0f)
            assertEquals(length / 2, at(SHIMMER_SWEEP_MS / 2), 0f)
            assertTrue(at(SHIMMER_SWEEP_MS - SHIMMER_STEP_MS) < 0)
            assertEquals(-2.5f, at(reverse), 0f)
            assertEquals(length / 2, at(reverse + SHIMMER_SWEEP_MS / 2), 0f)
            assertTrue(at(reverse + SHIMMER_SWEEP_MS - SHIMMER_STEP_MS) > length)
        }
    }

    @Test
    fun pausesSleepForOneSecondAndPulseIsSoft() {
        val pulse = 2 * (SHIMMER_SWEEP_MS + SHIMMER_PAUSE_MS)
        fun step(t: Long) = titleShimmerStep(t, 12)
        for (start in listOf(SHIMMER_SWEEP_MS, pulse - SHIMMER_PAUSE_MS, pulse + SHIMMER_PULSE_MS)) {
            assertEquals(ShimmerStep(ShimmerFrame(), 1000), step(start))
        }
        assertEquals(ShimmerFrame(), step(pulse).frame)
        assertEquals(ShimmerFrame(glow = 0.45f), step(pulse + SHIMMER_PULSE_MS / 2).frame)
        assertEquals(step(0), step(SHIMMER_CYCLE_MS))
        var next = 0L
        while (next < SHIMMER_CYCLE_MS) {
            val delay = step(next).delayMs
            assertTrue(delay >= 56)
            next += delay
        }
        assertEquals(SHIMMER_CYCLE_MS, next)
    }

    @Test
    fun waveIsARaisedCosineWithASoftEdge() {
        assertEquals(1f, titleWaveAlpha(0f), 0f)
        assertEquals(0.5f, titleWaveAlpha(-0.5f), 0f)
        assertEquals(0.5f, titleWaveAlpha(0.5f), 0f)
        assertEquals(0f, titleWaveAlpha(1f), 0f)
        assertEquals(0f, titleWaveAlpha(1.1f), 0f)
    }

    @Test
    fun animationsOffUsesStaticAccentOnlyWhileWorking() {
        assertEquals(TitleInk.StaticAccent, titleInk(working = true, animationsOff = true))
        assertEquals(TitleInk.Base, titleInk(working = false, animationsOff = true))
        assertEquals(TitleInk.AnimatedAccent, titleInk(working = true, animationsOff = false))
        assertEquals(TitleInk.Base, titleInk(working = false, animationsOff = false))
    }
}
