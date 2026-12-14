package com.jeffarese.rexmobile.ui

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.RexMobileApp
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.ui.onboarding.AddressCheck
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CompletableFuture

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class HostsScreenTest {
    @get:Rule val rule = createComposeRule()

    private val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
    private val store = model.hostStore

    @Before
    fun clear() = store.hosts.value.forEach { store.remove(it.id) }

    @Test
    fun importNeedsAHostToAsk() {
        rule.setContent { RexTheme { HostsScreen(model, onBack = {}) } }
        rule.onNodeWithText("Import hosts from your servers").assertDoesNotExist()
        store.add("Studio", "studio-rex.tail1234.ts.net")
        rule.onNodeWithText("Import hosts from your servers").assertExists()
    }

    @Test
    fun importCrossFadesWhileAskingServers() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("hosts", Context.MODE_PRIVATE).edit().putString("list", "[]").commit()
        val rex = FakeRex()
        val heldHosts = CompletableFuture<JsonElement>()
        rex.handle = { method, payload ->
            if (method == "hosts.list") heldHosts else rex.answer(method, payload)
        }
        val testModel = AppModel(context, rex)
        try {
            testModel.hostStore.add("Studio", "fake.test")
            rule.waitUntil(5_000) {
                shadowOf(Looper.getMainLooper()).idle()
                testModel.connections.value.isNotEmpty()
            }
            testModel.connections.value.single().connect()
            rule.waitUntil(5_000) {
                shadowOf(Looper.getMainLooper()).idle()
                testModel.connections.value.single().state.value.status == ConnStatus.ONLINE
            }
            rule.setContent { RexTheme { HostsScreen(testModel, onBack = {}) } }
            rule.waitUntil(5_000) {
                shadowOf(Looper.getMainLooper()).idle()
                rule.onAllNodesWithText("Import hosts from your servers").fetchSemanticsNodes().isNotEmpty()
            }

            rule.mainClock.autoAdvance = false
            rule.onNodeWithText("Import hosts from your servers").performClick()
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.advanceTimeBy(Motion.FADE_MS / 2L)
            rule.onNodeWithText("Import hosts from your servers").assertExists()
            rule.onNodeWithText("Asking your servers…").assertExists()

            rule.mainClock.advanceTimeBy(Motion.SIZE_MS + 64L)
            rule.onNodeWithText("Import hosts from your servers").assertDoesNotExist()
            rule.onNodeWithText("Asking your servers…").assertExists()
        } finally {
            heldHosts.complete(rex.answer("hosts.list", kotlinx.serialization.json.JsonObject(emptyMap())).get())
            testModel.connections.value.forEach { it.disconnect() }
            testModel.scope.cancel()
        }
    }

    @Test
    @Config(qualifiers = "w640dp-h300dp-land")
    fun terminalChatEditorValidatesAndSavesOnlyTheFeedAtLargeFont() {
        val initial = store.add("Studio", "http://127.0.0.1:7297")
        var closed = false
        rule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 1.8f)) {
                RexTheme { EditHostDialog(model, initial.id, chatSetup = true, onClose = { closed = true }) }
            }
        }
        rule.onNodeWithText("Set up chat").assertExists()
        rule.onNodeWithText(initial.url).assertExists()
        rule.onNodeWithText("Chat feed installation guide").assertExists()
        rule.onNode(hasSetTextAction() and hasText("Address")).assertDoesNotExist()
        val chat = rule.onNode(hasSetTextAction() and hasText("Chat feed address"))
        chat.performScrollTo().performTextReplacement("https://who@studio.test:8790")
        rule.onNodeWithText("Save").performScrollTo().performClick()
        assertEquals(listOf(initial), store.hosts.value)
        assertTrue(!closed)
        chat.performScrollTo().performTextReplacement(" http://127.0.0.1:8790/ ")
        rule.onNodeWithText("Save").performScrollTo().performClick()
        assertEquals(listOf(initial.copy(chatFeedUrl = "http://127.0.0.1:8790")), store.hosts.value)
        assertTrue(closed)
    }

    @Test
    fun collapsedChatDraftIsNotSavedAndOrdinaryEditsDoNotNeedAnOnlineHost() {
        val initial = store.add("Studio", "http://127.0.0.1:1")
        rule.setContent { RexTheme { EditHostDialog(model, initial.id, onClose = {}) } }
        rule.onNode(hasSetTextAction() and hasText("Name (optional)")).performScrollTo().performTextReplacement("Renamed")
        rule.onNodeWithText("Add a chat feed (optional)").performScrollTo().performClick()
        val feed = rule.onNode(hasSetTextAction() and hasText("Chat feed address"))
        feed.performScrollTo().performTextReplacement("https://feed.test:8790/")
        rule.onNodeWithText("Hide chat feed settings").performScrollTo().performClick()
        rule.onNodeWithText("Add a chat feed (optional)").performScrollTo().performClick()
        rule.onNodeWithText("https://feed.test:8790/").assertExists()
        rule.onNodeWithText("Hide chat feed settings").performScrollTo().performClick()
        rule.onNodeWithText("Save").performScrollTo().performClick()
        assertEquals(listOf(initial.copy(label = "Renamed")), store.hosts.value)
    }

    @Test
    fun movingAHostRequiresFeedReviewAndProbesTheNewEndpoint() {
        val rex = FakeRex()
        val testModel = AppModel(ApplicationProvider.getApplicationContext(), rex)
        val store = testModel.hostStore
        val initial = store.add("Studio", "old.test:8000", chatFeedUrl = "feed.test:8790")
        val address = rule.onNode(hasSetTextAction() and hasText("Address"))
        try {
            rule.setContent { RexTheme { EditHostDialog(testModel, initial.id, onClose = {}) } }
            address.performScrollTo().performTextReplacement("new.test:8000")
            rule.onNodeWithText("Save").performScrollTo().performClick()
            rule.onNodeWithText("Keep current chat feed").assertExists()
            assertEquals(initial, store.hosts.value.single())
            rule.onNodeWithText("Remove chat feed").performScrollTo().performClick()
            rule.onNodeWithText("Save").performScrollTo().performClick()
            rule.waitUntil(5_000) { store.hosts.value.single().url == "https://new.test:8000" }
            assertEquals(initial.copy(url = "https://new.test:8000", chatFeedUrl = null), store.hosts.value.single())
        } finally {
            testModel.connections.value.forEach { it.disconnect() }
            testModel.scope.cancel()
        }
    }

    private val studio = HostConfig(label = "Studio", url = "https://studio-rex.tail1234.ts.net")
    private val laptop = HostConfig(label = "Laptop", url = "https://laptop-rex.tail1234.ts.net")

    @Test
    fun anAddressAlreadyListedNamesItsHost() {
        assertEquals(
            AddressCheck.Invalid("Already added as Studio"),
            checkHostAddress("https://STUDIO-rex.tail1234.ts.net", listOf(studio, laptop), editing = null),
        )
    }

    @Test
    fun editingToAnotherHostsAddressIsRefusedButKeepingItsOwnIsNot() {
        assertEquals(
            AddressCheck.Invalid("Already added as Studio"),
            checkHostAddress("studio-rex.tail1234.ts.net", listOf(studio, laptop), editing = laptop),
        )
        assertEquals(
            AddressCheck.Ok("https://laptop-rex.tail1234.ts.net"),
            checkHostAddress("laptop-rex.tail1234.ts.net", listOf(studio, laptop), editing = laptop),
        )
    }

    @Test
    fun aNewOrBadAddress() {
        assertEquals(AddressCheck.Ok("https://mini-rex.tail1234.ts.net"), checkHostAddress("mini-rex.tail1234.ts.net", listOf(studio), null))
        assertTrue(checkHostAddress(" ", listOf(studio), null) is AddressCheck.Invalid)
    }
}
