package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.terminal.ScreenPrompt.Kind
import com.jeffarese.rexmobile.terminal.view.TestSession
import com.jeffarese.rexmobile.ui.claudeThinkingLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Screens captured from Claude Code 2.1.311 and zsh through a live Rex server (see
 * src/test/resources/screens), plus made-up screens for what shouldn't count as a prompt.
 */
class ScreenReaderTest {
    private val proceed = "Do you want to proceed?"
    private val alwaysAllow = "Yes, and always allow access to /private/tmp/claude-502/-Users-dev-person-workspace-rex-mobile/" +
        "34274be2-8e3d-4e8e-b42e-fe0949a9fa8d/scratchpad/prompts-live/probe1 from this project"
    private val switchToAuto = "Yes, and switch to auto mode · auto mode handles these prompts for you"

    @Test
    fun bashPermissionPromptAtEveryWidth() {
        for (name in listOf("claude-permission-bash", "claude-permission-bash-narrow", "claude-permission-bash-phone")) {
            val info = fixture(name)
            val p = info.prompt!!
            assertEquals(name, Kind.MENU, p.kind)
            assertEquals(name, proceed, p.question)
            assertEquals(name, listOf("Yes", alwaysAllow, switchToAuto, "No"), p.options.map { it.label })
            assertEquals(name, listOf(1, 2, 3, 4), p.options.map { it.number })
            assertEquals(name, listOf(true, false, false, false), p.options.map { it.selected })
            assertTrue(name, p.options.all { it.detail == null && it.checked == null })
            assertFalse(p.multiSelect)
            // The command, without the tip or Claude's description of it.
            val command = if (name.endsWith("phone")) "date > out2.txt" else "date > out.txt"
            assertEquals(name, listOf("Bash command", command), p.context)
            // The footer gives way to the prompt's own hints.
            assertNull(name, info.claudeMode)
            assertFalse(name, info.interruptible)
        }
    }

    @Test
    fun highlightFollowsTheArrowKeys() {
        val p = fixture("claude-permission-bash-option2").prompt!!
        assertEquals(listOf(false, true, false, false), p.options.map { it.selected })
        assertEquals(alwaysAllow, p.options[1].label)
    }

    @Test
    fun fileWritePrompt() {
        val p = fixture("claude-permission-write").prompt!!
        assertEquals("Do you want to create hello.txt?", p.question)
        assertEquals(
            listOf(
                "Yes",
                "Yes, and switch to accept edits (auto-approve file edits and common file commands) for this session (shift+tab)",
                "No",
            ),
            p.options.map { it.label },
        )
        assertEquals(listOf("Create file", "hello.txt", "1 hi"), p.context)
        assertEquals(listOf(false, false, true), fixture("claude-permission-write-no").prompt!!.options.map { it.selected })
    }

    @Test
    fun longDiffIsCutShort() {
        val rule = "─".repeat(46)
        val dashes = "╌".repeat(46)
        val screen = listOf(
            rule,
            " Edit file",
            " src/app/Main.kt",
            dashes,
            "  10 -  val a = 1",
            "  10 +  val a = 2",
            "  11    val b = 3",
            "  12    val c = 4",
            "  13    val d = 5",
            dashes,
            " Do you want to make this edit to Main.kt?",
            " ❯ 1. Yes",
            "   2. No",
            "",
            " Esc to cancel",
        )
        val p = read(screen, 11).prompt!!
        assertEquals("Do you want to make this edit to Main.kt?", p.question)
        assertEquals(listOf("Edit file", "src/app/Main.kt", "10 -  val a = 1", "10 +  val a = 2", "11    val b = 3", "…"), p.context)
    }

    @Test
    fun askUserQuestionWithDescriptions() {
        val p = fixture("claude-ask-colour").prompt!!
        assertEquals("Which of these three colours do you prefer?", p.question)
        assertEquals(listOf("Red", "Green", "Blue", "Type something.", "Chat about this"), p.options.map { it.label })
        assertEquals(listOf(1, 2, 3, 4, 5), p.options.map { it.number })
        assertEquals(
            listOf(
                "A bold, warm colour that signals energy and urgency.",
                "A calm, natural colour associated with growth and balance.",
                "A cool, steady colour linked to trust and clarity.",
                null,
                null,
            ),
            p.options.map { it.detail },
        )
        assertTrue(p.options[0].selected)
        assertFalse(p.multiSelect)
        assertEquals(emptyList<String>(), p.context)
    }

    @Test
    fun multiSelectQuestion() {
        val p = fixture("claude-ask-multi").prompt!!
        assertEquals("Which fruits do you like?", p.question)
        assertTrue(p.multiSelect)
        assertEquals(listOf("Apple", "Banana", "Cherry", "Type something", "Submit", "Chat about this"), p.options.map { it.label })
        assertEquals(listOf(1, 2, 3, 4, null, 5), p.options.map { it.number })
        assertEquals(listOf(false, false, false, false, null, null), p.options.map { it.checked })
        assertEquals("Crisp and sweet, sold year-round in most places.", p.options[0].detail)

        assertEquals(listOf(true, false, false, false, null, null), fixture("claude-ask-multi-after1").prompt!!.options.map { it.checked })
        val toggled = fixture("claude-ask-multi-toggled").prompt!!
        assertEquals(listOf(true, false, true, false, null, null), toggled.options.map { it.checked })
        assertEquals(3, toggled.options.single { it.selected }.number)

        // The highlight can rest on the unnumbered Submit.
        val submit = fixture("claude-ask-multi-submit").prompt!!.options.single { it.selected }
        assertEquals("Submit", submit.label)
        assertNull(submit.number)

        val review = fixture("claude-ask-multi-review").prompt!!
        assertEquals("Ready to submit your answers?", review.question)
        assertEquals(listOf("Submit answers", "Cancel"), review.options.map { it.label })
        assertEquals(emptyList<String>(), p.context)
        assertEquals(emptyList<String>(), review.context)
    }

    /** Claude Code 2.1.312 asking two questions at once, captured live at 80 columns and then 168. */
    @Test
    fun claudesQuestionsWithTheirTabs() {
        val open = QuestionTab.State.OPEN
        val answered = QuestionTab.State.ANSWERED
        val submit = QuestionTab.State.SUBMIT
        val colour = fixture("claude-ask-two-colour").prompt!!
        assertTrue(colour.claudeQuestion)
        assertEquals("Which colour do you prefer?", colour.question)
        assertEquals(listOf("Colour" to open, "Fruits" to open, "Submit" to submit), colour.tabs.map { it.label to it.state })
        // Without colours, which tab is on screen isn't known.
        assertNull(colour.currentTab)
        val answer = PromptOption.Role.ANSWER
        val own = PromptOption.Role.OWN
        val chat = PromptOption.Role.CHAT
        assertEquals(listOf(answer, answer, answer, own, chat), colour.options.map { it.role })
        assertNull(colour.options[3].typed)
        assertEquals(emptyList<ReviewedAnswer>(), colour.review)

        // What is typed into "Type something." takes its place.
        val typed = fixture("claude-ask-two-typed").prompt!!
        assertEquals(listOf(answer, answer, answer, own, chat), typed.options.map { it.role })
        assertEquals("deep purple", typed.options[3].typed)
        assertTrue(typed.options[3].selected)

        val fruits = fixture("claude-ask-two-fruits-typed").prompt!!
        assertTrue(fruits.multiSelect)
        assertEquals(listOf("Colour" to answered, "Fruits" to answered, "Submit" to submit), fruits.tabs.map { it.label to it.state })
        assertEquals(listOf(answer, answer, answer, own, PromptOption.Role.SUBMIT, chat), fruits.options.map { it.role })
        assertEquals("figs", fruits.options[3].typed)
        assertEquals(listOf(true, false, true, true, null, null), fruits.options.map { it.checked })

        val review = fixture("claude-ask-two-review").prompt!!
        assertEquals("Ready to submit your answers?", review.question)
        assertEquals(
            listOf(
                ReviewedAnswer("Which colour do you prefer?", "deep purple"),
                ReviewedAnswer("Which of these fruits do you like?", "Apple, Cherry, figs"),
            ),
            review.review,
        )
        assertEquals(listOf(answer, answer), review.options.map { it.role })

        // One question has a tab of its own and no Submit tab; a permission prompt has none.
        assertEquals(listOf("Colour"), fixture("claude-ask-colour").prompt!!.tabs.map { it.label })
        assertEquals(listOf("Fruits", "Submit"), fixture("claude-ask-multi").prompt!!.tabs.map { it.label })
        assertFalse(fixture("claude-permission-bash").prompt!!.claudeQuestion)
    }

    private val koreanFirst = "Chat 입력창의 + 버튼은 0.4.21부터 '붙여넣기' 버튼으로 만들어져 있었어(버그라기보다 의도된 동작인데 " +
        "Claude 앱과 달라서 헷갈리는 상태). xer엔 사진·파일 첨부 기능이 아직 없어. + 를 어떻게 할까?"
    private val koreanSecond = "고친 뒤 바로 0.4.24로 GitHub 릴리스까지 할까?"
    private val koreanLabels = listOf("메뉴로 바꾸기 (추천)", "+ 버튼 제거", "사진·파일 첨부 구현")

    @Test
    fun koreanQuestionSurvivesClassicOverflowBeforeKeyHints() {
        val short = fixture("claude-ask-korean-short-first").prompt!!
        val tall = fixture("claude-ask-korean-first").prompt!!
        assertTrue(short.claudeQuestion)
        assertEquals(koreanFirst, tall.question)
        assertTrue(koreanFirst.endsWith(short.question!!))
        assertTrue(short.tabs.isEmpty()) // The Ask menu is scroll-clipped above the first option.
        assertEquals(listOf("+ 버튼", "릴리스", "Submit"), tall.tabs.map { it.label })
        assertEquals(tall.options, short.options)
        assertEquals(koreanLabels + listOf("Type something.", "Chat about this"), short.options.map { it.label })
        assertEquals(
            "+ 누르면 Claude 앱처럼 작은 메뉴가 뜨고, 지금은 'Paste from clipboard' 한 항목만. " +
                "실수로 붙여넣는 일은 없어지고 나중에 첨부 항목을 추가하기 쉬워",
            short.options.first().detail,
        )
        assertEquals(listOf(RemoteKey.digit(1)), short.menuKeys(0))
        assertTrue(short.context.isEmpty())
    }

    @Test
    fun koreanSecondTabSurvivesClassicOverflowAfterKeyHints() {
        val p = fixture("claude-ask-korean-short-second").prompt!!
        assertTrue(p.claudeQuestion)
        assertEquals(koreanSecond, p.question)
        assertEquals(listOf("+ 버튼", "릴리스", "Submit"), p.tabs.map { it.label })
        assertEquals(listOf("수정·검증 후 릴리스", "병합까지만", "Type something.", "Chat about this"), p.options.map { it.label })
        assertEquals("워커 수정 → 독립 검증 → 내 검수 → GitHub 릴리스 (Play 제외)", p.options.first().detail)
        assertEquals(listOf(RemoteKey.digit(2)), p.menuKeys(1))
    }

    @Test
    fun koreanSubmitTabShowsBothReviewedAnswersWithoutReadinessLine() {
        for (name in listOf("claude-ask-korean-review", "claude-ask-korean-short-review")) {
            val p = fixture(name).prompt!!
            assertTrue(p.claudeQuestion)
            assertEquals("Review your answers", p.question)
            assertEquals(listOf(ReviewedAnswer(koreanFirst, koreanLabels[0]), ReviewedAnswer(koreanSecond, "병합까지만")), p.review)
            assertEquals(listOf("Submit answers", "Cancel"), p.options.map { it.label })
            assertEquals(listOf(RemoteKey.digit(1)), p.menuKeys(0))
        }
    }

    @Test
    fun overflowExceptionDoesNotAdmitOtherMenuTails() {
        val lines = javaClass.getResource("/screens/claude-ask-korean-short-first.txt")!!.readText().lines().drop(1)
        assertNull(read(lines.map { it.replace("↑ 3 more lines", "Unexpected output") }, -1).prompt)
        assertNull(read(lines.map { it.replace("Chat about this", "No, and cancel") }, -1).prompt)
        assertNull(read(lines.map { if (it.startsWith("─")) "" else it }, -1).prompt)
    }

    /** What Claude Code 2.1.318 tells Rex while it asks the claude-ask-cut/long-46x* question. */
    private val askedRelease = "answer: Which fix should we ship first in this release? Pick the one that carries the most " +
        "risk or user impact. The others can follow in later releases. (Login crash fix · Data sync fix · Payment retry fix · " +
        "Search indexing fix)"
    private val releaseQuestion = "Which fix should we ship first in this release? Pick the one that carries the most risk or " +
        "user impact. The others can follow in later releases."
    private val releaseFixes = listOf("Login crash fix", "Data sync fix", "Payment retry fix", "Search indexing fix")

    @Test
    fun claudesQuestionWhole() {
        // Claude Code 2.1.318 draws a long question with a "│ " gutter, four rows of it at 46 columns.
        val p = vt("claude-ask-long-46x36", 46, 36).prompt!!
        assertEquals(releaseQuestion, p.question)
        assertEquals(listOf("Scope", "Checks", "Submit"), p.tabs.map { it.label })
        assertEquals(releaseFixes + listOf("Type something.", "Chat about this"), p.options.map { it.label })
        // And at a phone's 77 columns, a six-row question of a single one.
        val q = vt("claude-ask-long-77x49", 77, 49).prompt!!
        assertEquals(
            "The nightly sync job has been frozen since Saturday at 23:31. The process is alive but stuck in a network call with " +
                "no timeout, so it isn't writing anything or logging. That breaks the hand-off for tomorrow's four scheduled exports " +
                "and for the weekly report. Once restarted, it will catch up on what came in since Saturday: two uploads this " +
                "morning and a comment on Sunday. How should I handle it?",
            q.question,
        )
        assertEquals("…Once restarted, it will catch up on what came in since Saturday: two uploads this morning and a comment on Sunday. How should I handle it?", q.questionEnd(140))
        assertEquals(q.question, q.questionEnd(1000))
    }

    @Test
    fun claudesQuestionWithItsTabsOffTheScreen() {
        // 30 rows: the tabs and the question are above the screen, the options all on it.
        val p = vt("claude-ask-cut-46x30", 46, 30).prompt!!
        assertTrue(p.claudeQuestion)
        assertEquals(emptyList<QuestionTab>(), p.tabs)
        assertNull(p.question)
        assertEquals(releaseFixes + listOf("Type something.", "Chat about this"), p.options.map { it.label })
        val answer = PromptOption.Role.ANSWER
        assertEquals(List(4) { answer } + listOf(PromptOption.Role.OWN, PromptOption.Role.CHAT), p.options.map { it.role })
        assertEquals(listOf(RemoteKey.digit(2)), p.menuKeys(1))
        // What Claude told Rex fills in the question.
        val asked = p.withAsked(AskedQuestion.parse(askedRelease))
        assertEquals(releaseQuestion, asked.question)
        assertEquals(p.options, asked.options)
    }

    @Test
    fun claudesQuestionTallerThanTheScreen() {
        // 24 rows: option 1, with Claude's highlight, is above the top of the screen too.
        val p = vt("claude-ask-cut-46x24", 46, 24).prompt!!
        assertTrue(p.claudeQuestion)
        assertNull(p.question)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), p.options.map { it.number })
        assertEquals(listOf(true, false, false, false, false, false), p.options.map { it.hidden })
        assertEquals(listOf("") + releaseFixes.drop(1) + listOf("Type something.", "Chat about this"), p.options.map { it.label })
        assertTrue(p.options.none { it.selected })
        // Numbers still pick options, the one above the screen too; arrows have no highlight to count from.
        assertEquals(listOf(RemoteKey.digit(1)), p.menuKeys(0))
        assertEquals(listOf(RemoteKey.digit(3)), p.menuKeys(2))
        assertNull(p.moveKeys(2))
        // What Claude told Rex fills in the question and the option above the screen.
        val asked = p.withAsked(AskedQuestion.parse(askedRelease))
        assertEquals(releaseQuestion, asked.question)
        assertEquals(releaseFixes + listOf("Type something.", "Chat about this"), asked.options.map { it.label })
        assertTrue(asked.options[0].hidden)
    }

    @Test
    fun anotherQuestionsLabelsAreNotFilledIn() {
        // Rex only hears of a set's first question: on screen is another one, so nothing is filled in.
        val p = vt("claude-ask-cut-46x24", 46, 24).prompt!!
        val other = "answer: Which checks should run before this release goes out? (Unit tests · Typecheck · End-to-end tests · Manual preview check)"
        assertEquals(p, p.withAsked(AskedQuestion.parse(other)))
        // Nor for as many answers with other labels, nor for a question on screen that isn't the end of Rex's.
        assertEquals(p, p.withAsked(AskedQuestion("Which fix first?", listOf("A", "B", "C", "D"))))
        val whole = vt("claude-ask-cut-46x30", 46, 30).prompt!!.copy(question = "Something else?")
        assertEquals(whole, whole.withAsked(AskedQuestion.parse(askedRelease)))
        // And not for a question whose tabs are on screen: its top is too.
        val top = vt("claude-ask-long-46x36", 46, 36).prompt!!
        assertEquals(top, top.withAsked(AskedQuestion.parse(askedRelease)))
    }

    @Test
    fun whatClaudeToldRexItAsks() {
        val a = AskedQuestion.parse("answer: Our judge test (run 2) came back unresolved. How should we guard against length? " +
            "(Keep judge + require similar-length win (Recommended) · Re-run the test with a stronger design · Ignore length)")!!
        assertEquals("Our judge test (run 2) came back unresolved. How should we guard against length?", a.question)
        assertEquals(listOf("Keep judge + require similar-length win (Recommended)", "Re-run the test with a stronger design", "Ignore length"), a.labels)
        assertNull(AskedQuestion.parse("approve: Bash date > out.txt"))
        assertNull(AskedQuestion.parse("answer: no options"))
        assertNull(AskedQuestion.parse(null))
    }

    @Test
    fun onlyClaudesQuestionRunsOffTheTop() {
        // Numbered lines from the top of the screen and a hint under them, without "Chat about this".
        val lines = listOf("     the end of the first item", "❯ 2. Second", "     more of it", "  3. Third", "", "Esc to cancel")
        assertNull(read(lines, 5).prompt)
        // With it, under its rule.
        val claude = lines.dropLast(2) + listOf("  4. Type something.", "────────────", "  5. Chat about this", "", "Enter to select · Esc to cancel")
        assertEquals(listOf(1, 2, 3, 4, 5), read(claude, 8).prompt!!.options.map { it.number })
    }

    @Test
    fun questionWithPreviewsAtPhoneWidth() {
        // Claude Code 2.1.316: the options on the left, the highlighted one's preview boxed on the
        // right, and "Chat about this" without a number.
        val p = fixture("claude-ask-preview-phone").prompt!!
        assertEquals("Which layout should the settings page use?", p.question)
        assertTrue(p.claudeQuestion)
        assertEquals(listOf("Layout"), p.tabs.map { it.label })
        assertEquals(listOf("Sidebar", "Tabs", "One long page", "Chat about this"), p.options.map { it.label })
        assertEquals(listOf(1, 2, 3, null), p.options.map { it.number })
        assertEquals(listOf(true, false, false, false), p.options.map { it.selected })
        val answer = PromptOption.Role.ANSWER
        assertEquals(listOf(answer, answer, answer, PromptOption.Role.CHAT), p.options.map { it.role })
        assertTrue(p.options.all { it.detail == null && it.checked == null })
        assertFalse(p.multiSelect)
        // The preview as the box shows it, wrapped to its width, with Claude's note of the lines it hides.
        assertEquals(listOf("+-------", "-+------", "-----+", "| Agents", "✂ 12 lines hidden"), p.preview)
        // A number here only moves the highlight, so the arrow keys pick an option, and Enter takes it.
        assertEquals(listOf(RemoteKey.DOWN, RemoteKey.ENTER), p.menuKeys(1))
        assertEquals(listOf(RemoteKey.DOWN, RemoteKey.DOWN, RemoteKey.DOWN, RemoteKey.ENTER), p.menuKeys(3))
        assertEquals(listOf(RemoteKey.ENTER), p.menuKeys(0))
        assertEquals(listOf(RemoteKey.DOWN, RemoteKey.DOWN), p.moveKeys(2))
    }

    @Test
    fun questionWithPreviewsWhileChatAboutThisIsHighlighted() {
        // The option highlighted last keeps its marker, as its preview stays; the highlight is on Chat about this.
        val p = fixture("claude-ask-preview-chat").prompt!!
        assertEquals(listOf("Sidebar", "Tabs", "One long page", "Chat about this"), p.options.map { it.label })
        assertEquals(listOf(false, false, false, true), p.options.map { it.selected })
        assertEquals("Agents", p.preview!!.first())
        // Numbers do nothing from there.
        assertEquals(listOf(RemoteKey.UP, RemoteKey.UP, RemoteKey.UP, RemoteKey.ENTER), p.menuKeys(0))
        assertEquals(listOf(RemoteKey.ENTER), p.menuKeys(3))
    }

    @Test
    fun questionWithPreviewsWhoseLabelsWrap() {
        // At a phone's width Claude may put an option's number on a later line of its label.
        val p = fixture("claude-ask-preview-wrapped").prompt!!
        assertEquals("What shape should the demo video be?", p.question)
        assertEquals(
            listOf("Phone in a frame + captions (Recommended)", "Full-screen vertical + captions", "Landscape like the promo", "Chat about this"),
            p.options.map { it.label },
        )
        assertEquals(listOf(1, 2, 3, null), p.options.map { it.number })
        assertEquals(listOf(true, false, false, false), p.options.map { it.selected })
        // A line of the box too long for the screen carries on next to the label under it.
        assertEquals(listOf("+-------", "--------", "-+", "| Claude", "✂ 38 lines hidden"), p.preview)
        // Questions without previews have none.
        assertNull(fixture("claude-ask-colour").prompt!!.preview)
        assertNull(fixture("claude-permission-bash").prompt!!.preview)
    }

    @Test
    fun aPreviewThatDrawsBoxesOfItsOwn() {
        // As a wide screen shows a question among others: the box inside the preview isn't the preview's own.
        val lines = listOf(
            "←  ☐ Format  ☐ Story  ✔ Submit  →",
            "",
            "│ What shape should the video be?",
            "",
            "❯ 1. Phone in a frame +           ┌────────────────────────┐",
            "    captions (Recommended)        │ ┌──────────────┐       │",
            "  2. Full-screen vertical         │ │  ┌────────┐  │       │",
            "  3. Landscape                    │ │  │ app    │  │       │",
            "                                  │ │  └────────┘  │       │",
            "                                  │ └──────────────┘       │",
            "                                  └────────────────────────┘",
            "",
            "                                  Notes: press n to add notes",
            "",
            "─".repeat(90),
            "  Chat about this",
            "",
            "Enter to select · ↑/↓ to navigate · n to add notes · Tab to switch questions · Esc to cancel",
        )
        val p = ScreenReader.read(lines, lines.size - 1).prompt!!
        assertEquals("What shape should the video be?", p.question)
        assertEquals(listOf("Format", "Story", "Submit"), p.tabs.map { it.label })
        assertEquals(
            listOf("Phone in a frame + captions (Recommended)", "Full-screen vertical", "Landscape", "Chat about this"),
            p.options.map { it.label },
        )
        assertEquals(listOf("┌──────────────┐", "│  ┌────────┐  │", "│  │ app    │  │", "│  └────────┘  │", "└──────────────┘"), p.preview)
    }

    @Test
    fun theTabOnScreenHasABackgroundOfItsOwn() {
        // As Claude Code draws it: black on lavender for the tab on screen.
        val on = "\u001b[38;2;0;0;0m\u001b[48;2;177;185;249m"
        val plain = "\u001b[0m"
        val t = TestSession(columns = 60, rows = 12)
        t.print("${"─".repeat(60)}\r\n")
        t.print("←  ☒ Colour $on ☐ Fruits $plain ✔ Submit  →\r\n\r\n")
        t.print("Which fruits do you like?\r\n\r\n")
        t.print("❯ 1. [ ] Apple\r\n  2. [ ] Banana\r\n  3. [ ] Type something\r\n     Submit\r\n\r\n")
        t.print("Enter to select · Tab/Arrow keys to navigate · Esc to cancel")
        val p = ScreenReader.read(t.emulator).prompt!!
        assertEquals(listOf(false, true, false), p.tabs.map { it.current })
        assertEquals(1, p.currentTab)
    }

    @Test
    fun folderTrustPrompt() {
        val p = fixture("claude-trust-synthetic").prompt!!
        // Not the "Security guide" link just above the options.
        assertEquals("Is this a project you created or one you trust?", p.question)
        assertEquals(listOf("Yes, I trust this folder", "No, exit"), p.options.map { it.label })
        assertTrue(p.options[0].selected)
    }

    @Test
    fun descriptionUnderALabelThatFillsItsLine() {
        // Colours as Claude Code draws them: the highlighted label blue, other labels plain, and
        // descriptions and a label's "· aside" grey. The first label fills the 46 columns, so only
        // the colour tells its description from more of the label.
        val blue = "\u001b[38;2;177;185;249m"
        val grey = "\u001b[38;2;153;153;153m"
        val plain = "\u001b[0m"
        val t = TestSession(columns = 46, rows = 14)
        t.print("Where should this deploy?\r\n\r\n")
        t.print("$blue❯ 1. Staging cluster in the eu-west region now$plain\r\n")
        t.print("$grey     Deploys to staging-eu first so you can$plain\r\n")
        t.print("$grey     check it before production.$plain\r\n")
        t.print("  2. Production, after staging-eu has been\r\n")
        t.print("     checked\r\n")
        // Wrapped inside the grey aside, and just before it.
        t.print("  3. Canary $grey· a few hosts first, then the$plain\r\n")
        t.print("$grey     others$plain\r\n")
        t.print("  4. Roll back to the release before this one\r\n")
        t.print("$grey     · keeps the data$plain\r\n\r\n")
        t.print("${grey}Enter to select · Esc to cancel$plain")
        val p = ScreenReader.read(t.emulator).prompt!!
        assertEquals("Where should this deploy?", p.question)
        assertEquals(
            listOf(
                "Staging cluster in the eu-west region now",
                "Production, after staging-eu has been checked",
                "Canary · a few hosts first, then the others",
                "Roll back to the release before this one · keeps the data",
            ),
            p.options.map { it.label },
        )
        assertEquals(listOf("Deploys to staging-eu first so you can check it before production.", null, null, null), p.options.map { it.detail })
    }

    @Test
    fun shellYesNoOnTheCursorLine() {
        val yn = fixture("shell-yn").prompt!!
        assertEquals(Kind.YES_NO, yn.kind)
        assertEquals("Continue?", yn.question)
        assertEquals(listOf("Yes", "No"), yn.options.map { it.label })
        assertEquals(listOf("y", "n"), yn.options.map { it.answer })
        assertEquals(listOf(false, true), yn.options.map { it.selected }) // [y/N] defaults to no

        // The answered "[y/N] y" above isn't on the cursor line, so only the new question counts.
        val q = fixture("shell-yn-q").prompt!!
        assertEquals("Overwrite file?", q.question)
        assertEquals(listOf(false, false), q.options.map { it.selected })

        val ssh = read(listOf("Are you sure you want to continue connecting (yes/no/[fingerprint])?"), 0).prompt!!
        assertEquals(listOf("yes", "no"), ssh.options.map { it.answer })
        assertEquals("Are you sure you want to continue connecting", ssh.question)
        assertEquals(listOf(true, false), read(listOf("Install? [Y/n] "), 0).prompt!!.options.map { it.selected })
        assertNull(read(listOf("Install? [Y/n] ", ""), 1).prompt)
        assertEquals(emptyList<String>(), yn.context)
    }

    @Test
    fun yesNoQuestionWrappedOntoTheCursorRow() {
        // On a phone-sized block the question's bracket lands on the row above the cursor's.
        val t = TestSession(columns = 46, rows = 8)
        t.print("% ssh newhost\r\nThe authenticity of host 'newhost' can't be established.\r\n")
        t.print("Are you sure you want to continue connecting (yes/no/[fingerprint])? ")
        assertEquals("yes/no/[fingerprint])?", ScreenReader.visibleLines(t.emulator)[t.emulator.cursorRow])
        val p = ScreenReader.read(t.emulator).prompt!!
        assertEquals(Kind.YES_NO, p.kind)
        assertEquals("Are you sure you want to continue connecting", p.question)
        assertEquals(listOf("yes", "no"), p.options.map { it.answer })

        // A row that only happens to fill the width, ended by a newline, isn't joined.
        val u = TestSession(columns = 20, rows = 4)
        u.print("12345678901234567890\r\nOK? [y/N] ")
        assertEquals("OK?", ScreenReader.read(u.emulator).prompt!!.question)
    }

    @Test
    fun noPromptOnOrdinaryScreens() {
        val names = listOf(
            "claude-idle-auto", "claude-idle-manual", "claude-idle-accept-edits", "claude-idle-plan",
            "claude-idle-auto-narrow", "claude-idle-plan-narrow", "claude-idle-suggestion", "claude-idle-typed",
            "claude-effort-high", "claude-effort-low", "claude-working", "claude-working-3", "claude-streaming",
            "claude-after-esc", "claude-after-no", "claude-ask-colour-after3", "claude-slash-autocomplete",
            "claude-reply-bullets",
        )
        for (name in names) assertNull(name, fixture(name).prompt)
    }

    @Test
    fun claudesInputBoxLessItsDimmedSuggestion() {
        val rule = "─".repeat(40)
        fun input(typed: String): String? {
            val t = TestSession(columns = 40, rows = 10)
            t.print("⏺ Done.\r\n\r\n$rule\r\n❯ $typed\r\n$rule\r\n  ⏵⏵ auto mode on (shift+tab to cycle)")
            return ScreenReader.read(t.emulator).claudeInput
        }
        // Claude 2.1.311 draws its suggestion as ESC[2m text right after the prompt.
        assertEquals("", input("\u001b[0m\u001b[2mTry \"fix lint errors\"\u001b[0m"))
        assertEquals("hello there", input("hello there"))
        assertEquals("", input(""))
        assertEquals("1", fixture("claude-idle-typed").claudeInput)
        // A shell prompt with the same glyph isn't Claude's box.
        val shell = TestSession(columns = 40, rows = 6).apply { print(" ~/work\r\n❯ ls") }
        assertNull(ScreenReader.read(shell.emulator).claudeInput)
    }

    @Test
    fun claudesInputBoxAboveItsSlashCommandMenu() {
        val rule = "─".repeat(60)
        // Claude 2.1.335 with "/new" typed: its command menu replaces the footer, taller than one.
        val menu = listOf(
            "  ❯ /clear (new)                Start a new session with empty context; loops",
            "                                carry over, and the old one stays in /resume",
        ) + List(10) { "    /command$it                   Does thing $it" } + "    ↓ 5 more"
        val lines = listOf("⏺ Done.", "", rule, "❯ /new", rule) + menu
        val screen = ScreenReader.read(lines, 3)
        assertEquals("/new", screen.claudeInput)
        assertNull(screen.prompt)
        // The menu scrolled past its first command.
        val scrolled = listOf("⏺ Done.", "", rule, "❯ /c", rule, "    ↑ 2 more", "  ❯ /compact     Compact", "    /config      Config") +
            List(8) { "    /c$it         C $it" }
        assertEquals("/c", ScreenReader.read(scrolled, 3).claudeInput)
        // Indented reply text under a rule isn't a menu.
        val reply = listOf(rule, "❯ hi", rule) + List(10) { "    line $it of a reply" }
        assertNull(ScreenReader.read(reply, 1).claudeInput)
    }

    @Test
    fun codexInputMustBeFocusedAndFaintToCountAsEmpty() {
        val hint = "Ask Codex to do anything"
        fun input(text: String, cursor: String = "\u001b[2;3H\u001b[?25h", marker: String = "\u001b[1m›\u001b[0m"): String? {
            val session = TestSession(columns = 60, rows = 7)
            session.print("• Done.\r\n$marker $text\r\n\r\n  ? for shortcuts$cursor")
            return ScreenReader.codexChatInput(session.emulator)
        }

        assertEquals("", input("\u001b[2m$hint\u001b[0m"))
        assertEquals(hint, input(hint))
        assertEquals("draft on desktop", input("draft on desktop", cursor = "\u001b[2;19H"))
        assertNull(input("\u001b[2m$hint\u001b[0m", cursor = "\u001b[4;3H"))
        assertNull(input("\u001b[2m$hint\u001b[0m", cursor = "\u001b[2;3H\u001b[?25l"))
        assertNull(input("\u001b[2mInput disabled.\u001b[0m", marker = "\u001b[2m›\u001b[0m"))
    }

    @Test
    fun codexFramedInputAcceptsWrappedFooterButNotMenusOrDraftsBelowCursor() {
        val rule = "─".repeat(54)
        val footer = "  main · Context 1% used · 5h 90% left · GPT-6.2-Sol\r\n  medium\r\n  ← for agents · ? for shortcuts"
        val hint = "\u001b[2mAsk Codex to do anything\u001b[0m"
        fun input(text: String, cursorRow: Int = 2, frame: String = rule, allowMultiline: Boolean = false): String? {
            val session = TestSession(columns = 54, rows = 10)
            session.print("$frame\r\n\u001b[1m›\u001b[0m $text\r\n$rule\r\n$footer\u001b[$cursorRow;3H\u001b[?25h")
            return ScreenReader.codexChatInput(session.emulator, allowMultiline)
        }

        assertEquals("", input(hint))
        assertEquals("draft", input("draft"))
        assertEquals("draft\nsecond line", input("draft\r\n  second line", cursorRow = 3, allowMultiline = true))
        assertNull(input("draft\r\n  second line"))
        assertNull(input(hint, frame = "  Pick an agent"))
    }

    @Test
    fun codexMultilineDraftCanStartBelowATrimmedPromptRow() {
        val session = TestSession(columns = 60, rows = 8)
        session.print("• Done.\r\n\u001b[1m›\u001b[0m \r\n  check this\r\n\r\n  ? for shortcuts\u001b[3;13H\u001b[?25h")
        assertNull(ScreenReader.codexChatInput(session.emulator))
        assertEquals("\ncheck this", ScreenReader.codexChatInput(session.emulator, allowMultiline = true))
    }

    @Test
    fun fullscreenOnTheAlternateScreenWithTheMouse() {
        val t = TestSession(columns = 40, rows = 10)
        t.print("$ claude\r\n")
        assertFalse(ScreenReader.read(t.emulator).fullscreen)
        t.print("\u001b[?1049h\u001b[?1002h\u001b[?1006h")
        assertTrue(ScreenReader.read(t.emulator).fullscreen)
        // An editor that leaves the mouse alone scrolls its own way, with keys.
        t.print("\u001b[?1002l")
        assertFalse(ScreenReader.read(t.emulator).fullscreen)
    }

    @Test
    fun permissionModeFromTheFooter() {
        for (suffix in listOf("", "-narrow")) {
            assertEquals("auto mode", fixture("claude-idle-auto$suffix").claudeMode)
            assertEquals("manual mode", fixture("claude-idle-manual$suffix").claudeMode)
            assertEquals("accept edits", fixture("claude-idle-accept-edits$suffix").claudeMode)
            assertEquals("plan mode", fixture("claude-idle-plan$suffix").claudeMode)
        }
        assertEquals("bypass permissions", read(listOf("> ", "  ⏵⏵ bypass permissions on (shift+tab to cycle)"), 0).claudeMode)
        assertNull(read(listOf("I left the lights on"), 0).claudeMode)
    }

    @Test
    fun implicitManualModeRequiresAReadableFooterBelowTheInput() {
        for (suffix in listOf("", "-narrow")) {
            val (lines, cursor) = fixtureScreen("claude-idle-manual$suffix")
            val withoutMode = lines.filterNot { it.contains("manual mode on") }
            val manual = read(withoutMode, cursor)
            assertEquals("manual mode", manual.claudeMode)
            assertNotNull(manual.claudeInput)

            val withoutFooter = withoutMode.filterNot { it.contains("Haiku 5.5@medium") }
            val unknown = read(withoutFooter, cursor)
            assertNotNull(unknown.claudeInput)
            assertNull(unknown.claudeMode)
            assertNull(read(withoutMode.filterNot { it.contains('❯') }, cursor).claudeMode)
        }
    }

    @Test
    fun modelFromClaudeBannerStatusAndConfirmation() {
        assertEquals("Opus 5.5", read(listOf("  Opus 5.5 · Claude Max"), 0).claudeModel)
        assertEquals("Sonnet 4.6", read(listOf("│ Sonnet 4.6 (1M context) │"), 0).claudeModel)
        assertEquals("Haiku 4.5", fixture("claude-ask-two-review").claudeModel)
        assertEquals("Haiku 5.5", fixture("claude-working").claudeModel)
        assertEquals("Fable 5.2", read(listOf("  Alex │ Fable 5.2@auto │ 51k"), 0).claudeModel)
        assertEquals("Sonnet 5.5", read(listOf("  Model: Claude Sonnet 5.5"), 0).claudeModel)
        assertEquals("Sonnet 5.5", read(listOf(
            "Opus 5.5 · Claude Max",
            "❯ /model sonnet",
            "  ⎿ Set model to Sonnet 5.5 (1M context)",
            "────", "❯", "────",
        ), 4).claudeModel)
        assertNull(read(listOf("❯ Tell me about Opus 5.5"), 0).claudeModel)
        // A status line that puts the effort after a space: "<model> <effort>".
        assertEquals("Opus 5.5", read(listOf(
            "────", "❯", "────", "  main · ctx 87k/400k (22%) · 5h 20% (1h) · Opus 5.5 medium · PR #3 open",
        ), 1).claudeModel)
        assertEquals("Sonnet 5.5", read(listOf("────", "❯", "────", "  main · Sonnet 5.5 (1M context)"), 1).claudeModel)
        assertNull(read(listOf("────", "❯", "────", "  main · Opus 5.5 rocks"), 1).claudeModel)
    }

    @Test
    fun effortFromBadgeSpinnerAndStatusLine() {
        assertEquals("high", fixture("claude-effort-high").claudeEffort)
        assertEquals("low", fixture("claude-effort-low").claudeEffort)
        // Without the badge, the status line's "Haiku 5.5@medium" tells.
        assertEquals("medium", fixture("claude-idle-plan-narrow").claudeEffort)
        assertEquals("medium", fixture("claude-working").claudeEffort)
        assertEquals("xhigh", read(listOf("✶ Musing… (3s · thinking with xhigh effort)", "────", "❯", "────"), 2).claudeEffort)
        assertNull(read(listOf("────", "❯", "────", "  ⏸ plan mode on"), 1).claudeEffort)
    }

    @Test
    fun interruptibleWhileTheSpinnerShows() {
        assertTrue(fixture("claude-working").interruptible) // "· Combobulating… (1s · thinking with medium effort)"
        assertTrue(fixture("claude-working-3").interruptible) // "✽ Lollygagging… (1s · ↓ 4 tokens)"
        assertEquals("Combobulating…", fixture("claude-working").claudeSpinnerVerb)
        assertEquals("Lollygagging…", fixture("claude-working-3").claudeSpinnerVerb)
        assertEquals("(1s · thinking with medium effort)", fixture("claude-working").claudeSpinnerStatus)
        assertEquals("(1s · ↓ 4 tokens)", fixture("claude-working-3").claudeSpinnerStatus)
        assertFalse(fixture("claude-idle-manual").interruptible) // "✻ Churned for 2s · done 1:32 AM"
        assertFalse(fixture("claude-after-esc").interruptible)
        // Claude Code hides the spinner while a reply streams in, so this screen can't tell.
        assertFalse(fixture("claude-streaming").interruptible)
        assertNull(fixture("claude-streaming").claudeSpinnerVerb)
        assertNull(fixture("claude-idle-manual").claudeSpinnerVerb)

        val wrapped = listOf("✢ Actioning… (running Stop hook · 2s ·", "↓ 91 tokens)", "────", "❯", "────", "  ⏸ manual mode on")
        assertTrue(read(wrapped, 3).interruptible)
        assertEquals("Actioning…", read(wrapped, 3).claudeSpinnerVerb)
        assertTrue(read(listOf("✳ Transmuting…", "", "> "), 2).interruptible)
        assertTrue(read(listOf("* Thinking… (12s · ↑ 1.2k tokens · esc to interrupt)", "> "), 1).interruptible)
        assertFalse(read(listOf("⏺ Volcanoes… are openings", "> "), 1).interruptible)
    }

    @Test
    fun spinnerThinkingStatusWrapsOntoTheNextRow() {
        val info = read(listOf("✶ Musing… (3s ·", "  thinking with xhigh effort)", "following row", "────", "❯", "────"), 4)
        assertEquals("(3s · thinking with xhigh effort)", info.claudeSpinnerStatus)
        assertEquals("3s · thinking…", claudeThinkingLabel(info.claudeSpinnerStatus))
        assertEquals("xhigh", info.claudeEffort)
    }

    @Test
    fun spinnerThoughtForStatusWrapsOntoTheNextRow() {
        val info = read(listOf("✶ Musing… (3s ·", "  thought for 1s)", "────", "❯", "────"), 3)
        assertEquals("(3s · thought for 1s)", info.claudeSpinnerStatus)
        assertEquals("3s · thought for 1s", claudeThinkingLabel(info.claudeSpinnerStatus))
    }

    @Test
    fun spinnerStatusAndEffortWrapOverTwoRows() {
        val rows = listOf("✶ Musing… (3s ·", "  thinking with", "  xhigh effort)", "────", "❯", "────")
        val info = read(rows, 4)
        assertEquals("(3s · thinking with xhigh effort)", info.claudeSpinnerStatus)
        assertEquals("xhigh", info.claudeEffort)
        assertEquals("low", read(rows + "  ○ low · /effort", 4).claudeEffort)
    }

    @Test
    fun unclosedSpinnerStatusStopsAtTheInputBox() {
        for (border in listOf("────", "──────── Session title ─")) {
            val info = read(listOf("✶ Musing… (3s ·", "  thinking", border, "❯ draft)", "────"), 3)
            assertEquals(border, "draft)", info.claudeInput)
            assertEquals(border, "(3s · thinking", info.claudeSpinnerStatus)
        }
    }

    @Test
    fun unclosedSpinnerStatusStopsAtBlankPromptOrTwoExtraRows() {
        val spinner = "✶ Musing… (3s ·"
        assertEquals("(3s ·", read(listOf(spinner, " ", "thinking)"), 2).claudeSpinnerStatus)
        assertEquals("(3s ·", read(listOf(spinner, "  ❯ draft)"), 1).claudeSpinnerStatus)
        assertEquals("(3s · thinking with", read(listOf(spinner, "thinking", "with", "xhigh effort)"), 3).claudeSpinnerStatus)
        assertEquals("(3s · thinking", read(listOf(spinner, "thinking"), 1).claudeSpinnerStatus)
    }

    @Test
    fun latestSpinnerStillWinsWhenAnEarlierStatusIsUnclosed() {
        val info = read(listOf("✶ Musing… (3s ·", "✽ Lollygagging… (4s ·", "  thinking)"), 2)
        assertEquals("Lollygagging…", info.claudeSpinnerVerb)
        assertEquals("(4s · thinking)", info.claudeSpinnerStatus)
    }

    @Test
    fun finishedToolRowIsNotASpinner() {
        // "✔  Synchronizing…  24s · no output", a tool row cut to one word at phone width, near the input box.
        val idle = fixture("claude-idle-tool-one-word")
        assertFalse(idle.interruptible)
        assertNull(idle.prompt)
        assertEquals("manual mode", idle.claudeMode)
        assertFalse(read(listOf("⊘  Fetching…  2s · cancelled", "", "> "), 2).interruptible)
        assertFalse(read(listOf("- Synchronizing… is a word in this list", "", "> "), 2).interruptible)
    }

    @Test
    fun numberedListInAReplyIsNotAMenu() {
        val screen = listOf(
            "⏺ Here is the plan:",
            "",
            "  1. Add the reader",
            "  2. Wire it into the terminal",
            "  3. Test it on the phone",
            "",
            "✻ Worked for 3s · done 1:40 AM",
            "",
            "──────────────────────────────",
            "❯",
            "──────────────────────────────",
            "  ⏸ manual mode on",
        )
        assertNull(read(screen, 9).prompt)
    }

    @Test
    fun menuWithOutputBelowItIsStale() {
        val live = listOf("? Pick a colour", "❯ 1. Red", "  2. Green", "  3. Blue", "", "  enter to select")
        assertEquals(listOf("Red", "Green", "Blue"), read(live, 1).prompt!!.options.map { it.label })
        assertNull(read(live + listOf("You picked Red", "$ "), 7).prompt)
        // A message the user typed as a list, still on screen above Claude's input box.
        val history = listOf("❯ 1. rename the class", "  2. update the tests", "", "✳ Pondering… (2s)", "", "────", "❯", "────")
        assertNull(read(history, 6).prompt)
        // A reply's list with a draft in Claude's input box below it.
        val draft = listOf("  1. foo", "  2. bar", "", "────", "❯ my next message", "────", "  ⏸ manual mode on")
        assertNull(read(draft, 4).prompt)
        // A list without a highlight, or that doesn't start at 1.
        assertNull(read(listOf("  1. Red", "  2. Green", "", "Esc to cancel"), 0).prompt)
        assertNull(read(listOf("❯ 2. Red", "  3. Green", "", "Esc to cancel"), 0).prompt)
    }

    @Test
    fun boxedPromptWithWrappedOptions() {
        val inner = 42
        fun boxed(s: String) = "│" + s.padEnd(inner) + "│"
        val screen = listOf(
            "╭" + "─".repeat(inner) + "╮",
            boxed(" Bash command"),
            boxed(""),
            boxed("   rm -rf build"),
            boxed(""),
            boxed(" Do you want to proceed?"),
            boxed(" ❯ 1. Yes"),
            boxed("   2. Yes, and don't ask again for rm"),
            boxed("      commands in /Users/me/projects/app"),
            boxed("   3. No, and tell Claude what to do"),
            boxed("      differently (esc)"),
            "╰" + "─".repeat(inner) + "╯",
            "",
        )
        val p = read(screen, 6).prompt!!
        assertEquals(proceed, p.question)
        assertEquals(
            listOf("Yes", "Yes, and don't ask again for rm commands in /Users/me/projects/app", "No, and tell Claude what to do differently (esc)"),
            p.options.map { it.label },
        )
        assertTrue(p.options.all { it.detail == null })
    }

    private fun read(lines: List<String>, cursorRow: Int) = ScreenReader.read(lines, cursorRow)

    /** A screen captured as escape sequences, replayed into a terminal of its size. */
    private fun vt(name: String, columns: Int, rows: Int): ScreenInfo {
        val t = TestSession(columns = columns, rows = rows)
        t.print(javaClass.classLoader!!.getResource("screens/$name.vt")!!.readText())
        return ScreenReader.read(t.emulator)
    }

    /** A captured screen: a "# cursor_row=N ..." line, then the screen's rows. */
    private fun fixture(name: String): ScreenInfo = fixtureScreen(name).let { (lines, cursor) -> read(lines, cursor) }

    private fun fixtureScreen(name: String): Pair<List<String>, Int> {
        val text = javaClass.classLoader!!.getResource("screens/$name.txt")!!.readText()
        val header = text.substringBefore('\n')
        val cursorRow = Regex("""cursor_row=(\d+)""").find(header)!!.groupValues[1].toInt()
        val rows = Regex("""rows=(\d+)""").find(header)!!.groupValues[1].toInt()
        val lines = text.substringAfter('\n').split('\n').take(rows)
        return lines to cursorRow
    }
}
