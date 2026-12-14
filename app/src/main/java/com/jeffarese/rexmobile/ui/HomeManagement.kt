package com.jeffarese.rexmobile.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.rex.RexCallException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch

// Close can remove its own row or screen before Rex answers. Keep the work and its Undo above navigation.
internal class ManagementFeedback(val scope: CoroutineScope) {
    val snackbar = SnackbarHostState()

    fun showClose(context: Context, message: String, undoOn: HostConnection?) {
        scope.launch {
            // Rex undoes the latest close for this client, not the one named in an older snackbar.
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, actionLabel = undoOn?.let { "Undo" }, duration = SnackbarDuration.Short)
            if (undoOn != null && result == SnackbarResult.ActionPerformed) {
                attempt(context, undoOn, "undo the close") { undoOn.undoClose() }
            }
        }
    }
}

internal val LocalManagementFeedback = compositionLocalOf<ManagementFeedback?> { null }

@Composable
internal fun ManagementSnackbarHost(feedback: ManagementFeedback, modifier: Modifier = Modifier) {
    SnackbarHost(feedback.snackbar, modifier) {
        Snackbar(it, containerColor = Rex.surfaceHigh, contentColor = Rex.text, actionColor = Rex.accent)
    }
}

internal suspend fun renameSession(context: Context, conn: HostConnection, sessionId: String, label: String) {
    attempt(context, conn, "rename the session") { conn.setSessionLabel(sessionId, label) }
}

internal suspend fun closeSession(context: Context, model: AppModel, feedback: ManagementFeedback, conn: HostConnection, sessionId: String) {
    val windows = conn.state.value.views[sessionId]?.windows
    if (attempt(context, conn, "close the session") { conn.destroySession(sessionId, undoable = true) } != null) {
        windows.orEmpty().forEach { w -> w.terminalBlocks.forEach { model.dropTerminal(conn, it.blockId) } }
        // Rex can't undo destroying a session with no windows.
        feedback.showClose(context, "Session closed", undoOn = conn.takeUnless { windows?.isEmpty() == true })
    }
}

@Composable
internal fun CloseManagementDialog(kind: String, host: String, onDismiss: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Close this $kind?") },
        text = { Text("Its programs will be ended on $host.") },
        confirmButton = { TextButton(onClick = onClose) { Text("Close", color = Rex.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Runs [call] against [conn]. When it fails or comes back empty, a toast says so, such as "Couldn't open a
 * tab on Studio: not connected", and the result is null.
 */
internal suspend fun <T : Any> attempt(context: Context, conn: HostConnection, what: String, call: suspend () -> T?): T? {
    val failure: Throwable? = try {
        val result = call()
        if (result != null) return result
        null
    } catch (e: TimeoutCancellationException) {
        e
    } catch (e: CancellationException) {
        // Home went away while waiting: there's no one to tell.
        throw e
    } catch (e: Exception) {
        e
    }
    val reason = failureReason(failure, conn.state.value.status)
    Toast.makeText(context, "Couldn't $what on ${conn.config.label}" + (reason?.let { ": $it" } ?: ""), Toast.LENGTH_SHORT).show()
    return null
}

/** Why a call to a host failed, in a few words, or null when there's nothing more to say. */
internal fun failureReason(e: Throwable?, status: ConnStatus): String? = when {
    // Calls wait for the host to come online, so a host that isn't is the reason whatever the exception.
    status != ConnStatus.ONLINE -> "not connected"
    e is TimeoutCancellationException -> "no answer"
    e is RexCallException -> e.error.message.ifBlank { null }
    else -> e?.message?.ifBlank { null }
}
