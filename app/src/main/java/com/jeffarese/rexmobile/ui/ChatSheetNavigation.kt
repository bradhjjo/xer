package com.jeffarese.rexmobile.ui

import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/** The chat sheet paints its own navigation inset behind the transparent system bar. */
@Composable
@Suppress("DEPRECATION")
internal fun ChatSheetNavigation(color: Color = ChatLook.sheet) {
    val view = LocalView.current
    val window = generateSequence(view) { it.parent as? View }
        .filterIsInstance<DialogWindowProvider>().firstOrNull()?.window ?: return
    val dark = Rex.palette.dark
    DisposableEffect(window, dark, color) {
        val decor = window.decorView
        fun applyNavigationStyle() {
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION)
            window.navigationBarColor = color.toArgb()
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            WindowCompat.getInsetsController(window, decor).isAppearanceLightNavigationBars = !dark
        }

        // The dialog's default appearance can be applied when its window first takes focus.
        val focus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (focused) applyNavigationStyle()
        }
        decor.viewTreeObserver.addOnWindowFocusChangeListener(focus)
        applyNavigationStyle()
        onDispose { decor.viewTreeObserver.removeOnWindowFocusChangeListener(focus) }
    }
}
