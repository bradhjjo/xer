package com.jeffarese.rexmobile.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.model.TabThumbnail
import com.jeffarese.rexmobile.model.TerminalFont
import com.jeffarese.rexmobile.terminal.TerminalGrid
import com.jeffarese.rexmobile.terminal.TerminalViewport
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import com.jeffarese.rexmobile.terminal.view.TerminalRenderer
import com.jeffarese.rexmobile.terminal.view.TestSession
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabThumbnailFontTest {
    @get:Rule val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var root: View
    private lateinit var thumbnail: TabThumbnail

    @Test
    fun overviewUsesTheSelectedTerminalFontInRegularAndBoldAtNaturalProportions() {
        val selected = cardGrid(RexFonts.terminal(context, TerminalFont.JETENDARD))
        val other = cardGrid(RexFonts.terminal(context, TerminalFont.D2CODING))
        val default = cardGrid(RexFonts.TerminalTypefaces(Typeface.MONOSPACE, null))
        show(selected, fitToCard = true)
        val actual = drawnThumbnail()
        assertTrue("the card should match Jetendard regular and bold", naturalText(actual.width, actual.height, selected).sameAs(actual))
        assertFalse(naturalText(actual.width, actual.height, other).sameAs(actual))
        assertFalse(naturalText(actual.width, actual.height, default).sameAs(actual))
    }

    @Test
    fun fullSizePreviewDrawsHangulAtTheLiveBaselineAndWidth() {
        val fonts = RexFonts.terminal(context, TerminalFont.D2CODING)
        val grid = cardGrid(fonts)
        show(grid)
        val actual = drawnThumbnail()
        rule.runOnIdle {
            val session = TestSession(8, 4)
            try {
                val expected = Bitmap.createBitmap(actual.width, actual.height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(expected)
                canvas.drawColor(thumbnail.background)
                canvas.translate(grid.sidePadding.toFloat(), 0f)
                session.print("\u001b[?25l한\u001b[1m글\u001b[0m")
                session.emulator.mColors.mCurrentColors[TextStyle.COLOR_INDEX_FOREGROUND] = android.graphics.Color.WHITE
                TerminalRenderer(grid.textSize, fonts.regular, fonts.bold).render(session.emulator, canvas, 0, -1, -1, -1, -1)
                assertTrue(expected.sameAs(actual))
                expected.recycle()
            } finally {
                actual.recycle()
                session.session.release()
            }
        }
    }

    @Test
    fun oversizedCachedPreviewShowsTheLatestTextAboveTrailingBlankRows() {
        val fonts = RexFonts.terminal(context, TerminalFont.D2CODING)
        val grid = TerminalGrid(fonts.regular, fonts.bold, 48, 24f, 60f, 10f, 8, mirrorColumns = null)
        rule.runOnIdle {
            val session = TestSession(100, 50)
            try {
                session.print("\u001b[41m OLD \u001b[0m\u001b[35;1H\u001b[42m NEW \u001b[0m")
                thumbnail = TabThumbnail.capture(session.emulator)
            } finally {
                session.session.release()
            }
        }
        rule.setContent {
            val view = LocalView.current
            SideEffect { root = view }
            TabThumbnailCanvas(thumbnail, Modifier.size(128.dp, 100.dp).testTag("thumbnail"), grid)
        }
        val preview = drawnThumbnail()
        try {
            val firstRow = preview.height.let { ((it - grid.firstRowTop) / grid.rowHeight).toInt() - 1 }
            val y = (grid.firstRowTop + firstRow * grid.rowHeight + 2f).toInt()
            assertEquals(thumbnail.palette[2], preview.getPixel(grid.sidePadding + 2, y))
            assertEquals(thumbnail.background, preview.getPixel(grid.sidePadding + 2, grid.firstRowTop.toInt() + 2))
        } finally {
            preview.recycle()
        }
    }

    private fun cardGrid(fonts: RexFonts.TerminalTypefaces): TerminalGrid =
        TerminalViewport(context, fonts.regular, fonts.bold).apply { phoneTextSize = 49 }.previewGrid(null)

    private fun show(grid: TerminalGrid, fitToCard: Boolean = false) {
        rule.runOnIdle {
            val session = TestSession(8, 4)
            try {
                session.print("한\u001b[1m글\u001b[0m")
                session.emulator.mColors.mCurrentColors[TextStyle.COLOR_INDEX_FOREGROUND] = android.graphics.Color.WHITE
                session.emulator.mColors.mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND] = android.graphics.Color.BLACK
                thumbnail = TabThumbnail.capture(session.emulator)
                val runs = thumbnail.lines.first()
                assertEquals(listOf("한", "글"), runs.take(2).map { it.text })
                assertTrue(runs.take(2).all { it.wide && it.width == 2 })
                session.print(" ab")
                assertTrue(TabThumbnail.capture(session.emulator).lines.first().drop(2).any {
                    !it.wide && it.width > 1 && "ab" in it.text
                })
            } finally {
                session.session.release()
            }
        }
        rule.setContent {
            val view = LocalView.current
            SideEffect { root = view }
            TabThumbnailCanvas(thumbnail, Modifier.size(128.dp, 100.dp).testTag("thumbnail"), grid, fitToCard = fitToCard)
        }
    }

    private fun drawnThumbnail(): Bitmap {
        val bounds = rule.onNodeWithTag("thumbnail").fetchSemanticsNode().boundsInRoot
        return rule.runOnIdle {
            Bitmap.createBitmap(bounds.width.roundToInt(), bounds.height.roundToInt(), Bitmap.Config.ARGB_8888).also {
                val canvas = Canvas(it)
                canvas.translate(-bounds.left, -bounds.top)
                root.draw(canvas)
            }
        }
    }

    private fun naturalText(width: Int, height: Int, grid: TerminalGrid): Bitmap {
        val paint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.WHITE
            typeface = grid.typeface
            textSize = grid.textSize.toFloat()
        }
        val cell = grid.cellWidth
        val baseline = grid.baseline
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            val canvas = Canvas(it)
            canvas.drawColor(android.graphics.Color.BLACK)
            val scale = maxOf(width / (thumbnail.columns * cell), height / (thumbnail.rows * grid.rowHeight))
            canvas.scale(scale, scale)
            for ((i, glyph) in listOf("한", "글").withIndex()) {
                if (i == 1) {
                    paint.typeface = grid.boldTypeface ?: grid.typeface
                    paint.isFakeBoldText = grid.boldTypeface == null
                }
                val advance = paint.measureText(glyph)
                val left = i * 2 * cell
                val fit = minOf(1f, 2 * cell / advance)
                val x = left + (2 * cell - advance * fit) / 2
                canvas.save()
                canvas.scale(fit, fit, x, baseline)
                canvas.drawText(glyph, x, baseline, paint)
                canvas.restore()
            }
        }
    }
}
