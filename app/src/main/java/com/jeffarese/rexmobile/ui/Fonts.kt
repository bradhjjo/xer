package com.jeffarese.rexmobile.ui

import android.content.Context
import android.content.res.Resources
import android.graphics.Typeface
import android.graphics.fonts.FontStyle
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.res.ResourcesCompat
import com.jeffarese.rexmobile.R

/**
 * The terminal uses D2Coding with JetBrainsMono Nerd Font Mono and Noto's symbol fonts as fallbacks.
 * Compose text uses the Nerd Font and Noto's symbol fonts.
 *
 * Custom fallback families need Android 10. Earlier versions use Android's system fallback.
 * Built on first use, or ahead of it by [prewarm]; anything that fails to load falls back rather than
 * failing the app. Each is built once, whichever thread asks first, while the others wait for it.
 */
object RexFonts {
    private val SYMBOLS = intArrayOf(R.font.noto_sans_symbols2, R.font.noto_sans_symbols, R.font.noto_sans_math)

    @Volatile private var app: Context? = null
    /** The shared font files, loaded on first use. */
    private val files by lazy { if (Build.VERSION.SDK_INT >= 29) loadFiles() else null }
    private val terminal by lazy {
        build { terminal(FontStyle.FONT_WEIGHT_NORMAL) } ?: plain(R.font.d2coding_regular) ?: Typeface.MONOSPACE
    }
    private val terminalBold by lazy {
        build { terminal(FontStyle.FONT_WEIGHT_BOLD) } ?: plain(R.font.d2coding_bold)
    }
    private val mono by lazy { build { mono() } }

    /** Remember the app, to load the fonts from when they are first wanted. */
    fun init(context: Context) {
        app = context.applicationContext
    }

    /** Build the fonts now, off the main thread, so the first terminal or screen of them doesn't wait. */
    fun prewarm() {
        terminal
        terminalBold
        mono
    }

    fun terminal(context: Context): Typeface {
        if (app == null) init(context)
        return terminal
    }

    fun terminalBold(context: Context): Typeface? {
        if (app == null) init(context)
        return terminalBold
    }

    /** For Compose: regular and bold, with the symbol fonts when there are custom fallbacks. */
    fun monoFamily(): FontFamily = mono?.let { FontFamily(it) }
        ?: FontFamily(Font(R.font.jetbrains_mono), Font(R.font.jetbrains_mono_bold, FontWeight.Bold))

    private fun plain(id: Int): Typeface? = app?.let { ctx -> runCatching { ResourcesCompat.getFont(ctx, id) }.getOrNull() }

    private fun build(typeface: Files.() -> Typeface): Typeface? {
        if (Build.VERSION.SDK_INT < 29) return null
        // Throwable: some environments, such as unit tests, can't load fonts at all.
        return try {
            files?.typeface()
        } catch (e: Throwable) {
            null
        }
    }

    @RequiresApi(29)
    private fun loadFiles(): Files? {
        val res = app?.resources ?: return null
        return try {
            Files(res)
        } catch (e: Throwable) {
            null
        }
    }

    /** The fonts, shared by the typefaces built from them. */
    @RequiresApi(29)
    private class Files(res: Resources) {
        private fun font(res: Resources, id: Int, weight: Int = 400) = android.graphics.fonts.Font.Builder(res, id).setWeight(weight).build()

        // Unmodified standard TTFs from https://github.com/naver/d2-coding-font/releases/tag/VER1.4.0.
        private val d2codingRegular = font(res, R.font.d2coding_regular)
        private val d2codingBold = font(res, R.font.d2coding_bold, FontStyle.FONT_WEIGHT_BOLD)
        private val nerdRegular = font(res, R.font.jetbrains_mono)
        private val nerdBold = font(res, R.font.jetbrains_mono_bold, FontStyle.FONT_WEIGHT_BOLD)

        // The fonts are made before any family: `new FontFamily.Builder(font(…))` loads the Builder class before
        // its argument, and where its natives aren't there yet, as in unit tests, that breaks Typeface for good.
        private val d2coding = android.graphics.fonts.FontFamily.Builder(d2codingRegular).addFont(d2codingBold).build()
        private val nerd = android.graphics.fonts.FontFamily.Builder(nerdRegular).addFont(nerdBold).build()
        private val symbols = SYMBOLS.map { android.graphics.fonts.FontFamily.Builder(font(res, it)).build() }

        fun terminal(weight: Int): Typeface = withSymbols(Typeface.CustomFallbackBuilder(d2coding)
            .addCustomFallback(nerd)
            .setStyle(FontStyle(weight, FontStyle.FONT_SLANT_UPRIGHT)))

        fun mono(): Typeface = withSymbols(Typeface.CustomFallbackBuilder(nerd))

        private fun withSymbols(builder: Typeface.CustomFallbackBuilder): Typeface {
            for (family in symbols) builder.addCustomFallback(family)
            return builder.setSystemFallback("monospace").build()
        }
    }
}
