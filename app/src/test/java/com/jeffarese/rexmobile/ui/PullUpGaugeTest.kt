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
        assertEquals(0.5f, pullUpProgress(isClaude = true, scrollbackRows = 0, distanceDp = 44f))
        assertEquals(1f, pullUpProgress(isClaude = true, scrollbackRows = 0, distanceDp = 88f))
        assertEquals(1f, pullUpProgress(isClaude = true, scrollbackRows = 0, distanceDp = 120f))
    }

    @Test
    fun opensOnlyWhenReleasedAtTheThreshold() {
        assertFalse(opensSideChat(pullUpProgress(true, 0, 87f), cancelled = false))
        assertTrue(opensSideChat(pullUpProgress(true, 0, 88f), cancelled = false))
        assertFalse(opensSideChat(pullUpProgress(true, 0, 120f), cancelled = true))
    }
}
