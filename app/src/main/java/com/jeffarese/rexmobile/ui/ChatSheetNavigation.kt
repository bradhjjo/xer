package com.jeffarese.rexmobile.ui

import android.content.res.Configuration
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatModalBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    scrimColor: Color = BottomSheetDefaults.ScrimColor,
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.windowInsets },
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    content: @Composable ColumnScope.() -> Unit,
) {
    val configuration = LocalConfiguration.current
    val dark = Rex.palette.dark
    val sheetConfiguration = remember(configuration, dark) {
        Configuration(configuration).apply {
            val nightMode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
        }
    }
    // Material initializes the dialog's system bar appearance from LocalConfiguration.
    CompositionLocalProvider(LocalConfiguration provides sheetConfiguration) {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest, modifier = modifier, sheetState = sheetState,
            shape = shape, scrimColor = scrimColor, containerColor = containerColor, contentColor = contentColor,
            contentWindowInsets = contentWindowInsets, dragHandle = dragHandle,
        ) {
            ChatSheetNavigation(containerColor)
            content()
        }
    }
}

/** Match the three-button bar to the surface the sheet already paints beneath it. */
@Composable
@Suppress("DEPRECATION")
private fun ChatSheetNavigation(color: Color) {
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
