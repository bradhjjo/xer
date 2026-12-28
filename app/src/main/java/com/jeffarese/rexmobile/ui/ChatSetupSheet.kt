package com.jeffarese.rexmobile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.chat.ChatAvailability
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

internal const val CHAT_INSTALL_COMMAND =
    "curl -fsSL https://raw.githubusercontent.com/bradhjjo/xer/main/desktop/install.sh | sh"

/** How the install tab's program exits on a computer the feed can't run on. */
internal const val CHAT_UNSUPPORTED_EXIT = 86

/** What the install tab runs: anything but Linux stops before downloading. */
internal const val CHAT_INSTALL_SCRIPT = "[ \"\$(uname -s)\" = Linux ] || exit $CHAT_UNSUPPORTED_EXIT; $CHAT_INSTALL_COMMAND"

internal const val CHAT_LINUX_ONLY = "Chat works only with Linux hosts for now."

internal enum class ChatInstall { Ready, Failed, Unsupported }

/** Installs the chat feed, or starts one that stopped, as soon as it opens. It asks for a tap only to retry. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatSetupSheet(
    hostLabel: String,
    check: suspend () -> ChatAvailability,
    install: suspend () -> String,
    exited: (String) -> Boolean,
    unsupported: suspend (String) -> Boolean,
    onReady: () -> Unit,
    onUnsupported: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val ready by rememberUpdatedState(onReady)
    val statusCheck by rememberUpdatedState(check)
    val startInstall by rememberUpdatedState(install)
    val tabExited by rememberUpdatedState(exited)
    val tabUnsupported by rememberUpdatedState(unsupported)
    val rejected by rememberUpdatedState(onUnsupported)
    var linuxOnly by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var working by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }
    var canInstall by remember { mutableStateOf(true) }
    LaunchedEffect(attempt) {
        if (attempt == 0) {
            val status = statusCheck()
            if (status != ChatAvailability.NotInstalled) {
                working = false
                canInstall = status != ChatAvailability.UpdateRex
                failure = chatAvailabilityMessage(status)
                if (status == ChatAvailability.Ready) ready()
                return@LaunchedEffect
            }
        }
        try {
            val block = startInstall()
            val result = withTimeoutOrNull(90_000) {
                awaitChatInstall(statusCheck, exited = { tabExited(block) }, unsupported = { tabUnsupported(block) })
            }
            when (result) {
                ChatInstall.Ready -> ready()
                ChatInstall.Unsupported -> { linuxOnly = true; rejected() }
                else -> failure = "Check the Install chat tab for details, then try again."
            }
        } catch (_: TimeoutCancellationException) {
            failure = "The host didn’t confirm the install tab. Check Rex before retrying."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message ?: "Couldn’t open the install tab."
        } finally {
            working = false
        }
    }
    ChatModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Rex.surface, contentColor = Rex.text,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Set up chat", style = MaterialTheme.typography.headlineSmall)
            if (linuxOnly) {
                Text(CHAT_LINUX_ONLY, color = Rex.textDim)
                return@Column
            }
            Text("xer runs this command on $hostLabel to install or start the chat feed, which reads conversations and Usage.", color = Rex.textDim)
            SelectionContainer {
                Text(CHAT_INSTALL_COMMAND, modifier = Modifier.fillMaxWidth()
                    .background(Rex.surfaceHigh, RoundedCornerShape(12.dp)).padding(12.dp), fontFamily = FontFamily.Monospace)
            }
            failure?.let { Text(it, color = Rex.error) }
            Button(
                onClick = { working = true; failure = null; attempt++ },
                enabled = !working && canInstall,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Rex.accent),
            ) {
                Text(if (working) "Waiting for chat…" else "Retry on $hostLabel")
            }
            TextButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("xer chat install command", CHAT_INSTALL_COMMAND))
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Copy command", color = Rex.accent) }
        }
    }
}

internal suspend fun awaitChatInstall(
    check: suspend () -> ChatAvailability,
    exited: () -> Boolean,
    unsupported: suspend () -> Boolean,
    wait: suspend () -> Unit = { delay(2_000) },
): ChatInstall {
    var checksAfterExit = 0
    while (true) {
        if (check() == ChatAvailability.Ready) return ChatInstall.Ready
        if (unsupported()) return ChatInstall.Unsupported
        if (exited() && ++checksAfterExit >= 3) return ChatInstall.Failed
        wait()
    }
}
