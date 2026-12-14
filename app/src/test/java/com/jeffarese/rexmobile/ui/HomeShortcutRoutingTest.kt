package com.jeffarese.rexmobile.ui

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.rex.ProgramStatus
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class HomeShortcutRoutingTest {
    @get:Rule val rule = createComposeRule()
    private val rex = FakeRex("b1", "b2").apply { windowLabel = "Build cache" }
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val model = AppModel(context.also {
        it.getSharedPreferences("hosts", Context.MODE_PRIVATE).edit().putString("list", "[]").commit()
        it.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().clear().commit()
    }, rex)

    @After
    fun stop() {
        model.connections.value.forEach { it.disconnect() }
        model.scope.cancel()
    }

    private fun waitUntil(condition: () -> Boolean) = rule.waitUntil(8_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun connected(hostId: String): HostConnection {
        waitUntil { model.connection(hostId) != null }
        val conn = checkNotNull(model.connection(hostId))
        conn.connect()
        waitUntil { conn.state.value.status == ConnStatus.ONLINE && conn.state.value.blocks["b2"]?.pwd == "/tmp" }
        return conn
    }

    private fun HostConnection.publish(state: HostState) { (this.state as MutableStateFlow<HostState>).value = state }

    @Test
    fun pinAndRecentDeduplicateOnlyTheSameTabAndRespectHomeFilters() {
        val left = model.hostStore.add("Studio", "left.test")
        val right = model.hostStore.add("Studio", "right.test:8443")
        val a = connected(left.id)
        val b = connected(right.id)
        val opened = mutableListOf<Target>()
        rule.setContent { RexTheme { HomeScreen(model, onOpen = { opened += it }, onHosts = {}) } }
        waitUntil { rule.onAllNodesWithTag("window:w1").fetchSemanticsNodes().size == 2 }
        rule.onNodeWithContentDescription("Search").assertIsDisplayed()
        rule.onAllNodesWithTag("window:w1")[0].performTouchInput { longClick() }
        rule.onNodeWithText("Pin tab").performClick()
        rule.runOnIdle {
            model.viewedOnHome(a, "s1", "w1", "b2")
            model.viewedOnHome(b, "s1", "w1", "b2")
        }
        rule.onNodeWithText("Favorites").assertIsDisplayed()
        rule.onNodeWithText("Recently opened").assertIsDisplayed()
        val favorite = rule.onNode(hasClickAction() and hasText("left.test"))
        val recent = rule.onNode(hasClickAction() and hasText("right.test:8443"))
        assertTrue(favorite.getUnclippedBoundsInRoot().bottom <= recent.getUnclippedBoundsInRoot().top)
        favorite.performTouchInput { click() }
        recent.performTouchInput { click() }
        assertEquals(listOf(Target(left.id, "s1", "w1", "b1"), Target(right.id, "s1", "w1", "b2")), opened)

        rule.onNodeWithContentDescription("Show agents only").performClick()
        rule.onNodeWithText("Favorites").assertDoesNotExist()
        rule.onNodeWithText("Recently opened").assertDoesNotExist()
        rule.onNodeWithContentDescription("Show all tabs").performClick()
        rule.onNodeWithContentDescription("Search").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("not found")
        rule.onNodeWithText("Recently opened").assertDoesNotExist()
        rule.onNodeWithContentDescription("Clear").performClick()
        rule.onNodeWithText("Recently opened").assertIsDisplayed()

        rule.runOnIdle { model.hostStore.update(right.copy(label = "Renamed Studio")) }
        waitUntil { rule.onAllNodesWithText("Renamed Studio · one").fetchSemanticsNodes().isNotEmpty() }
        assertSame(b, model.connection(right.id))
        rule.onNodeWithText("right.test:8443").assertDoesNotExist()
        rule.onNodeWithContentDescription("Search").performClick()
        val state = a.state.value
        val block = state.blocks.getValue("b1").copy(statuses = listOf(ProgramStatus(state = "blocked", title = "Pending")))
        rule.runOnIdle { a.publish(state.copy(blocks = state.blocks + ("b1" to block))) }
        waitUntil { model.hostStates.value.any { (conn, st) -> conn === a && st.blocks["b1"]?.status?.state == "blocked" } }
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        rule.onNodeWithText("Needs you", useUnmergedTree = true).assertIsDisplayed()
        val prompt = rule.onNodeWithTag("agent:b1")
        assertTrue(prompt.getUnclippedBoundsInRoot().bottom <= rule.onNodeWithText("Favorites").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun addressDisambiguationKeepsCustomNamesAndShowsFullLegacyIpWithPort() {
        val configs = listOf(
            HostConfig("a", " Studio ", "https://studio-a.ts.net"),
            HostConfig("b", "studio", "https://studio-b.ts.net:7297"),
            HostConfig("v4", "100", "https://100.1.2.3:8443"),
            HostConfig("v6", "[fd00", "https://[fd00::abcd]:7297"),
            HostConfig("custom", "Home server", "https://100.1.2.4"),
        )
        assertEquals(mapOf("a" to "studio-a.ts.net", "b" to "studio-b.ts.net:7297", "v4" to "100.1.2.3:8443",
            "v6" to "[fd00::abcd]:7297"), homeHostAddresses(configs))
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp-land")
    fun staleSessionsOfferAnEditAndRetryAtLargeFontScaleInLandscape() {
        val host = model.hostStore.add("127", "127.0.0.1:9297")
        val conn = connected(host.id)
        var edited: String? = null
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.8f)) {
                RexTheme { HomeScreen(model, onOpen = {}, onHosts = {}, onEditHost = { edited = it }) }
            }
        }
        rule.onNodeWithText("127.0.0.1:9297").assertIsDisplayed()
        rule.onNodeWithContentDescription("Host menu").performClick()
        rule.onNodeWithText("Edit host").performClick()
        assertEquals(host.id, edited)
        edited = null
        conn.disconnect()
        waitUntil { rule.onAllNodesWithText("Not connected").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Retry").assertIsDisplayed()
        rule.onNodeWithText("Edit host").assertIsDisplayed().performClick()
        assertEquals(host.id, edited)
    }

    @Test
    fun switchingHostsWithTheSamePaneMarksOnlyTheAttachedHostSeen() {
        val left = connected(model.hostStore.add("Left", "left.test").id)
        val right = connected(model.hostStore.add("Right", "right.test").id)
        fun markUnseen(conn: HostConnection) {
            val state = conn.state.value
            conn.publish(state.copy(blocks = state.blocks + ("b1" to state.blocks.getValue("b1").copy(unseen = true))))
        }
        markUnseen(left)
        markUnseen(right)
        val route = mutableStateOf(Target(left.id, "s1", "w1", "b1"))
        rule.setContent {
            RexTheme { TerminalScreen(model, route.value, onBack = {}) }
        }
        waitUntil { !left.state.value.blocks.getValue("b1").unseen }
        rule.runOnIdle {
            assertSame(left, model.visibleTerminal?.host)
            assertTrue(right.state.value.blocks.getValue("b1").unseen)
            route.value = Target(right.id, "s1", "w1", "b1")
        }
        waitUntil { !right.state.value.blocks.getValue("b1").unseen }
        rule.runOnIdle {
            assertSame(right, model.visibleTerminal?.host)
            assertEquals(listOf(route.value, Target(left.id, "s1", "w1", "b1")),
                model.homeShortcuts.state.value.recent.map { it.target() })
        }
    }

    @Test
    fun closedExplicitPaneDoesNotOpenOrMarkASiblingSeen() {
        val host = model.hostStore.add("Studio", "fake.test")
        val conn = connected(host.id)
        var backed = false
        val loaded = conn.state.value
        conn.publish(loaded.copy(blocks = loaded.blocks + ("b1" to loaded.blocks.getValue("b1").copy(unseen = true))))
        rule.setContent {
            RexTheme { TerminalScreen(model, Target(host.id, "s1", "w1", "closed"), onBack = { backed = true }) }
        }
        rule.runOnIdle {
            assertTrue(backed)
            assertNull(model.visibleTerminal)
            assertTrue(conn.state.value.blocks.getValue("b1").unseen)
            assertTrue(model.homeShortcuts.state.value.recent.isEmpty())
        }
    }

    @Test
    fun explicitPaneWaitsForLiveLayoutAndLaterClosureStillFallsBackNormally() {
        val host = model.hostStore.add("Studio", "fake.test")
        val conn = connected(host.id)
        var backed = false
        val live = conn.state.value
        val session = live.views.getValue("s1")
        val target = Target(host.id, "s1", "w1", "b2")
        val window = session.windows!!.single()
        val sibling = window.copy(layers = window.layers!!.map { it.copy(blocks = it.blocks!!.filterNot { block -> block.blockId == "b2" }) })
        conn.publish(live.copy(status = ConnStatus.OFFLINE, views = mapOf("s1" to session.copy(windows = listOf(sibling)))))
        rule.setContent {
            RexTheme { TerminalScreen(model, target, onBack = { backed = true }) }
        }
        rule.runOnIdle {
            assertTrue(!backed)
            assertNull(model.visibleTerminal)
            conn.publish(live.copy(views = mapOf("s1" to session.copy(windows = null))))
        }
        rule.runOnIdle {
            assertTrue(!backed)
            assertNull(model.visibleTerminal)
            conn.publish(live)
        }
        rule.runOnIdle {
            assertEquals("b2", model.visibleTerminal?.blockId)
            assertEquals(target, model.homeShortcuts.state.value.recent.single().target())
            conn.publish(live.copy(views = mapOf("s1" to session.copy(windows = listOf(sibling)))))
        }
        rule.runOnIdle {
            assertEquals("b1", model.visibleTerminal?.blockId)
            assertTrue(!backed)
        }
    }
}
