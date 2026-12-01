package com.jeffarese.rexmobile.ui

import android.net.Uri
import android.os.Looper
import com.jeffarese.rexmobile.rex.TerminalUploadFile
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import kotlinx.coroutines.runBlocking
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

    @Test fun failurePreservesBothDraftsAndReportsPossiblePaste() = runBlocking {
        val state = ChatAttachmentDraft().apply { add(file()) }
        val pane = PaneChatState().apply { draft = "retry me" }
        val files = state.files
        state.send(pane, check = { null }) { attachments, text, beforePaste ->
            assertSame(files, attachments)
            assertEquals("retry me", text)
            assertTrue(state.uploading)
            beforePaste()
            throw IOException("Lost the stream.")
        }
        assertTrue(pane.error!!.contains("Rex may have pasted paths"))
        assertSame(files, state.files)
        assertEquals("retry me", pane.draft)
        assertFalse(state.uploading)
    }

    @Test fun attachmentOnlySuccessAndDiscardDeleteCameraFiles() = runBlocking {
        val state = ChatAttachmentDraft()
        val pane = PaneChatState()
        val one = File.createTempFile("test-camera", ".jpg")
        state.add(file(camera = one))
        state.send(pane, check = { null }) { files, text, _ ->
            assertEquals(1, files.size)
            assertTrue(text.isEmpty())
            assertTrue(one.exists())
        }
        assertFalse(one.exists())
        assertTrue(state.files.isEmpty())
        val two = File.createTempFile("test-camera", ".jpg")
        state.add(file(camera = two))
        state.discard()
        assertFalse(two.exists())
    }

    @Test fun verifiesWholePasteInOrderWithWrappedPathsAndClaudeImageTokens() {
        val png = TerminalUploadFile("photo.png", 324, { error("unused") }, image = true)
        val note = TerminalUploadFile("demo note.txt", 12, { error("unused") })
        val files = listOf(png, note)
        val first = "/tmp/uploads/host/id/${png.id}/photo.png"
        val second = "/tmp/uploads/host/id/${note.id}/demo\\ note.txt"
        assertTrue(hasUploadPaste("$first $second", "block:id", files, "codex"))
        assertTrue(hasUploadPaste("[Image #3]${second.chunked(20).joinToString("\n  ")}", "block:id", files, "claude"))
        assertFalse(hasUploadPaste("$second $first", "block:id", files, "claude"))
        assertFalse(hasUploadPaste("[Image #3]$second unrelated text", "block:id", files, "claude"))
        assertFalse(hasUploadPaste("[Image #3]$second", "block:id", files, "pi"))
        assertFalse(hasUploadPaste("[Image #3]", "block:id", files, "claude"))
        val length = first.length + second.length + 1
        assertTrue(hasUploadPaste("[paste #2 $length chars]", "block:id", files, "pi"))
        assertTrue(hasUploadPaste("[Pasted Content $length chars]", "block:id", files, "codex"))
        assertFalse(hasUploadPaste("[paste #2 8 chars]", "block:id", files, "pi"))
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
