package com.jeffarese.rexmobile.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jeffarese.rexmobile.chat.ChatFeedState
import com.jeffarese.rexmobile.chat.ChatFeedStatus
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.chat.ChatTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatShimmerTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun aHighlightCrossesTheRunningToolLabelThenRests() {
        lateinit var view: View
        val label = "Reading the tool sheet and tool row code"
        val state = ChatFeedState(ChatFeedStatus.Live, agent = "claude", items = listOf(
            ChatItem("done", role = "tool", tool = ChatTool("Bash", status = "completed", description = "Checked the output")),
            ChatItem("reply", role = "assistant", text = "Next."),
            ChatItem("run", role = "tool", tool = ChatTool("Bash", status = "running", description = label)),
        ))
        rule.mainClock.autoAdvance = false
        rule.setContent { RexTheme {
            view = LocalView.current
            ChatView(state, LazyListState(), working = true, {}, null, Modifier.fillMaxSize())
        } }
        rule.mainClock.advanceTimeByFrame()

        /** The brightest pixel in the left, middle and right fifths of a label. */
        fun light(text: String): List<Int> {
            val box = rule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            return rule.runOnIdle {
                val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                listOf(0f, 0.4f, 0.8f).map { from ->
                    val left = (box.left + from * box.width).toInt()
                    (left until (left + box.width / 5).toInt()).maxOf { x ->
                        (box.top.toInt() until box.bottom.toInt()).maxOf { y -> bitmap.getPixel(x, y) shr 8 and 0xFF }
                    }
                }
            }
        }

        val finished = light("Checked the output")
        val samples = (0 until 60).map { rule.mainClock.advanceTimeBy(50); light(label) }
        val rest = samples.minOf { it.max() }
        val peaks = (0..2).map { part -> samples.indices.maxBy { samples[it][part] } }
        assertTrue("left to right: $peaks", peaks[0] < peaks[1] && peaks[1] < peaks[2])
        assertTrue("clearly brighter than at rest", (0..2).all { part -> samples[peaks[part]][part] > rest + 40 })
        assertTrue("rests between sweeps", samples.count { it.max() <= rest + 4 } >= 10)
        assertEquals("a finished row stays still", finished, light("Checked the output"))
    }
}
