package com.jeffarese.rexmobile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.view.KeyEvent
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.TextRange
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.height
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.rex.TerminalUploadFile
import com.jeffarese.rexmobile.rex.UploadedChatFile
import kotlinx.coroutines.CompletableDeferred
import com.jeffarese.rexmobile.RexMobileApp
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** The controls under a Claude session while Claude asks something, and after. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class InputPanelTest {
    @get:Rule val rule = createComposeRule()

    private val pane = PaneChatState()
    private val sent = mutableListOf<String>()
    private val sink = object : TerminalSink {
        override fun key(code: Int, ctrl: Boolean, alt: Boolean, shift: Boolean) {
            sent += "key $code" + (if (shift) " shift" else "")
        }
        override fun bytes(bytes: ByteArray) {
            sent += "bytes " + bytes.joinToString(",")
        }
        override fun paste(text: String) {
            sent += "paste $text"
        }
    }

    private val permission = ScreenPrompt(
        ScreenPrompt.Kind.MENU, "Do you want to create hello.txt?",
        listOf(
            PromptOption(1, "Yes", selected = true),
            PromptOption(2, "Yes, allow all edits during this session", detail = "shift+tab"),
            PromptOption(3, "No, and tell Claude what to do differently"),
        ),
    )

    @Test
    fun aMenuOnScreenHoldsWhatWouldAnswerIt() {
        val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
        model.settings.claudeStripShown.value = true
        val info = mutableStateOf(ScreenInfo(claudeMode = "auto mode", claudeEffort = "high"))
        rule.setContent {
            RexTheme {
                InputPanel(
                    pane = pane, model = model, controls = TerminalControls(sink, StickyModifiers()), info = info,
                    isClaude = true, working = false, directTyping = false, hint = "Message Claude…",
                    onPaste = {}, onToggleTyping = {},
                )
            }
        }
        rule.onNodeWithText("auto").assertIsEnabled()
        // Claude's strip has the mode chip, so the key bar leaves out Shift+Tab.
        rule.onNodeWithContentDescription("Shift Tab").assertDoesNotExist()

        // The permission prompt hides Claude's footer: the strip keeps the last mode and effort, dimmed and inert.
        info.value = ScreenInfo(prompt = permission, claudeEffort = "medium")
        rule.onNodeWithText("Pick an option above").assertIsDisplayed()
        rule.onNodeWithText("auto").assertIsNotEnabled().performClick()
        rule.onNodeWithText("high").assertIsNotEnabled().performClick()
        rule.onNodeWithText("/compact").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Message").performTextInput("use a temp dir")
        rule.onNodeWithContentDescription("Send").assertIsNotEnabled().performClick()
        // Nothing reached the terminal, and no effort was recorded as set.
        assertEquals(emptyList<String>(), sent)
        assertEquals("high", pane.claudeEffort)

        // Once the prompt is answered, everything works again and the message is still there.
        info.value = ScreenInfo(claudeMode = "auto mode")
        rule.onNodeWithContentDescription("Send").assertIsEnabled().performClick()
        assertEquals(listOf("paste use a temp dir", "key ${KeyEvent.KEYCODE_ENTER}"), sent)
        rule.onNodeWithText("high").assertIsEnabled().performClick()
        rule.onNodeWithText("low").performClick()
        assertEquals("low", pane.claudeEffort)
        rule.onNodeWithText("auto").performClick()
        assertEquals("key ${KeyEvent.KEYCODE_TAB} shift", sent.last())
    }

    @Test
    fun switchingPanesDismissesCommandConfirmationAndKeepsEachDraft() {
        val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
        model.settings.claudeStripShown.value = true
        val info = mutableStateOf(ScreenInfo())
        val first = model.paneChats.getOrCreate("first", "b1")
        val second = model.paneChats.getOrCreate("second", "b1")
        val block = mutableStateOf(first)
        val controls = TerminalControls(sink, StickyModifiers())
        rule.setContent {
            RexTheme {
                InputPanel(block.value, model, controls, info, isClaude = true, working = false,
                    directTyping = false, hint = "Message Claude…", onPaste = {}, onToggleTyping = {})
            }
        }
        rule.onNodeWithContentDescription("Message").performTextInput("/exi")
        rule.onNodeWithText("/exit").performClick()
        rule.onNodeWithText("Quit Claude?").assertIsDisplayed()

        rule.runOnIdle { block.value = second }
        rule.onNodeWithText("Quit Claude?").assertDoesNotExist()
        rule.onNodeWithContentDescription("Message").performTextInput("second draft")
        rule.runOnIdle { block.value = first }
        rule.onNodeWithText("Quit Claude?").assertDoesNotExist()
        rule.runOnIdle {
            assertEquals("/exi", first.terminalDraft)
            assertEquals("second draft", second.terminalDraft)
            assertTrue(sent.isEmpty())
        }
    }

    @Test
    fun slashCommandsThatSendWaitForTheMenu() {
        val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
        model.settings.claudeStripShown.value = true
        val info = mutableStateOf(ScreenInfo(prompt = permission))
        rule.setContent {
            RexTheme {
                InputPanel(
                    pane = pane, model = model, controls = TerminalControls(sink, StickyModifiers()), info = info,
                    isClaude = true, working = false, directTyping = false, hint = "Message Claude…",
                    onPaste = {}, onToggleTyping = {},
                )
            }
        }
        rule.onNodeWithContentDescription("Message").performTextInput("/effort h")
        rule.onNodeWithText("high").assertIsNotEnabled().performClick()
        assertEquals(emptyList<String>(), sent)
        assertEquals(null, pane.claudeEffort)
    }

    @Test
    fun allCommandsOpenOverTheTerminal() {
        val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
        model.settings.claudeStripShown.value = true
        val info = mutableStateOf(ScreenInfo(claudeMode = "auto mode"))
        var terminalTapped = false
        val overlay = CommandsOverlay()
        rule.setContent {
            RexTheme {
                // As the terminal screen lays them out: the panel shows over the terminal.
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth().clickable { terminalTapped = true }) {
                        overlay.content?.let { panel -> Box(Modifier.align(Alignment.BottomCenter).keepTapsOffTerminal()) { panel() } }
                    }
                    InputPanel(
                        pane = pane, model = model, controls = TerminalControls(sink, StickyModifiers()), info = info,
                        isClaude = true, working = false, directTyping = false, hint = "Message Claude…",
                        onPaste = {}, onToggleTyping = {}, overlay = overlay,
                    )
                }
            }
        }
        rule.onNodeWithText("Commands").assertDoesNotExist()
        rule.onNodeWithContentDescription("Show all commands").performClick()
        rule.onNodeWithText("Commands").assertIsDisplayed()
        // A command the strip has no room for, picked from the panel, which then closes.
        rule.onNodeWithText("/doctor").assertIsDisplayed().performClick()
        assertEquals(listOf("paste /doctor", "key ${KeyEvent.KEYCODE_ENTER}"), sent)
        assertFalse(terminalTapped)
        rule.onNodeWithText("Commands").assertDoesNotExist()

        // One that takes arguments goes in the box, and the panel then shows what matches it.
        rule.onNodeWithContentDescription("Show all commands").performClick()
        rule.onNodeWithText("/add-dir").performClick()
        rule.onNodeWithText("/add-dir ").assertIsDisplayed()
        assertEquals(2, sent.size)
        rule.onNodeWithContentDescription("Show all commands").performClick()
        rule.onNodeWithText("Commands").assertIsDisplayed()
        rule.onNodeWithContentDescription("Hide all commands").performClick()
        rule.onNodeWithText("Commands").assertDoesNotExist()
        assertFalse(terminalTapped)
    }

    @Test
    fun inputWaitsUntilTheScreenIsKnown() {
        val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
        val info = mutableStateOf(ScreenInfo())
        var waiting by mutableStateOf<String?>("Waiting for the connection…")
        rule.setContent {
            RexTheme {
                InputPanel(
                    pane = pane, model = model, controls = TerminalControls(sink, StickyModifiers()), info = info,
                    isClaude = false, working = false, directTyping = false, hint = "Run a command…",
                    onPaste = {}, onToggleTyping = {}, waiting = waiting,
                )
            }
        }
        rule.onNodeWithText("Waiting for the connection…").assertIsDisplayed()
        rule.onNodeWithContentDescription("Message").performTextInput("ls")
        // Send and the keys do nothing, and the message stays in the box.
        rule.onNodeWithContentDescription("Send").assertIsNotEnabled().performClick()
        rule.onNodeWithContentDescription("Escape").assertIsNotEnabled().performClick()
        rule.onNodeWithContentDescription("Control C").assertIsNotEnabled()
        // The keyboard's button isn't a key for the terminal: it still works.
        rule.onNodeWithContentDescription("Type straight into the terminal").assertIsEnabled()
        assertEquals(emptyList<String>(), sent)

        waiting = null
        rule.onNodeWithContentDescription("Escape").assertIsEnabled()
        rule.onNodeWithContentDescription("Send").assertIsEnabled().performClick()
        assertEquals(listOf("paste ls", "key ${KeyEvent.KEYCODE_ENTER}"), sent)
    }

    @Test
    fun quittingClaudeAsksFirst() {
        val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
        model.settings.claudeStripShown.value = true
        val info = mutableStateOf(ScreenInfo(claudeMode = "auto mode"))
        val overlay = CommandsOverlay()
        rule.setContent {
            RexTheme {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        overlay.content?.let { panel -> Box(Modifier.align(Alignment.BottomCenter)) { panel() } }
                    }
                    InputPanel(
                        pane = pane, model = model, controls = TerminalControls(sink, StickyModifiers()), info = info,
                        isClaude = true, working = false, directTyping = false, hint = "Message Claude…",
                        onPaste = {}, onToggleTyping = {}, overlay = overlay,
                    )
                }
            }
        }
        // From every command: it asks, and Cancel sends nothing.
        rule.onNodeWithContentDescription("Show all commands").performClick()
        rule.onNodeWithText("/exit").performScrollTo().performClick()
        rule.onNodeWithText("Quit Claude?").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick()
        rule.onNodeWithText("Quit Claude?").assertDoesNotExist()
        assertEquals(emptyList<String>(), sent)

        // From what the box suggests: Quit sends it, and the box empties.
        rule.onNodeWithContentDescription("Message").performTextInput("/exi")
        rule.onNodeWithText("/exit").performClick()
        rule.onNodeWithText("Quit").performClick()
        assertEquals(listOf("paste /exit", "key ${KeyEvent.KEYCODE_ENTER}"), sent)
        rule.onNodeWithText("/exi").assertDoesNotExist()
    }

    @Test
    fun typingACommandWithTheStripHiddenLeavesTheTerminalItsSize() {
        val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
        val info = mutableStateOf(ScreenInfo(claudeMode = "auto mode"))
        val overlay = CommandsOverlay()
        rule.setContent {
            RexTheme {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth().testTag("terminal")) {
                        overlay.content?.let { panel -> Box(Modifier.align(Alignment.BottomCenter)) { panel() } }
                    }
                    InputPanel(
                        pane = pane, model = model, controls = TerminalControls(sink, StickyModifiers()), info = info,
                        isClaude = true, working = false, directTyping = false, hint = "Message Claude…",
                        onPaste = {}, onToggleTyping = {}, overlay = overlay,
                    )
                }
            }
        }
        val before = rule.onNodeWithTag("terminal").getUnclippedBoundsInRoot().height
        rule.onNodeWithContentDescription("Message").performTextInput("/comp")
        rule.onNodeWithText("/compact").assertIsDisplayed()
        assertEquals(before, rule.onNodeWithTag("terminal").getUnclippedBoundsInRoot().height)
        rule.onNodeWithText("/compact").performClick()
        assertEquals(listOf("paste /compact", "key ${KeyEvent.KEYCODE_ENTER}"), sent)
    }

    @Test
    fun claudesStripWaitsForItsButton() {
        val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
        val info = mutableStateOf(ScreenInfo(claudeMode = "auto mode"))
        rule.setContent {
            RexTheme {
                InputPanel(
                    pane = pane, model = model, controls = TerminalControls(sink, StickyModifiers()), info = info,
                    isClaude = true, working = false, directTyping = false, hint = "Message Claude…",
                    onPaste = {}, onToggleTyping = {},
                )
            }
        }
        // Hidden at first, so the key bar has Shift+Tab for the mode instead.
        rule.onNodeWithText("auto").assertDoesNotExist()
        rule.onNodeWithContentDescription("Shift Tab").assertExists()
        // A command being typed still brings up its suggestions.
        rule.onNodeWithContentDescription("Message").performTextInput("/comp")
        rule.onNodeWithText("/compact").assertIsDisplayed()

        rule.onNodeWithContentDescription("Show Claude's controls").performClick()
        assertTrue(model.settings.claudeStripShown.value)
        rule.onNodeWithContentDescription("Shift Tab").assertDoesNotExist()
        rule.onNodeWithContentDescription("Hide Claude's controls").performClick()
        assertFalse(model.settings.claudeStripShown.value)
    }
    private val currentPane = mutableStateOf(pane)
    private val attachmentInfo = mutableStateOf(ScreenInfo())
    private val attachmentControls = TerminalControls(sink, StickyModifiers())
    private var direct by mutableStateOf(false)
    private var covered by mutableStateOf(false)
    private var waiting by mutableStateOf<String?>(null)
    private val path = UploadedChatFile("/srv/user files/photo.png", true)

    private fun showAttachments(
        picker: ActivityResultRegistryOwner? = null,
        upload: suspend (List<TerminalUploadFile>) -> List<UploadedChatFile>,
    ) {
        val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model
        rule.setContent {
            RexTheme {
                CompositionLocalProvider(
                    LocalActivityResultRegistryOwner provides (picker ?: requireNotNull(LocalActivityResultRegistryOwner.current)),
                ) {
                    Box(Modifier.testTag("input")) {
                        InputPanel(
                            pane = currentPane.value, model = model, controls = attachmentControls, info = attachmentInfo,
                            isClaude = false, working = false, directTyping = direct, hint = "Run a command…",
                            onToggleTyping = { direct = !direct }, covered = covered, waiting = waiting,
                            uploadFiles = upload,
                        )
                    }
                }
            }
        }
    }

    private fun picked() {
        rule.runOnIdle {
            pane.terminalAttachments.add(ChatAttachment(Uri.parse("content://example/photo"), "photo.png", 12, true))
        }
        rule.onNodeWithContentDescription("Cancel upload").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun uploadedPathsReplaceTheCurrentSelectionAndMoveTheCaret() {
        val result = CompletableDeferred<List<UploadedChatFile>>()
        pane.terminalDraft = "before old after"
        showAttachments { result.await() }
        picked()
        val message = rule.onNodeWithContentDescription("Message")
        message.performTextInputSelection(TextRange(7, 10))
        message.performTextInput("new")
        message.performTextInputSelection(TextRange(10, 6))
        result.complete(listOf(path, UploadedChatFile("/srv/note.txt", false)))
        rule.onNodeWithContentDescription("Attach files").assertIsDisplayed()
        message.performTextInput("more")
        assertEquals("before /srv/user\\ files/photo.png /srv/note.txt more after", pane.terminalDraft)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun uploadFollowsTypingModeAndPastesEachPathWithAPlainSpace() {
        val result = CompletableDeferred<List<UploadedChatFile>>()
        showAttachments { result.await() }
        val input = rule.onNodeWithTag("input")
        val height = input.getUnclippedBoundsInRoot().height
        picked()
        assertEquals(height, input.getUnclippedBoundsInRoot().height)
        rule.onNodeWithContentDescription("Type straight into the terminal").performClick()
        assertEquals(height, input.getUnclippedBoundsInRoot().height)
        rule.onNodeWithContentDescription("Cancel upload").assertIsDisplayed()
        attachmentControls.modifiers.ctrl = true
        attachmentControls.modifiers.lock(StickyKey.ALT)
        result.complete(listOf(path, UploadedChatFile("/srv/note.txt", false)))
        rule.onNodeWithContentDescription("Attach files").assertIsDisplayed()
        assertEquals(listOf("paste /srv/user\\ files/photo.png", "bytes 32", "paste /srv/note.txt", "bytes 32"), sent)
        assertTrue(attachmentControls.modifiers.ctrl)
        assertTrue(attachmentControls.modifiers.isLocked(StickyKey.ALT))
        assertEquals("", pane.terminalDraft)
    }

    @Test
    fun directTypingSavesUploadedPathsWhenAMenuOpens() {
        val result = CompletableDeferred<List<UploadedChatFile>>()
        direct = true
        showAttachments { result.await() }
        picked()
        rule.runOnIdle { attachmentInfo.value = ScreenInfo(prompt = permission) }
        result.complete(listOf(path))
        rule.onNodeWithContentDescription("Attach files").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Use the message box").performClick()
        rule.onNodeWithContentDescription("Attach files").assertIsEnabled()
        assertEquals("/srv/user\\ files/photo.png ", pane.terminalDraft)
        assertEquals("Uploaded paths are in the message box.", ShadowToast.getTextOfLatestToast())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun openingChatDoesNotCancelTheUploadAndPathsGoToTheMessageBox() {
        val result = CompletableDeferred<List<UploadedChatFile>>()
        direct = true
        showAttachments { result.await() }
        picked()
        rule.runOnIdle { pane.shown = true; covered = true }
        rule.waitForIdle()
        result.complete(listOf(path))
        rule.waitForIdle()
        assertEquals("/srv/user\\ files/photo.png ", pane.terminalDraft)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun unsafePathInABatchLeavesTheDraftAndTerminalAlone() {
        val result = CompletableDeferred<List<UploadedChatFile>>()
        direct = true
        showAttachments { result.await() }
        picked()
        result.complete(listOf(path, UploadedChatFile("/srv/unsafe;name", false)))
        rule.onNodeWithContentDescription("Attach files").assertIsEnabled()
        assertEquals("The upload path can’t be pasted safely.", ShadowToast.getTextOfLatestToast())
        assertTrue(sent.isEmpty())
        assertEquals("", pane.terminalDraft)
        assertTrue(pane.terminalAttachments.files.isEmpty())
    }

    @Test
    fun uploadFailureShowsTheReasonAndClearsOnlyTheTerminalAttachments() {
        val result = CompletableDeferred<List<UploadedChatFile>>()
        val chatFile = ChatAttachment(Uri.parse("content://example/chat"), "chat.txt", 12, false)
        pane.attachments.add(chatFile)
        showAttachments { result.await() }
        picked()
        result.completeExceptionally(IOException("Upload failed."))
        rule.onNodeWithContentDescription("Attach files").assertIsEnabled()
        assertEquals("Upload failed.", ShadowToast.getTextOfLatestToast())
        assertEquals(listOf(chatFile), pane.attachments.files)
        assertTrue(pane.terminalAttachments.files.isEmpty())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun cancelUploadDiscardsCameraFile() {
        val result = CompletableDeferred<List<UploadedChatFile>>()
        val camera = File.createTempFile("Photo-", ".jpg", ApplicationProvider.getApplicationContext<RexMobileApp>().cacheDir)
        var cancelled = false
        showAttachments { try { result.await() } finally { cancelled = true } }
        rule.runOnIdle {
            pane.terminalAttachments.add(ChatAttachment(Uri.parse("content://example/photo"), "photo.png", 12, true, camera))
        }
        rule.onNodeWithContentDescription("Cancel upload").performClick()
        rule.onNodeWithContentDescription("Attach files").assertIsEnabled()
        rule.waitUntil { !camera.exists() }
        assertTrue(cancelled)
        assertTrue(pane.terminalAttachments.files.isEmpty())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun leavingThePaneCancelsItsUpload() {
        val result = CompletableDeferred<List<UploadedChatFile>>()
        var cancelled = false
        showAttachments { try { result.await() } finally { cancelled = true } }
        picked()
        val other = PaneChatState().apply { terminalDraft = "different pane" }
        rule.runOnIdle { currentPane.value = other }
        rule.onNodeWithContentDescription("Attach files").assertIsEnabled()
        assertTrue(cancelled)
        assertEquals("different pane", other.terminalDraft)
        assertTrue(pane.terminalAttachments.files.isEmpty())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun pasteKeyUploadsAContentUriAndStillPastesText() {
        val context = ApplicationProvider.getApplicationContext<RexMobileApp>()
        val uri = Uri.parse("content://example/clipboard")
        val granted = AtomicBoolean(true)
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) {
            if (!granted.get()) throw SecurityException("Clipboard grant expired")
            "sample".byteInputStream()
        }
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        direct = true
        showAttachments { files ->
            granted.set(false)
            assertEquals("sample", files.single().open().bufferedReader().use { it.readText() })
            listOf(path)
        }
        val paste = rule.onNodeWithContentDescription("Paste").performScrollTo()
        clipboard.setPrimaryClip(ClipData.newRawUri("file", uri))
        paste.performClick()
        rule.waitUntil(5_000) { sent.size == 2 }
        clipboard.setPrimaryClip(ClipData.newPlainText("text", "hello"))
        paste.performClick()
        assertEquals(listOf("paste /srv/user\\ files/photo.png", "bytes 32", "paste hello"), sent)
    }

    @Test
    fun filePickerResultSurvivesMovingTheAttachButton() {
        val context = ApplicationProvider.getApplicationContext<RexMobileApp>()
        val uri = Uri.parse("content://example/picker")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { "picked file".byteInputStream() }
        var request = 0
        val picker = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?,
                ) {
                    request = requestCode
                }
            }
        }
        showAttachments(picker) { files ->
            assertEquals("picked file", files.single().open().bufferedReader().use { it.readText() })
            listOf(path)
        }
        rule.onNodeWithContentDescription("Attach files").performClick()
        rule.onNodeWithText("Files").performClick()
        rule.onNodeWithContentDescription("Attach files").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Type straight into the terminal").performClick()
        rule.runOnIdle { assertTrue(picker.activityResultRegistry.dispatchResult(request, listOf(uri))) }
        rule.waitUntil(5_000) { sent.size == 2 }
        assertEquals(listOf("paste /srv/user\\ files/photo.png", "bytes 32"), sent)
    }

    @Test
    fun attachMenuIsAvailableInTheMessageBoxDuringAPrompt() {
        attachmentInfo.value = ScreenInfo(prompt = permission)
        waiting = "Waiting for the connection…"
        showAttachments { error("No files picked") }
        val attach = rule.onNodeWithContentDescription("Attach files").assertIsNotEnabled()
        rule.runOnIdle { waiting = null }
        attach.assertIsEnabled().performClick()
        for (action in listOf("Camera", "Photos", "Files")) rule.onNodeWithText(action).assertIsDisplayed()
    }

}
