package com.jeffarese.rexmobile

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.BackEventCompat
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.ui.Motion
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.rex.BlockInfo
import com.jeffarese.rexmobile.rex.Layer
import com.jeffarese.rexmobile.rex.SessionSummary
import com.jeffarese.rexmobile.rex.SessionView
import com.jeffarese.rexmobile.rex.WindowView
import com.jeffarese.rexmobile.terminal.TerminalViewport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A back swipe shows the screen under while it lasts, goes there once it ends, and springs back when let go of. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
// Touches on Home's cards, with only some of their corners rounded, are told apart with real paths.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PredictiveBackTest {
    @get:Rule(order = 0) val skipWelcome = SkipWelcome()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    private val back get() = rule.activity.onBackPressedDispatcher

    private fun swipe(progress: Float) = BackEventCompat(touchX = 0f, touchY = 500f, progress = progress, swipeEdge = BackEventCompat.EDGE_LEFT)

    /** Settings, with half a back swipe made over it. */
    private fun halfwayBackFromSettings() {
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.waitForIdle()
        rule.runOnUiThread {
            back.dispatchOnBackStarted(swipe(0f))
            back.dispatchOnBackProgressed(swipe(0.5f))
        }
        rule.waitForIdle()
        // Settings, with Home showing through.
        rule.onNodeWithText("Settings").assertExists()
        rule.onNodeWithContentDescription("Agents only").assertExists()
    }

    @Test
    fun aFinishedSwipeGoesBack() {
        halfwayBackFromSettings()
        rule.runOnUiThread { back.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText("Settings").assertDoesNotExist()
        rule.onNodeWithContentDescription("Agents only").assertExists()
    }

    @Test
    fun freshTerminalOpensTheSelectedTabWhileSettingsReturnsToTheCurrentTab() {
        val model = (rule.activity.application as RexMobileApp).model
        val host = model.hostStore.add("Studio", "127.0.0.1:1")
        waitUntil { model.connection(host.id) != null }
        val conn = checkNotNull(model.connection(host.id))
        waitUntil { conn.state.value.status in listOf(ConnStatus.IDLE, ConnStatus.OFFLINE) }
        fun tab(id: String, label: String) = WindowView(id, label = label,
            layers = listOf(Layer(blocks = listOf(BlockInfo(id)))))
        (conn.state as MutableStateFlow<HostState>).update { st ->
            st.copy(status = ConnStatus.ONLINE, sessions = listOf(SessionSummary("s1", "Studio session")),
                views = mapOf("s1" to SessionView(label = "Studio session",
                    windows = listOf(tab("a", "First task"), tab("b", "Other task")))),
                blocks = mapOf("a" to BlockMeta("s1", process = "bash"), "b" to BlockMeta("s1", process = "bash")))
        }
        fun goBack() {
            rule.runOnUiThread { back.onBackPressed() }
            rule.waitForIdle()
        }
        rule.onNodeWithText("First task").performClick()
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Other task").performClick()
        rule.onNodeWithText("Other task").performTouchInput { swipe(center, center + Offset(0f, 110.dp.toPx())) }
        rule.onNodeWithText("Search commands and places").performTextInput("Settings")
        rule.onNode(hasText("Settings") and hasClickAction() and !hasSetTextAction()).performClick()
        rule.onNodeWithText("Settings").assertIsDisplayed()
        goBack()
        rule.onNodeWithText("Other task").assertIsDisplayed()
        goBack()
        // The same target can also have a shortcut on Home.
        rule.onAllNodesWithText("First task")[0].performClick()
        rule.onAllNodesWithTag("terminal-viewport").assertCountEquals(1)
        rule.onNodeWithText("First task").assertIsDisplayed()
        rule.onNodeWithText("Other task").assertDoesNotExist()
    }

    @Test
    fun terminalRoutesCrossFadeWithASingleAttachedViewport() {
        val model = (rule.activity.application as RexMobileApp).model
        val host = model.hostStore.add("Studio", "127.0.0.1:1")
        waitUntil { model.connection(host.id) != null }
        val conn = checkNotNull(model.connection(host.id))
        waitUntil { conn.state.value.status in listOf(ConnStatus.IDLE, ConnStatus.OFFLINE) }
        fun tab(id: String, label: String, block: String) = WindowView(id, label = label,
            layers = listOf(Layer(blocks = listOf(BlockInfo(block)))))
        (conn.state as MutableStateFlow<HostState>).update { st ->
            st.copy(status = ConnStatus.ONLINE,
                sessions = listOf(SessionSummary("s1", "Session one"), SessionSummary("s2", "Session two")),
                views = mapOf("s1" to SessionView(label = "Session one", windows = listOf(tab("w1", "First route", "a"))),
                    "s2" to SessionView(label = "Session two", windows = listOf(tab("w2", "Second route", "b")))),
                blocks = mapOf("a" to BlockMeta("s1", process = "bash"), "b" to BlockMeta("s2", process = "bash")))
        }
        rule.onNodeWithText("First route").performClick()
        rule.onAllNodesWithTag("terminal-viewport").assertCountEquals(1)
        rule.onNodeWithText("First route").performTouchInput { swipe(center, center + Offset(0f, 110.dp.toPx())) }
        rule.onNodeWithText("Search commands and places").performTextInput("Second route")
        val pick = rule.onNode(hasText("Second route") and hasClickAction() and !hasSetTextAction())
        pick.assertIsDisplayed()

        rule.mainClock.autoAdvance = false
        pick.performClick()
        // The palette finishes leaving before it routes.
        rule.mainClock.advanceTimeBy(Motion.FADE_MS + 32L)
        rule.mainClock.advanceTimeBy(96)
        rule.onAllNodesWithTag("terminal-viewport").assertCountEquals(2)
        assertViewportCount(1)
        rule.mainClock.advanceTimeBy(180)
        rule.onAllNodesWithTag("terminal-viewport").assertCountEquals(1)
        rule.onNodeWithText("First route").assertDoesNotExist()
        rule.onNodeWithText("Second route").assertExists()

        rule.runOnUiThread { back.onBackPressed() }
        rule.mainClock.advanceTimeBy(96)
        rule.onAllNodesWithTag("terminal-viewport").assertCountEquals(2)
        assertViewportCount(1)
        rule.mainClock.advanceTimeBy(180)
        rule.onNodeWithText("Second route").assertDoesNotExist()
        rule.onNodeWithText("First route").assertExists()
        assertViewportCount(1)
    }

    private fun assertViewportCount(count: Int) {
        val root = rule.activity.window.decorView
        fun active(view: View): Int = when (view) {
            is TerminalViewport -> if (view.terminalView.currentSession != null) 1 else 0
            is ViewGroup -> (0 until view.childCount).sumOf { active(view.getChildAt(it)) }
            else -> 0
        }
        rule.runOnIdle { assertEquals(count, active(root)) }
    }

    private fun waitUntil(condition: () -> Boolean) = rule.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    @Test
    fun aSwipeLetGoOfSpringsBack() {
        halfwayBackFromSettings()
        rule.runOnUiThread { back.dispatchOnBackCancelled() }
        rule.waitForIdle()
        rule.onNodeWithText("Settings").assertExists()
        rule.onNodeWithContentDescription("Agents only").assertDoesNotExist()
        // And Back still works afterwards.
        rule.runOnUiThread { back.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText("Settings").assertDoesNotExist()
    }
}
