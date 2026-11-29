package com.jeffarese.rexmobile.ui

import android.os.Looper
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.jeffarese.rexmobile.model.Alert
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class AlertBannerMotionTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun replacementOverlapsAndDismissalKeepsTheLastBannerWhileItSlidesOut() {
        val first = Alert("host", "session", "block", Alert.Kind.DONE, "Finished", null)
        val current = mutableStateOf<Alert?>(first)
        rule.setContent { AlertBannerMotion(current.value) { alert, _ -> Text(alert.title) } }
        val outgoing = rule.onNodeWithText("Finished", useUnmergedTree = true)
        val incoming = rule.onNodeWithText("Needs you", useUnmergedTree = true)
        outgoing.assertExists()

        rule.mainClock.autoAdvance = false
        rule.runOnIdle { current.value = first.copy(kind = Alert.Kind.BLOCKED, title = "Needs you") }
        shadowOf(Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeBy(80)
        outgoing.assertExists()
        incoming.assertExists()
        rule.mainClock.advanceTimeBy(Motion.SIZE_MS.toLong())
        outgoing.assertDoesNotExist()
        val restingTop = incoming.getUnclippedBoundsInRoot().top

        rule.runOnIdle { current.value = null }
        shadowOf(Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeBy(80)
        incoming.assertExists()
        assertTrue(incoming.getUnclippedBoundsInRoot().top < restingTop)
        rule.mainClock.advanceTimeBy(Motion.FADE_MS.toLong())
        incoming.assertDoesNotExist()
    }
}
