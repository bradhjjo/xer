package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.rex.UploadedChatFile
import com.jeffarese.rexmobile.terminal.view.TestSession
import com.jeffarese.rexmobile.ui.agentModelLabel
import com.jeffarese.rexmobile.ui.chatApproval
import com.jeffarese.rexmobile.ui.chatPasteSteps
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

class AgentScreenReaderTest {
    private fun frame(agent: String, name: String): TestSession {
        val folder = if (agent == "antigravity") "agy" else agent
        val lines = checkNotNull(javaClass.getResource("/agent-screens/$folder/$name.vt")).readText().lines()
        val (col, row) = checkNotNull(Regex("""(\d+),(\d+)""").find(lines.first())).destructured
        return TestSession(60, 45).apply {
            print(buildString {
                append("\u001b[?2004h")
                lines.drop(1).take(45).forEachIndexed { i, line -> append("\u001b[${i + 1};1H\u001b[0m").append(line) }
                append("\u001b[${row.toInt() + 1};${(col.toInt() + 1).coerceAtMost(60)}H\u001b[0m")
            })
        }
    }

    private fun read(agent: String, name: String) = ScreenReader.read(frame(agent, name).emulator, agent)
    private fun editor(agent: String, name: String) = AgentScreenReader.editor(frame(agent, name).emulator, agent)
    private val agents = listOf("codex", "omp", "antigravity")

    @Test fun codexFrames() = drafts("codex", "01_idle_empty", "Ask Codex to do anything")
    @Test fun ompFrames() = drafts("omp", "01_idle_empty", null)
    @Test fun antigravityFrames() = drafts("antigravity", "01_idle_clean", "Auto mode:")

    private fun drafts(agent: String, idle: String, placeholder: String?) {
        val empty = checkNotNull(editor(agent, idle))
        assertEquals("", empty.text)
        assertFalse(empty.working)
        if (placeholder == null) assertNull(empty.suggestion) else assertTrue(empty.suggestion.orEmpty().startsWith(placeholder))
        assertEquals("hello world", editor(agent, "02_one_line")?.text)
        assertEquals("line 1\nline 2\nline 3", editor(agent, "03_multiline_paste")?.text)
        assertTrue(read(agent, "06_working_thinking").interruptible)
        assertNull(read(agent, "06_working_thinking").prompt)
    }

    @Test fun realTypedPlaceholderAndOmpSuggestionAreNotEmpty() {
        val codex = frame("codex", "01_idle_empty")
        codex.print("\u001b[14;3HAsk Codex to do anything\u001b[14;3H")
        assertEquals("Ask Codex to do anything", AgentScreenReader.editor(codex.emulator, "codex")?.text)
        val agy = frame("antigravity", "01_idle_clean")
        val ghost = AgentScreenReader.editor(agy.emulator, "antigravity")?.suggestion
        assertNotNull(ghost)
        agy.print("\u001b[14;3H$ghost\u001b[14;3H")
        assertEquals(ghost, AgentScreenReader.editor(agy.emulator, "antigravity")?.text)
        val omp = frame("omp", "08_after_escape")
        assertEquals("Try again.", AgentScreenReader.editor(omp.emulator, "omp")?.suggestion)
        assertEquals("", AgentScreenReader.editor(omp.emulator, "omp")?.text)
        omp.print("\u001b[27;3HTry again.\u001b[27;3H")
        assertEquals("Try again.", AgentScreenReader.editor(omp.emulator, "omp")?.text)
    }

    @Test fun exactPasteCountsAndMediaAreRequired() {
        val image = UploadedChatFile("/tmp/test.png", true)
        for (agent in agents) {
            val capture = if (agent == "codex") "04_long_paste" else "04_long_paste_chars"
            val rendered = editor(agent, capture)?.text
            assertTrue("$agent: $rendered", chatPasteSteps(emptyList(), "a".repeat(1001), agent).single().visibleIn(rendered, ""))
            assertFalse(chatPasteSteps(emptyList(), "a".repeat(1002), agent).single().visibleIn(rendered, ""))
            val attached = editor(agent, "05_image_paste")?.text
            val step = chatPasteSteps(listOf(image), "", agent).single()
            assertTrue("$agent: $attached", step.visibleIn(attached, ""))
            assertFalse(step.visibleIn(attached, attached))
            assertFalse(step.visibleIn(image.path, ""))
        }
        for ((agent, count) in listOf("omp" to 11, "antigravity" to 20)) {
            val rendered = editor(agent, "04_long_paste_lines")?.text
            assertTrue(chatPasteSteps(emptyList(), List(count) { "a" }.joinToString("\n"), agent).single().visibleIn(rendered, ""))
        }
    }

    @Test fun capturedApprovalsKeepTheRuleScopesAndOrder() {
        val codex = read("codex", "08_cmd_approval").prompt!!
        val omp = read("omp", "08_cmd_approval").prompt!!
        val agy = read("antigravity", "08_cmd_approval").prompt!!
        for (prompt in listOf(codex, omp, agy)) {
            val approval = checkNotNull(chatApproval(prompt, null)) { prompt.toString() }
            assertEquals("Allow once", approval.actions.first().label)
            assertEquals("Deny", approval.actions.last().label)
            assertEquals(listOf(RemoteKey.DOWN, RemoteKey.ENTER), prompt.menuKeys(1))
        }
        assertTrue(chatApproval(codex, null)!!.actions[1].label.contains("curl -sI"))
        assertTrue(chatApproval(omp, null)!!.actions[1].label.endsWith("for this session"))
        assertTrue(chatApproval(agy, null)!!.actions[1].label.contains("in this conversation"))
        assertTrue(chatApproval(agy, null)!!.actions[2].label.contains("Persist to settings.json"))
        for (agent in listOf("omp", "antigravity")) {
            val approval = chatApproval(read(agent, "09_edit_approval").prompt!!, null)!!
            assertTrue(approval.subject.contains(".txt"))
        }
        assertNull(read("codex", "09_edit_approval_timeout").prompt)
    }

    @Test fun agyQuestionRequiresTheVerifiedChoiceAndNotWriteIn() {
        val question = read("antigravity", "10_question").prompt!!
        assertTrue(question.toString(), question.chatQuestion)
        assertNull(chatApproval(question, null))
        assertEquals("Question 1/1: Which color?", question.question)
        assertEquals(listOf("Red", "Blue", "Write-in..."), question.options.map { it.label })
        assertEquals(listOf(RemoteKey.DOWN, RemoteKey.ENTER), question.menuKeys(1))
        assertNull(question.menuKeys(2))
        assertNull(read("codex", "10_question_timeout").prompt)
        assertNull(read("omp", "02_one_line").prompt)
    }

    @Test fun permissionsMenuDistinguishesCurrentPresetFromHighlight() {
        val menu = read("codex", "13_permissions_menu_ansi").prompt!!
        assertEquals(ScreenPrompt.AgentMenu.CODEX_PERMISSIONS, menu.agentMenu)
        assertEquals(listOf("Ask for approval", "Approve for me", "Full Access", "Read Only"), menu.options.map { it.label })
        assertEquals("Ask for approval", menu.options.single { it.detail == "current" }.label)
        assertNull(chatApproval(menu, null))
    }

    @Test fun modelIdsOnlyPrettyPrintRecognizedFamilies() {
        assertEquals("GPT-6.2 Sol", agentModelLabel("gpt-6.2-sol"))
        assertEquals("Gemini 4 Neon", agentModelLabel("gemini-4-neon-medium"))
        assertEquals("custom/experiment-v2", agentModelLabel("custom/experiment-v2"))
    }

    @Test fun wrongChangedAndUnknownApprovalsNeverSubmit() = runBlocking {
        for (agent in agents) {
            val shown = read(agent, "08_cmd_approval").prompt!!
            val moved = shown.copy(options = shown.options.mapIndexed { i, option -> option.copy(selected = i == 1) })
            val wrong = moved.copy(context = moved.context + "different subject")
            val unknown = TestSession(60, 45).apply { print("shell$ ") }.let { ScreenReader.read(it.emulator, agent).prompt }
            assertNull(unknown)
            assertTrue(keys(shown) { unknown }.isEmpty())
            assertTrue(keys(shown) { wrong }.isEmpty())
            assertEquals(listOf("arrow_down"), keys(shown) { if (it.isEmpty()) shown else wrong })
            assertEquals(agent, listOf("arrow_down", "enter"), keys(shown) { if (it.isEmpty()) shown else moved })
            var readsAfterMove = 0
            assertEquals(listOf("arrow_down"), keys(shown) {
                if (it.isEmpty()) shown else if (readsAfterMove++ == 0) moved else wrong
            })
        }
    }

    private suspend fun keys(shown: ScreenPrompt, screen: (List<String>) -> ScreenPrompt?): List<String> =
        kotlinx.coroutines.coroutineScope {
            val sent = mutableListOf<String>()
            val wire = object : InputQueue.AnswerLink {
                override suspend fun event(type: String, payload: JsonObject) { sent += payload.getValue("key").toString().trim('"') }
                override suspend fun write(text: String) = error("Approval must not type text")
            }
            val queue = InputQueue(object : InputQueue.Link {
                override suspend fun event(type: String, payload: JsonObject): Job = error("Expected verified input")
                override suspend fun write(text: String) = error("Unexpected write")
                override suspend fun answerLink() = wire
                override suspend fun awaitOthers() = Unit
                override suspend fun canonical(): Boolean? = null
                override suspend fun relaysInput(): Boolean? = null
            })
            val pump = launch { queue.run() }
            try {
                queue.offerAnswer(read = { InputQueue.AnswerFrame(screen(sent)) }, prepare = { now ->
                    now.takeIf { it.sameAnswerMenu(shown) }?.menuKeys(1)?.map { InputQueue.AnswerStep.Key(it) }
                })!!.await()
                sent
            } finally { pump.cancelAndJoin() }
        }
}
