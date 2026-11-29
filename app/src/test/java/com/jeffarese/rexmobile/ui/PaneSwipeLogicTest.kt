package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.terminal.TerminalDragAxis
import com.jeffarese.rexmobile.terminal.terminalDragAxis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaneSwipeLogicTest {
    @Test
    fun slowDragsSettleAtAThirdOfTheWidthInEitherDirection() {
        assertEquals(0, paneSettleStep(-99f, 0f, 300f, previous = true, next = true))
        assertEquals(1, paneSettleStep(-100f, 0f, 300f, previous = true, next = true))
        assertEquals(-1, paneSettleStep(150f, 0f, 300f, previous = true, next = true))
    }

    @Test
    fun aFlingCommitsEarlyButAQuickReversalReturnsToTheCurrentPane() {
        assertEquals(1, paneSettleStep(-30f, -700f, 300f, previous = true, next = true))
        assertEquals(-1, paneSettleStep(30f, 700f, 300f, previous = true, next = true))
        assertEquals(0, paneSettleStep(-150f, 700f, 300f, previous = true, next = true))
    }

    @Test
    fun edgesResistAndNeverWrap() {
        val short = paneDragOffset(30f, 300f, previous = false, next = true)
        val long = paneDragOffset(150f, 300f, previous = false, next = true)
        assertTrue(short > 0f && long > short && long / 150f < short / 30f)
        assertEquals(-long, paneDragOffset(-150f, 300f, previous = true, next = false), 0f)
        assertEquals(-150f, paneDragOffset(-150f, 300f, previous = false, next = true), 0f)
        assertEquals(0, paneSettleStep(long, 800f, 300f, previous = false, next = true))
        assertEquals(0, paneSettleStep(-long, -800f, 300f, previous = true, next = false))
    }

    @Test
    fun aSinglePaneStaysPut() {
        assertEquals(0f, paneDragOffset(-150f, 300f, previous = false, next = false), 0f)
        assertEquals(0, paneSettleStep(-150f, -800f, 300f, previous = false, next = false))
    }

    @Test
    fun theFirstDirectionPastSlopWinsEvenIfTheFingerChangesDirection() {
        val start = TerminalDragAxis.UNDECIDED
        assertEquals(start, terminalDragAxis(start, 7f, 7f, 10f))
        val vertical = terminalDragAxis(start, 9f, 11f, 10f)
        assertEquals(TerminalDragAxis.VERTICAL, vertical)
        assertEquals(vertical, terminalDragAxis(vertical, 150f, 11f, 10f))
        val horizontal = terminalDragAxis(start, 11f, 9f, 10f)
        assertEquals(TerminalDragAxis.HORIZONTAL, horizontal)
        assertEquals(horizontal, terminalDragAxis(horizontal, 11f, 150f, 10f))
    }
}
