package com.jeffarese.rexmobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PullUpGaugeTest {
    @Test
    fun onlyClaudeAtTheBottomCanPull() {
        assertEquals(0f, pullUpProgress(isClaude = true, scrollbackRows = 2, distanceDp = 120f))
        assertEquals(0f, pullUpProgress(isClaude = false, scrollbackRows = 0, distanceDp = 120f))
    }

    @Test
    fun progressTracksDistanceAndClampsAtBothEnds() {
        assertEquals(0f, pullUpProgress(isClaude = true, scrollbackRows = 0, distanceDp = -12f))
        assertEquals(0.5f, pullUpProgress(isClaude = true, scrollbackRows = 0, distanceDp = 88f))
        assertEquals(1f, pullUpProgress(isClaude = true, scrollbackRows = 0, distanceDp = 176f))
        assertEquals(1f, pullUpProgress(isClaude = true, scrollbackRows = 0, distanceDp = 240f))
    }

    @Test
    fun opensOnlyWhenReleasedAtTheThreshold() {
        assertFalse(opensSideChat(pullUpProgress(true, 0, 175f), cancelled = false))
        assertTrue(opensSideChat(pullUpProgress(true, 0, 176f), cancelled = false))
        assertFalse(opensSideChat(pullUpProgress(true, 0, 240f), cancelled = true))
    }

    @Test
    fun hapticsAdvanceThroughTenStepsOnlyOnceEach() {
        var highest = 0
        val cues = mutableListOf<Int>()
        fun update(progress: Float) {
            val step = pullUpStep(progress, highest)
            if (step > highest) cues += step
            highest = step
        }
        update(0.099f)
        assertTrue(cues.isEmpty())
        for (i in 1..10) {
            val progress = i / 10f
            update(progress)
            update(progress - 0.02f)
            update(progress)
        }
        update(0f)
        update(1f)
        assertEquals((1..10).toList(), cues)
    }
}
