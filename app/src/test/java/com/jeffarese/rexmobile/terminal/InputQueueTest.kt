package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.rex.ConnectionClosedException
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [InputQueue] against a fake server that answers when told to, and [AnswerEnter]'s decisions. */
class InputQueueTest {
    private class FakeLink : InputQueue.Link {
        val log = mutableListOf<String>()
        /** Event calls not answered yet; answered at once unless [holdEvents]. */
        val unanswered = mutableListOf<CompletableJob>()
        var holdEvents = false
        var reject: ((String) -> Exception?)? = null
        var linkFailure: Exception? = null
        /** What input_mode answers, in turn: canonical or not, or null for a server that can't tell. */
        val modes = ArrayDeque<Boolean?>()
        val cursor = ArrayDeque<CursorLine?>()
        /** Whether the program in front relays input, as ssh does; null when unknown. */
        var relays: Boolean? = false

        override suspend fun event(type: String, payload: JsonObject): Job {
            val what = (payload["key"] ?: payload["text"]) as JsonPrimitive
            log += listOfNotNull(type, what.content, (payload["action"] as? JsonPrimitive)?.content).joinToString(" ")
            reject?.invoke(log.last())?.let { throw it }
            return Job().also { if (holdEvents) unanswered += it else it.complete() }
        }

        override suspend fun answerLink(): InputQueue.AnswerLink {
            linkFailure?.let { throw it }
            return object : InputQueue.AnswerLink {
                override suspend fun event(type: String, payload: JsonObject) { this@FakeLink.event(type, payload).join() }
                override suspend fun write(text: String) = this@FakeLink.write(text)
            }
        }

        override suspend fun write(text: String) {
            log += "write $text"
            reject?.invoke(log.last())?.let { throw it }
        }

        override suspend fun awaitOthers() = Unit

        override suspend fun canonical(): Boolean? {
            log += "input_mode"
            return modes.removeFirstOrNull()
        }

        override suspend fun relaysInput(): Boolean? {
            log += "process"
            return relays
        }

        fun answerAll() {
            unanswered.forEach { it.complete() }
            unanswered.clear()
        }
    }

    private fun withQueue(test: suspend CoroutineScope.(InputQueue, FakeLink) -> Unit) = runBlocking {
        val link = FakeLink()
        val queue = InputQueue(link)
        val job = launch { queue.run() }
        try {
            test(queue, link)
        } finally {
            job.cancelAndJoin()
        }
    }

    private suspend fun settle() = repeat(50) { yield() }

    private fun keys(vararg names: String) = names.flatMap { listOf("key $it press", "key $it release") }

    private fun menuAt(index: Int, own: String = "Type something.") = InputQueue.AnswerFrame(
        ScreenPrompt(ScreenPrompt.Kind.MENU, "Pick one", listOf(
            PromptOption(1, "Yes", selected = index == 0),
            PromptOption(2, "No", selected = index == 1),
            PromptOption(3, own, selected = index == 2, role = PromptOption.Role.OWN),
        ), preview = listOf("Preview $index")),
    )

    @Test
    fun keysGoOutWithoutWaitingForAnswers() = withQueue { queue, link ->
        link.holdEvents = true
        listOf(RemoteKey.DOWN, RemoteKey.DOWN, RemoteKey.ENTER).forEach { queue.offer(InputQueue.Item.Key(it)) }
        settle()
        assertEquals(keys("arrow_down", "arrow_down", "enter"), link.log)
        assertEquals(6, link.unanswered.size)
    }

    @Test
    fun textWaitsUntilTheKeysBeforeItAreAnswered() = withQueue { queue, link ->
        link.holdEvents = true
        queue.offer(InputQueue.Item.Key(RemoteKey.ESCAPE))
        queue.offer(InputQueue.Item.Bytes("hi".toByteArray()))
        settle()
        assertEquals(keys("escape"), link.log)
        link.answerAll()
        settle()
        assertEquals(keys("escape") + "write hi", link.log)
    }

    @Test
    fun keyAfterAPasteWaitsForIt() = withQueue { queue, link ->
        link.holdEvents = true
        queue.offer(InputQueue.Item.Paste("/effort low"))
        queue.offer(InputQueue.Item.Key(RemoteKey.ENTER))
        settle()
        assertEquals(listOf("paste /effort low"), link.log)
        link.answerAll()
        delay(150)
        assertEquals(listOf("paste /effort low") + keys("enter"), link.log)
    }

    @Test
    fun cardAnswerSettlesOnlyAfterEarlierPasteAndItsOwnLastReply() = withQueue { queue, link ->
        link.holdEvents = true
        queue.offer(InputQueue.Item.Paste("earlier"))
        val delivery = queue.offerAnswer({ menuAt(1) }) { listOf(InputQueue.AnswerStep.Key(RemoteKey.ENTER)) }!!
        settle()
        assertFalse(delivery.isCompleted)
        assertEquals(listOf("paste earlier"), link.log)
        link.answerAll()
        delay(100)
        assertEquals(listOf("paste earlier", "key enter press"), link.log)
        assertFalse(delivery.isCompleted)
        link.answerAll()
        settle()
        assertFalse(delivery.isCompleted)
        assertEquals(listOf("paste earlier") + keys("enter"), link.log)
        link.answerAll()
        assertEquals(AnswerDelivery.SENT, delivery.await())
    }

    @Test
    fun aFailedMovementOrWriteDropsEnterAndOnlyTheRestOfThatAnswer() = withQueue { queue, link ->
        for (failure in listOf("key arrow_down press", "write custom")) {
            link.log.clear()
            link.reject = { if (it == failure) IllegalStateException("rejected") else null }
            val screens = ArrayDeque(listOf(menuAt(1), menuAt(2)))
            val delivery = queue.offerAnswer({ screens.removeFirstOrNull() }) {
                listOf(InputQueue.AnswerStep.Key(RemoteKey.DOWN), InputQueue.AnswerStep.Text("custom"),
                    InputQueue.AnswerStep.Key(RemoteKey.ENTER))
            }!!
            queue.offer(InputQueue.Item.Key(RemoteKey.ESCAPE))
            assertEquals(if (failure.startsWith("key")) AnswerDelivery.NOT_SENT else AnswerDelivery.SENT, delivery.await())
            settle()
            assertEquals((if (failure.startsWith("key")) emptyList() else keys("arrow_down")) + failure + keys("escape"), link.log)
        }
    }

    @Test
    fun lostReplyDoesNotSettleAnAnswerForRetry() = withQueue { queue, link ->
        link.reject = { if (it == "key arrow_down release") ConnectionClosedException("lost") else null }
        val delivery = queue.offerAnswer({ menuAt(0) }) {
            listOf(InputQueue.AnswerStep.Key(RemoteKey.DOWN), InputQueue.AnswerStep.Key(RemoteKey.ENTER))
        }!!
        assertEquals(AnswerDelivery.UNKNOWN, delivery.await())
        assertEquals(keys("arrow_down"), link.log)
    }

    @Test
    fun noInputIsSentIfConnectionTheFrameOrThePlanIsUnavailable() = withQueue { queue, link ->
        val deny = listOf(InputQueue.AnswerStep.Key(RemoteKey.ESCAPE))
        link.linkFailure = ConnectionClosedException("not connected")
        assertEquals(AnswerDelivery.NOT_SENT, queue.offerAnswer({ menuAt(0) }) { deny }!!.await())
        link.linkFailure = null
        assertEquals(AnswerDelivery.NOT_SENT, queue.offerAnswer({ null }) { deny }!!.await())
        assertEquals(AnswerDelivery.NOT_SENT, queue.offerAnswer({ menuAt(0) }) { null }!!.await())
        assertEquals(AnswerDelivery.NOT_SENT, queue.offerAnswer({ menuAt(0) }) { emptyList() }!!.await())
        val frames = ArrayDeque(listOf(menuAt(0), menuAt(1)))
        assertEquals(AnswerDelivery.NOT_SENT, queue.offerAnswer({ frames.removeFirst() }) {
            listOf(InputQueue.AnswerStep.YesNo("n"))
        }!!.await())
        assertEquals(listOf("input_mode"), link.log)
    }

    @Test
    fun aTimedOutInputRpcHasUnknownDelivery() = withQueue { queue, link ->
        val timedOut = runCatching { withTimeout(1) { delay(1000) } }.exceptionOrNull()!!
        link.reject = { timedOut as Exception }
        val delivery = queue.offerAnswer({ menuAt(0) }) { listOf(InputQueue.AnswerStep.Key(RemoteKey.ENTER)) }!!
        assertEquals(AnswerDelivery.UNKNOWN, delivery.await())
        assertEquals(listOf("key enter press"), link.log)
    }

    @Test
    fun eachMenuStepRequiresTheSameMenuAndExpectedHighlight() = withQueue { queue, link ->
        val changed = menuAt(2).let { it.copy(prompt = it.prompt!!.copy(question = "Other menu")) }
        val scenarios = listOf(
            listOf(menuAt(0), menuAt(1), changed, menuAt(2)) to keys("arrow_down", "arrow_down"),
            listOf(menuAt(0), menuAt(1), menuAt(0)) to keys("arrow_down", "arrow_down"),
            listOf(menuAt(0), menuAt(1), InputQueue.AnswerFrame(null), menuAt(2)) to keys("arrow_down", "arrow_down"),
            listOf(menuAt(0), menuAt(1), null, menuAt(2)) to keys("arrow_down", "arrow_down", "enter"),
            listOf(menuAt(0), menuAt(0), menuAt(2)) to keys("arrow_down"),
            listOf(menuAt(0), menuAt(1), menuAt(2)) to keys("arrow_down", "arrow_down", "enter"),
        )
        for ((frames, expected) in scenarios) {
            link.log.clear()
            val screens = ArrayDeque(frames)
            assertEquals(AnswerDelivery.SENT, queue.offerAnswer({ screens.removeFirstOrNull() }) { menu ->
                menu.menuKeys(2)?.map { InputQueue.AnswerStep.Key(it) }
            }!!.await())
            assertEquals(expected, link.log)
        }
    }

    @Test
    fun delayedRedrawAfterEachArrowStillLetsTheAnswerReachEnter() = withQueue { queue, link ->
        var highlight = 0
        val beforeRedraw = mutableListOf<Int>()
        link.reject = { call ->
            if (call == "key arrow_down release") launch {
                delay(120)
                highlight++
            }
            null
        }
        val delivery = queue.offerAnswer({
            beforeRedraw += highlight
            menuAt(highlight)
        }) { menu -> menu.menuKeys(2)?.map { InputQueue.AnswerStep.Key(it) } }!!
        assertEquals(AnswerDelivery.SENT, withTimeout(3000L) { delivery.await() })
        assertEquals(keys("arrow_down", "arrow_down", "enter"), link.log)
        assertTrue(beforeRedraw.count { it == 0 } > 1)
        assertTrue(beforeRedraw.count { it == 1 } > 1)
    }

    @Test
    fun ownAnswerChecksTheSameMenuWithItsExpectedTextBeforeEnter() = withQueue { queue, link ->
        val screens = ArrayDeque(listOf(menuAt(1), menuAt(2), menuAt(2), menuAt(2, "cus"), menuAt(2, "custom")))
        assertEquals(AnswerDelivery.SENT, queue.offerAnswer({ screens.removeFirstOrNull() }) {
            listOf(InputQueue.AnswerStep.Key(RemoteKey.DOWN), InputQueue.AnswerStep.Text("custom"),
                InputQueue.AnswerStep.Key(RemoteKey.ENTER))
        }!!.await())
        assertEquals(keys("arrow_down") + "write custom" + keys("enter"), link.log)
    }

    private fun InputQueue.offerYesNo(link: FakeLink, text: String) = offerAnswer(read = {
        val before = "write $text" !in link.log
        val line = if (before) link.cursor.firstOrNull() ?: CursorLine(5, 16, "Continue? [y/N]") else {
            link.cursor.removeFirstOrNull()
            link.cursor.removeFirstOrNull()
        }
        val prompt = line?.let { ScreenReader.read(listOf(it.text), 0).prompt }
        InputQueue.AnswerFrame(prompt, line)
    }) { listOf(InputQueue.AnswerStep.YesNo(text)) }!!

    @Test
    fun lineReadGetsEnter() = withQueue { queue, link ->
        // zsh's `read`: the terminal reads a line at a time before and after the answer.
        link.modes += listOf(true, true)
        link.cursor += CursorLine(5, 16, "Continue? [y/N]")
        link.cursor += CursorLine(5, 17, "Continue? [y/N] y")
        queue.offerYesNo(link, "y")
        queue.offer(InputQueue.Item.Bytes("ls".toByteArray()))
        settle()
        // Nothing typed after the card slips in between the answer and its Enter.
        assertEquals(listOf("input_mode", "write y", "input_mode") + keys("enter") + "write ls", link.log)
    }

    @Test
    fun singleKeyReadGetsNoEnter() = withQueue { queue, link ->
        // zsh's `read -q`: a key at a time while it waits. Afterwards the shell may be back in line
        // mode for the next command, so the mode after the answer isn't even asked.
        link.modes += listOf(false, true)
        queue.offerYesNo(link, "y")
        settle()
        assertEquals(listOf("input_mode", "process", "write y"), link.log)
    }

    @Test
    fun behindSshTheScreenDecides() = withQueue { queue, link ->
        // apt over ssh: the terminal here is raw because ssh made it so, and the far side echoes the
        // answer and waits for Enter.
        link.modes += listOf(false)
        link.relays = true
        link.cursor += CursorLine(5, 34, "Do you want to continue? [Y/n]")
        link.cursor += CursorLine(5, 35, "Do you want to continue? [Y/n] y")
        queue.offerYesNo(link, "y")
        delay(InputQueue.ECHO_WAIT_MS + 150)
        assertEquals(listOf("input_mode", "process", "write y") + keys("enter"), link.log)
    }

    @Test
    fun aFailedFirstModeReadLetsTheScreenDecide() = withQueue { queue, link ->
        // `read -q` and then a second question: the mode read before the answer fails, and by the
        // time of a read after it the shell is back in line mode, which must not decide.
        link.modes += listOf(null, true)
        link.cursor += CursorLine(5, 24, "Delete build? (y/n)")
        link.cursor += CursorLine(6, 24, "Delete cache? (y/n)")
        queue.offerYesNo(link, "y")
        delay(InputQueue.ECHO_WAIT_MS + 150)
        assertEquals(listOf("input_mode", "write y"), link.log)
    }

    @Test
    fun noEnterIfTheModeChangesWithTheAnswer() = withQueue { queue, link ->
        link.modes += listOf(true, false)
        queue.offerYesNo(link, "yes")
        settle()
        assertEquals(listOf("input_mode", "write yes", "input_mode"), link.log)
    }

    @Test
    fun withoutTheModeTheScreenDecides() = withQueue { queue, link ->
        // The answer echoed after the question, the cursor still on its row: a line read.
        link.modes += listOf(null, null)
        link.cursor += CursorLine(5, 16, "Continue? [y/N]")
        link.cursor += CursorLine(5, 17, "Continue? [y/N] y")
        queue.offerYesNo(link, "y")
        delay(InputQueue.ECHO_WAIT_MS + 150)
        assertEquals(listOf("input_mode", "write y") + keys("enter"), link.log)
    }

    @Test
    fun withoutTheModeAnAnswerThatMovedOnGetsNoEnter() = withQueue { queue, link ->
        link.modes += listOf(null, null)
        link.cursor += CursorLine(5, 22, "Overwrite file? (y/n)")
        link.cursor += CursorLine(7, 2, "❯")
        queue.offerYesNo(link, "y")
        delay(InputQueue.ECHO_WAIT_MS + 150)
        assertEquals(listOf("input_mode", "write y"), link.log)
    }

    @Test
    fun canonicalModeDoesNotAuthorizeEnterOnAnotherQuestion() = withQueue { queue, link ->
        link.modes += listOf(true, true)
        link.cursor += CursorLine(5, 16, "Continue? [y/N]")
        link.cursor += CursorLine(5, 16, "Continue? [Y/n]")
        assertEquals(AnswerDelivery.SENT, queue.offerYesNo(link, "n").await())
        assertEquals(listOf("input_mode", "write n", "input_mode"), link.log)
    }

    @Test
    fun lostModeAfterWriteRequiresPositiveScreenEvidence() = withQueue { queue, link ->
        val before = CursorLine(5, 16, "Continue? [Y/n]")
        for (after in listOf(null, before, before.copy(column = 17, text = "Continue? [Y/n] n"))) {
            link.log.clear()
            link.modes += listOf(true, null)
            link.cursor += before
            link.cursor += after
            assertEquals(AnswerDelivery.SENT, queue.offerYesNo(link, "n").await())
            val enter = if (after?.column == 17) keys("enter") else emptyList()
            assertEquals(listOf("input_mode", "write n", "input_mode") + enter, link.log)
        }
    }

    @Test
    fun decisionFromTheMode() {
        assertEquals(true, AnswerEnter.fromMode(true, true))
        assertEquals(false, AnswerEnter.fromMode(false, true))
        assertEquals(false, AnswerEnter.fromMode(true, false))
        assertEquals(false, AnswerEnter.fromMode(false, null))
        assertNull(AnswerEnter.fromMode(true, null))
        assertNull(AnswerEnter.fromMode(null, true))
        assertNull(AnswerEnter.fromMode(null, false))
        assertNull(AnswerEnter.fromMode(null, null))
    }

    @Test
    fun decisionFromTheScreen() {
        val question = CursorLine(3, 16, "Continue? [y/N]")
        assertTrue(AnswerEnter.fromScreen(question, CursorLine(3, 17, "Continue? [y/N] y"), "y"))
        val ssh = CursorLine(4, 23, "yes/no/[fingerprint])?")
        assertTrue(AnswerEnter.fromScreen(ssh, CursorLine(4, 26, "yes/no/[fingerprint])? yes"), "yes"))
        // Not echoed, as zsh's `read -q`, or the cursor moved on to what came next.
        assertFalse(AnswerEnter.fromScreen(question, question, "y"))
        assertFalse(AnswerEnter.fromScreen(question, CursorLine(4, 0, ""), "y"))
        // Something else was typed.
        assertFalse(AnswerEnter.fromScreen(question, CursorLine(3, 17, "Continue? [y/N] n"), "y"))
        assertFalse(AnswerEnter.fromScreen(null, CursorLine(3, 17, "Continue? [y/N] y"), "y"))
    }
}
