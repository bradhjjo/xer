package com.jeffarese.rexmobile.terminal

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.os.Looper
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import com.jeffarese.rexmobile.model.TerminalFont
import com.jeffarese.rexmobile.terminal.view.TestSession
import com.jeffarese.rexmobile.ui.RexFonts
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** In phone mode the size the view last asked for is the size it fits, whatever the remote has now. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TerminalViewportSizeTest {
    private lateinit var activity: ActivityController<ComponentActivity>
    private lateinit var viewport: TerminalViewport
    private lateinit var term: TestSession
    private val wishes = mutableListOf<RemoteSize>()

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        viewport = TerminalViewport(activity.get(), Typeface.MONOSPACE)
        viewport.mode = TerminalViewport.Mode.PHONE
        term = TestSession(40, 10, onViewSize = { c, r -> wishes += RemoteSize(c, r) }) { viewport.terminalView.onScreenUpdated() }
        activity.get().setContentView(FrameLayout(activity.get()).apply { addView(viewport, FrameLayout.LayoutParams(480, 800)) })
        idle()
        viewport.attach(term.session)
        idle()
    }

    @After
    fun tearDown() = activity.pause().stop().destroy().let { }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun aFontThatFitsTheRemoteSizeStillAsksForIt() {
        viewport.phoneTextSize = BIG
        idle()
        val big = wishes.last()
        // The server has applied it.
        term.session.setRemoteSize(big.columns, big.rows)
        idle()

        // A smaller font asks for more, and before the server answers, the font goes back.
        viewport.phoneTextSize = SMALL
        idle()
        assertNotEquals(big, wishes.last())
        viewport.phoneTextSize = BIG
        idle()

        // The view fits the remote's size again, but the last thing it asked for was the smaller font's.
        assertEquals(big, wishes.last())
    }

    @Test
    fun theSavedFontIsMeasuredBeforeTheFirstLayout() {
        viewport.phoneTextSize = BIG
        idle()
        val saved = wishes.last()

        // A new viewport, as when coming back to the tab, given the saved size before it is laid out.
        val fresh = TerminalViewport(activity.get(), Typeface.MONOSPACE)
        val asked = mutableListOf<RemoteSize>()
        val session = TestSession(40, 10, onViewSize = { c, r -> asked += RemoteSize(c, r) })
        fresh.phoneTextSize = BIG
        fresh.mode = TerminalViewport.Mode.PHONE
        fresh.attach(session.session)
        activity.get().setContentView(FrameLayout(activity.get()).apply { addView(fresh, FrameLayout.LayoutParams(480, 800)) })
        idle()

        // Every size it asked for is the saved font's, none the default font's on the way there.
        assertEquals(listOf(saved), asked.distinct())
    }

    @Test
    fun phoneColumnsFitInsideTheSidePadding() {
        val side = (TerminalViewport.SIDE_PADDING_DP * viewport.resources.displayMetrics.density).toInt()
        val view = viewport.terminalView
        assertEquals(480 - 2 * side, view.width)
        assertEquals(side, view.left)
        assertEquals(((480 - 2 * side) / view.fontWidth).toInt(), wishes.last().columns)
    }

    @Test
    fun previewUsesTheLiveRendererMetricsInPhoneAndMirrorModes() {
        val size = RemoteSize(100, 50)
        for (font in TerminalFont.entries) {
            val fonts = RexFonts.terminal(activity.get(), font)
            val fitted = TerminalViewport(activity.get(), fonts.regular, fonts.bold)
            fitted.phoneTextSize = BIG
            activity.get().setContentView(FrameLayout(activity.get()).apply {
                addView(fitted, FrameLayout.LayoutParams(480, 800))
            })
            for (mode in TerminalViewport.Mode.entries) {
                fitted.mode = mode
                // Project the incoming pane's dimensions before the live viewport gets them.
                idle()
                val grid = fitted.previewGrid(size)
                fitted.remoteSize = size
                idle()
                val live = fitted.terminalView
                val label = "$font $mode"
                assertEquals(label, fonts.regular, grid.typeface)
                assertEquals(label, fonts.bold, grid.boldTypeface)
                assertEquals(label, live.fontWidth, grid.cellWidth, 0f)
                assertEquals(label, live.fontLineSpacing.toFloat(), grid.rowHeight, 0f)
                assertEquals(label, live.fontLineSpacingAndAscent.toFloat(), grid.firstRowTop, 0f)
                assertEquals(label, (live.fontLineSpacing - live.fontLineSpacingAndAscent).toFloat(), grid.baseline, 0f)
                if (mode == TerminalViewport.Mode.PHONE) assertEquals(BIG, grid.textSize)
                else assertNotEquals(BIG, grid.textSize)
                fitted.remoteSize = null
            }
        }
    }

    @Test
    fun aSwitchWaitsForTheIncomingSessionAndAReadyFrame() {
        val incoming = TestSession(100, 50)
        val bitmap = Bitmap.createBitmap(viewport.width, viewport.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        var revision: Long? = 0
        var draws = 0
        val cancel = viewport.afterTerminalDraw(incoming.session, { revision }) { draws++ }
        try {
            viewport.draw(canvas)
            idle()
            assertEquals(0, draws)

            revision = null
            viewport.attach(incoming.session)
            idle()
            viewport.draw(canvas)
            idle()
            assertEquals(0, draws)

            revision = 1
            viewport.draw(canvas)
            assertEquals(0, draws)
            revision = 2
            viewport.draw(canvas)
            assertEquals(0, draws)
            viewport.draw(canvas)
            idle()
            assertEquals(1, draws)
        } finally {
            cancel()
            bitmap.recycle()
            incoming.session.release()
        }
    }

    private companion object {
        // Pixels, inside the phone-mode range at Robolectric's density.
        const val BIG = 22
        const val SMALL = 11
    }
}
