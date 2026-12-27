package com.jeffarese.rexmobile.ui

import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.RexMobileApp
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.Themes
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.ServerSocket
import java.util.concurrent.CompletableFuture

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class HomeScreenTest {
    @get:Rule val rule = createComposeRule()

    private val model get() = ApplicationProvider.getApplicationContext<RexMobileApp>().model

    private fun clearHosts() = model.hostStore.hosts.value.forEach { model.hostStore.remove(it.id) }

    private fun show() = rule.setContent { RexTheme { HomeScreen(model, onOpen = {}, onHosts = {}) } }

    @Test
    fun homesTextReadsAcrossBuiltInThemes() {
        val themes = Themes(ApplicationProvider.getApplicationContext()).all
        assertTrue(themes.any { it.dark } && themes.any { !it.dark })
        val palettes = listOf("Glass" to Palette.Default) + themes.map { it.id to paletteOf(it) }
        palettes.forEach { (name, palette) ->
            repeat(6) { index ->
                val colors = MachineColors(index, palette)
                assertEquals(colors.badge, MachineColors(index + 6, palette).badge)
                listOf(
                    colors.badgeText to colors.badge,
                    palette.text to palette.bg, palette.textSub to palette.bg, palette.textSub to palette.surface,
                    palette.text to palette.needsCard, palette.onNeedsCard to palette.needsCard, palette.dimOnNeedsCard to palette.needsCard,
                ).forEach { (text, background) ->
                    val ratio = Palette.contrast(text, background)
                    assertTrue("$name, machine slot $index: $ratio", ratio >= 4.5f)
                }
            }
        }
    }

    @Test
    fun pullingAtTheTopOpensThePaletteAndRunsSettings() {
        clearHosts()
        var openedSettings = false
        rule.setContent {
            RexTheme { HomeScreen(model, onOpen = {}, onHosts = {}, onSettings = { openedSettings = true }) }
        }
        val list = rule.onNode(hasScrollToIndexAction())
        list.performTouchInput { swipeDown(startY = 80.dp.toPx(), endY = 105.dp.toPx()) }
        rule.onNodeWithText("Search commands and places").assertDoesNotExist()

        list.performTouchInput { swipeDown(startY = 80.dp.toPx(), endY = 195.dp.toPx()) }
        rule.onNodeWithText("Reconnect hosts").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).assertIsFocused().performTextInput("pref")
        rule.onNodeWithText("Reconnect hosts").assertDoesNotExist()
        rule.onNodeWithText("Settings").performClick()
        rule.waitForIdle()

        assertEquals(true, openedSettings)
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
    }

    @Test
    fun searchOpenedFarDownTheListShowsItsBox() {
        clearHosts()
        // Enough hosts that the list scrolls; none of them answers.
        repeat(12) { model.hostStore.add("Host $it", "127.0.0.1:${9000 + it}") }
        show()
        val list = rule.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(12)
        rule.onNodeWithText("Host 0").assertDoesNotExist()

        list.performTouchInput { swipeDown(startY = 80.dp.toPx(), endY = 195.dp.toPx(), durationMillis = 400) }
        rule.onNodeWithText("Search commands and places").assertDoesNotExist()
        rule.onNodeWithText("Host 0").assertDoesNotExist()

        rule.onNodeWithContentDescription("Search").performClick()
        rule.onNode(hasSetTextAction()).assertIsDisplayed().assertIsFocused()
        clearHosts()
    }

    @Test
    fun searchComesBackWithoutTheKeyboard() {
        var home by mutableStateOf(true)
        // As in MainActivity: Home leaves composition while another screen is up, and its state is kept.
        rule.setContent {
            RexTheme {
                val saved = rememberSaveableStateHolder()
                if (home) saved.SaveableStateProvider("home") { HomeScreen(model, onOpen = {}, onHosts = {}) }
                else Box(Modifier.fillMaxSize())
            }
        }
        rule.onNodeWithContentDescription("Search").performClick()
        rule.onNode(hasSetTextAction()).assertIsFocused()

        home = false
        rule.waitForIdle()
        home = true

        // Still searching, but the field doesn't take the focus (and bring the keyboard up) again.
        rule.onNode(hasSetTextAction()).assertExists().assertIsNotFocused()
    }

    @Test
    fun noHostsShowsTheWayToAddOneWithoutAHostCount() {
        clearHosts()
        show()
        rule.onNodeWithText("Connect to a Rex server").assertExists()
        rule.onNodeWithText("0/0 hosts").assertDoesNotExist()
    }

    @Test
    fun anUnreachableHostSaysWhyAndOffersARetry() {
        clearHosts()
        val port = ServerSocket(0).use { it.localPort }
        val host = model.hostStore.add("Studio", "127.0.0.1:$port")
        var edited: String? = null
        rule.setContent { RexTheme { HomeScreen(model, onOpen = {}, onHosts = {}, onEditHost = { edited = it }) } }
        rule.waitUntil(5_000) { model.connection(host.id) != null }
        val conn = model.connection(host.id)!!
        conn.connect()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Can't reach this host").fetchSemanticsNodes().isNotEmpty() }
        // What to check rather than OkHttp's words, which follow in small type.
        rule.onNodeWithText("127.0.0.1:$port didn't answer", substring = true).assertExists()
        rule.onNodeWithText("Failed to connect", substring = true).assertExists()
        rule.onNodeWithText("Trying again…").assertExists()
        rule.onNodeWithText("Edit host").performClick()
        assertEquals(host.id, edited)
        rule.onNodeWithText("Retry").assertExists().performClick()
        // The same card while it tries again, not a bare "Connecting…".
        rule.onNodeWithText("Can't reach this host").assertExists()
        rule.onNodeWithText("Connecting…").assertDoesNotExist()
        conn.disconnect()
    }

    @Test
    @Config(qualifiers = "w320dp-h740dp")
    fun anInvalidSavedAddressAsksForAnEditAtDoubleFontScale() {
        clearHosts()
        val host = model.hostStore.add("Local", "127.0.0.1")
        val invalid = host.copy(url = "https://127.0.0.1:65536")
        model.hostStore.update(invalid)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                RexTheme { HomeScreen(model, onOpen = {}, onHosts = {}) }
            }
        }

        rule.waitUntil(5_000) { model.connection(host.id)?.config == invalid }
        model.connection(host.id)!!.connect()
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("The saved host address is invalid.").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Trying again…").assertDoesNotExist()
        rule.onNodeWithText("Retry").assertDoesNotExist()
        rule.onNodeWithText("Edit host").assertIsDisplayed().performClick()
        rule.onNodeWithText("Address").assertExists()
        rule.onNodeWithText("127.0.0.1:65536").assertIsDisplayed()
    }

    @Test
    fun theSearchBoxsClearButtonIsAFingersWidth() {
        show()
        rule.onNodeWithContentDescription("Search").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("claude")
        rule.onNodeWithContentDescription("Clear").assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(48.dp).performClick()
        rule.onNodeWithText("claude").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w1000dp-h700dp")
    fun onAWideScreenHomeIsAColumnInTheMiddle() {
        clearHosts()
        show()
        val card = rule.onNodeWithText("Connect to a Rex server").getUnclippedBoundsInRoot()
        // 640dp wide in the middle of 1000dp, and the card's own 16dp margin and 20dp padding inside that.
        assertEquals(180.dp + 34.dp, card.left)
        val agents = rule.onNodeWithText("Agents").getUnclippedBoundsInRoot()
        val search = rule.onNodeWithContentDescription("Search").getUnclippedBoundsInRoot()
        val settings = rule.onNodeWithContentDescription("Settings").getUnclippedBoundsInRoot()
        // IconButton semantics may inset the visible target from the floating control's edge.
        assertEquals((1000.dp - 180.dp - 18.dp).value, search.right.value, 8f)
        assertEquals((180.dp + 18.dp).value, settings.left.value, 8f)
        assertEquals(true, settings.right < agents.left && agents.right < search.left)
    }

    @Test
    fun aFailedCallSaysWhy() {
        assertEquals("not connected", failureReason(IllegalStateException("whatever"), ConnStatus.OFFLINE))
        assertEquals("not connected", failureReason(null, ConnStatus.CONNECTING))
        assertEquals("boom", failureReason(IllegalStateException("boom"), ConnStatus.ONLINE))
        assertNull(failureReason(null, ConnStatus.ONLINE))
    }

    @Test
    fun searchRowExpandsAndShrinksSmoothly() {
        clearHosts()
        show()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription("Search").performClick()
        rule.mainClock.advanceTimeBy(Motion.SIZE_MS / 2L)
        rule.onNode(hasSetTextAction()).assertExists()
        rule.mainClock.advanceTimeBy(Motion.SIZE_MS.toLong())
        rule.onNode(hasSetTextAction()).assertIsDisplayed().assertIsFocused()

        rule.onNodeWithContentDescription("Search").performClick()
        rule.mainClock.advanceTimeBy(Motion.FADE_MS / 2L)
        rule.onNode(hasSetTextAction()).assertExists()
        rule.mainClock.advanceTimeBy(Motion.SIZE_MS.toLong())
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
    }

    @Test
    fun hostStatusCardCrossFadesConnectingToEmpty() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("hosts", Context.MODE_PRIVATE).edit().putString("list", "[]").commit()
        val rex = FakeRex()
        val heldSessions = CompletableFuture<JsonElement>()
        rex.handle = { method, payload ->
            when (method) {
                "session.list" -> heldSessions
                "session.bootstrap" -> CompletableFuture.completedFuture(buildJsonObject {
                    put("client_id", "c1")
                    putJsonArray("attached_sessions") {}
                })
                else -> rex.answer(method, payload)
            }
        }
        val testModel = AppModel(context, rex)
        try {
            testModel.hostStore.add("Studio", "fake.test")
            rule.waitUntil(5_000) {
                shadowOf(Looper.getMainLooper()).idle()
                testModel.connections.value.isNotEmpty()
            }
            testModel.connections.value.single().connect()
            rule.setContent { RexTheme { HomeScreen(testModel, onOpen = {}, onHosts = {}) } }
            rule.waitUntil(5_000) {
                shadowOf(Looper.getMainLooper()).idle()
                rule.onAllNodesWithText("Connecting…").fetchSemanticsNodes().isNotEmpty()
            }

            rule.mainClock.autoAdvance = false
            heldSessions.complete(buildJsonObject { putJsonArray("sessions") {} })
            // Wait for the screen, not the connection: the state reaches Home through hostStates, on other threads.
            rule.waitUntil(5_000) {
                shadowOf(Looper.getMainLooper()).idle()
                rule.mainClock.advanceTimeByFrame()
                rule.onAllNodesWithText("No sessions yet. Start one with the + button.").fetchSemanticsNodes().isNotEmpty()
            }
            rule.mainClock.advanceTimeBy(Motion.FADE_MS / 2L)
            rule.onNodeWithText("Connecting…").assertExists()
            rule.onNodeWithText("No sessions yet. Start one with the + button.").assertExists()

            rule.mainClock.advanceTimeBy(Motion.SIZE_MS + 64L)
            rule.onNodeWithText("Connecting…").assertDoesNotExist()
            rule.onNodeWithText("No sessions yet. Start one with the + button.").assertExists()
        } finally {
            heldSessions.complete(buildJsonObject { putJsonArray("sessions") {} })
            testModel.connections.value.forEach { it.disconnect() }
            testModel.scope.cancel()
        }
    }
}
