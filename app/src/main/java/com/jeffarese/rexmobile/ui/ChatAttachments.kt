package com.jeffarese.rexmobile.ui

import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.HorizontalDivider
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.FileProvider
import com.jeffarese.rexmobile.rex.TerminalUploadFile
import com.jeffarese.rexmobile.terminal.ChatSendProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

internal const val MAX_CHAT_ATTACHMENTS = 10
internal const val MAX_CHAT_ATTACHMENT_BYTES = 25_000_000L
private const val CAMERA_MAX_AGE_MS = 24 * 60 * 60 * 1000L
private val cameraCleanup = CoroutineScope(Dispatchers.IO)

private fun discardAttachmentFile(file: File?) {
    if (file != null) cameraCleanup.launch { runCatching { file.delete() } }
}

internal fun cleanOldCameraFiles(directory: File, now: Long, retained: Set<File> = emptySet()) {
    directory.listFiles()?.forEach { file ->
        if (file !in retained && file.name.startsWith("Photo-") && file.extension == "jpg" &&
            file.isFile && file.lastModified() < now - CAMERA_MAX_AGE_MS
        ) file.delete()
    }
}

internal fun attachmentLimitProblem(count: Int, size: Long, name: String): String? = when {
    count >= MAX_CHAT_ATTACHMENTS -> "Attach up to 10 files."
    size > MAX_CHAT_ATTACHMENT_BYTES -> "$name is larger than 25 MB."
    else -> null
}

internal data class ChatAttachment(
    val uri: Uri,
    val name: String,
    val size: Long,
    val image: Boolean,
    val cameraFile: File? = null,
    val clipboardCopy: File? = null,
) {
    val chipKey: String = UUID.randomUUID().toString()

    fun discard() {
        discardAttachmentFile(cameraFile)
        discardAttachmentFile(clipboardCopy)
    }

    // Keep the provider's display name on the chip; sanitize separately for the server.
    fun upload(resolver: ContentResolver) = TerminalUploadFile(name, size, {
        clipboardCopy?.inputStream() ?: resolver.openInputStream(uri) ?: throw IOException("Can’t open $name.")
    }, image = image)
}

internal class ChatAttachmentDraft {
    var files by mutableStateOf(emptyList<ChatAttachment>())
        private set
    var uploading by mutableStateOf(false)
        private set
    // Input may already be empty because the agent accepted Enter before its reply was lost.
    var submissionUnconfirmed by mutableStateOf(false)
        private set
    var picking by mutableStateOf(false)
    var menu by mutableStateOf(false)
    var pendingCamera: File? = null
    private var job: Job? = null

    fun allowSendingAgain() {
        submissionUnconfirmed = false
    }

    fun launchSend(scope: CoroutineScope, send: suspend () -> Unit) {
        if (submissionUnconfirmed || job?.isActive == true) return
        job = scope.launch { send() }
    }

    fun add(attachment: ChatAttachment): String? {
        val problem = attachmentLimitProblem(files.size, attachment.size, attachment.name)
        if (problem == null) files = files + attachment else attachment.discard()
        return problem
    }

    fun remove(attachment: ChatAttachment) {
        files = files.filterNot { it === attachment }
        attachment.discard()
    }

    fun closeComposer() {
        job?.cancel()
        job = null
        closePicker()
    }

    fun closePicker() {
        discardAttachmentFile(pendingCamera)
        pendingCamera = null
        menu = false
        picking = false
    }

    /** Terminal uploads consume the picker batch even if cancelled or unsuccessful. */
    suspend fun uploadTerminal(upload: suspend (List<ChatAttachment>) -> Unit) {
        uploading = true
        try {
            upload(files)
        } finally {
            clearFiles()
            uploading = false
        }
    }

    fun clearFiles() {
        files.forEach(ChatAttachment::discard)
        files = emptyList()
    }

    suspend fun send(
        pane: PaneChatState,
        check: () -> String?,
        command: String? = null,
        onSubmitted: () -> Unit = {},
        /** Returns once the pane can take input, or after a while when it still can't. */
        awaitReady: suspend () -> Unit = {},
        uploadAndSend: suspend (List<ChatAttachment>, String, (ChatSendProgress) -> Unit) -> Unit,
    ): Boolean {
        if (uploading || picking || submissionUnconfirmed || (command == null && files.isEmpty() && pane.draft.isBlank())) return false
        pane.error = null
        uploading = true
        try {
            awaitReady()
            pane.error = check()
        } finally {
            uploading = false
        }
        if (pane.error != null) return false
        uploading = true
        var pasteAcknowledged: Boolean? = null
        var progress: ChatSendProgress? = null
        var submitted = false
        fun finish() {
            submitted = true
            if (command == null) {
                clearFiles()
                pane.draft = ""
            }
        }
        try {
            uploadAndSend(if (command == null) files else emptyList(), command ?: pane.draft) {
                progress = it
                when (it) {
                    ChatSendProgress.PASTING -> if (pasteAcknowledged == null) pasteAcknowledged = false
                    ChatSendProgress.PASTED -> pasteAcknowledged = true
                    else -> Unit
                }
            }
            finish()
            return true
        } catch (e: Exception) {
            if (progress == ChatSendProgress.SUBMITTED) {
                // The ACK can arrive just before the composer scope is cancelled on a pane switch.
                finish()
            } else {
                submissionUnconfirmed = progress == ChatSendProgress.SUBMITTING
                val error = when (e) {
                    is TimeoutCancellationException -> if (command == null) "The send timed out." else "The command timed out."
                    is CancellationException -> "Chat send cancelled."
                    else -> e.message ?: if (command == null) "Couldn’t send the message." else "Couldn’t send the command."
                }
                pane.error = error + when {
                    submissionUnconfirmed -> ""
                    pasteAcknowledged == true -> " Some or all of the message was pasted. Check Terminal view before retrying."
                    pasteAcknowledged == false -> " The message may have been pasted. Check Terminal view before retrying."
                    else -> ""
                }
            }
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            return progress == ChatSendProgress.SUBMITTED
        } finally {
            uploading = false
            if (submitted) onSubmitted()
        }
    }
}

private fun readAttachment(
    resolver: ContentResolver, uri: Uri, camera: File?, clipboardCopy: File? = null,
): ChatAttachment {
    var name = camera?.name ?: "Attachment"
    var size = camera?.length() ?: -1L
    if (camera != null && size == 0L) throw IOException("The camera did not save a photo.")
    if (camera == null) resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
        if (it.moveToFirst()) {
            it.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { index -> index >= 0 }?.let { index ->
                name = it.getString(index)?.takeUnless(String::isBlank) ?: name
            }
            it.getColumnIndex(OpenableColumns.SIZE).takeIf { index -> index >= 0 && !it.isNull(index) }?.let { index ->
                size = it.getLong(index)
            }
        }
    }
    if (size < 0 || clipboardCopy != null && size <= MAX_CHAT_ATTACHMENT_BYTES) {
        // Providers may omit SIZE. Read only far enough to catch an oversized file.
        size = resolver.openInputStream(uri)?.use { input ->
            clipboardCopy?.outputStream().use { output ->
                var total = 0L
                val bytes = ByteArray(64 * 1024)
                while (total <= MAX_CHAT_ATTACHMENT_BYTES) {
                    val count = input.read(bytes, 0, minOf(bytes.size.toLong(), MAX_CHAT_ATTACHMENT_BYTES + 1 - total).toInt())
                    if (count < 0) break
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    output?.write(bytes, 0, count)
                    total += count
                }
                total
            }
        } ?: throw IOException("Can’t open $name.")
    }
    val image = camera != null || resolver.getType(uri)?.startsWith("image/") == true
    return ChatAttachment(uri, name, size, image, camera, clipboardCopy)
}

/** Read picker results while their grants are still available. */
private suspend fun ChatAttachmentDraft.readPicked(
    resolver: ContentResolver, uris: List<Uri>, camera: File? = null,
    current: () -> Boolean, reportError: (String?) -> Unit,
) {
    for (uri in uris) {
        val limit = attachmentLimitProblem(files.size, 0, "")
        if (limit != null) {
            reportError(limit)
            break
        }
        try {
            val file = runInterruptible(Dispatchers.IO) { readAttachment(resolver, uri, camera) }
            if (!current()) break
            add(file)?.let(reportError)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            reportError("Couldn’t read the selected attachment.")
        }
    }
}

/** Copy under the clipboard grant so a later clipboard change can't interrupt the upload. */
internal suspend fun ChatAttachmentDraft.readClipboard(
    context: Context, uri: Uri, reportError: (String?) -> Unit,
) {
    var copy: File? = null
    try {
        val file = runInterruptible(Dispatchers.IO) {
            val local = File.createTempFile("Pasted-", ".attachment", context.cacheDir).also { copy = it }
            readAttachment(context.contentResolver, uri, camera = null, clipboardCopy = local)
        }
        val problem = add(file)
        copy = null
        problem?.let(reportError)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        reportError("Couldn’t read the clipboard attachment.")
    } finally {
        discardAttachmentFile(copy)
    }
}

@Composable
internal fun rememberChatAttachmentDraft(pane: PaneChatState): ChatAttachmentDraft {
    val context = LocalContext.current
    val draft = pane.attachments
    LaunchedEffect(draft, pane.shown) {
        if (pane.shown) {
            val retained = pane.store?.retainedCameraFiles().orEmpty()
            withContext(Dispatchers.IO) {
                runCatching { cleanOldCameraFiles(File(context.cacheDir, "chat-camera"), System.currentTimeMillis(), retained) }
            }
        }
    }
    DisposableEffect(draft, pane.shown) { onDispose(draft::closeComposer) }
    return draft
}

@Composable
internal fun AttachmentMenu(
    pane: PaneChatState, draft: ChatAttachmentDraft, active: Boolean,
    connector: (() -> Unit)? = null, connectorEnabled: Boolean = false,
    permission: (() -> Unit)? = null, permissionLabel: String? = null, permissionWarning: Boolean = false,
    reportError: (String?) -> Unit = { pane.error = it },
    followChatVisibility: Boolean = true, button: @Composable () -> Unit,
) = key(pane, pane.shown.takeIf { followChatVisibility }, active) {
    if (active) ActiveAttachmentMenu(
        draft, connector, connectorEnabled, permission, permissionLabel, permissionWarning,
        reportError, isCurrent = if (followChatVisibility) {
            val shown = pane.shown
            { pane.shown == shown }
        } else ({ true }), button = button,
    ) else button()
}

private class AttachmentPickerRequest {
    var awaitingResult = false
    var closed = false
}

@Composable
private fun ActiveAttachmentMenu(
    draft: ChatAttachmentDraft, connector: (() -> Unit)?, connectorEnabled: Boolean,
    permission: (() -> Unit)?, permissionLabel: String?, permissionWarning: Boolean,
    reportError: (String?) -> Unit, isCurrent: () -> Boolean, button: @Composable () -> Unit,
) {
    val request = remember { AttachmentPickerRequest() }
    var managing by remember { mutableStateOf(false) }
    DisposableEffect(request) {
        onDispose {
            request.closed = true
            draft.closePicker()
        }
    }
    fun current() = !request.closed && isCurrent()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resolver = context.contentResolver
    val keyboard = LocalSoftwareKeyboardController.current
    fun picked(uris: List<Uri>, camera: File? = null) {
        if (!current()) return
        if (uris.isEmpty()) {
            discardAttachmentFile(camera)
            draft.picking = false
            return
        }
        draft.picking = true
        scope.launch {
            try {
                reportError(null)
                draft.readPicked(resolver, uris, camera, ::current, reportError)
            } finally {
                if (camera != null && draft.files.none { it.cameraFile == camera }) discardAttachmentFile(camera)
                if (current()) draft.picking = false
            }
        }
    }
    fun takeResult(): Boolean {
        if (!current() || !request.awaitingResult) return false
        request.awaitingResult = false
        return true
    }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_CHAT_ATTACHMENTS)) {
        if (takeResult()) picked(it)
    }
    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (takeResult()) picked(it)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (!takeResult()) return@rememberLauncherForActivityResult
        val file = draft.pendingCamera
        draft.pendingCamera = null
        if (ok && file != null) picked(listOf(cameraUri(context, file)), file)
        else picked(emptyList(), file)
    }
    fun launchPicker(action: suspend () -> Unit) {
        draft.menu = false
        if (!current() || draft.uploading || draft.picking) return
        val problem = attachmentLimitProblem(draft.files.size, 0, "")
        if (problem != null) {
            reportError(problem)
            return
        }
        draft.picking = true
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (current()) {
                    request.awaitingResult = false
                    draft.closePicker()
                    reportError("Couldn’t open the attachment picker.")
                }
            }
        }
    }
    Box {
        button()
        if (draft.menu) AttachmentPopup(
            count = draft.files.size,
            connector = connector?.let { { draft.menu = false; it() } },
            connectorEnabled = connectorEnabled,
            permission = permission?.let { { draft.menu = false; it() } },
            permissionLabel = permissionLabel,
            permissionWarning = permissionWarning,
            onDismiss = { draft.menu = false },
            onManage = { draft.menu = false; keyboard?.hide(); managing = true },
            onCamera = {
                launchPicker {
                    var created: File? = null
                    var launched = false
                    try {
                        val file = withContext(Dispatchers.IO) {
                            val directory = File(context.cacheDir, "chat-camera").apply { mkdirs() }
                            File.createTempFile("Photo-", ".jpg", directory).also { created = it }
                        }
                        if (current()) {
                            draft.pendingCamera = file
                            request.awaitingResult = true
                            camera.launch(cameraUri(context, file))
                            launched = true
                        }
                    } finally {
                        if (!launched) {
                            discardAttachmentFile(created)
                            if (current()) {
                                draft.pendingCamera = null
                                draft.picking = false
                            }
                        }
                    }
                }
            },
            onPhotos = {
                launchPicker {
                    request.awaitingResult = true
                    photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            },
            onFiles = { launchPicker {
                request.awaitingResult = true
                documents.launch(arrayOf("*/*"))
            } },
        )
    }
    if (managing) AttachmentDetails(draft, onDismiss = { managing = false })
}

@Composable
private fun AttachmentPopup(
    count: Int, connector: (() -> Unit)?, connectorEnabled: Boolean,
    permission: (() -> Unit)?, permissionLabel: String?, permissionWarning: Boolean, onDismiss: () -> Unit, onManage: () -> Unit,
    onCamera: () -> Unit, onPhotos: () -> Unit, onFiles: () -> Unit,
) {
    val density = LocalDensity.current
    val ime = WindowInsets.ime.getBottom(density)
    val direction = LocalLayoutDirection.current
    val root = LocalView.current.rootView
    var window by remember(root) { mutableStateOf(IntSize(root.width, root.height)) }
    DisposableEffect(root) {
        val listener = View.OnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            window = IntSize(right - left, bottom - top)
        }
        root.addOnLayoutChangeListener(listener)
        onDispose { root.removeOnLayoutChangeListener(listener) }
    }
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val gap = with(density) { 4.dp.roundToPx() }
    val safe = IntRect(
        bars.getLeft(density, direction) + gap, bars.getTop(density) + gap,
        window.width - bars.getRight(density, direction) - gap, window.height - bars.getBottom(density) - gap,
    )
    // Keep a typing keyboard in place. With touch exploration, move focus into the menu.
    val explore = LocalContext.current.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
    val properties = remember(explore) {
        PopupProperties(focusable = explore, dismissOnBackPress = explore, clippingEnabled = ime == 0 || explore)
    }
    BackHandler(enabled = !explore, onBack = onDismiss)
    val position = remember(safe, density, direction) {
        object : PopupPositionProvider {
            private var origin: IntOffset? = null

            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                origin?.let { return it }
                // Hold the placement when Back dismisses the IME before reaching the activity.
                return attachmentMenuOffset(anchorBounds, safe, popupContentSize, layoutDirection, ime > 0, gap)
                    .also { origin = it }
            }
        }
    }
    Popup(popupPositionProvider = position, onDismissRequest = onDismiss, properties = properties) {
        val shape = RoundedCornerShape(20.dp)
        val menuWidth = if (density.fontScale >= 1.4f) 300.dp else 230.dp
        Column(Modifier.widthIn(max = with(density) { safe.width.coerceAtLeast(1).toDp() }).width(menuWidth)
            .heightIn(max = with(density) { safe.height.coerceAtLeast(1).toDp() })
            .clip(shape).background(ChatLook.menu)
            .border(1.dp, ChatLook.composerEdge, shape).padding(vertical = 6.dp)
            .verticalScroll(rememberScrollState())) {
            if (count > 0) DropdownMenuItem(
                text = { Text("Manage attachments ($count)", color = ChatLook.text) }, onClick = onManage,
            )
            if (count >= MAX_CHAT_ATTACHMENTS) Text("Attachment limit reached ($MAX_CHAT_ATTACHMENTS)",
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = ChatLook.muted)
            val canAdd = count < MAX_CHAT_ATTACHMENTS
            AttachmentMenuItem("Camera", Icons.Outlined.PhotoCamera, canAdd, onCamera)
            AttachmentMenuItem("Photos", Icons.Outlined.Image, canAdd, onPhotos)
            AttachmentMenuItem("Files", Icons.Outlined.UploadFile, canAdd, onFiles)
            if (connector != null || permission != null) {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = ChatLook.icon.copy(alpha = 0.3f))
                if (connector != null) AttachmentMenuItem("Connectors", Icons.Outlined.Extension, connectorEnabled, connector)
                if (permission != null) AttachmentMenuItem(
                    "Permission", if (permissionWarning) ChatWarning else Icons.Outlined.Shield,
                    enabled = true, onClick = permission, subtitle = permissionLabel,
                )
            }
        }
    }
}

internal fun attachmentMenuOffset(
    anchor: IntRect, safe: IntRect, menu: IntSize, direction: LayoutDirection, overIme: Boolean, gap: Int,
): IntOffset {
    val start = if (direction == LayoutDirection.Ltr) anchor.left else anchor.right - menu.width
    val top = if (overIme) anchor.top else anchor.top - menu.height - gap
    return IntOffset(
        start.coerceIn(safe.left, maxOf(safe.left, safe.right - menu.width)),
        top.coerceIn(safe.top, maxOf(safe.top, safe.bottom - menu.height)),
    )
}

@Composable
private fun AttachmentMenuItem(
    label: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit, subtitle: String? = null,
) {
    DropdownMenuItem(
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(18.dp), tint = ChatLook.text)
                Column {
                    Text(label, style = ChatLook.body.copy(fontSize = 16.sp))
                    subtitle?.let { Text(it, color = ChatLook.muted, fontSize = 12.sp, lineHeight = 15.sp) }
                }
            }
        },
        contentPadding = PaddingValues(horizontal = 16.dp),
        enabled = enabled, onClick = onClick,
    )
}

@Composable
private fun AttachmentDetails(draft: ChatAttachmentDraft, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Attachments (${draft.files.size}/$MAX_CHAT_ATTACHMENTS)") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (draft.files.isEmpty()) Text("No attachments in this draft.")
                draft.files.forEach { attachment ->
                    key(attachment.chipKey) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(attachment.name)
                                Text(Formatter.formatFileSize(context, attachment.size), color = ChatLook.muted)
                            }
                            Box(Modifier.size(48.dp).clickable(enabled = !draft.uploading && !draft.picking,
                                onClickLabel = "Remove ${attachment.name}") { draft.remove(attachment) },
                                contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.Close, "Remove ${attachment.name}", Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

private fun cameraUri(context: android.content.Context, file: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.chat-attachments", file)

@Composable
internal fun AttachmentChips(
    draft: ChatAttachmentDraft,
    enabled: Boolean,
    readOnly: Boolean = false,
    loadThumbnail: suspend (ContentResolver, Uri) -> ImageBitmap? = ::attachmentThumbnail,
) {
    if (draft.files.isEmpty()) return
    LazyRow(Modifier.fillMaxWidth().padding(bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
        userScrollEnabled = !readOnly) {
        items(draft.files, key = ChatAttachment::chipKey) { attachment ->
            val context = LocalContext.current
            val onRemove = if (readOnly) null else { { draft.remove(attachment) } }
            val canRemove = enabled && !draft.uploading && !draft.picking
            if (attachment.image) {
                ComposerImageAttachment(attachment, canRemove, onRemove, loadThumbnail)
                return@items
            }
            val shape = RoundedCornerShape(12.dp)
            Row(Modifier.clip(shape).background(ChatLook.composer).border(1.dp, ChatLook.composerEdge, shape)
                .padding(start = 8.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.widthIn(max = 135.dp)) {
                    Text(attachment.name, color = ChatLook.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Formatter.formatFileSize(context, attachment.size), color = ChatLook.composerHint, fontSize = 11.sp)
                }
                Box(Modifier.size(48.dp).then(if (onRemove == null) Modifier else Modifier.clickable(enabled = canRemove,
                    onClickLabel = "Remove ${attachment.name}", onClick = onRemove)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, if (readOnly) null else "Remove ${attachment.name}", Modifier.size(16.dp), tint = ChatLook.text)
                }
            }
        }
    }
    if (draft.uploading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 5.dp), color = ChatLook.text)
}
