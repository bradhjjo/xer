package com.jeffarese.rexmobile.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class ChatModeButtonTest {
    private val durationScale = mutableFloatStateOf(1f)
    @get:Rule val rule = createComposeRule(effectContext = object : MotionDurationScale {
        override val scaleFactor get() = durationScale.floatValue
    })

    @Test
    fun terminalHeaderDrawsWorkingOrbitWithoutMovingButton() = checkOrbit(chat = false)

    @Test
    fun chatHeaderDrawsWorkingOrbitWithoutMovingButton() = checkOrbit(chat = true)

    @Test
    @Config(qualifiers = "w832dp-h384dp-land-xxhdpi")
    fun landscapeChatHeaderDrawsWorkingOrbitWithoutMovingButton() = checkOrbit(chat = true)

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-xxhdpi")
    fun switchingModesOnlyChangesTheModeGlyphInPortrait() = checkSharedBar()

    @Test
    @Config(qualifiers = "w832dp-h384dp-land-xxhdpi")
    fun switchingModesOnlyChangesTheModeGlyphInLandscape() = checkSharedBar()

    private fun checkSharedBar() {
        val chat = mutableStateOf(false)
        val gauge = AgentGauge(40, 20, "40", out = false, pool = false, "Usage gauge")
        val anchor = ChatModeBounds()
        lateinit var root: View
        rule.setContent {
            val view = LocalView.current
            SideEffect { root = view }
            RexTheme {
                TerminalTopBar("Title", "Session", "claude", {}, {}, null, {},
                    chat = chat.value, gauge = gauge, chatModeBounds = anchor,
                    chatToggle = chatViewCommand(chat.value, null) { chat.value = !chat.value })
            }
        }
        val bar = rule.onNodeWithTag("terminal-top-bar")
        val barBounds = bar.fetchSemanticsNode().boundsInRoot
        fun bounds(mode: String) = listOf(
            bar,
            rule.onNodeWithContentDescription("Back", useUnmergedTree = true),
            rule.onNodeWithTag("top-bar-program-claude", useUnmergedTree = true),
            rule.onNodeWithText("Title", useUnmergedTree = true),
            rule.onNodeWithText("Session", useUnmergedTree = true),
            rule.onNodeWithContentDescription(gauge.description, useUnmergedTree = true),
            rule.onNodeWithContentDescription(mode),
            rule.onNodeWithContentDescription("More", useUnmergedTree = true),
        ).map { it.fetchSemanticsNode().boundsInRoot }
        fun pixels(area: Rect) = rule.runOnIdle {
            val width = area.width.roundToInt()
            val height = area.height.roundToInt()
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.translate(-area.left, -area.top)
            root.draw(canvas)
            IntArray(width * height).also {
                bitmap.getPixels(it, 0, width, 0, 0, width, height)
                bitmap.recycle()
            }
        }

        bar.assertHeightIsEqualTo(56.dp)
        val terminalBounds = bounds("Chat view")
        val circle = checkNotNull(anchor.anchor)
        val terminalFrame = pixels(barBounds)
        val terminalGlyph = pixels(circle).toList()
        rule.runOnIdle { chat.value = true }
        rule.mainClock.advanceTimeBy(Motion.CHAT_ICON_MS.toLong() + 64)
        bar.assertHeightIsEqualTo(56.dp)
        assertEquals(terminalBounds, bounds("Terminal view"))
        assertEquals(circle, anchor.anchor)
        assertNotEquals(terminalGlyph, pixels(circle).toList())

        val chatFrame = pixels(barBounds)
        val width = barBounds.width.roundToInt()
        val localCircle = circle.translate(-barBounds.topLeft)
        val untouched = terminalFrame.indices.all { index ->
            val x = index % width + 0.5f
            val y = index / width + 0.5f
            (x >= localCircle.left && x < localCircle.right && y >= localCircle.top && y < localCircle.bottom) ||
                terminalFrame[index] == chatFrame[index]
        }
        assertTrue("Only pixels inside the mode button circle may change", untouched)
    }

    private fun checkOrbit(chat: Boolean) {
        val diameterDp = 40
        val workingColor = mutableStateOf<Color?>(null)
        val subtitle = mutableStateOf<String?>(null)
        val present = mutableStateOf(true)
        val modeBounds = ChatModeBounds()
        lateinit var root: View
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val view = LocalView.current
            SideEffect { root = view }
            RexTheme {
                TerminalTopBar(
                    title = "Title", session = "Session", program = "",
                    onBack = {}, onOverview = {}, onPalette = null, onMore = {},
                    workingColor = workingColor.value, chat = chat,
                    chatToggle = if (present.value) PaletteCommand("mode", "Switch mode", subtitle.value) {} else null,
                    chatModeBounds = modeBounds,
                )
            }
        }
        val button = rule.onNodeWithContentDescription("Switch mode")
        val idleBounds = button.fetchSemanticsNode().boundsInRoot
        val circle = checkNotNull(modeBounds.anchor)
        val density = root.resources.displayMetrics.density
        val diameter = diameterDp * density
        assertEquals(diameter.roundToInt().toFloat(), circle.width)
        assertEquals(circle.width, circle.height)
        val margin = (8 * density).roundToInt()
        val width = idleBounds.width.roundToInt() + 2 * margin
        val height = idleBounds.height.roundToInt() + 2 * margin
        val working = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Working")
        val idle = SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription)

        fun pixels(): List<Color> = rule.runOnIdle {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            // Draw the Compose view at the current test frame; PixelCopy needs a live surface.
            val canvas = Canvas(bitmap)
            canvas.translate(margin - idleBounds.left, margin - idleBounds.top)
            root.draw(canvas)
            List(width * height) { Color(bitmap.getPixel(it % width, it / width)) }.also { bitmap.recycle() }
        }
        fun hasRed(pixels: List<Color>) = pixels.any { it.red > 0.8f && it.green < 0.25f && it.blue < 0.25f }
        fun hasCyan(pixels: List<Color>) = pixels.any { it.red < 0.25f && it.green > 0.8f && it.blue > 0.8f }
        fun advance(ms: Long = 480) {
            Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeBy(ms)
        }

        val idlePixels = pixels()
        fun assertOrbitFits(frame: List<Color>) {
            val center = circle.center - idleBounds.topLeft
            val radius = diameter / 2f
            for (index in frame.indices) {
                if (frame[index] == idlePixels[index]) continue
                // A boundary pixel can be partially covered; measure to its nearest point.
                val dx = (kotlin.math.abs(index % width + 0.5f - margin - center.x) - 0.5f).coerceAtLeast(0f)
                val dy = (kotlin.math.abs(index / width + 0.5f - margin - center.y) - 0.5f).coerceAtLeast(0f)
                assertTrue("Working pixel $index falls outside the $diameterDp dp circle", dx * dx + dy * dy <= radius * radius)
            }
        }
        button.assert(idle)
        assertTrue(!hasRed(idlePixels) && !hasCyan(idlePixels))

        workingColor.value = Color.Red
        advance(100)
        assertOrbitFits(pixels())
        advance()
        button.assert(working)
        assertEquals(idleBounds, button.fetchSemanticsNode().boundsInRoot)
        assertEquals(circle, modeBounds.anchor)
        val redOrbit = pixels()
        assertTrue("The orbit should use the supplied red", hasRed(redOrbit))
        assertOrbitFits(redOrbit)
        advance(600)
        val advancedOrbit = pixels()
        assertTrue("The dots should advance around the track", redOrbit != advancedOrbit)
        assertOrbitFits(advancedOrbit)

        durationScale.floatValue = 0f
        advance()
        val staticOrbit = pixels()
        assertTrue(hasRed(staticOrbit))
        assertOrbitFits(staticOrbit)
        advance(600)
        assertEquals("The dots should stand still with animations disabled", staticOrbit, pixels())
        durationScale.floatValue = 1f

        workingColor.value = Color.Cyan
        advance()
        val cyanOrbit = pixels()
        assertTrue(hasCyan(cyanOrbit) && !hasRed(cyanOrbit))
        assertOrbitFits(cyanOrbit)

        workingColor.value = null
        advance(100)
        button.assert(idle)
        val fadingOrbit = pixels()
        assertTrue("The ring should still be fading", idlePixels != fadingOrbit)
        assertOrbitFits(fadingOrbit)
        advance()
        assertEquals(idlePixels, pixels())
        assertEquals(idleBounds, button.fetchSemanticsNode().boundsInRoot)

        workingColor.value = Color.Red
        advance()
        assertTrue(hasRed(pixels()))
        subtitle.value = "Unavailable"
        advance(32)
        button.assertIsNotEnabled().assert(idle)
        assertTrue(!hasRed(pixels()))

        present.value = false
        advance(32)
        button.assertDoesNotExist()
    }
}
