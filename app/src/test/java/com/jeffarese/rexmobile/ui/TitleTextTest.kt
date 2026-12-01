package com.jeffarese.rexmobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TitleTextTest {
    @Test fun inlineCellsPreserveTextAndOffsets() {
        val input = "🛠 π \u2800⣿ name ⠈\u2900"
        val styled = requireNotNull(inlineBrailleTitle(input))
        assertEquals(input, styled.text)
        assertEquals(listOf(5 to 6, 6 to 7, 13 to 14), styled.getStringAnnotations(0, input.length).map { it.start to it.end })
    }

    @Test fun coversEveryBraillePatternButNotItsNeighbors() {
        val input = "\u27ff" + ('\u2800'..'\u28ff').joinToString("") + "\u2900"
        val styled = requireNotNull(inlineBrailleTitle(input))
        assertEquals((1..256).map { it to it + 1 }, styled.getStringAnnotations(0, input.length).map { it.start to it.end })
        assertNull(inlineBrailleTitle("π probe"))
    }

    @Test fun everyPatternUsesTheSameUnicodeDotGrid() {
        val values = listOf(1, 8, 2, 16, 4, 32, 64, 128)
        for (pattern in 0..255) {
            val cell = (0x2800 + pattern).toChar()
            assertEquals(pattern, values.indices.sumOf { if (brailleDotIsSet(cell, it / 2, it % 2)) values[it] else 0 })
        }
    }

    @Test fun animationKeyChangesForTextAndCellCountButNotForDotPatterns() {
        assertEquals(titleAnimationKey("π ⠙ probe"), titleAnimationKey("π ⣠ probe"))
        assertNotEquals(titleAnimationKey("π ⠙ probe"), titleAnimationKey("π ⣠⠙ probe"))
        assertNotEquals(titleAnimationKey("π ⠙ probe"), titleAnimationKey("π ⠙ done"))
    }
}
