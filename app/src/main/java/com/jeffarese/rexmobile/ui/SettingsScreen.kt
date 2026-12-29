package com.jeffarese.rexmobile.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as SystemSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.jeffarese.rexmobile.BuildConfig
import com.jeffarese.rexmobile.CrashLog
import com.jeffarese.rexmobile.model.Alert
import com.jeffarese.rexmobile.model.Appearance
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.KeepScreenOn
import com.jeffarese.rexmobile.model.ChatFont
import com.jeffarese.rexmobile.model.TerminalFont
import com.jeffarese.rexmobile.model.Notifier
import com.jeffarese.rexmobile.model.Settings
import com.jeffarese.rexmobile.model.UpdateState
import com.jeffarese.rexmobile.model.Updater
import android.text.format.DateUtils
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton

/** Settings' alert kinds, in the words the banner uses. */
private val ALERT_KINDS = listOf(
    Alert.Kind.BLOCKED to "Needs you",
    Alert.Kind.DONE to "Finished",
    Alert.Kind.ERROR to "Failed",
    Alert.Kind.BELL to "Bell",
    Alert.Kind.NOTIFICATION to "Notification",
)

/** The notification channels, whose sound and pop-up Android's settings set for each. */
private val ALERT_CHANNELS = listOf(
    Notifier.CHANNEL_NEEDS_YOU to "Needs you",
    Notifier.CHANNEL_RESULTS to "Finished and failed",
    Notifier.CHANNEL_PROGRAMS to "Program notifications",
)

private enum class Page { LICENSES, CRASH, RETURNS, KEYS, STRIP, THEMES, USAGE }

private const val PRIVACY_POLICY = "https://github.com/bradhjjo/xer/blob/main/PRIVACY.md"

/**
 * The app's settings, and the way to the hosts. [onShowWelcome], when there is a welcome to show,
 * adds a way back to it under About.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(model: AppModel, onBack: () -> Unit, onHosts: () -> Unit, onShowWelcome: (() -> Unit)? = null) {
    val context = LocalContext.current
    var page by rememberSaveable { mutableStateOf<Page?>(null) }
    var swipe by remember { mutableStateOf<Float?>(null) }
    val route = remember { SeekableTransitionState(page) }
    val transition = rememberTransition(route, label = "Settings pages")
    // Read when Settings opens: a crash report only appears on a later launch.
    val crash = remember { CrashLog.last(context) }
    val returns = remember { model.returnLog.read() }
    // Held above the pages, so coming back from one finds the list where it was, rather than at the top
    // with a tap aimed lower landing on whatever row is there now.
    val listState = rememberLazyListState()
    val progress = swipe
    LaunchedEffect(page, progress) {
        if (progress != null) {
            if (coroutineContext[MotionDurationScale]?.scaleFactor != 0f) route.seekTo(progress, targetState = null)
        } else if (route.currentState != page) {
            route.animateTo(page)
        } else if (route.targetState != page) {
            animate(route.fraction, 0f, animationSpec = spring()) { f, _ -> launch { route.seekTo(f) } }
            route.snapTo(page)
        }
    }
    PredictiveBackHandler(enabled = page != null) { events ->
        try {
            events.collect { swipe = it.progress }
            page = null
        } finally {
            swipe = null
        }
    }

    transition.AnimatedContent(
        modifier = Modifier.fillMaxSize().background(Rex.bg).imePadding(),
        transitionSpec = {
            if (targetState != null) {
                (slideInHorizontally(tween(Motion.PUSH_MS)) { it / 3 } + fadeIn(tween(Motion.ENTER_MS))) togetherWith fadeOut(Motion.fade())
            } else {
                (fadeIn(tween(Motion.ENTER_MS)) togetherWith
                    (slideOutHorizontally(tween(Motion.POP_MS)) { it / 3 } + fadeOut(Motion.fade())))
                    .also { it.targetContentZIndex = -1f }
            }
        },
    ) { shown ->
        Box(Modifier.fillMaxSize().then(if (shown != page) Modifier.semantics { invisibleToUser() } else Modifier)) {
            SettingsPage(model, shown, crash, returns, listState, { if (page == null) onBack() }, onHosts, onShowWelcome, onPage = {
                if (!transition.isRunning && route.currentState == page) page = it
            }, onClose = { page = null })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsPage(
    model: AppModel, page: Page?, crash: String?, returns: String?, listState: LazyListState,
    onBack: () -> Unit, onHosts: () -> Unit, onShowWelcome: (() -> Unit)?, onPage: (Page) -> Unit, onClose: () -> Unit,
) {
    val settings = model.settings
    val context = LocalContext.current
    when (page) {
        Page.LICENSES -> {
            LicensesPage(onBack = onClose)
            return
        }
        Page.CRASH -> {
            ReportPage("Last crash report", crash.orEmpty(), "xer crash", "Copy report", onBack = onClose)
            return
        }
        Page.RETURNS -> {
            ReportPage("Coming back to the app", returns.orEmpty(), "xer returns", "Copy log", onBack = onClose)
            return
        }
        Page.KEYS -> {
            val hidden by settings.hiddenKeys.flow.collectOnMain()
            val order by settings.keyOrder.flow.collectOnMain()
            ArrangePage(
                "Key bar keys",
                "The first $PINNED_KEYS stay put at the start of the bar; the rest scroll. Hold Shift, Ctrl, or Alt to lock it, and swipe up on an arrow for pgup, pgdn, home or end.",
                shown = remember(hidden, order) { settings.shownKeys(KEY_BAR_IDS) },
                all = KEY_BAR_IDS, label = ::keyBarLabel, mono = true,
                onChange = { settings.showKeys(it, KEY_BAR_IDS) },
                onReset = { settings.showKeys(KEY_BAR_IDS, KEY_BAR_IDS) },
                onBack = onClose,
            )
            return
        }
        Page.THEMES -> {
            ThemesPage(model, onBack = onClose)
            return
        }
        Page.USAGE -> {
            UsagePage(model, onBack = onClose)
            return
        }
        Page.STRIP -> {
            val items by settings.stripItems.flow.collectOnMain()
            ArrangePage(
                "Claude's strip",
                "Shown over the key bar in a Claude tab. Without the mode chip, the key bar has Shift+Tab.",
                shown = items?.filter { it in STRIP_IDS } ?: DEFAULT_STRIP,
                all = STRIP_IDS, label = ::stripLabel, mono = false,
                onChange = { settings.stripItems.value = it },
                onReset = { settings.stripItems.value = null },
                onBack = onClose,
            )
            return
        }
        null -> Unit
    }

    val hosts by model.hostStore.hosts.collectOnMain()
    KeepUsageFresh(model, active = true)
    val textPx by settings.textSizePx.flow.collectOnMain()
    val terminalFont by settings.terminalFont.flow.collectOnMain()
    val chatFont by settings.chatFont.flow.collectOnMain()
    val phoneMode by settings.phoneMode.flow.collectOnMain()
    val keepScreenOn by settings.keepScreenOn.flow.collectOnMain()
    val haptics by settings.haptics.flow.collectOnMain()
    val lagNote by settings.scrollLagNote.flow.collectOnMain()
    val hiddenKeys by settings.hiddenKeys.flow.collectOnMain()
    val keyOrder by settings.keyOrder.flow.collectOnMain()
    val stripItems by settings.stripItems.flow.collectOnMain()
    val muted by settings.mutedAlerts.flow.collectOnMain()
    val vibrate by settings.alertVibrate.flow.collectOnMain()
    val stayConnected by settings.stayConnectedSeconds.flow.collectOnMain()
    val watching by settings.watchInBackground.flow.collectOnMain()
    // Read again on each return, as from Android's settings, where the user may have just changed them.
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    val notificationsOn = remember(resumed, watching) { model.notifier.enabled }
    val batteryFree = remember(resumed, watching) {
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) != false
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { resumed++ }
    var updateSheet by remember { mutableStateOf(false) }
    if (updateSheet) UpdateSheet(model.updater, onDismiss = { updateSheet = false })

    Column(Modifier.fillMaxSize().background(Rex.bg).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Rex.text) }
            Text("Settings", style = MaterialTheme.typography.titleLarge, color = Rex.text, modifier = Modifier.weight(1f))
        }
        LazyColumn(
            state = listState,
            contentPadding = readableListPadding(), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.navigationBarsPadding(),
        ) {
            item {
                Card {
                    SettingRow(
                        "Hosts",
                        hosts.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.label } ?: "Add the Rex servers this phone connects to",
                        onClick = onHosts,
                    ) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textDim) }
                    val usageState by model.usageFeed.state.collectOnMain()
                    if (usageState.showsUsage(hosts)) {
                        Divider()
                        SettingRow("Usage", "Limits by account and agent", onClick = { onPage(Page.USAGE) }) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textDim)
                        }
                    }
                }
            }

            item { SectionTitle("Look") }
            item {
                val appearance by settings.appearance.flow.collectOnMain()
                val themeDark by settings.themeDark.flow.collectOnMain()
                val themeLight by settings.themeLight.flow.collectOnMain()
                val terminalColors by settings.terminalColorsFromTheme.flow.collectOnMain()
                Card {
                    ChoiceRow("Appearance", appearance, Appearance.entries, label = { it.label }) { settings.appearance.value = it }
                    Divider()
                    SettingRow(
                        "Theme",
                        when (appearance) {
                            Appearance.DARK -> model.themes.name(themeDark)
                            Appearance.LIGHT -> model.themes.name(themeLight)
                            Appearance.SYSTEM -> "${model.themes.name(themeDark)} when dark, ${model.themes.name(themeLight)} when light"
                        },
                        onClick = { onPage(Page.THEMES) },
                    ) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textDim) }
                    Divider()
                    SwitchRow(
                        "Terminals in the theme's colors",
                        "Off, they keep the colors the server sends. The xer look always does.",
                        terminalColors,
                    ) { settings.terminalColorsFromTheme.value = it }
                }
            }

            item { SectionTitle("Terminal") }
            item {
                Card {
                    SettingRow("Text size", "Pinching a terminal changes it too") {
                        Stepper(
                            value = "${settings.textSizeSp(textPx)}",
                            canDown = textPx > settings.minTextPx,
                            canUp = textPx < settings.maxTextPx,
                            onStep = settings::stepTextSize,
                        )
                    }
                    AnimatedContent(
                        textPx to terminalFont,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp).fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp)).background(Rex.bg),
                        transitionSpec = { Motion.crossFade() }, label = "Font preview",
                    ) { (px, font) ->
                        val previewSize = with(LocalDensity.current) { px.toSp() }
                        val previewFont = remember(context, font) { RexFonts.terminalFamily(context, font) }
                        Text(
                            "~/code $ claude --continue", color = Rex.text, fontFamily = previewFont, fontSize = previewSize, maxLines = 1,
                            overflow = TextOverflow.Clip,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                    Divider()
                    ChoiceRow("Terminal font", terminalFont, TerminalFont.entries, label = { it.label }) {
                        settings.terminalFont.value = it
                    }
                    Divider()
                    ChoiceRow("Chat font", chatFont, ChatFont.entries, label = { it.label }) {
                        settings.chatFont.value = it
                    }
                    Divider()
                    SwitchRow(
                        "Fit to this phone", if (phoneMode) "Terminals resize to this screen" else "Terminals keep the desktop's size; pinch to zoom",
                        phoneMode,
                    ) { settings.phoneMode.value = it }
                    Divider()
                    ChoiceRow(
                        "Keep the screen on", keepScreenOn, KeepScreenOn.entries,
                        detail = when (keepScreenOn) {
                            KeepScreenOn.WORKING -> "Until ${WORKING_AWAKE_MS / 60_000} minutes after you last touch the terminal or type"
                            KeepScreenOn.ALWAYS -> "While a terminal is open"
                            KeepScreenOn.NEVER -> null
                        },
                        label = { it.label },
                    ) { settings.keepScreenOn.value = it }
                    Divider()
                    SwitchRow(
                        "Say when scrolling lags",
                        "When scrolling Claude in fullscreen waits on the network, a note says why",
                        lagNote,
                    ) { settings.scrollLagNote.value = it }
                }
            }

            item { SectionTitle("Key bar") }
            item {
                Card {
                    val keys = remember(hiddenKeys, keyOrder) { settings.shownKeys(KEY_BAR_IDS) }
                    SettingRow("Keys", "${keys.size} of ${KEY_BAR_IDS.size}, in your order: ${keys.take(8).joinToString(" ")}…", onClick = { onPage(Page.KEYS) }) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textDim)
                    }
                    Divider()
                    val strip = stripItems?.filter { it in STRIP_IDS } ?: DEFAULT_STRIP
                    SettingRow("Claude's strip", strip.joinToString(", ") { if (it.startsWith("/")) it else stripLabel(it).lowercase() }, onClick = { onPage(Page.STRIP) }) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textDim)
                    }
                    Divider()
                    SwitchRow("Haptic feedback", "A tick when you press keys and buttons", haptics) { settings.haptics.value = it }
                }
            }

            item { SectionTitle("Alerts") }
            item {
                Card {
                    SettingRow(
                        "Banners and notifications",
                        "A banner at the top while the app is open, a notification when away. Tabs get their dot either way.",
                    )
                    FlowRow(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ALERT_KINDS.forEach { (kind, label) ->
                            val shown = kind !in muted
                            SettingsChip(label, shown) { settings.mutedAlerts.value = if (shown) muted + kind else muted - kind }
                        }
                    }
                    Divider()
                    SwitchRow("Vibrate", "When an agent needs you or a program sends a notification", vibrate) { settings.alertVibrate.value = it }
                    Divider()
                    SwitchRow(
                        "Notify when away",
                        "Stay connected after you leave, so a notification says when an agent needs you, finishes or fails. " +
                            "Android shows that xer is running.",
                        watching,
                    ) { on ->
                        settings.watchInBackground.value = on
                        if (on && Build.VERSION.SDK_INT >= 33 && !model.notifier.enabled) {
                            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    SettingsVisibility(watching && notificationsOn) {
                        Divider()
                        SettingRow("Sound and pop-up", "Set for each kind in Android's settings")
                        FlowRow(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ALERT_CHANNELS.forEach { (channel, label) ->
                                // Turned off there, a kind sends nothing even though it is on here.
                                val on = remember(resumed) { model.notifier.channelOn(channel) }
                                LinkChip(if (on) label else "$label: off") {
                                    runCatching {
                                        context.startActivity(
                                            Intent(SystemSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                                .putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName)
                                                .putExtra(SystemSettings.EXTRA_CHANNEL_ID, channel),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    SettingsVisibility(watching && !notificationsOn) {
                        Divider()
                        SettingRow("Notifications are off for xer", "Turn them on to hear from your agents", onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName),
                                )
                            }
                        }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textDim) }
                    }
                    SettingsVisibility(watching && !batteryFree) {
                        Divider()
                        SettingRow(
                            "Let xer run in the background",
                            "Otherwise the phone may close it to save battery, and the notifications stop",
                            onClick = {
                                runCatching {
                                    @SuppressLint("BatteryLife")
                                    val ask = Intent(SystemSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                                    context.startActivity(ask)
                                }
                            },
                        ) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textDim) }
                    }
                }
            }

            item { SectionTitle("Connection") }
            item {
                Card {
                    ChoiceRow(
                        "Stay connected after leaving", stayConnected,
                        (Settings.STAY_CONNECTED_CHOICES + stayConnected).distinct().sorted(),
                        detail = "Coming back before then needs no reconnecting",
                        label = Settings::stayConnectedLabel,
                    ) { settings.stayConnectedSeconds.value = it }
                    if (returns != null) {
                        Divider()
                        SettingRow("Coming back to the app", "How each return and network change went, newest first, to copy and send over", onClick = { onPage(Page.RETURNS) }) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textDim)
                        }
                    }
                }
            }

            item { SectionTitle("Read aloud") }
            item { ReadAloudSettings(model) }

            item { SectionTitle("About") }
            item {
                Card {
                    VersionRows(model.updater, onOpen = { updateSheet = true })
                    Divider()
                    SettingRow("Open-source licenses", null, onClick = { onPage(Page.LICENSES) }) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textDim)
                    }
                    Divider()
                    SettingRow("Privacy policy", null, onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY))) }
                    }) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, tint = Rex.textDim)
                    }
                    if (crash != null) {
                        Divider()
                        SettingRow("Last crash report", "To copy and send over", onClick = { onPage(Page.CRASH) }) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textDim)
                        }
                    }
                    if (onShowWelcome != null) {
                        Divider()
                        SettingRow("Show the welcome again", null, onClick = onShowWelcome) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textDim)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The app's version, with whether it is up to date and a way to check; and a row for a newer version
 * that opens its notes through [onOpen].
 */
@Composable
private fun VersionRows(updater: Updater, onOpen: () -> Unit) {
    val state by updater.state.collectOnMain()
    val version = "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    if (!updater.enabled) {
        SettingRow("xer", version)
        return
    }
    val checked = updater.lastChecked
    AnimatedContent(state, contentKey = { it::class }, transitionSpec = { Motion.crossFade() }, label = "Version status") { shown ->
        Column { VersionStatus(shown, checked, version, onCheck = { updater.check() }, onOpen = onOpen) }
    }
}

@Composable
private fun VersionStatus(state: UpdateState, checked: Long, version: String, onCheck: () -> Unit, onOpen: () -> Unit) {
    val status = when (val s = state) {
        UpdateState.Checking -> "Checking for updates…"
        is UpdateState.Failed -> "Couldn't check: ${s.message}"
        is UpdateState.WithRelease -> "${s.release.version} is out"
        UpdateState.UpToDate, UpdateState.Idle -> if (checked > 0) {
            "Up to date, checked " + DateUtils.getRelativeTimeSpanString(checked, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                .toString().replaceFirstChar { it.lowercase() }
        } else null
    }
    SettingRow("xer", listOfNotNull(version, status).joinToString(" · ")) {
        if (state == UpdateState.Checking) {
            CircularProgressIndicator(Modifier.padding(end = 12.dp).size(18.dp), strokeWidth = 2.dp, color = Rex.accent)
        } else if (state !is UpdateState.WithRelease) {
            TextButton(onClick = onCheck) { Text("Check", color = Rex.accent) }
        }
    }
    (state as? UpdateState.WithRelease)?.let { s ->
        Divider()
        val detail = when (s) {
            is UpdateState.Available -> s.error ?: "See what's new and download it"
            is UpdateState.Downloading -> "Downloading… ${(s.progress * 100).toInt()}%"
            is UpdateState.Ready -> s.error ?: "Downloaded. See what's new and update"
            is UpdateState.Installing -> "Installing…"
        }
        SettingRow("Update to ${s.release.version}", detail, onClick = onOpen, fadeDetail = s !is UpdateState.Downloading) {
            Box(Modifier.padding(end = 12.dp).size(8.dp).clip(CircleShape).background(Rex.accent))
        }
    }
}

/** Haptics in the app follow the setting: off, every Compose haptic does nothing. */
@Composable
fun HapticsFromSettings(settings: Settings, content: @Composable () -> Unit) {
    val on by settings.haptics.flow.collectOnMain()
    if (on) content()
    else CompositionLocalProvider(LocalHapticFeedback provides NoHaptics, content = content)
}

internal object NoHaptics : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
}
