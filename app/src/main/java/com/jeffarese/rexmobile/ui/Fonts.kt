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
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontVariation
import com.jeffarese.rexmobile.model.ChatFont
import com.jeffarese.rexmobile.model.TerminalFont
import android.graphics.fonts.Font as PlatformFont
import android.graphics.fonts.FontFamily as PlatformFontFamily

/**
 * The terminal uses D2Coding with JetBrains Mono as a fallback, or Jetendard.
 * Both terminal fonts fall back to the Nerd Font icons and Noto's symbol fonts.
 * Compose text uses JetBrains Mono, the icons and Noto's symbol fonts.
 * The icons look the same in all of these fonts, so they are in one of their own (scripts/build-fonts.py).
 *
 * Custom fallback families need Android 10. Earlier versions use Android's system fallback.
 * Built on first use, or ahead of it by [prewarm]; anything that fails to load falls back rather than
 * failing the app. Each is built once, whichever thread asks first, while the others wait for it.
 */
object RexFonts {
    private val SYMBOLS = intArrayOf(R.font.noto_sans_symbols2, R.font.noto_sans_symbols, R.font.noto_sans_math)

    @Volatile private var app: Context? = null
    private val d2coding by lazy {
        loadTerminal(TerminalFont.D2CODING, R.font.d2coding_regular, R.font.d2coding_bold)
    }
    private val jetendard by lazy {
        loadTerminal(TerminalFont.JETENDARD, R.font.jetendard_regular, R.font.jetendard_bold)
    }
    private val mono by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) CustomFonts.mono() else null
    }

    data class TerminalTypefaces(val regular: Typeface, val bold: Typeface?)

    /** Remember the app, to load the fonts from when they are first wanted. */
    fun init(context: Context) {
        app = context.applicationContext
    }

    /** Build the fonts now, off the main thread, so the first terminal or screen of them doesn't wait. */
    fun prewarm(choice: TerminalFont) {
        terminal(choice)
        mono
    }

    fun terminal(context: Context, choice: TerminalFont): TerminalTypefaces {
        if (app == null) init(context)
        return terminal(choice)
    }

    fun terminalFamily(context: Context, choice: TerminalFont): FontFamily = FontFamily(terminal(context, choice).regular)

    private fun terminal(choice: TerminalFont): TerminalTypefaces = when (choice) {
        TerminalFont.D2CODING -> d2coding
        TerminalFont.JETENDARD -> jetendard
    }

    /** Pretendard's variable font at the weights the chat uses. */
    @OptIn(ExperimentalTextApi::class)
    private val pretendard by lazy {
        FontFamily(listOf(400, 500, 600, 700).map { weight ->
            Font(R.font.pretendard_variable, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
        })
    }

    /** The chat font, or null for the phone's own. */
    fun chatFamily(choice: ChatFont): FontFamily? = when (choice) {
        ChatFont.PRETENDARD -> pretendard
        ChatFont.SYSTEM -> null
    }

    /** For Compose: regular and bold, with the symbol fonts when there are custom fallbacks. */
    fun monoFamily(): FontFamily = mono?.let { FontFamily(it) }
        ?: FontFamily(Font(R.font.jetbrains_mono), Font(R.font.jetbrains_mono_bold, FontWeight.Bold))

    private fun plain(id: Int): Typeface? = app?.let { ctx -> runCatching { ResourcesCompat.getFont(ctx, id) }.getOrNull() }

    private fun loadTerminal(choice: TerminalFont, regular: Int, bold: Int): TerminalTypefaces {
        val custom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) CustomFonts.terminal(choice, regular, bold) else null
        return custom ?: TerminalTypefaces(plain(regular) ?: Typeface.MONOSPACE, plain(bold))
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private object CustomFonts {
        private val files by lazy { app?.resources?.let(::Files) }

        fun terminal(choice: TerminalFont, regular: Int, bold: Int): TerminalTypefaces? =
            build { terminal(choice, regular, bold) }

        fun mono(): Typeface? = build { mono() }

        private fun <T> build(typeface: Files.() -> T): T? {
            // Throwable: some environments, such as unit tests, can't load fonts at all.
            return try {
                files?.typeface()
            } catch (e: Throwable) {
                null
            }
        }
    }

    /** The fonts, shared by the typefaces built from them. */
    @RequiresApi(29)
    private class Files(private val res: Resources) {
        private fun font(id: Int, weight: Int = FontStyle.FONT_WEIGHT_NORMAL) =
            PlatformFont.Builder(res, id).setWeight(weight).build()

        private val nerdFonts by lazy { font(R.font.jetbrains_mono) to font(R.font.jetbrains_mono_bold, FontStyle.FONT_WEIGHT_BOLD) }
        private val symbolFonts by lazy { SYMBOLS.map { font(it) } }
        // Regular stands in for bold too, or Android would thicken the icons in bold text.
        private val iconFonts by lazy { font(R.font.nerd_icons) to font(R.font.nerd_icons, FontStyle.FONT_WEIGHT_BOLD) }
        private val nerd by lazy { family(nerdFonts) }
        private val icons by lazy { family(iconFonts) }
        private val symbols by lazy { symbolFonts.map { PlatformFontFamily.Builder(it).build() } }

        private fun family(fonts: Pair<PlatformFont, PlatformFont>): PlatformFontFamily =
            PlatformFontFamily.Builder(fonts.first).addFont(fonts.second).build()

        // Load the fonts for each chain before building any families. `FontFamily.Builder(font(…))`
        // initializes the Builder class before its argument, which can break Typeface in Robolectric.
        fun terminal(choice: TerminalFont, regular: Int, bold: Int): TerminalTypefaces {
            val primaryFonts = font(regular) to font(bold, FontStyle.FONT_WEIGHT_BOLD)
            val needsNerd = choice == TerminalFont.D2CODING
            if (needsNerd) nerdFonts
            iconFonts
            symbolFonts

            val primary = family(primaryFonts)
            fun typeface(weight: Int): Typeface {
                val builder = Typeface.CustomFallbackBuilder(primary)
                if (needsNerd) builder.addCustomFallback(nerd)
                return withFallbacks(builder.setStyle(FontStyle(weight, FontStyle.FONT_SLANT_UPRIGHT)))
            }
            return TerminalTypefaces(typeface(FontStyle.FONT_WEIGHT_NORMAL), typeface(FontStyle.FONT_WEIGHT_BOLD))
        }

        fun mono(): Typeface {
            nerdFonts
            iconFonts
            symbolFonts
            return withFallbacks(Typeface.CustomFallbackBuilder(nerd))
        }

        private fun withFallbacks(builder: Typeface.CustomFallbackBuilder): Typeface {
            builder.addCustomFallback(icons)
            for (family in symbols) builder.addCustomFallback(family)
            return builder.setSystemFallback("monospace").build()
        }
    }
}
