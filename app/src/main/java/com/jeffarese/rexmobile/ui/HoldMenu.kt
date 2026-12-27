package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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

/**
 * One thing a [HoldMenu] does. One that ends something is [destructive], and set apart. One about a pane shows its
 * [program]'s icon. With [more], a page of further actions: beside [run], or in its place when that is null.
 */
internal class HoldAction(
    val label: String,
    val icon: ImageVector? = null,
    val destructive: Boolean = false,
    val program: String? = null,
    val id: String = label,
    val more: (() -> List<HoldAction>)? = null,
    val run: (() -> Unit)?,
)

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
        // Forgotten with the menu's content, so it opens on its first page each time.
        var page by remember { mutableStateOf<String?>(null) }
        val all = actions()
        AnimatedContent(
            page?.takeIf { id -> all.any { it.id == id } }, transitionSpec = { Motion.crossFade() }, label = "menu page",
        ) { shown ->
            val parent = all.firstOrNull { it.id == shown }
            Column {
                if (parent == null) Text(
                    "$kind · $title", color = Rex.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
                ) else DropdownMenuItem(
                    text = { Text(parent.label, color = Rex.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", Modifier.size(20.dp), tint = Rex.textDim) },
                    onClick = { page = null },
                )
                HorizontalDivider(color = Rex.divider, thickness = 0.5.dp)
                (parent?.more?.invoke() ?: all).forEach { action ->
                    HoldMenuItem(action, onMore = { page = action.id }, onRun = { close(); action.run?.invoke() })
                }
            }
        }
    }
}

@Composable
private fun HoldMenuItem(action: HoldAction, onMore: () -> Unit, onRun: () -> Unit) {
    val color = if (action.destructive) Rex.error else Rex.text
    if (action.destructive) HorizontalDivider(color = Rex.divider, thickness = 0.5.dp)
    val more = action.more
    DropdownMenuItem(
        text = { Text(action.label, color = color, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
            if (action.program != null) ProgramIcon(action.program, size = 20.dp)
            else action.icon?.let { Icon(it, null, Modifier.size(20.dp), tint = color) }
        },
        trailingIcon = when {
            more == null -> null
            action.run == null -> ({ Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp), tint = Rex.textDim) })
            else -> ({
                IconButton(onClick = onMore) { Icon(Icons.Outlined.MoreHoriz, "More for ${action.label}", Modifier.size(20.dp), tint = Rex.textDim) }
            })
        },
        onClick = if (action.run == null) onMore else onRun,
    )
}
