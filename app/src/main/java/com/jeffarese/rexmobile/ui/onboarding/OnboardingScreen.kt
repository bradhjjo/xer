package com.jeffarese.rexmobile.ui.onboarding

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as SystemSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.jeffarese.rexmobile.ui.collectOnMain
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.R
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.ui.Motion
import com.jeffarese.rexmobile.ui.HostEditor
import com.jeffarese.rexmobile.ui.PairingScanner
import com.jeffarese.rexmobile.ui.Rex
import com.jeffarese.rexmobile.ui.readableWidth
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.launch

/** For a host's address: a URL keyboard with nothing corrected, moving on to the name. Hosts' dialog uses it too. */
val AddressKeyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false)

internal const val TAILSCALE_PLAY = "https://play.google.com/store/apps/details?id=com.tailscale.ipn"

/** Start with the shortest route to a connection; the guide is a separate path. */
@Composable
fun OnboardingScreen(model: AppModel, onDone: () -> Unit) = OnboardingFlow(model, onDone)

@Composable
internal fun OnboardingFlow(model: AppModel, onDone: () -> Unit, scanner: PairingScanner = ::scanPairingCode) {
    var page by rememberSaveable { mutableIntStateOf(WELCOME) }
    var scannedAddress by rememberSaveable { mutableStateOf("") }
    var scanNumber by rememberSaveable { mutableIntStateOf(0) }
    var hostAdded by rememberSaveable { mutableStateOf(false) }
    var scanProgress by remember { mutableStateOf<String?>(null) }
    var scanProblem by rememberSaveable { mutableStateOf<String?>(null) }
    val drafts = rememberSaveableStateHolder()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun back() {
        if (hostAdded) onDone()
        else page = if (page == GUIDED_ADDRESS) GUIDE else WELCOME
    }
    fun onAdded() {
        hostAdded = true
        if (model.settings.watchInBackground.value) onDone() else page = NOTIFY
    }
    BackHandler(enabled = page != WELCOME) { back() }

    Column(Modifier.fillMaxSize().background(Rex.bg).safeDrawingPadding().imePadding().readableWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (page != WELCOME && !hostAdded) {
                IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Rex.text) }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDone) { Text("Skip", color = Rex.textDim) }
        }
        AnimatedContent(
            targetState = page,
            contentKey = { if (it == GUIDED_ADDRESS) MANUAL_ADDRESS else it },
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(Motion.PUSH_MS, easing = FastOutSlowInEasing)) { dir * it / 4 } +
                    fadeIn(tween(Motion.ENTER_MS, easing = FastOutSlowInEasing))) togetherWith fadeOut(Motion.fade())
            },
            label = "onboarding",
            modifier = Modifier.weight(1f),
        ) { target ->
            when (target) {
                WELCOME -> WelcomeStep(
                    scanProgress = scanProgress,
                    scanProblem = scanProblem,
                    onScan = {
                        if (page == WELCOME && scanProgress == null) {
                            scanProgress = "Checking scanner…"
                            scanProblem = null
                            scope.launch {
                                try {
                                    scanner(context, { scanProgress = it }, { url ->
                                        if (page == WELCOME) {
                                            if (scanNumber > 0) drafts.removeState("scan-$scanNumber")
                                            scannedAddress = url
                                            scanNumber++
                                            page = SCANNED_ADDRESS
                                        }
                                    }, { scanProblem = it })
                                } finally { scanProgress = null }
                            }
                        }
                    },
                    onManual = { page = MANUAL_ADDRESS },
                    onGuide = { page = GUIDE },
                )
                GUIDE -> MacStep(onNext = { page = GUIDED_ADDRESS })
                NOTIFY -> NotifyStep(model, onDone)
                else -> drafts.SaveableStateProvider(if (target == SCANNED_ADDRESS) "scan-$scanNumber" else "manual") {
                    HostEditor(
                        model, initialAddress = if (target == SCANNED_ADDRESS) scannedAddress else "",
                        onboarding = true, scanner = scanner, onCommitted = { hostAdded = true }, onSaved = ::onAdded,
                    )
                }
            }
        }
    }
}

private const val WELCOME = 0
private const val GUIDE = 1
private const val MANUAL_ADDRESS = 2
private const val GUIDED_ADDRESS = 3
private const val SCANNED_ADDRESS = 4
private const val NOTIFY = 5

/** Keep long copy and its action reachable even when the screen has little vertical room. */
@Composable
private fun StepLayout(action: String, onAction: () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        content()
        Button(
            onClick = onAction,
            colors = ButtonDefaults.buttonColors(containerColor = Rex.accent),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).heightIn(min = 50.dp),
        ) {
            AnimatedContent(action, transitionSpec = { Motion.crossFade() }, label = "step-action") { label ->
                Text(label, fontSize = 16.sp)
            }
        }
    }
}

@Composable
private fun WelcomeStep(
    scanProgress: String?,
    scanProblem: String?,
    onScan: () -> Unit,
    onManual: () -> Unit,
    onGuide: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Image(painterResource(R.drawable.xer_mark), contentDescription = null, modifier = Modifier.size(56.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Connect to Rex", style = MaterialTheme.typography.headlineMedium, color = Rex.text)
            Text("Open your terminals and follow your agents from this phone.", color = Rex.textDim, style = MaterialTheme.typography.bodyLarge)
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Rex.surface).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Already have a Rex server?", color = Rex.text, fontWeight = FontWeight.Medium)
            Text("Scan the QR from rex server tailscale pair, or use the address in Rex’s Server settings.", color = Rex.textDim)
            Button(
                onClick = onScan, enabled = scanProgress == null,
                colors = ButtonDefaults.buttonColors(containerColor = Rex.accent),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Icon(Icons.Outlined.QrCodeScanner, null)
                Spacer(Modifier.width(8.dp))
                Text(scanProgress ?: "Scan pairing code")
            }
            OutlinedButton(
                onClick = onManual, enabled = scanProgress == null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Enter address", color = Rex.text) }
            scanProblem?.let { message ->
                Text(message, color = Rex.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Rex.surface).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("New to Rex pairing?", color = Rex.text, fontWeight = FontWeight.Medium)
            Text("See what to turn on in Rex and how to find your pairing code.", color = Rex.textDim)
            OutlinedButton(
                onClick = onGuide, enabled = scanProgress == null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Set up Rex on your computer", color = Rex.accent) }
        }
    }
}

@Composable
private fun MacStep(onNext: () -> Unit) {
    val context = LocalContext.current
    StepLayout("I've done this", onNext) {
        Text("Set up your Rex server", style = MaterialTheme.typography.headlineMedium, color = Rex.text)
        Text("This guide uses Rex’s built-in Tailscale serving. Already serving on a local network? You can enter that address instead.", color = Rex.textDim)
        SetupCard(1, "Turn on Serve over Tailscale") {
            Text(
                "In Rex on your computer, open Settings, then Server. The first time, finish signing in to Tailscale in your browser.",
                color = Rex.textDim, fontSize = 14.sp, lineHeight = 20.sp,
            )
            Command("rex server tailscale on", "also works, until the server restarts")
        }
        SetupCard(2, "Connect this phone to Tailscale") {
            Text(
                "Install Tailscale here and sign in to the same tailnet. Use the server's Tailscale account, " +
                    "unless Limit access to your Tailscale account is off in Rex.",
                color = Rex.textDim, fontSize = 14.sp, lineHeight = 20.sp,
            )
            TextButton(
                onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TAILSCALE_PLAY))) } },
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.heightIn(min = 40.dp),
            ) { Text("Get Tailscale", color = Rex.accent) }
        }
        SetupCard(3, "Find the server's address") {
            Text(
                "Rex's Server settings show it once HTTPS is ready, such as studio-rex.tail1234.ts.net. Or run this on the server",
                color = Rex.textDim, fontSize = 14.sp, lineHeight = 20.sp,
            )
            Command("rex server tailscale pair", "prints it, with a QR code")
        }
    }
}

@Composable
private fun SetupCard(n: Int, title: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Rex.surface).padding(16.dp)) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(Rex.accentSoft), contentAlignment = Alignment.Center) {
            Text("$n", color = Rex.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = Rex.text, fontWeight = FontWeight.Medium)
            content()
        }
    }
}

@Composable
private fun Command(command: String, note: String) {
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontFamily = Rex.mono, color = Rex.text)) { append(command) }
            append("  ")
            withStyle(SpanStyle(color = Rex.textFaint)) { append(note) }
        },
        fontSize = 13.sp, lineHeight = 18.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Rex.surfaceHigh).padding(horizontal = 10.dp, vertical = 8.dp),
    )
}

/**
 * What the welcome promised: a notification when an agent needs you. Turns on Notify when away as
 * Settings' switch does, asking for notifications on Android 13 and later, then says what still stands
 * in its way, as Settings does.
 */
@Composable
internal fun NotifyStep(model: AppModel, onDone: () -> Unit) {
    val context = LocalContext.current
    val settings = model.settings
    val watching by settings.watchInBackground.flow.collectOnMain()
    // Read again on each return, as from Android's settings, where the user may have just changed them.
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    val notificationsOn = remember(resumed, watching) { model.notifier.enabled }
    val batteryFree = remember(resumed, watching) {
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) != false
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { resumed++ }

    StepLayout(
        action = if (watching) "Open xer" else "Notify me",
        onAction = {
            if (watching) onDone()
            else {
                settings.watchInBackground.value = true
                if (Build.VERSION.SDK_INT >= 33 && !model.notifier.enabled) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
    ) {
        Text("Know when you're needed", style = MaterialTheme.typography.headlineMedium, color = Rex.text)
        Text(
            "xer can stay connected after you leave, so a notification says when an agent needs you, finishes or fails. " +
                "Android shows that xer is running while it does.",
            color = Rex.textDim,
        )
        AnimatedContent(
            targetState = watching,
            transitionSpec = { Motion.crossFade() },
            label = "notify-state",
        ) { isWatching ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!isWatching) {
                    TextButton(onClick = onDone, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 40.dp)) {
                        Text("Not now", color = Rex.accent)
                    }
                    Text("Notify when away is in Settings, under Alerts, for later.", color = Rex.textFaint, fontSize = 13.sp)
                } else {
                    ResultCard {
                        Dot(Rex.online)
                        Column {
                            Text("Notify when away is on", color = Rex.text, fontWeight = FontWeight.Medium)
                            Text("Settings, under Alerts, turns it off.", color = Rex.textDim, fontSize = 13.sp)
                        }
                    }
                    AnimatedVisibility(
                        visible = !notificationsOn,
                        enter = expandVertically(Motion.size()) + fadeIn(Motion.fade()),
                        exit = shrinkVertically(Motion.size()) + fadeOut(Motion.fade()),
                    ) {
                        FixCard("Notifications are off for xer", "Turn them on to hear from your agents", "Turn them on") {
                            context.startActivity(
                                Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName),
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = !batteryFree,
                        enter = expandVertically(Motion.size()) + fadeIn(Motion.fade()),
                        exit = shrinkVertically(Motion.size()) + fadeOut(Motion.fade()),
                    ) {
                        FixCard("Let xer run in the background", "Otherwise the phone may close it to save battery, and the notifications stop", "Allow") {
                            @SuppressLint("BatteryLife")
                            val ask = Intent(SystemSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                            context.startActivity(ask)
                        }
                    }
                }
            }
        }
    }
}

/** Something still to do on the phone, and the button that goes there. */
@Composable
private fun FixCard(title: String, body: String, action: String, onAction: () -> Unit) {
    ResultCard {
        Dot(Rex.blocked)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = Rex.text, fontWeight = FontWeight.Medium)
            Text(body, color = Rex.textDim, fontSize = 13.sp, lineHeight = 18.sp)
            TextButton(onClick = { runCatching(onAction) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 40.dp)) {
                Text(action, color = Rex.accent)
            }
        }
    }
}

@Composable
private fun ResultCard(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Rex.surface).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) { content() }
}

@Composable
private fun Dot(color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.padding(top = 6.dp).size(8.dp).clip(CircleShape).background(color))
}
