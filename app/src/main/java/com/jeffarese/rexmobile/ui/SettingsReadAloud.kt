package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.tts.InstallPhase
import com.jeffarese.rexmobile.tts.MODEL_LICENSE_ASSET
import com.jeffarese.rexmobile.tts.MODEL_REVISION
import com.jeffarese.rexmobile.tts.modelBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.jeffarese.rexmobile.model.AppModel
import androidx.compose.material3.TextButton

@Composable
internal fun ReadAloudSettings(model: AppModel) {
    val context = LocalContext.current
    val store = model.supertonic
    val settings = model.settings
    val state by store.state.collectOnMain()
    val revision by settings.acceptedSupertonicLicense.flow.collectOnMain()
    val preferred by settings.preferSupertonic.flow.collectOnMain()
    val accepted = revision == MODEL_REVISION
    var showLicense by rememberSaveable { mutableStateOf(false) }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    var downloadAfterAccept by rememberSaveable { mutableStateOf(false) }
    var license by remember { mutableStateOf<String?>(null) }
    var licenseError by remember { mutableStateOf(false) }
    LaunchedEffect(showLicense) {
        if (showLicense && license == null) {
            licenseError = false
            license = withContext(Dispatchers.IO) {
                runCatching { context.assets.open(MODEL_LICENSE_ASSET).bufferedReader().use { it.readText() } }.getOrNull()
            }
            licenseError = license == null
        }
    }
    Card {
        SettingRow("Supertonic 3 · synthetic voice", "Optional M1 voice from Hugging Face · 399 MB. Works offline after download. xer uses a local system voice when Supertonic is unavailable.")
        Divider()
        SettingRow("Model license · OpenRAIL-M", if (accepted) "Accepted for this revision" else "Review and accept before use", onClick = {
            downloadAfterAccept = false
            showLicense = true
        }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textDim) }
        Divider()
        when (state.phase) {
            InstallPhase.CHECKING -> SettingRow("Checking model", null)
            InstallPhase.DELETING -> SettingRow("Deleting model", null)
            InstallPhase.MISSING, InstallPhase.PAUSED -> {
                val paused = state.phase == InstallPhase.PAUSED
                SettingRow(if (paused) "Resume download" else "Download · 399 MB",
                    if (paused) "${state.bytes / 1_000_000} MB saved · may use mobile data" else "Wi-Fi or mobile data", onClick = {
                        if (accepted) store.download() else { downloadAfterAccept = true; showLicense = true }
                    }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textDim) }
                if (paused) {
                    Divider()
                    SettingRow("Delete partial download", null, onClick = { showDelete = true })
                }
            }
            InstallPhase.DOWNLOADING, InstallPhase.VERIFYING -> {
                val progress = (state.bytes.toFloat() / modelBytes).coerceIn(0f, 1f)
                SettingRow(if (state.phase == InstallPhase.VERIFYING) "Verifying model" else "Downloading model",
                    "${state.bytes / 1_000_000} / 399 MB · ${(progress * 100).toInt()}%")
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                SettingRow("Pause download", null, onClick = store::pause)
            }
            InstallPhase.READY -> {
                if (accepted) {
                    ChoiceRow("Engine", preferred, listOf(true, false), label = { if (it) "Supertonic" else "System voice" }) {
                        settings.preferSupertonic.value = it
                        model.readAloud.stop()
                    }
                    Divider()
                }
                SettingRow("Delete model", "Free model storage and return to the system voice", onClick = { showDelete = true })
            }
        }
        state.error?.let { SettingRow(it, null) }
    }
    if (showLicense) AlertDialog(
        onDismissRequest = { showLicense = false },
        title = { Text("Supertonic 3 model license") },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                Text("By accepting, you agree to the model license and its use restrictions (Attachment A).", fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(12.dp))
                Text(license ?: if (licenseError) "Could not open the license" else "Loading license…")
            }
        },
        confirmButton = {
            if (!accepted) TextButton(enabled = license != null, onClick = {
                settings.acceptedSupertonicLicense.value = MODEL_REVISION
                showLicense = false
                if (downloadAfterAccept) store.download()
            }) { Text(if (downloadAfterAccept) "Accept & download" else "Accept license") }
        },
        dismissButton = { TextButton(onClick = { showLicense = false }) { Text(if (accepted) "Close" else "Cancel") } },
    )
    if (showDelete) AlertDialog(
        onDismissRequest = { showDelete = false },
        title = { Text("Delete Supertonic 3?") },
        text = { Text("xer will remove the downloaded files. Read aloud will use a local system voice.") },
        confirmButton = { TextButton(onClick = { showDelete = false; store.delete { model.readAloud.stop() } }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Cancel") } },
    )
}
