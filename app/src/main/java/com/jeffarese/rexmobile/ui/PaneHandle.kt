package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.programOf
import kotlinx.coroutines.delay

internal val PANE_HANDLE_HEIGHT = 36.dp

@Composable
internal fun PaneHandle(
    panes: List<String>,
    selected: String?,
    metas: Map<String, BlockMeta>,
    onSelect: (String) -> Unit,
    onSplit: () -> Unit,
    canSplit: Boolean,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(panes, selected) {
        val index = panes.indexOf(selected)
        if (index >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            listState.animateScrollToItem(index)
        }
    }
    Row(
        modifier.height(PANE_HANDLE_HEIGHT).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(
            modifier = Modifier.weight(1f, fill = false).clip(CircleShape).selectableGroup(),
            state = listState,
        ) {
            itemsIndexed(panes, key = { _, id -> id }) { index, id ->
                val meta = metas[id]
                val title = blockTitle(meta)
                val active = id == selected
                val color by animateColorAsState(if (active) Rex.accentSoft else Color.Transparent, Motion.fade(), label = "pane selection")
                Box(
                    Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade())
                        .size(width = 38.dp, height = 26.dp).clip(CircleShape)
                        .selectable(selected = active, role = Role.Tab) { onSelect(id) }
                        .semantics { contentDescription = "Pane ${index + 1}, $title" }
                        .background(color),
                    contentAlignment = Alignment.Center,
                ) {
                    ProgramIcon(programOf(meta), size = 17.dp)
                }
            }
        }
        Box(
            Modifier.size(PANE_HANDLE_HEIGHT).clip(CircleShape)
                .clickable(enabled = canSplit, role = Role.Button, onClick = onSplit),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.Add, "Split pane", modifier = Modifier.size(16.dp),
                tint = if (canSplit) Rex.text else Rex.textDim,
            )
        }
    }
}

@Composable
internal fun PaneMap(
    panes: List<Pair<String, List<Double>>>,
    selected: String?,
    modifier: Modifier = Modifier,
) {
    var visible by remember { mutableStateOf(false) }
    var observed by remember { mutableStateOf(selected) }
    LaunchedEffect(selected) {
        if (selected != observed) {
            observed = selected
            visible = true
            delay(1_200)
            visible = false
        }
    }
    AnimatedVisibility(
        visible && panes.size > 1, modifier = modifier,
        enter = fadeIn(Motion.fade()), exit = fadeOut(Motion.fade()),
    ) {
        val colors = panes.associate { (id, _) ->
            id to key(id) {
                animateColorAsState(if (id == selected) Rex.accent else Rex.divider, Motion.fade(), label = "map selection").value
            }
        }
        Canvas(
            Modifier.size(width = 50.dp, height = 32.dp)
                .alpha(0.5f)
                .clip(RoundedCornerShape(6.dp)).background(Rex.surfaceHigh)
                .semantics { contentDescription = "Pane map" }.padding(3.dp),
        ) {
            val gap = 1.dp.toPx()
            panes.forEach { (id, rect) ->
                val (x, y, w, h) = rect
                drawRoundRect(
                    color = colors.getValue(id),
                    topLeft = Offset(x.toFloat() * size.width + gap / 2, y.toFloat() * size.height + gap / 2),
                    size = Size((w.toFloat() * size.width - gap).coerceAtLeast(0f), (h.toFloat() * size.height - gap).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }
        }
    }
}
