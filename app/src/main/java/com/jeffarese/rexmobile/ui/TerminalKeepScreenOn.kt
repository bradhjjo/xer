package com.jeffarese.rexmobile.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.jeffarese.rexmobile.model.KeepScreenOn
import com.jeffarese.rexmobile.model.Settings
import com.jeffarese.rexmobile.terminal.TerminalViewport
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

@Composable
internal fun rememberKeepScreenOnTouch(viewport: TerminalViewport, settings: Settings, working: Boolean): () -> Unit {
    val keepScreenOn by settings.keepScreenOn.flow.collectOnMain()
    // A touch or a key restarts the time an agent's work keeps the screen on. Read only by the effect,
    // so a touch doesn't redraw the screen.
    val lastTouch = remember { MutableStateFlow(SystemClock.uptimeMillis()) }
    val touched = { lastTouch.value = SystemClock.uptimeMillis() }
    viewport.onTyped = touched
    LaunchedEffect(working, keepScreenOn) {
        lastTouch.collectLatest { t ->
            val left = keepScreenOnFor(keepScreenOn, working, SystemClock.uptimeMillis() - t)
            viewport.keepScreenOn = left > 0
            if (left in 1 until Long.MAX_VALUE) {
                delay(left)
                viewport.keepScreenOn = false
            }
        }
    }
    DisposableEffect(viewport) { onDispose { viewport.keepScreenOn = false } }
    return touched
}

/** How long an agent's work keeps the screen on after the last touch or key: a phone left on a long run still goes dark. */
internal const val WORKING_AWAKE_MS = 10 * 60_000L

/**
 * How much longer the terminal keeps the screen on, [sinceTouch] ms after the user last touched it or
 * typed: [Long.MAX_VALUE] for as long as it shows, 0 for not at all. While an agent is [working] it is
 * until [WORKING_AWAKE_MS] after that touch; then the system's own timeout applies.
 */
internal fun keepScreenOnFor(setting: KeepScreenOn, working: Boolean, sinceTouch: Long): Long = when (setting) {
    KeepScreenOn.ALWAYS -> Long.MAX_VALUE
    KeepScreenOn.NEVER -> 0
    KeepScreenOn.WORKING -> if (working) (WORKING_AWAKE_MS - sinceTouch).coerceAtLeast(0) else 0
}
