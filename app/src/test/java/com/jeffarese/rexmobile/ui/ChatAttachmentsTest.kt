package com.jeffarese.rexmobile.ui

import android.net.Uri
import android.os.Looper
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.jeffarese.rexmobile.rex.UploadedChatFile
import com.jeffarese.rexmobile.terminal.ChatPasteStep
import com.jeffarese.rexmobile.terminal.ChatSendProgress
import kotlinx.coroutines.CancellationException
import com.jeffarese.rexmobile.terminal.sendChatSequence
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import com.jeffarese.rexmobile.terminal.ClaudeSurvey
import com.jeffarese.rexmobile.terminal.SurveyAnswer
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatAttachmentsTest {
    @After
    fun drainSnapshotNotifications() {
        // A preceding Compose test can leave the sandbox's global snapshot manager running.
        // Deliver the notifications from these draft writes before Robolectric clears the queue;
        // otherwise the manager still thinks a notification is scheduled in the next test.
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun file(size: Long = 12, camera: File? = null) =
        ChatAttachment(Uri.parse("content://documents/example"), "sample.png", size, true, camera)

    @Test fun tallLandscapeMenuStaysBetweenTheStatusAndNavigationBars() {
        val safe = IntRect(144, 84, 2388, 1005)
        val anchor = IntRect(169, 268, 295, 394)
        // With a large font the menu is taller than the keyboard and the gap above it.
        val menu = IntSize(780, 900)
        assertEquals(IntOffset(169, 105), attachmentMenuOffset(anchor, safe, menu, LayoutDirection.Ltr, true, 10))
        assertEquals(IntOffset(144, 84), attachmentMenuOffset(anchor, safe, menu, LayoutDirection.Rtl, false, 10))
        val short = IntSize(720, 420)
        assertEquals(IntOffset(169, 268), attachmentMenuOffset(anchor, safe, short, LayoutDirection.Ltr, true, 10))
    }

    @Test fun tenEntriesAndExactByteLimit() {
        val state = ChatAttachmentDraft()
        assertNotNull(state.add(file(MAX_CHAT_ATTACHMENT_BYTES + 1)))
        assertTrue(state.files.isEmpty())
        repeat(MAX_CHAT_ATTACHMENTS) { assertNull(state.add(file(MAX_CHAT_ATTACHMENT_BYTES))) }
        assertNotNull(state.add(file(0)))
        assertEquals(10, state.files.size)
        state.remove(state.files.first())
        assertNull(state.add(file(0)))
    }

    /** A survey with Dismiss doesn't hold the chat back, as in the Claude app; one without it still does. */
    @Test fun onlyAnUndismissableSurveyBlocksSending() {
        val rating = ClaudeSurvey("How is Claude doing this session?", listOf(
            SurveyAnswer('1', "Bad"), SurveyAnswer('2', "Fine"), SurveyAnswer('3', "Good"), SurveyAnswer('0', "Dismiss"),
        ))
        val transcript = ClaudeSurvey("Can Anthropic look at your session transcript?", listOf(
            SurveyAnswer('y', "Yes"), SurveyAnswer('n', "No"),
        ))
        assertNull(chatSendProblem(false, ScreenInfo(survey = rating, claudeInput = "")))
        assertNotNull(chatSendProblem(false, ScreenInfo(survey = transcript, claudeInput = "")))
    }

    @Test fun promptAndOtherDesktopDraftPreventUpload() = runBlocking {
        val state = ChatAttachmentDraft().apply { add(file()) }
        val pane = PaneChatState().apply { draft = "retry me" }
        val menu = ScreenPrompt(ScreenPrompt.Kind.MENU, "Approve?", emptyList())
        val problems = listOf(
            chatSendProblem(true, ScreenInfo(claudeInput = "")),
            chatSendProblem(false, ScreenInfo(prompt = menu, claudeInput = "")),
            chatSendProblem(false, ScreenInfo(claudeInput = "desktop input")),
            chatSendProblem(false, ScreenInfo(claudeInput = null)),
        )
        for (problem in problems) {
            assertNotNull(problem)
            state.send(pane, check = { problem }) { _, _, _ -> fail("must not start upload") }
            assertEquals(problem, pane.error)
            assertEquals("retry me", pane.draft)
            assertEquals(1, state.files.size)
        }
    }

    @Test fun uploadFailureNeverPastesOrEnters() = runBlocking {
        val state = ChatAttachmentDraft().apply { add(file()) }
        val pane = PaneChatState().apply { draft = "retry me" }
        val calls = mutableListOf<String>()
        state.send(pane, check = { null }) { _, text, onProgress ->
            suspend fun upload(): List<UploadedChatFile> { calls += "upload"; throw IOException("Upload failed.") }
            val steps = chatPasteSteps(upload(), text, "claude")
            sendChatSequence(steps, { "" }, onProgress, { calls += "paste" }, { calls += "enter" })
        }
        assertEquals(listOf("upload"), calls)
        assertEquals("Upload failed.", pane.error)
        assertEquals(1, state.files.size)
        assertEquals("retry me", pane.draft)
    }

    @Test fun failedDraftPasteAfterImageNeverEnters() = failedSequence(
        read = { "[Image #1]" }, paste = { index -> if (index == 2) throw IOException("Paste failed.") },
        errorText = "Paste failed.", pastes = 2,
    )

    @Test fun menuOnFinalReadAfterVisiblePasteNeverEnters() = failedSequence(
        read = { if (it == 4) throw IOException("Answer the pending prompt before sending.") else if (it < 3) "[Image #1]" else "[Image #1] retry me" },
        errorText = "Answer the pending prompt", pastes = 2,
    )

    @Test fun missingPasteEchoNeverEnters() = failedSequence(
        read = { "[Image #1]" }, errorText = "Couldn’t verify the pasted message", pastes = 2,
    )

    @Test fun textOnlyPasteFailureKeepsDraft() = runBlocking {
        val state = ChatAttachmentDraft()
        val pane = PaneChatState().apply { draft = "retry me" }
        state.send(pane, check = { null }) { _, text, onProgress ->
            sendChatSequence(chatPasteSteps(emptyList(), text, "claude"), { "" }, onProgress,
                { throw IOException("Paste failed.") }, { fail("must not Enter") })
        }
        assertTrue(pane.error!!.contains("may have been pasted"))
        assertEquals("retry me", pane.draft)
    }

    @Test fun enterRpcFailureKeepsDraftAndAttachments() = runBlocking {
        val state = ChatAttachmentDraft().apply { add(file()) }
        val pane = PaneChatState().apply { draft = "retry me" }
        val files = state.files
        state.send(pane, check = { null }) { _, text, onProgress ->
            sendChatSequence(chatPasteSteps(emptyList(), text, "claude"), { if (it) text else "" }, onProgress,
                {}, { throw IOException("Enter not acknowledged.") })
        }
        assertTrue(pane.error!!.contains("Enter not acknowledged."))
        assertEquals("retry me", pane.draft)
        assertSame(files, state.files)

        // Enter may have reached the agent and cleared its input even though its reply was lost.
        state.send(pane, check = { null }) { _, _, _ -> fail("must not retry an unconfirmed submission") }
        assertEquals("retry me", pane.draft)
        assertSame(files, state.files)
        assertTrue(state.submissionUnconfirmed)

        state.allowSendingAgain()
        assertTrue(state.send(pane, check = { null }) { queuedFiles, text, _ ->
            assertSame(files, queuedFiles)
            assertEquals("retry me", text)
        })
        assertEquals("", pane.draft)
        assertTrue(state.files.isEmpty())
    }

    @Test fun acknowledgedSendClearsDraftEvenIfComposerIsCancelledBeforeResuming() = runBlocking {
        val pane = PaneChatState().apply { draft = "sent" }
        pane.attachments.add(file())
        try {
            pane.attachments.send(pane, check = { null }) { _, _, progress ->
                progress(ChatSendProgress.SUBMITTING)
                progress(ChatSendProgress.SUBMITTED)
                throw CancellationException("Switched panes")
            }
            fail("must propagate cancellation")
        } catch (_: CancellationException) {
            assertNull(pane.error)
            assertEquals("", pane.draft)
            assertTrue(pane.attachments.files.isEmpty())
            assertFalse(pane.attachments.submissionUnconfirmed)
        }
    }

    @Test fun confirmedCommandUpdatesPickerOnceEvenWhenSwitchingPanes() = runBlocking {
        val pane = PaneChatState().apply { draft = "keep me" }
        var updates = 0
        try {
            pane.attachments.send(pane, check = { null }, command = "/model sonnet",
                onSubmitted = { updates++ }) { _, _, progress ->
                progress(ChatSendProgress.SUBMITTING)
                progress(ChatSendProgress.SUBMITTED)
                throw CancellationException("Switched panes")
            }
            fail("must propagate cancellation")
        } catch (_: CancellationException) {
            assertEquals(1, updates)
            assertEquals("keep me", pane.draft)
        }
    }

    @Test fun unconfirmedCommandBlocksFurtherSendsWithoutEatingTheUsersDraft() = runBlocking {
        val pane = PaneChatState().apply { draft = "unsent draft" }
        val attachment = file()
        pane.attachments.add(attachment)
        pane.attachments.send(pane, check = { null }, command = "/model sonnet") { files, command, progress ->
            assertTrue(files.isEmpty())
            assertEquals("/model sonnet", command)
            progress(ChatSendProgress.SUBMITTING)
            throw IOException("Reply lost")
        }
        assertTrue(pane.attachments.submissionUnconfirmed)
        assertFalse(pane.attachments.send(pane, check = { null }) { _, _, _ -> fail("must not send") })
        assertEquals("unsent draft", pane.draft)
        assertEquals(listOf(attachment), pane.attachments.files)
    }

    private fun failedSequence(read: (Int) -> String, paste: (Int) -> Unit = {}, errorText: String, pastes: Int) = runBlocking {
        val state = ChatAttachmentDraft().apply { add(file()) }
        val pane = PaneChatState().apply { draft = "retry me" }
        val files = state.files
        var pasteCalls = 0
        var reads = 0
        var enters = 0
        state.send(pane, check = { null }) { _, text, onProgress ->
            val steps = chatPasteSteps(listOf(UploadedChatFile("/home/test/sample.png", true)), text, "claude")
            sendChatSequence(steps, { allowPasted -> if (allowPasted) read(++reads) else "" }, onProgress,
                { paste(++pasteCalls) }, { enters++ }, confirmationMs = 100)
        }
        assertEquals(pastes, pasteCalls)
        assertEquals(0, enters)
        assertTrue(pane.error!!.contains(errorText))
        assertTrue(pane.error!!.contains("was pasted"))
        assertSame(files, state.files)
        assertEquals("retry me", pane.draft)
        assertFalse(state.uploading)
    }

    @Test fun attachmentOnlySuccessAndRemovalDeleteCameraFiles() = runBlocking {
        val state = ChatAttachmentDraft()
        val pane = PaneChatState()
        val one = File.createTempFile("test-camera", ".jpg")
        state.add(file(camera = one))
        state.send(pane, check = { null }) { files, text, _ ->
            assertEquals(1, files.size)
            assertTrue(text.isEmpty())
            assertTrue(one.exists())
        }
        withTimeout(2_000) { while (one.exists()) delay(10) }
        assertTrue(state.files.isEmpty())
        val two = File.createTempFile("test-camera", ".jpg")
        val attachment = file(camera = two)
        state.add(attachment)
        state.closeComposer()
        assertEquals(listOf(attachment), state.files)
        assertTrue(two.exists())
        state.remove(attachment)
        withTimeout(2_000) { while (two.exists()) delay(10) }
    }

    @Test fun verifiesImageTokenAndWholeDraftIncludingWrappedPaths() {
        val first = "/home/test/.cache/xer-uploads/batch/photo.png"
        val second = "/home/test/.cache/xer-uploads/batch/demo note.txt"
        val escaped = second.replace(" ", "\\ ")
        val files = listOf(UploadedChatFile(first, true), UploadedChatFile(second, false))
        val claude = chatPasteSteps(files, "reply please", "claude")
        assertEquals(listOf(first, " $escaped reply please"), claude.map(ChatPasteStep::text))
        val image = "[Image #3]"
        assertTrue(claude[0].visibleIn(image, ""))
        assertFalse(claude[0].visibleIn(first, ""))
        assertTrue(claude[1].visibleIn("$image ${escaped.chunked(20).joinToString("\n  ")} reply please", image))
        assertFalse(claude[1].visibleIn("$image $escaped", image))
        assertFalse(claude[1].visibleIn("$image $escaped replyplease", image))
        assertFalse(claude[1].visibleIn("$image $escaped reply please plus my other draft", image))
        assertFalse(claude[1].visibleIn("[Image #4] $escaped reply please", image))
        val codex = chatPasteSteps(files, "reply please", "codex")
        assertTrue(codex[0].visibleIn(image, ""))
        assertFalse(codex[0].visibleIn(first, ""))
        assertTrue(codex[1].visibleIn("$image $escaped reply please", image))
        assertFalse(codex[1].visibleIn("$image $escaped reply please", "[Image #4]"))
        val pi = chatPasteSteps(files, "reply please", "pi").single()
        assertTrue(pi.visibleIn("$first\n$escaped reply please", ""))
        assertFalse(pi.visibleIn("$escaped $first reply please", ""))
    }

    @Test fun tenLongPathsAreVerifiedInOrderBeforeOneEnter() = runBlocking {
        val files = (1..10).map {
            UploadedChatFile("/home/test/.cache/xer-uploads/12345678-1234-1234-1234-123456789012/" +
                "attachment-$it-${"long-file-name-".repeat(7)}.txt", false)
        }
        for ((agent, limit) in mapOf("claude" to 800, "codex" to 1000, "pi" to 1000)) {
            for (draft in listOf("", "Reply without using tools.")) {
                val steps = chatPasteSteps(files, draft, agent)
                val expected = (files.map { it.path } + draft).joinToString(" ").trimEnd()
                var composer = ""
                val submitted = mutableListOf<String>()
                sendChatSequence(steps, { composer }, {}, { paste ->
                    assertTrue(paste.length <= limit)
                    composer += paste
                }, { submitted += composer }, confirmationMs = 100)
                assertEquals(listOf(expected), submitted)
                val beforeLast = steps.dropLast(1).joinToString("") { it.text }
                assertFalse(steps.last().visibleIn(expected + " /other.txt", beforeLast))
            }
        }
    }

    @Test fun onlyOrphanedCameraFilesOlderThanADayAreRemoved() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val now = System.currentTimeMillis()
            val cutoff = now - 24 * 60 * 60 * 1000L
            val old = File(dir, "Photo-old.jpg").apply { writeText("old"); setLastModified(cutoff - 1_000) }
            val recent = File(dir, "Photo-recent.jpg").apply { writeText("new"); setLastModified(cutoff + 1_000) }
            val unrelated = File(dir, "unrelated.jpg").apply { writeText("keep"); setLastModified(cutoff - 1_000) }
            val retained = File(dir, "Photo-attached.jpg").apply { writeText("keep"); setLastModified(cutoff - 1_000) }
            val pending = File(dir, "Photo-pending.jpg").apply { writeText("keep"); setLastModified(cutoff - 1_000) }
            val terminal = File(dir, "Photo-terminal.jpg").apply { writeText("keep"); setLastModified(cutoff - 1_000) }
            val terminalPending = File(dir, "Photo-terminal-pending.jpg").apply { writeText("keep"); setLastModified(cutoff - 1_000) }
            val panes = PaneChatStore()
            panes.getOrCreate("host", "hidden").attachments.add(file(camera = retained))
            panes.getOrCreate("host", "shown").attachments.pendingCamera = pending
            panes.getOrCreate("host", "hidden").terminalAttachments.add(file(camera = terminal))
            panes.getOrCreate("host", "shown").terminalAttachments.pendingCamera = terminalPending
            cleanOldCameraFiles(dir, now, panes.retainedCameraFiles())
            assertFalse(old.exists())
            assertTrue(recent.exists())
            assertTrue(unrelated.exists())
            assertTrue(retained.exists())
            assertTrue(pending.exists())
            assertTrue(terminal.exists())
            assertTrue(terminalPending.exists())
        } finally { dir.deleteRecursively() }
    }

    @Test fun piEditorMustEncloseVisibleCursorNearScreenBottom() {
        val rule = "─".repeat(30)
        val lines = listOf("reply", rule, "", rule, "~/work", "2.0%/200k       model", "")
        assertEquals("", piEditorInput(lines, 30) { it == 2 })
        assertNull(piEditorInput(lines, 30) { false })
        assertNull(piEditorInput(lines, 30) { it == 4 })
        assertEquals("typed", piEditorInput(lines.toMutableList().apply { this[2] = "typed" }, 30) { it == 2 })
        assertNull(piEditorInput(lines.toMutableList().apply { this[5] = "Escape to cancel" }, 30) { it == 2 })
    }
}
