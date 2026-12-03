package com.jeffarese.rexmobile.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class StackLayersTest {
    @Test
    fun layersStartAtTwoPanesAndCapAtThree() {
        assertEquals(0, stackLayers(0))
        assertEquals(0, stackLayers(1))
        assertEquals(1, stackLayers(2))
        assertEquals(2, stackLayers(3))
        assertEquals(2, stackLayers(8))
    }
}
