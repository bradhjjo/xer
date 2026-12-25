package com.jeffarese.rexmobile.terminal

import android.os.Looper
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.rex.TERMINAL_CREATOR
import com.jeffarese.rexmobile.terminal.view.TestSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

/** /btw replies captured from Claude Code 2.1.358 (screens/claude-btw-*): one screen for each ↓ of the long one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BtwReplyTest {
    private val rex = FakeRex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val host = HostConnection(HostConfig(label = "fake", url = "https://fake.test"), rex, scope) {}
    private var terminal: RemoteTerminal? = null
    private val keys = CopyOnWriteArrayList<String>()

    private val question = "Reply in markdown exactly: a '## Heading', a paragraph and more"
    private val url = "https://example.com/" + "a".repeat(90)
    private val reply = """
        **Heading**

        The *reference* link is $url.

        ```
        def greet(name):
            if name:
                print(f"Hello, {name}")
            else:
                print("Hello")
        ```

        - The first main point explains how the overall system is designed to handle requests reliably under heavy traffic loads today.
          - This nested detail describes the architecture components including load balancers caching layers and database replicas working as a unified service.
          - Another sub-point emphasizes that monitoring tools must continuously track latency, error rates, and throughput so engineers can respond to problems.
        - The second main point covers how teams should document decisions, review changes, and share knowledge to keep projects well aligned.
          - One helpful practice is writing short weekly summaries describing completed tasks, open questions, blockers, and planned next steps for everyone.

        > *Simplicity is the ultimate* *sophistication.*

        | Column A | Column B |
        | --- | --- |
        | Row 1 | Value 1 |
        | Row 2 | Value 2 |
    """.trimIndent()

    @After
    fun tearDown() {
        terminal?.close()
        host.disconnect()
        scope.cancel()
        main.cancel()
    }

    @Test
    fun formattingAndWrappedKoreanReadBackAsMarkdown() {
        val t = TestSession(columns = 60, rows = 34)
        t.print(vt("claude-btw-60x34"))
        val screen = readSideChatScreen(t.emulator, "In markdown: a 2-item numbered list with bold and inline code")!!
        assertTrue(screen.more)
        assertEquals("""
            1. **Bold item** with `inline code` for the first point
            2. **Second item** with `inline code` for the second point

            한국어 단락입니다. 이 문단은 마크다운 형식 테스트를 위해 작성되었습니다. 번호 목록과 불릿 목록이 올바르게 표시되는지 확인하는 것이 목적입니다. 각 항목은 굵은 글씨와 인라인 코드를 포함하고 있으며, 전체 구조가 요청하신 형식과 일치하는지 점검합니다. 문단의 길이는 대략 육십 개의 단어에 맞추었고, 자연스러운 문장 흐름을 유지하도록 신경 썼습니다. 이렇게 작성된 내용이 화면에서 깔끔하게 출력되기를 바랍니다. 추가로 필요한 형식이 있다면 말씀해 주세요.

            - Item one
            - Item two
            - Item three
            - Item four
            - Item five
            - Item six
            - Item seven
        """.trimIndent(), sideChatMarkdown(screen.rows, 54))
        assertNull(ScreenReader.read(t.emulator).prompt)
    }

    @Test
    fun asksScrollsThroughTheReplyAndClosesThePanel() {
        val t = start()
        val asked = main.async { t.askSideQuestion(question) }
        waitFor("the reply") { asked.isCompleted }
        assertEquals(reply, asked.getCompleted().getOrThrow())
        assertEquals(listOf("/btw $question", "enter"), keys.take(2))
        assertEquals("escape once, last", listOf(keys.lastIndex), keys.indices.filter { keys[it] == "escape" })
        assertEquals("", ScreenReader.read(t.session.emulator!!).claudeInput)
    }

    @Test
    fun stoppingAnUnansweredQuestionClosesItsPanel() {
        val t = start(answers = false)
        val asked = main.launch { t.askSideQuestion(question) }
        waitFor("the panel") { sideChatOpen(ScreenReader.visibleLines(t.session.emulator!!)) }
        asked.cancel()
        waitFor("the panel closed") { asked.isCompleted }
        assertEquals(1, keys.count { it == "escape" })
        assertEquals("", ScreenReader.read(t.session.emulator!!).claudeInput)
    }

    @Test
    fun aNewSideChatMakesClaudeForgetTheOthers() {
        val t = start(history = true)
        for (fresh in listOf(true, false)) {
            keys.clear()
            val asked = main.async { t.askSideQuestion(question, fresh) }
            waitFor("the reply") { asked.isCompleted }
            assertEquals("ok", asked.getCompleted().getOrThrow())
            assertEquals(listOf("/btw $question", "enter") + (if (fresh) listOf("key_x") else emptyList()) + "escape", keys)
        }
    }

    @Test
    fun anOlderSideChatIsRecalledInTheQuestion() {
        assertEquals("why?", SideAsk("why?").prompt)
        assertEquals("Earlier in this side chat: Q: a A: b c Q: d A: e New question: why?",
            SideAsk("why?", listOf("a" to "b\n\nc", "d" to "e")).prompt)
        val long = SideAsk("why?", List(9) { "q$it" to "word ".repeat(200) }).prompt
        assertTrue(long.length <= 700 && "Q: q8" in long && "Q: q0" !in long)
    }

    @Test
    fun aRefusedSendNeverPressesEscape() {
        val t = start()
        val asked = main.async { t.askSideQuestion(question) { throw java.io.IOException("Answer the pending prompt before sending.") } }
        waitFor("the refusal") { asked.isCompleted }
        assertEquals("Answer the pending prompt before sending.", asked.getCompleted().exceptionOrNull()?.message)
        assertEquals(emptyList<String>(), keys)
    }

    /** A terminal at Claude's prompt whose keys drive the captured panel. */
    private fun start(answers: Boolean = true, history: Boolean = false): RemoteTerminal {
        rex.columns = 46
        rex.rows = 40
        rex.block("b1").screen = PROMPT
        var window = -1
        val answer = rex.handle
        rex.handle = { method, payload ->
            val event = payload["event"]?.let { it as? JsonObject } ?: payload["args"] as? JsonObject
            val body = event?.get("payload") as? JsonObject
            if (method == "block.event" && body != null) {
                val type = event["type"]?.jsonPrimitive?.content
                if (type == "paste") keys += body.getValue("text").jsonPrimitive.content
                if (type == "key" && body["action"]?.jsonPrimitive?.content != "release") {
                    val key = Regex("enter|escape|down|key_x").find(body.toString().lowercase())?.value ?: body.toString()
                    keys += key
                    val next = when (key) {
                        "key_x" -> HISTORY.replace("  /btw an older one\r\n", "").replace("tab to browse · ", "").replace(" · x to\r\n  clear history", "")
                        "enter" -> if (history) HISTORY else if (answers) vt("claude-btw-46x40-${++window}") else WAITING
                        "down" -> vt("claude-btw-46x40-${minOf(++window, WINDOWS - 1)}")
                        else -> PROMPT
                    }
                    rex.datas.last().output(("\u001b[0m\u001b[2J\u001b[H$next").toByteArray())
                }
            }
            answer(method, payload)
        }
        host.connect()
        waitFor("online") { host.state.value.status == ConnStatus.ONLINE }
        return RemoteTerminal(host, "s1", "b1", rex).also { t ->
            terminal = t
            t.start()
            waitFor("Claude's prompt") { !t.syncing.value && t.session.emulator?.let { ScreenReader.read(it).claudeInput } == "" }
        }
    }

    private fun vt(name: String) = javaClass.classLoader!!.getResource("screens/$name.vt")!!.readText()

    private fun waitFor(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!done()) {
            if (System.currentTimeMillis() > until) throw AssertionError("timed out waiting for $what; keys $keys; screen:\n" +
                terminal?.session?.emulator?.let { ScreenReader.visibleLines(it).joinToString("\n") })
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            Thread.sleep(10)
        }
    }

    private companion object {
        const val WINDOWS = 9
        val RULE = "─".repeat(46)
        val PROMPT = "\u001b[H$RULE\r\n❯ \r\n$RULE\r\n  ? for shortcuts\u001b[2;3H"
        const val HISTORY = "  /btw an older one\r\n  /btw Reply in markdown exactly: a '## H…\r\n\r\n    ok\r\n\r\n" +
            "  tab to browse · c to copy · f to fork · x to\r\n  clear history · esc to close"
        const val WAITING = "  /btw Reply in markdown exactly: a '## H…\r\n\r\n    ✻ Answering…\r\n\r\n  esc to close"
    }
}
