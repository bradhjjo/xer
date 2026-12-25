package com.jeffarese.rexmobile.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Which of a screen's rows has its menu open, by its key: one at a time, with the other rows dimmed behind it. */
internal class HoldMenus {
    var open by mutableStateOf<String?>(null)
}

internal val LocalHoldMenus = compositionLocalOf { HoldMenus() }

/** One thing a [HoldMenu] does. One that ends something is [destructive], and set apart. */
internal class HoldAction(val label: String, val icon: ImageVector, val destructive: Boolean = false, val run: () -> Unit)

/** Steps back while another row's menu is open. Read in the draw phase, so opening a menu doesn't recompose the list. */
@Composable
internal fun Modifier.behindHoldMenu(key: String? = null): Modifier {
    val menus = LocalHoldMenus.current
    val alpha = animateFloatAsState(if (menus.open == null || menus.open == key) 1f else 0.32f, Motion.fade(), label = "behind menu")
    return graphicsLayer { this.alpha = alpha.value }
}

/** The menu of the row [key], named by [kind] and [title], under the box it's in, or over it when there's no room. */
@Composable
internal fun HoldMenu(key: String, kind: String, title: String, actions: () -> List<HoldAction>) {
    val menus = LocalHoldMenus.current
    // A row that goes while its menu is open takes the menu, and the dimming, with it.
    DisposableEffect(menus, key) { onDispose { if (menus.open == key) menus.open = null } }
    fun close() { if (menus.open == key) menus.open = null }
    DropdownMenu(
        expanded = menus.open == key,
        onDismissRequest = ::close,
        modifier = Modifier.width(252.dp),
        offset = DpOffset(8.dp, 6.dp),
        shape = RoundedCornerShape(18.dp),
        containerColor = Rex.surfaceHigh,
    ) {
        Text(
            "$kind · $title", color = Rex.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
        )
        HorizontalDivider(color = Rex.divider, thickness = 0.5.dp)
        actions().forEach { action ->
            val color = if (action.destructive) Rex.error else Rex.text
            if (action.destructive) HorizontalDivider(color = Rex.divider, thickness = 0.5.dp)
            DropdownMenuItem(
                text = { Text(action.label, color = color, fontSize = 16.sp) },
                leadingIcon = { Icon(action.icon, null, Modifier.size(20.dp), tint = color) },
                onClick = { close(); action.run() },
            )
        }
    }
}
