package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.rex.UploadedChatFile
import com.jeffarese.rexmobile.terminal.view.TestSession
import com.jeffarese.rexmobile.ui.agentModelLabel
import com.jeffarese.rexmobile.ui.chatApproval
import com.jeffarese.rexmobile.ui.chatCanInterrupt
import com.jeffarese.rexmobile.ui.chatPasteSteps
import com.jeffarese.rexmobile.ui.codexFooterModel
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

    @Test fun codexStopRecognizesClippedBackgroundStatus() {
        assertTrue(chatCanInterrupt("codex", null, capture("codex", "narrow", 48)))
    }

    @Test fun codexStopRecognizesFullBackgroundStatus() {
        assertTrue(chatCanInterrupt("codex", null, capture("codex", "wide", 120)))
    }

    @Test fun codexStopIgnoresBackgroundShellsAfterTheTurnIsInterrupted() {
        val screen = capture("codex", "wide-after", 120)
        assertFalse(chatCanInterrupt("codex", "working", screen))
    }
    @Test fun ompFrames() = drafts("omp", "01_idle_empty", null)
    @Test fun antigravityFrames() = drafts("antigravity", "01_idle_clean", "Auto mode:")

    @Test fun agyForegroundToolStatusBetweenEditorAndFooterIsInterruptible() {
        val terminal = TestSession(60, 45).apply {
            print(checkNotNull(javaClass.classLoader?.getResource("agent-screens/agy/foreground_tool.vt"))
                .readText().trimEnd('\n').replace("\n", "\r\n"))
        }
        val screen = ScreenReader.read(terminal.emulator, "antigravity")
        assertTrue(screen.interruptible)
        assertNull(screen.prompt)
    }

    @Test fun agyBackgroundPanelRetainsEditorStateAtPhoneAndDesktopWidths() {
        val agent = "antigravity"
        for (columns in listOf(48, 58, 80, 120)) {
            for (count in listOf(1, 3)) {
                for (active in listOf(false, true)) {
                    val phase = if (active) "active" else "idle"
                    val name = "background-width/$count-$phase-$columns"
                    val terminal = capturedTerminal(agent, name, columns)
                    val editor = checkNotNull(AgentScreenReader.editor(terminal.emulator, agent)) { name }
                    assertEquals(name, "auto", editor.mode)
                    assertEquals(name, "Gemini Neon", editor.model)
                    assertEquals(name, "medium", editor.effort)
                    assertEquals(name, active, editor.working)
                    val screen = ScreenReader.read(terminal.emulator, agent)
                    assertEquals(name, count, screen.agyBackgroundTasks)
                    assertEquals(name, active, chatCanInterrupt(agent, "working", screen))
                    if (!active) assertEquals(name, "", screen.agentInput)
                }
            }
        }
    }

    @Test fun agyBackgroundPanelRequiresRecognizableRowsAndSeparators() {
        val path = "/agent-screens/agy/background-width/3-idle-58.capture"
        val frame = checkNotNull(javaClass.getResource(path)).readText()
        fun editor(capture: String) = TestSession(58, 20).run {
            print(capture.trimEnd('\n').replace("\n", "\r\n"))
            AgentScreenReader.editor(emulator, "antigravity")
        }
        val overflow = frame.replace(Regex("""(?m)^  ● .*sleep 43 running$"""), "  ↓ 1 more")
        assertNotEquals(frame, overflow)
        assertEquals("", editor(overflow)?.text)
        val terminal = TestSession(58, 20).apply { print(overflow.trimEnd('\n').replace("\n", "\r\n")) }
        assertEquals(3, ScreenReader.read(terminal.emulator, "antigravity").agyBackgroundTasks)
        assertNull(ScreenReader.read(terminal.emulator, "codex").agyBackgroundTasks)
        // A typed draft removes the footer hint but leaves the task panel.
        val draft = frame.replace("\n>\n", "\n> hi\n").replace("? for shortcuts", " ".repeat(15))
            .replace("\u001b[2;3H", "\u001b[2;5H")
        assertEquals("hi", editor(draft)?.text)
        for (unknown in listOf("  More tasks", "  ↓ 0 more", "  ↓ 1 more\n  ↓ 2 more")) {
            assertNull(editor(overflow.replace("  ↓ 1 more", unknown)))
        }
        assertNull(editor(frame.replace("sleep 44 running", "sleep 44 pending")))
    }

    @Test fun codexUltraPromptMarkerIsReadAsTheEditor() {
        for ((name, text) in listOf("ultra-empty" to "", "ultra-draft" to "hello from phone",
            "ultra-permissions" to "/permissions")) {
            val terminal = capturedTerminal("codex", name, 58)
            val screen = ScreenReader.read(terminal.emulator, "codex")
            val editor = checkNotNull(AgentScreenReader.editor(terminal.emulator, "codex")) { name }
            assertEquals(name, text, editor.text)
            assertEquals(name, text, screen.agentInput)
            assertEquals(name, text, AgentScreenReader.submissionInput(terminal.emulator, "codex",
                ScreenReader.visibleLines(terminal.emulator), editor))
        }
        // The marker belongs to Codex's editor only.
        for (agent in listOf("omp", "antigravity")) {
            assertNull(AgentScreenReader.editor(capturedTerminal("codex", "ultra-empty", 58).emulator, agent))
        }
    }

    private fun capturedTerminal(agent: String, name: String, columns: Int = 60): TestSession {
        val folder = if (agent == "antigravity") "agy" else agent
        return TestSession(columns, 45).apply {
            print(checkNotNull(AgentScreenReaderTest::class.java.getResource("/agent-screens/$folder/$name.capture"))
                .readText().trimEnd('\n').replace("\n", "\r\n"))
        }
    }

    private fun capture(agent: String, name: String, columns: Int = 60) =
        ScreenReader.read(capturedTerminal(agent, name, columns).emulator, agent)

    @Test fun ompIgnoresTheStyledNextPromptButPreservesAnIdenticalRealDraft() {
        val terminal = capturedTerminal("omp", "ghost_next_prompt", 56)
        val message = "Check for hidden files using ls -a."
        assertEquals("", ScreenReader.read(terminal.emulator, "omp").agentInput)
        terminal.print("\u001b[2;3H\u001b[38;2;229;229;231m$message\u001b[2;3H")
        assertEquals(message, ScreenReader.read(terminal.emulator, "omp").agentInput)
    }

    @Test fun ompVerifiesAll87PastedCharactersBeforeSending() = runBlocking {
        val agent = "omp"
        val message = "Reply only with ok. This sentence makes the input exactly eighty-seven characters long."
        assertEquals(87, message.length)
        val full = checkNotNull(capture(agent, "ghost_paste_87", 56).agentInput)
        val truncated = full.lineSequence().first()
        val steps = chatPasteSteps(emptyList(), message, agent)
        var sent = 0
        var pasted = false
        suspend fun send(echo: String) {
            pasted = false
            sendChatSequence(steps, { if (pasted) echo else "" }, {}, { pasted = true }, { sent++ },
                confirmationMs = 100)
        }
        send(full)
        assertEquals(1, sent)
        for (echo in listOf(truncated, "$full Check for hidden files using ls -a.")) {
            assertTrue(runCatching { send(echo) }.exceptionOrNull() is java.io.IOException)
            assertEquals(1, sent)
        }
    }

    @Test fun agyReadsModeWhileBackgroundTaskCountIsVisible() {
        val screen = capture("antigravity", "background_model", columns = 80)
        assertTrue(screen.interruptible)
        assertTrue(screen.agentFooter.orEmpty().contains("auto · Gemini Carbon · medium · 1 task(s) · /tasks"))
    }

    @Test fun agyModelMenuAndDraftRequireTheExpectedVisibleInput() {
        val agent = "antigravity"
        val menu = capturedTerminal(agent, "menu-carbon", 80).emulator
        val parsed = checkNotNull(AgentScreenReader.agyModelMenu(ScreenReader.visibleLines(menu)))
        assertEquals("Gemini Carbon", parsed.models[parsed.selected])
        assertEquals("medium", parsed.efforts[parsed.effort])
        assertFalse(AgentScreenReader.agyOwnDraft(menu, "/model"))
        val popup = capturedTerminal(agent, "bare-model", 80).emulator
        assertTrue(AgentScreenReader.agyOwnDraft(popup, "/model"))
        assertFalse(AgentScreenReader.agyOwnDraft(popup, "/model Gemini Carbon"))
        val otherDraft = capturedTerminal(agent, "carbon-popup", 80).emulator
        assertFalse(AgentScreenReader.agyOwnDraft(otherDraft, "/model"))
        assertEquals("", capture(agent, "cleared", 80).agentInput)
    }

    @Test fun slashPopupsOnlyConfirmTheExactHighlightedCommand() {
        assertEquals("/clear", capture("antigravity", "slash_clear").agentInput)
        assertNull(capture("antigravity", "slash_mismatch").agentInput)
        assertEquals("", capture("antigravity", "after_clear").agentInput)
        assertEquals("/new", capture("codex", "slash_new").agentInput)
        assertNull(capture("codex", "slash_mismatch").agentInput)
        assertEquals("/plan", capture("omp", "slash_plan", columns = 80).agentInput)
    }

    @Test fun codexReadsModelAndEffortOnTheFirstOfTwoFooterLines() {
        val footer = checkNotNull(capture("codex", "model_footer").agentFooter)
        assertEquals("gpt-6.2-sol" to "medium", codexFooterModel(footer))
    }

    @Test fun agyDenialUsesTheFourthOptionInBothVerifiedLayouts() {
        val four = checkNotNull(capture("antigravity", "approval_four").prompt)
        assertEquals(listOf(RemoteKey.DOWN, RemoteKey.DOWN, RemoteKey.DOWN, RemoteKey.ENTER), four.menuKeys(3))
        val rows = listOf(
            "Command", "────", "", "Requesting permission for:", "echo xer-deny", "", "Run this command?",
            "> 1. Yes, run command",
            "  2. Yes, and always allow in this conversation for commands that start with 'echo'",
            "  3. Yes, and always allow for commands that start with 'echo' (Persist to settings.json)",
            "  4. No, cancel",
            "  5. No, and always deny commands that start with 'echo' in this conversation",
            "  6. No, and always deny commands that start with 'echo' (Persist to settings.json)",
            "  ↑/↓ Navigate · tab Amend · ctrl+g edit/expand command", "esc to cancel",
        )
        val six = checkNotNull(AgentScreenReader.prompt(rows, null))
        val card = checkNotNull(chatApproval(six, null))
        assertEquals(four.menuKeys(3), six.menuKeys(3))
        assertEquals(
            listOf("Deny", "Always deny commands that start with 'echo' in this conversation",
                "Always deny commands that start with 'echo' (Persist to settings.json)"),
            card.actions.drop(3).map { it.label },
        )
        assertEquals(listOf(4, 5, 6), card.actions.drop(3).map { it.option.number })
        val unknown = checkNotNull(AgentScreenReader.prompt(rows.dropLast(3) + listOf("  6. No, some other scope") + rows.takeLast(2), null))
        assertEquals(ScreenPrompt.AgentMenu.UNVERIFIED, unknown.agentMenu)
        assertNull(unknown.menuKeys(3))
    }

    @Test fun agyDenyReleasesEachArrowBeforeMovingToTheNextRow() = runBlocking {
        val prompt = checkNotNull(capture("antigravity", "approval_four").prompt)
        val delivered = keys(prompt, choice = 3) { sent ->
            val selected = sent.count { it == "arrow_down" }
            prompt.copy(options = prompt.options.mapIndexed { index, option -> option.copy(selected = index == selected) })
        }
        assertEquals(listOf("arrow_down", "arrow_down", "arrow_down", "enter"), delivered)
    }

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

    @Test fun agyTruncatedPlaceholderIsAnEmptyComposerOnlyInSuggestionStyle() {
        val text = "Auto mode: edits & safe commands auto-approved (shif..."
        val terminal = TestSession(58, 12).apply {
            print("──────────────────────────────────────────────────────────\r\n" +
                "> \u001b[38;2;126;134;173m$text\u001b[0m\r\n" +
                "──────────────────────────────────────────────────────────\r\n" +
                "? for shortcuts                auto · Gemini Neon · medium\u001b[2;3H")
        }
        assertEquals("", AgentScreenReader.editor(terminal.emulator, "antigravity")?.text)
        terminal.print("\u001b[2;3H$text\u001b[2;3H")
        assertEquals(text, AgentScreenReader.editor(terminal.emulator, "antigravity")?.text)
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
        assertEquals("Always allow for this session", chatApproval(omp, null)!!.actions[1].label)
        assertEquals(
            listOf(
                "Allow once",
                "Always allow in this conversation for commands that start with 'echo'",
                "Always allow for commands that start with 'echo' (Persist to settings.json)",
                "Deny",
            ),
            chatApproval(agy, null)!!.actions.map { it.label },
        )
        assertEquals(agy.options, chatApproval(agy, null)!!.actions.map { it.option })
        for (agent in listOf("omp", "antigravity")) {
            val approval = chatApproval(read(agent, "09_edit_approval").prompt!!, null)!!
            assertTrue(approval.subject.contains(".txt"))
        }
        assertNull(read("codex", "09_edit_approval_timeout").prompt)
    }

    @Test fun codexApprovalCanOmitReasonButStillRequiresTheObservedLayout() {
        // Codex 0.179.0 scratch capture; the persistent-rule option wraps on an 80-column pane.
        val rows = listOf(
            "  Would you like to run the following command?",
            "",
            "  Environment: local",
            "",
            "  $ echo xer-approval-probe",
            "",
            "",
            "› 1. Yes, proceed (y)",
            "  2. Yes, and don't ask again for commands that start with `echo xer-approval-",
            "     probe` (p)",
            "  3. No, and tell Codex what to do differently (esc)",
            "",
            "  Press enter to confirm or esc to cancel",
        )
        val prompt = AgentScreenReader.prompt(rows, null)!!
        val approval = chatApproval(prompt, null)!!
        assertEquals("echo xer-approval-probe", approval.subject)
        assertEquals(listOf("Bash command", "echo xer-approval-probe", "Environment: local"), prompt.context)
        assertEquals("Allow once", approval.actions.first().label)
        // The wrap after the hyphen must not put a space into the prefix being allowed.
        assertEquals("For commands that start with `echo xer-approval-probe` (Always allow)", approval.actions[1].label)
        assertEquals(2, approval.actions[1].option.number)
        assertEquals(ScreenPrompt.AgentMenu.UNVERIFIED, AgentScreenReader.prompt(rows.filterNot { "Environment:" in it }, null)?.agentMenu)
    }

    @Test fun genericTerminalPromptRemainsVisibleForEveryAgentWithoutChatChoices() {
        val terminal = TestSession(80, 24).apply {
            print("Do you want to proceed?\r\n❯ 1. Yes\r\n  2. No\r\n\r\nEsc to cancel")
        }
        val generic = ScreenReader.read(terminal.emulator)
        assertEquals(listOf("Yes", "No"), generic.prompt?.options?.map { it.label })
        for (agent in agents) {
            val prompt = checkNotNull(ScreenReader.read(terminal.emulator, agent).prompt)
            assertEquals(generic.prompt, prompt)
            assertTrue(com.jeffarese.rexmobile.ui.unreadableChatApproval(prompt, allowDeny = false).actions.isEmpty())
        }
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

    @Test fun ompPlanFooterAcceptsTheLiveEmojiPresentation() {
        val terminal = TestSession(58, 12).apply {
            print("──────────────────────────────────────────────────────────\r\n❯\r\n" +
                "──────────────────────────────────────────────────────────\r\n π · ⬢ GPT-6.2 Sol · ◒ high · 🗺️ Plan · 🗑️ …VHQw\u001b[2;3H")
        }
        assertEquals("plan", AgentScreenReader.editor(terminal.emulator, "omp")?.mode)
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

    /** A 300-character, two-line, part-Korean message goes out whole, and Enter waits for all of it. */
    @Test fun longMultilineKoreanMessageIsNeverSubmittedPartly() = runBlocking {
        val message = ("Run one bash tool that sleeps for 12 seconds then echoes xer-chat-proof.\n" +
            "한글 메시지도 끝까지 가야 해. ").padEnd(299, '가') + "끝"
        assertEquals(300, message.length)
        for (agent in agents) {
            for (echoed in listOf(message, message.take(47))) {
                val terminal = TestSession(60, 45)
                fun show(input: String) {
                    val (prefix, footer) = when (agent) {
                        "codex" -> "›" to "  Context 2% used"
                        "omp" -> "❯" to " π · ⬢ GPT-6.2 Sol · ◒ high"
                        else -> ">" to "? for shortcuts        auto · Gemini Neon · medium"
                    }
                    val rows = input.split('\n').flatMap { it.chunked(25).ifEmpty { listOf("") } }
                    val rule = "─".repeat(58)
                    val body = rows.mapIndexed { i, row -> if (i == 0) "$prefix $row" else "  $row" }
                    terminal.print("\u001b[2J\u001b[H" + (listOf(rule) + body + rule + footer).joinToString("\r\n"))
                    // The cursor stays on the last input row; only its being there matters.
                    terminal.print("\u001b[${rows.size + 1};3H")
                }
                show("")
                val pasted = mutableListOf<String>()
                var entered = 0
                val result = runCatching {
                    sendChatSequence(chatPasteSteps(emptyList(), message, agent),
                        read = { AgentScreenReader.editor(terminal.emulator, agent)?.text },
                        onProgress = {}, paste = { pasted += it; show(echoed) }, enter = { entered++ },
                        confirmationMs = 200)
                }
                assertEquals(agent, listOf(message), pasted)
                assertEquals("$agent ${echoed.length}: $result", if (echoed == message) 1 else 0, entered)
            }
        }
    }

    private suspend fun keys(shown: ScreenPrompt, choice: Int = 1, screen: (List<String>) -> ScreenPrompt?): List<String> =
        kotlinx.coroutines.coroutineScope {
            val sent = mutableListOf<String>()
            val held = mutableSetOf<String>()
            val wire = object : InputQueue.AnswerLink {
                override suspend fun event(type: String, payload: JsonObject) {
                    val key = payload.getValue("key").toString().trim('"')
                    if (payload.getValue("action").toString() == "\"press\"") {
                        if (held.add(key)) sent += key
                    } else held.remove(key)
                }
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
                    now.takeIf { it.sameAnswerMenu(shown) }?.menuKeys(choice)?.map { InputQueue.AnswerStep.Key(it) }
                })!!.await()
                sent
            } finally { pump.cancelAndJoin() }
        }
}
