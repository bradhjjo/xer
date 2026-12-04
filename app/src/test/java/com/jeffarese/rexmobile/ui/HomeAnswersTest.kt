package com.jeffarese.rexmobile.ui

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.FakeRex.Companion.status
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.rex.TERMINAL_CREATOR
import com.jeffarese.rexmobile.rex.obj
import com.jeffarese.rexmobile.rex.str
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Claude answered from its card on Home's board, against a fake server whose b1 shows a staged
 * permission prompt: which cards are read and when, the answers they offer, and what each answer's
 * result says.
 *
 * Drawn with native graphics: a card between others in its group has only some corners rounded, and
 * without them taps can't find what is inside its clip.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeAnswersTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val rex = FakeRex("b1", "b2", "b3").apply {
        columns = 46
        rows = 30
        block("b1").screen = vt("claude-permission-bash-staged")
    }
    // An empty saved list, so the store doesn't seed this build's preset hosts beside the fake one.
    private val context: Context = ApplicationProvider.getApplicationContext<Context>().also {
        it.getSharedPreferences("hosts", Context.MODE_PRIVATE).edit().putString("list", "[]").commit()
    }
    private val model = AppModel(context, rex)
    private val at = Instant.now().minusSeconds(60).toString()
    private val alwaysAllow = "Yes, and always allow access to /private/tmp/claude-502/-Users-dev-person-workspace-rex-mobile/" +
        "34274be2-8e3d-4e8e-b42e-fe0949a9fa8d/scratchpad/prompts-live/probe1 from this project"

    /** The panes whose screens were read, a block id each time. */
    private val read = CopyOnWriteArrayList<String>()
    /** The keys pressed in the pane, as "digit_4 press". */
    private val pressed = CopyOnWriteArrayList<String>()
    private val opened = CopyOnWriteArrayList<Target>()
    /** Run as a key goes down in the pane, such as to show what Claude does next. */
    @Volatile private var onPress: () -> Unit = {}
    /** Answers a request before the fake server's own answers, or null to leave it to them. */
    @Volatile private var fail: (String) -> CompletableFuture<JsonElement>? = { null }

    @After
    fun tearDown() {
        model.connections.value.forEach { it.disconnect() }
        model.scope.cancel()
    }

    /** Claude Code's record: blocked on a permission unless said otherwise. */
    private fun claude(msg: String? = null) = buildJsonObject {
        put("id", "claude")
        put("state", "blocked")
        put("kind", "permission")
        put("title", "Fix the tests")
        put("app", "claude-code")
        if (msg != null) put("msg", msg)
        put("updated_at", at)
    }

    /**
     * Home on a host where Claude Code in b1 asks for permission, b2 works, and b3, another program,
     * waits for the user; once b1 offers its answers.
     */
    private fun show() {
        rex.block("b1").statuses = listOf(claude())
        rex.block("b2").statuses = listOf(status("agent", "working", title = "Task b2", at = at))
        rex.block("b3").statuses = listOf(status("agent", "blocked", title = "Task b3", at = at))
        rex.handle = { method, payload -> handle(method, payload) }
        model.hostStore.add("Studio", "fake.test")
        waitUntil(WAIT_MS) { model.connections.value.isNotEmpty() }
        conn().connect()
        rule.setContent { RexTheme { HomeScreen(model, onOpen = { opened += it }, onHosts = {}) } }
        waitUntil(WAIT_MS) { listOf("b1", "b3").all { rule.onAllNodesWithTag("agent:$it").fetchSemanticsNodes().isNotEmpty() } }
        waitUntil(WAIT_MS) { offers("No") }
    }

    private fun handle(method: String, payload: JsonObject): CompletableFuture<JsonElement> {
        fail(method)?.let { return it }
        when (method) {
            "$TERMINAL_CREATOR.size" -> read += payload.str("block_id")
            "block.event" -> payload.obj("event")?.obj("payload")?.let { key ->
                pressed += "${key.str("key")} ${key.str("action")}"
                if (key.str("action") == "press") onPress()
            }
        }
        return rex.answer(method, payload)
    }

    /**
     * The screen collects its flows on the main thread, which Robolectric runs only when told; Compose's
     * waitUntil doesn't tell it, so each check lets the main looper run first.
     */
    private fun waitUntil(timeoutMs: Long, condition: () -> Boolean) = rule.waitUntil(timeoutMs) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun conn(): HostConnection = model.connections.value.single()
    private fun offers(label: String) = rule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
    private fun shows(text: String) = rule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** What the snackbar says of an answer, or null while it says nothing of one. */
    private fun outcome(): String? = rule.onAllNodes(
        SemanticsMatcher("an answer's outcome") { node -> outcomeIn(node.config.getOrElseNullable(SemanticsProperties.Text) { null }) != null },
        useUnmergedTree = true,
    ).fetchSemanticsNodes().firstNotNullOfOrNull { outcomeIn(it.config.getOrElseNullable(SemanticsProperties.Text) { null }) }

    private fun outcomeIn(texts: List<AnnotatedString>?) =
        texts?.map { it.text }?.firstOrNull { t -> listOf("Answered: ", "Not answered: ", "Sent ").any { t.startsWith(it) } }

    /** The answer comes to [expected]; a failure says what it came to instead, or that it said nothing. */
    private fun assertOutcome(expected: String) {
        try {
            waitUntil(WAIT_MS) { outcome() != null }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("Nothing said of the answer in ${WAIT_MS / 1000} s, expecting \"$expected\" (pressed $pressed, read $read)", e)
        }
        assertEquals(expected, outcome())
    }

    private fun statusChanged(bid: String, record: JsonObject) =
        rex.controls.last().blockEvent(bid, "program_status_changed", buildJsonObject { put("record", record) })

    @Test
    fun aClaudeCardOffersItsNotificationsAnswersAndPressesTheOneTapped() {
        show()
        // What it asks to run, which the card's line doesn't say.
        assertTrue(shows("date > out2.txt"))
        // As the notification offers them: of four, the first two and No.
        assertTrue(offers("Yes") && offers(alwaysAllow))
        assertFalse(shows("switch to auto mode"))
        rule.onNodeWithText("No").assertHasClickAction().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        // Only Claude's card is read; the other program waiting has no answers to offer.
        assertEquals(listOf("b1"), read.toList())

        // Taken, Claude goes on and the prompt goes.
        onPress = { rex.block("b1").screen = "\u001b[H⏺ Done." }
        rule.onNodeWithText("No").performClick()
        assertOutcome("Answered: No")
        assertEquals(listOf("digit_4 press", "digit_4 release"), pressed.toList())
        // Not offered again for a prompt that has gone.
        assertFalse(offers("Yes"))
    }

    @Test
    fun aCardIsReadAgainWhenItsStatusChangesNotOnEveryUpdate() {
        show()
        assertEquals(listOf("b1"), read.toList())

        // Another agent's progress, and Claude's own pane retitled: the host updates, b1's status doesn't.
        statusChanged("b2", buildJsonObject {
            put("id", "agent")
            put("state", "working")
            put("title", "Task b2")
            put("progress", 40)
            put("updated_at", at)
        })
        rex.controls.last().blockEvent("b1", "title_changed", buildJsonObject { put("title", "claude: fixing") })
        waitUntil(WAIT_MS) { conn().state.value.blocks.let { it["b2"]?.status?.progress == 40 && it["b1"]?.title == "claude: fixing" } }
        rule.waitForIdle()
        assertEquals(listOf("b1"), read.toList())

        // Claude says what it waits for: read again. The card says the command now, so it isn't shown twice.
        statusChanged("b1", claude(msg = "Run date > out2.txt?"))
        waitUntil(WAIT_MS) { read.size == 2 && offers("No") }
        assertEquals(listOf("b1", "b1"), read.toList())
        assertFalse(shows("Bash command"))
    }

    @Test
    fun noReadWhileHomeIsOffScreen() {
        show()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        statusChanged("b1", claude(msg = "Run the tests?"))
        waitUntil(WAIT_MS) { conn().state.value.blocks["b1"]?.status?.msg == "Run the tests?" }
        rule.waitForIdle()
        assertEquals(listOf("b1"), read.toList())

        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitUntil(WAIT_MS) { read.size == 2 }
    }

    @Test
    fun aScreenThatChangedIsLeftForThePaneAndReadAgain() {
        show()
        rex.block("b1").screen = vt("claude-permission-bash-staged").replace("date > out2.txt", "rm -rf build")
        rule.onNodeWithText("Yes").performClick()
        assertOutcome("Not answered: the screen has changed since")
        assertEquals(emptyList<String>(), pressed.toList())
        // What it asks now, offered in place of what it asked.
        waitUntil(WAIT_MS) { shows("rm -rf build") && offers("Yes") }
        assertFalse(shows("date > out2.txt"))

        rule.onNodeWithText("Open").performClick()
        waitUntil(WAIT_MS) { opened.isNotEmpty() }
        assertEquals(listOf("b1"), opened.map { it.blockId })
    }

    @Test
    fun anUnreachableHostIsSaid() {
        show()
        fail = { method -> if (method == "$TERMINAL_CREATOR.size") CompletableFuture.failedFuture(FakeRex.Fail("internal", "gone")) else null }
        rule.onNodeWithText("Yes").performClick()
        assertOutcome("Not answered: couldn't reach Studio")
        assertEquals(emptyList<String>(), pressed.toList())
        rule.onNodeWithText("Open").assertHasClickAction()
        // Read again, it can't be: the card is as it would be without answers.
        waitUntil(WAIT_MS) { !offers("Yes") }
    }

    @Test
    fun anAnswerClaudeDidntTakeIsSaid() {
        show()
        rule.onNodeWithText("No").performClick()
        // Under way: the others take no taps, and the one tapped says so.
        rule.onNodeWithText("Yes").assertIsNotEnabled()
        rule.onNodeWithText("No").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Answering"))

        // Confirmation polls on a real dispatcher. Step Compose one frame per check so a
        // transient snackbar stays observable while waiting for that work and the card reread.
        rule.mainClock.autoAdvance = false
        try {
            waitUntil(WAIT_MS) {
                rule.mainClock.advanceTimeByFrame()
                outcome() != null
            }
            assertEquals("Sent No, but Claude didn't seem to take it", outcome())
            val noKeys = listOf("digit_4 press", "digit_4 release")
            assertEquals(noKeys, pressed.toList())
            rule.onNodeWithText("Open").assertHasClickAction()
            waitUntil(WAIT_MS) {
                rule.mainClock.advanceTimeByFrame()
                offers("No")
            }
            rule.onNodeWithText("No").assertIsEnabled()
            onPress = { rex.block("b1").screen = "\u001b[H⏺ Done." }
            rule.onNodeWithText("No").performSemanticsAction(SemanticsActions.OnClick)
            waitUntil(WAIT_MS) {
                rule.mainClock.advanceTimeByFrame()
                pressed.size == 4 && !offers("No")
            }
            assertEquals(noKeys + noKeys, pressed.toList())
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    private fun vt(name: String) = javaClass.classLoader!!.getResource("screens/$name.vt")!!.readText()

    companion object {
        // Real background dispatchers + native-graphics Robolectric can exceed 10 s on a 2-core CI runner.
        private const val WAIT_MS = 30_000L
    }
}
