package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Choose which of [all] show, and in what order: those [shown] in a list to move up and down or
 * take off, then the rest to put back at the end.
 */
@Composable
internal fun ArrangePage(
    title: String,
    detail: String,
    shown: List<String>,
    all: List<String>,
    label: (String) -> String,
    mono: Boolean,
    onChange: (List<String>) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val off = all.filterNot { it in shown }
    fun change(to: List<String>) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onChange(to)
    }
    fun move(i: Int, by: Int) = change(shown.toMutableList().apply { add(i + by, removeAt(i)) })
    SubPage(title, onBack) {
        LazyColumn(contentPadding = readableListPadding()) {
            item("detail") {
                Text(detail, color = Rex.textDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
            }
            item("shown") { Box(Modifier.padding(bottom = 8.dp)) { SectionTitle("Shown") } }
            if (shown.isEmpty()) {
                item("empty") { Card(Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade())) { SettingRow("Nothing", "Add some from below") } }
            }
            itemsIndexed(shown, key = { _, id -> "row:$id" }) { i, id ->
                ArrangeGroupRow(i, shown.lastIndex, Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade())) {
                    ArrangeRow(label(id), mono) {
                        IconButton(onClick = { move(i, -1) }, enabled = i > 0) {
                            Icon(Icons.Outlined.KeyboardArrowUp, "Move ${label(id)} up", tint = if (i > 0) Rex.text else Rex.textFaint)
                        }
                        IconButton(onClick = { move(i, 1) }, enabled = i < shown.lastIndex) {
                            Icon(Icons.Outlined.KeyboardArrowDown, "Move ${label(id)} down", tint = if (i < shown.lastIndex) Rex.text else Rex.textFaint)
                        }
                        IconButton(onClick = { change(shown - id) }) {
                            Icon(Icons.Outlined.Remove, "Hide ${label(id)}", tint = Rex.error)
                        }
                    }
                }
            }
            if (off.isNotEmpty()) {
                item("hidden") {
                    Box(Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()).padding(vertical = 8.dp)) { SectionTitle("Hidden") }
                }
                itemsIndexed(off, key = { _, id -> "row:$id" }) { i, id ->
                    ArrangeGroupRow(i, off.lastIndex, Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade())) {
                        ArrangeRow(label(id), mono, dim = true) {
                            IconButton(onClick = { change(shown + id) }) {
                                Icon(Icons.Outlined.Add, "Show ${label(id)}", tint = Rex.done)
                            }
                        }
                    }
                }
            }
            item("reset") {
                Card(Modifier.animateItem(Motion.fade(), Motion.size(), Motion.fade()).padding(top = 8.dp)) {
                    SettingRow("Reset to the defaults", null, onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onReset() })
                }
            }
        }
    }
}

@Composable
private fun ArrangeGroupRow(index: Int, lastIndex: Int, modifier: Modifier, content: @Composable () -> Unit) {
    val top = if (index == 0) 18.dp else 0.dp
    val bottom = if (index == lastIndex) 18.dp else 0.dp
    Card(modifier, RoundedCornerShape(top, top, bottom, bottom)) {
        if (index > 0) Divider()
        content()
    }
}

@Composable
private fun ArrangeRow(label: String, mono: Boolean, dim: Boolean = false, actions: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label, color = if (dim) Rex.textDim else Rex.text, fontFamily = if (mono) Rex.mono else null,
            fontSize = 15.sp, modifier = Modifier.weight(1f),
        )
        actions()
    }
}
