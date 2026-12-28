package com.jeffarese.rexmobile.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.model.TerminalFont
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Nerd Font icons are in a font of their own, which every terminal font falls back to. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IconFontTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun iconsLookTheSameInEveryTerminalFontAndInBold() {
        val fonts = TerminalFont.entries.map { RexFonts.terminal(context, it) }
        val folder = "\uf07b" // one that isn't in D2Coding, and is drawn alike in Jetendard
        val expected = draw(folder, fonts.first().regular)
        assertFalse("the icon should draw something", expected.sameAs(draw(" ", fonts.first().regular)))
        for ((regular, bold) in fonts) {
            assertTrue(expected.sameAs(draw(folder, regular)))
            assertTrue(expected.sameAs(draw(folder, bold!!)))
        }
    }

    private fun draw(text: String, face: Typeface): Bitmap {
        val paint = Paint().apply { typeface = face; textSize = 48f; isAntiAlias = true }
        assertTrue(paint.hasGlyph(text))
        return Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { Canvas(it).drawText(text, 8f, 48f, paint) }
    }
}
