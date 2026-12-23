package com.jeffarese.rexmobile.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.model.Themes
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Text reads at 4.5:1 or better on the cards and canvas of the app's own look and of every one of its themes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PaletteContrastTest {
    private val themes = Themes(ApplicationProvider.getApplicationContext()).all
    private val palettes = listOf(Themes.DEFAULT_NAME to Palette.Default) + themes.map { it.name to paletteOf(it) }

    @After
    fun tearDown() = Rex.wear(Palette.Default)

    private fun Palette.worst(c: Color) = Palette.contrastOn(c, listOf(bg, surface))

    private fun assertReadable(what: String, ratio: Float, least: Float = Palette.READABLE) =
        assertTrue("$what reads at ${"%.2f".format(ratio)}:1", ratio >= least - 0.01f)

    @Test
    fun lightChatComposerShowsItsControlsAndReadableAmberWarning() {
        for ((name, palette) in palettes.filterNot { it.second.dark }) {
            Rex.wear(palette)
            assertTrue("$name separates the composer controls from their background",
                Palette.contrast(ChatLook.composerButton, ChatLook.composer) > 1.1f)
            for (fill in listOf(ChatLook.composerButton, ChatLook.sheetCard, ChatLook.chip)) {
                assertReadable("$name's chat warning", Palette.contrast(ChatLook.warning, fill), 3f)
            }
        }
    }

    @Test
    fun everyThemeIsChecked() {
        assertEquals(16, palettes.size)
    }

    @Test
    fun glassTextReadsOnCanvasCardsAndItsAccent() {
        val p = Palette.Default
        val textTokens = mapOf(
            "text" to p.text, "textDim" to p.textDim, "textFaint" to p.textFaint,
            "accent" to p.accent, "unseen" to p.unseen, "working" to p.working,
            "blocked" to p.blocked, "done" to p.done, "usageWarn" to p.usageWarn, "error" to p.error,
            "planMode" to p.planMode, "acceptEdits" to p.acceptEdits, "bypassMode" to p.bypassMode,
        )
        for ((background, fill) in mapOf("bg" to p.bg, "surface" to p.surface)) {
            for ((token, ink) in textTokens) {
                val contrast = Palette.contrast(ink, fill)
                assertTrue("$token on $background reads at $contrast:1", contrast >= Palette.READABLE)
            }
            assertTrue(Palette.contrast(p.textDim, fill) >= Palette.contrast(p.textFaint, fill) * Palette.DIM_OVER_FAINT)
        }
        assertTrue(Palette.contrast(p.onAccent, p.accent) >= Palette.READABLE)
        assertTrue(Palette.contrast(p.onBlocked, p.blocked) >= Palette.READABLE)
        assertTrue(Palette.contrast(p.accent, p.keyActive) >= Palette.READABLE)
    }

    @Test
    fun chatTextReadsOverTheTerminalBehindTheGlass() {
        for ((name, p) in palettes) {
            val scrim = ChatLook.glassScrimAlpha(p, blurred = true)
            // The terminal has to stay visible, too.
            assertTrue("$name's scrim is $scrim", scrim in 0.36f..0.75f)
            val ink = if (p.dark) Color.White else Color.Black
            val glass = p.bg.copy(alpha = scrim).compositeOver(ink.copy(alpha = 0.35f).compositeOver(p.bg))
            assertReadable("$name's chat text", Palette.contrast(p.text, glass))
            assertReadable("$name's dim chat text", Palette.contrast(p.textDim, glass))
        }
    }

    @Test
    fun statusesAccentAndTerminalColorsAreReadable() {
        for ((name, p) in palettes) {
            for ((what, c) in listOf("working" to p.working, "needs you" to p.blocked, "done" to p.done, "failed" to p.error)) {
                assertReadable("$name's $what", p.worst(c))
            }
        }
        for (t in themes) {
            val p = paletteOf(t)
            assertReadable("${t.name}'s accent", p.worst(p.accent))
            assertReadable("${t.name}'s text on its accent", Palette.contrast(p.onAccent, p.accent))
            // Red, green, yellow, blue, magenta and cyan, and their bright ones, on the terminal's background.
            val bg = Color(t.terminalColors[TextStyle.COLOR_INDEX_BACKGROUND])
            for (i in (1..6) + (9..14)) assertReadable("${t.name}'s terminal color $i", Palette.contrast(Color(t.terminalColors[i]), bg))
        }
    }

    @Test
    fun dimAndFaintTextAreReadableAndStillAStepApart() {
        for ((name, p) in palettes) {
            val (text, dim, faint) = Triple(p.worst(p.text), p.worst(p.textDim), p.worst(p.textFaint))
            assertReadable("$name's faint text", faint)
            assertReadable("$name's dim text", dim, faint * Palette.DIM_OVER_FAINT)
            assertTrue("$name's text ($text) stands out more than its dim text ($dim)", text > dim)
        }
    }

    @Test
    fun claudesModesAndNoteAccentAreReadable() {
        for ((name, p) in palettes) {
            Rex.wear(p)
            for ((mode, c) in listOf("plan" to Rex.planMode, "accept edits" to Rex.acceptEdits, "bypass" to Rex.bypassMode)) {
                assertReadable("$name's $mode", p.worst(c))
                // As the Claude strip's chip draws it: on a faint wash of its own colour.
                assertReadable("$name's $mode on its chip", Palette.contrast(c, c.copy(alpha = 0.14f).compositeOver(p.surface)))
            }
            assertReadable("$name's note accent", p.worst(FyiAccent))
        }
    }

    @Test
    fun theAppsOwnLookKeepsItsColorsWhereTheyRead() {
        assertEquals(Color(0xFF48B0A2), Palette.Default.planMode)
        assertEquals(Color(0xFFAF87FF), Palette.Default.acceptEdits)
        assertEquals(Color(0xFFFF6B80), Palette.Default.bypassMode)
        Rex.wear(Palette.Default)
        assertEquals(Color(0xFFB1B9F9), FyiAccent)
    }
}
