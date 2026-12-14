package com.jeffarese.rexmobile

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import com.jeffarese.rexmobile.ui.collectOnMain
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import android.graphics.Color as AndroidColor
import com.jeffarese.rexmobile.model.Appearance
import com.jeffarese.rexmobile.model.Notifier
import com.jeffarese.rexmobile.terminal.view.TerminalView
import com.jeffarese.rexmobile.ui.AlertBanner
import com.jeffarese.rexmobile.ui.CrashScreen
import com.jeffarese.rexmobile.ui.HomeScreen
import com.jeffarese.rexmobile.ui.HapticsFromSettings
import com.jeffarese.rexmobile.ui.HostsScreen
import com.jeffarese.rexmobile.ui.LocalManagementFeedback
import com.jeffarese.rexmobile.ui.ManagementFeedback
import com.jeffarese.rexmobile.ui.ManagementSnackbarHost
import com.jeffarese.rexmobile.ui.Motion
import com.jeffarese.rexmobile.ui.PaneInputHistory
import com.jeffarese.rexmobile.ui.Rex
import com.jeffarese.rexmobile.ui.RexTheme
import com.jeffarese.rexmobile.ui.SettingsScreen
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.ui.TerminalScreen
import com.jeffarese.rexmobile.ui.onboarding.FirstRun
import com.jeffarese.rexmobile.ui.onboarding.OnboardingScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private sealed interface Screen {
    data object Welcome : Screen
    data object Home : Screen
    data object Settings : Screen
    data object Hosts : Screen
    data object Usage : Screen
    // A stack entry can navigate to a different tab. Only restore that tab when returning
    // to this entry, never when opening the same target again from Home or a notification.
    class Terminal(val target: Target) : Screen {
        val stateKey: String = UUID.randomUUID().toString()
    }
}

/** A pane to open, from a notification's tap. */
private data class PaneRequest(val hostId: String, val sessionId: String, val blockId: String)

private fun Intent.paneRequest(): PaneRequest? {
    if (action != Notifier.ACTION_OPEN_PANE) return null
    return PaneRequest(
        getStringExtra(Notifier.EXTRA_HOST) ?: return null,
        getStringExtra(Notifier.EXTRA_SESSION) ?: return null,
        getStringExtra(Notifier.EXTRA_BLOCK) ?: return null,
    )
}

class MainActivity : ComponentActivity() {
    private var paneRequest by mutableStateOf<PaneRequest?>(null)
    private var openTerminalPalette: (() -> Unit)? = null

    private fun registerPaletteShortcut(open: (() -> Unit)?) {
        openTerminalPalette = open
    }

    // This is the public Window.Callback override. AndroidX Core restricts its own override,
    // but unhandled events still need its normal key dispatch (including on API 26–27).
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val open = openTerminalPalette
        if (open != null && event.keyCode == KeyEvent.KEYCODE_P && event.isShiftPressed &&
            (event.isCtrlPressed || event.isMetaPressed) && !event.isAltPressed
        ) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) open()
            return true
        }
        return super.dispatchKeyEvent(event)
    }


    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.paneRequest()?.let { paneRequest = it }
    }

    override fun onStop() {
        (application as RexMobileApp).model.readAloud.stop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // Back from allowing xer to install apps, or from Android's confirmation: the update goes on from there.
        if (CrashLog.read(this) == null) (application as RexMobileApp).model.updater.onResume()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (CrashLog.read(this) == null) (application as RexMobileApp).model.onConfigurationChanged(newConfig)
    }

    /** Status and navigation bar icons that show up on the theme: light ones on a dark theme. */
    private fun barsFor(dark: Boolean) {
        val style = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    /**
     * The theme Android starts the app in next time, before any of its code runs: light while the app is,
     * so it doesn't open on a flash of dark. Android keeps it from one launch to the next. Before Android 13
     * the app always starts dark, until [onCreate] sets the window's background.
     */
    private fun startingTheme(appearance: Appearance) {
        if (Build.VERSION.SDK_INT < 33) return
        val theme = when (appearance) {
            Appearance.DARK -> R.style.Theme_RexMobile
            Appearance.LIGHT -> R.style.Theme_RexMobile_Light
            Appearance.SYSTEM -> R.style.Theme_RexMobile_System
        }
        runCatching { splashScreen.setSplashScreenTheme(theme) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Not again when the activity is recreated, which would open it over wherever the user went since.
        if (savedInstanceState == null) paneRequest = intent?.paneRequest()
        // Started now unless a crash report is waiting, so the first frame is in the theme's colors.
        if (CrashLog.read(this) == null) (application as RexMobileApp).model
        barsFor(Rex.palette.dark)
        super.onCreate(savedInstanceState)
        // Until Compose draws, and wherever it hasn't yet, such as behind the keyboard as it opens: the
        // theme's background rather than the dark one the app starts in.
        window.setBackgroundDrawable(ColorDrawable(Rex.bg.toArgb()))
        setContent {
            val dark = Rex.palette.dark
            LaunchedEffect(dark) { barsFor(dark) }
            val bg = Rex.bg
            LaunchedEffect(bg) { window.setBackgroundDrawable(ColorDrawable(bg.toArgb())) }
            RexTheme {
                // After a crash, show what happened before starting the part of the app that crashed.
                var crash by remember { mutableStateOf(CrashLog.read(this)) }
                crash?.let { report ->
                    CrashScreen(report, onDismiss = {
                        CrashLog.clear(this)
                        crash = null
                    })
                    return@RexTheme
                }
                val model = remember { (application as RexMobileApp).model }
                val appearance by model.settings.appearance.flow.collectOnMain()
                LaunchedEffect(appearance) { startingTheme(appearance) }
                val chatFont by model.settings.chatFont.flow.collectOnMain()
                remember(chatFont) { com.jeffarese.rexmobile.ui.ChatLook.font = com.jeffarese.rexmobile.ui.RexFonts.chatFamily(chatFont) }
                val firstRun = remember { FirstRun(this) }
                var stack by remember {
                    mutableStateOf(listOf(if (firstRun.shouldShow(model.hostStore.hosts.value)) Screen.Welcome else Screen.Home))
                }
                val screen = stack.last()
                // Whether the last move went back, for the direction screens slide: Settings is under Hosts.
                var back by remember { mutableStateOf(false) }
                val navState = remember { SeekableTransitionState(screen) }
                val nav = rememberTransition(navState, label = "nav")
                // How far a back swipe has gone, while there is one.
                var swipe by remember { mutableStateOf<Float?>(null) }
                val swiped = swipe
                if (swiped != null) {
                    // The screen follows the finger, with the one under it showing through.
                    LaunchedEffect(swiped) { navState.seekTo(swiped, targetState = stack[stack.size - 2]) }
                } else {
                    LaunchedEffect(screen) {
                        if (navState.currentState != screen) {
                            // On from wherever a finished swipe left it.
                            navState.animateTo(screen)
                        } else if (navState.targetState != screen) {
                            // A swipe let go of before the end: spring back, then stay.
                            animate(navState.fraction, 0f, animationSpec = spring()) { f, _ -> launch { navState.seekTo(f) } }
                            navState.snapTo(screen)
                        }
                    }
                }
                val focus = LocalFocusManager.current
                val keyboard = LocalSoftwareKeyboardController.current
                val saved = rememberSaveableStateHolder()
                fun clearInputFor(destination: Screen) {
                    if (destination is Screen.Terminal) return
                    // The outgoing screen stays composed during the slide. Close its input session now.
                    (currentFocus as? TerminalView)?.let { terminal ->
                        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(terminal.windowToken, 0)
                        terminal.clearFocus()
                    }
                    keyboard?.hide()
                    focus.clearFocus(force = true)
                }
                fun push(s: Screen) {
                    // A double tap would push the same screen twice, so the first Back seemed to do nothing; a tap
                    // landing while the last move is still on its way (or sliding in) is as unmeant.
                    if (s == stack.last() || nav.isRunning || nav.currentState != stack.last()) return
                    if (s is Screen.Terminal && (stack.last() as? Screen.Terminal)?.target == s.target) return
                    clearInputFor(s)
                    back = false
                    stack = stack + s
                }
                fun pop() {
                    back = true
                    if (stack.size > 1) {
                        clearInputFor(stack[stack.size - 2])
                        (stack.last() as? Screen.Terminal)?.let { saved.removeState(it.stateKey) }
                        stack = stack.dropLast(1)
                    }
                }
                fun resetStack(target: Target? = null) {
                    stack.filterIsInstance<Screen.Terminal>().forEach { saved.removeState(it.stateKey) }
                    back = target == null
                    stack = if (target == null) listOf(Screen.Home) else listOf(Screen.Home, Screen.Terminal(target))
                }
                // Back as Android 14 and later show it: a swipe peeks at the screen under this one. A press of
                // a back button, or Back from a test, comes with no progress and goes back at once.
                PredictiveBackHandler(enabled = stack.size > 1) { progress ->
                    back = true
                    try {
                        progress.collect { swipe = it.progress }
                        swipe = null
                        pop()
                    } catch (e: CancellationException) {
                        swipe = null
                        throw e
                    }
                }
                val paneInputHistory = remember { PaneInputHistory() }
                val shortcuts = remember { PaneShortcuts(this) }
                LaunchedEffect(screen) {
                    val target = (screen as? Screen.Terminal)?.target ?: return@LaunchedEffect
                    val state = model.connection(target.hostId)?.state?.value ?: return@LaunchedEffect
                    // Drawing its icon and telling the launcher take a moment: not while the terminal opens.
                    withContext(Dispatchers.Default) { shortcuts.opened(target, state) }
                }
                LaunchedEffect(Unit) {
                    model.hostStates.collect { states ->
                        shortcuts.prune(model.hostStore.hosts.value.map { it.id }.toSet(), states.associate { (c, st) -> c.id to st })
                    }
                }

                val feedbackScope = rememberCoroutineScope()
                val feedback = remember(feedbackScope) { ManagementFeedback(feedbackScope) }
                CompositionLocalProvider(LocalManagementFeedback provides feedback) {
                HapticsFromSettings(model.settings) { Box(Modifier.fillMaxSize().background(Rex.bg)) {
                    nav.AnimatedContent(
                        transitionSpec = {
                            val forward = !back && targetState !is Screen.Home
                            if (initialState is Screen.Terminal && targetState is Screen.Terminal) {
                                Motion.crossFade()
                            } else if (forward) {
                                (slideInHorizontally(tween(260)) { it / 3 } + fadeIn(tween(200))) togetherWith fadeOut(tween(160))
                            } else {
                                fadeIn(tween(200)) togetherWith (slideOutHorizontally(tween(240)) { it / 3 } + fadeOut(tween(180)))
                            }
                        },
                    ) { s ->
                        when (s) {
                            // Home leaves composition while another screen is on top: keep its search,
                            // filter, folded hosts and scroll position for when the user comes back.
                            Screen.Home -> saved.SaveableStateProvider("home") {
                                HomeScreen(
                                    model, onOpen = { push(Screen.Terminal(it)) }, onHosts = { push(Screen.Hosts) },
                                    onSettings = { push(Screen.Settings) },
                                )
                            }
                            Screen.Settings -> SettingsScreen(
                                model, onBack = ::pop, onHosts = { push(Screen.Hosts) },
                                onShowWelcome = { push(Screen.Welcome) },
                            )
                            Screen.Hosts -> HostsScreen(model, onBack = ::pop)
                            Screen.Usage -> com.jeffarese.rexmobile.ui.UsagePage(model, onBack = ::pop)
                            // Finishing or skipping lands on Home, whether it opened at launch or from Settings.
                            Screen.Welcome -> OnboardingScreen(model, onDone = {
                                clearInputFor(Screen.Home)
                                firstRun.markDone()
                                resetStack()
                            })
                            // Only the route on top owns a viewport; the outgoing one keeps its frame.
                            is Screen.Terminal -> saved.SaveableStateProvider(s.stateKey) {
                                TerminalScreen(
                                    model, s.target, onBack = { if (stack.last() == s) pop() }, onOpen = { push(Screen.Terminal(it)) },
                                    onSettings = { push(Screen.Settings) }, onHosts = { push(Screen.Hosts) },
                                    onUsage = { push(Screen.Usage) },
                                    registerPaletteShortcut = if (s == screen) ::registerPaletteShortcut else null,
                                    routeActive = s == screen,
                                    inputHistory = paneInputHistory,
                                )
                            }
                        }
                    }
                    ManagementSnackbarHost(
                        feedback,
                        Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp)
                            .navigationBarsPadding().imePadding().padding(start = 16.dp, end = 16.dp, bottom = 80.dp),
                    )
                    AlertBanner(model, onOpen = { target -> resetStack(target) })
                    paneRequest?.let { request ->
                        LaunchedEffect(request) {
                            val target = model.paneTarget(request.hostId, request.sessionId, request.blockId)
                            if (target != null) resetStack(target)
                            paneRequest = null
                        }
                    }
                } } }
            }
        }
    }
}
