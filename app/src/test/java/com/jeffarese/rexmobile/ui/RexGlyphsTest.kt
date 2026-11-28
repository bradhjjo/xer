package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RexGlyphsTest {
    @Test
    fun everyGlyphHasACardAndResolves() {
        assertEquals(REX_GLYPHS.keys, REX_CARDS.keys)
        val drawables = R.drawable::class.java.fields
            .filter { it.name.startsWith("rex_glyph_") }
            .associate { it.name.removePrefix("rex_glyph_").replace('_', '-') to it.getInt(null) }
        assertEquals(REX_GLYPHS.keys, drawables.keys)
        for ((key, glyph) in REX_GLYPHS) {
            val resolved = glyphName(key)
            assertTrue("No glyph and card for $key ($resolved)", resolved in REX_GLYPHS && resolved in REX_CARDS)
            assertEquals("Drawable for $key", drawables.getValue(key), glyph.res)
        }
    }

    @Test
    fun looksUpProcessNamesAndRexNames() {
        val names = mapOf(
            "omp" to "omp",
            "oh-my-pi" to "omp",
            "pi" to "pi",
            "codex" to "codex",
            "claude-code" to "claude",
            "zsh" to "terminal",
            "shell" to "terminal",
            "shell-top" to "top",
            "kubernetes" to "kube",
            "kubectl" to "kube",
            "homebrew" to "brew",
            "git-changes" to "gitchanges",
            "vite-2" to "vite-plus",
            "subl" to "sublime",
        )
        for ((program, glyph) in names) assertEquals(program, glyph, glyphName(program))
        assertNull(glyphName("unknown-program"))
    }
}
