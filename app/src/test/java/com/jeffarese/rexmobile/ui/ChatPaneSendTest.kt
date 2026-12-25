package com.jeffarese.rexmobile.ui

import android.os.Looper
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.terminal.ScreenReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

/** Sending from chat's composer to a Claude pane on a fake server, at moments its screen can't be read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatPaneSendTest {
    private val rex = FakeRex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val host = HostConnection(HostConfig(label = "fake", url = "https://fake.test"), rex, scope) {}
    private val pane = PaneChatState().apply { shown = true; draft = "how far along?" }
    private var terminal: RemoteTerminal? = null
    private val sent = CopyOnWriteArrayList<String>()

    @After
    fun tearDown() {
        terminal?.close()
        host.disconnect()
        scope.cancel()
        main.cancel()
    }

    @Test
    fun aMessageSentWhileClaudeIsPartwayThroughAFrameWaitsForTheRest() {
        val t = start()
        rex.datas.last().output("\u001b[?2026h\u001b[5;1H✻ Kneading…".toByteArray())
        waitFor("half a frame") { t.session.isUpdateHeld }
        assertSends(t)
    }

    @Test
    fun aMessageSentWhileTheStreamReconnectsWaitsForIt() {
        val t = start()
        rex.datas.last().serverClose(1013, "reconnect required")
        waitFor("the stream lost") { t.streamState.value != com.jeffarese.rexmobile.rex.StreamState.LIVE || t.syncing.value }
        assertSends(t)
    }

    private fun assertSends(t: RemoteTerminal) {
        val input = ChatPaneInput(t, host, pane, true, PaneSwitchState(), "claude") {}
        val sending = main.async {
            pane.attachments.send(pane, check = input::sendProblem, awaitReady = input::awaitReady) { _, text, progress ->
                input.send(emptyList(), text, progress) { true }
            }
        }
        waitFor("the send") { sending.isCompleted }
        assertEquals(null, pane.error)
        assertTrue(sending.getCompleted())
        assertEquals(listOf("how far along?", "enter"), sent)
        assertEquals("", pane.draft)
    }

    private fun start(): RemoteTerminal {
        rex.block("b1").screen = prompt("")
        val answer = rex.handle
        rex.handle = { method, payload ->
            val event = payload["event"] as? JsonObject ?: payload["args"] as? JsonObject
            val body = event?.get("payload") as? JsonObject
            if (method == "block.event" && body != null) {
                val text = if (event["type"]?.jsonPrimitive?.content == "paste") body.getValue("text").jsonPrimitive.content else ""
                sent += text.ifEmpty { if ("enter" in body.toString().lowercase()) "enter" else body.toString() }
                rex.block("b1").screen = prompt(text)
                rex.datas.last().output(prompt(text).toByteArray())
            }
            answer(method, payload)
        }
        host.connect()
        waitFor("online") { host.state.value.status == ConnStatus.ONLINE }
        return RemoteTerminal(host, "s1", "b1", rex).also { t ->
            terminal = t
            t.start()
            waitFor("Claude's prompt") {
                !t.syncing.value && !t.catchingUp.value && t.session.emulator?.let { ScreenReader.read(it).claudeInput } == ""
            }
        }
    }

    private fun prompt(input: String): String {
        val rule = "─".repeat(80)
        return "\u001b[2J\u001b[H$rule\r\n❯ $input\r\n$rule\r\n  ? for shortcuts\u001b[2;${3 + input.length}H"
    }

    private fun waitFor(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!done()) {
            if (System.currentTimeMillis() > until) throw AssertionError("timed out waiting for $what; sent $sent; error ${pane.error}")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            Thread.sleep(5)
        }
    }
}
