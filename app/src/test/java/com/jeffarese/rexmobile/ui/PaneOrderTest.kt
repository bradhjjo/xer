package com.jeffarese.rexmobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaneOrderTest {
    @Test
    fun sideBySidePanesFollowLeftToRightWithinTheRowTolerance() {
        val placed = listOf(
            "right" to listOf(0.5, 0.0, 0.5, 1.0),
            "left" to listOf(0.0, 0.005, 0.5, 0.995),
        )
        assertEquals(listOf("left", "right"), paneOrder(placed))
        assertEquals("right", neighbourPane(placed, "left", 1))
        assertEquals("left", neighbourPane(placed, "right", -1))
    }

    @Test
    fun stackedPanesFollowTopToBottom() {
        val placed = listOf(
            "bottom" to listOf(0.0, 0.5, 1.0, 0.5),
            "top" to listOf(0.0, 0.0, 1.0, 0.5),
        )
        assertEquals(listOf("top", "bottom"), paneOrder(placed))
    }

    @Test
    fun aTallLeftPaneIsFollowedByBothRightPanes() {
        val placed = listOf(
            "bottomRight" to listOf(0.5, 0.5, 0.5, 0.5),
            "topRight" to listOf(0.5, 0.0, 0.5, 0.5),
            "left" to listOf(0.0, 0.0, 0.5, 1.0),
        )
        assertEquals(listOf("left", "topRight", "bottomRight"), paneOrder(placed))
        assertEquals("bottomRight", neighbourPane(placed, "topRight", 1))
    }

    @Test
    fun firstAndLastPanesDoNotWrap() {
        val placed = listOf(
            "left" to listOf(0.0, 0.0, 0.5, 1.0),
            "right" to listOf(0.5, 0.0, 0.5, 1.0),
        )
        assertNull(neighbourPane(placed, "left", -1))
        assertNull(neighbourPane(placed, "right", 1))
    }

    @Test
    fun anUnknownCurrentPaneHasNoNeighbour() {
        val placed = listOf("pane" to listOf(0.0, 0.0, 1.0, 1.0))
        assertNull(neighbourPane(placed, "missing", 1))
        assertNull(neighbourPane(placed, null, 1))
    }
}
