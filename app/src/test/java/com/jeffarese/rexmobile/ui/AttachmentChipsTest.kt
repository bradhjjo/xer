package com.jeffarese.rexmobile.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AttachmentChipsTest {
    private lateinit var view: View
    @get:Rule val rule = createComposeRule()

    @Test
    fun aSurvivingChipNeverShowsTheRemovedChipsThumbnailWhileLoading() {
        val first = ChatAttachment(Uri.parse("content://test/first"), "first.png", 12, true)
        val second = ChatAttachment(Uri.parse("content://test/second"), "second.png", 12, true)
        val draft = ChatAttachmentDraft().apply { add(first); add(second) }
        val red = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }
        val green = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.GREEN) }
        val secondReady = CompletableDeferred<Unit>()
        rule.setContent { RexTheme {
            view = LocalView.current
            AttachmentChips(draft, enabled = true) { _, uri ->
                if (uri == first.uri) red.asImageBitmap() else {
                    secondReady.await()
                    green.asImageBitmap()
                }
            }
        } }
        assertTrue(shows(Color.Red))
        rule.onNodeWithContentDescription("first.png").assertWidthIsEqualTo(80.dp).assertHeightIsEqualTo(80.dp)
        rule.onNodeWithContentDescription("Remove first.png").assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(48.dp).performClick()
        rule.onNodeWithContentDescription("Remove second.png").assertExists()
        assertFalse(shows(Color.Red))
        rule.runOnIdle { secondReady.complete(Unit) }
        assertTrue(shows(Color.Green))
    }

    private fun shows(color: Color): Boolean {
        val pixels = rule.runOnIdle {
            val image = Bitmap.createBitmap(view.width, minOf(160, view.height), Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            image.asImageBitmap().toPixelMap()
        }
        return (0 until pixels.height).any { y -> (0 until pixels.width).any { x -> pixels[x, y] == color } }
    }
}
