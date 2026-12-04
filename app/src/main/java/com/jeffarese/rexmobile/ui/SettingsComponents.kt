package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A section's name: a heading to a screen reader, which can then move from one section to the next. */
@Composable
internal fun SectionTitle(text: String) {
    Text(
        text, color = Rex.textDim, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
        modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp).semantics { heading() },
    )
}

@Composable
internal fun Card(
    modifier: Modifier = Modifier, shape: RoundedCornerShape = RoundedCornerShape(18.dp), content: @Composable () -> Unit,
) {
    Column(modifier.fillMaxWidth().clip(shape).background(Rex.surface)) { content() }
}

@Composable
internal fun SettingsVisibility(visible: Boolean, content: @Composable ColumnScope.() -> Unit) {
    AnimatedVisibility(
        visible,
        enter = expandVertically(Motion.size()) + fadeIn(Motion.fade()),
        exit = shrinkVertically(Motion.size()) + fadeOut(Motion.fade()),
    ) { Column(content = content) }
}

@Composable
private fun FadingSettingLabel(text: String?, color: Color) {
    AnimatedContent(text, transitionSpec = { Motion.crossFade() }, label = "Setting label") { label ->
        label?.let { Text(it, color = color, fontSize = 13.sp) }
    }
}

@Composable
internal fun Divider() = HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 16.dp))

@Composable
internal fun SettingRow(
    title: String,
    detail: String?,
    onClick: (() -> Unit)? = null,
    fadeDetail: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 16.dp, end = if (trailing != null) 8.dp else 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Rex.text, fontWeight = FontWeight.Medium)
            if (fadeDetail) FadingSettingLabel(detail, Rex.textDim)
            else detail?.let { Text(it, color = Rex.textDim, fontSize = 13.sp) }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
internal fun SwitchRow(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    // The whole row toggles, and reads as one switch to a screen reader.
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Rex.text, fontWeight = FontWeight.Medium)
            FadingSettingLabel(detail, Rex.textDim)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked, onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Rex.onAccent, checkedTrackColor = Rex.accent,
                uncheckedThumbColor = Rex.textDim, uncheckedTrackColor = Rex.surfaceHigh, uncheckedBorderColor = Rex.divider,
            ),
        )
    }
}

@Composable
internal fun <T> ChoiceRow(
    title: String,
    value: T,
    choices: List<T>,
    detail: String? = null,
    label: (T) -> String,
    onChoose: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { open = true }
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Rex.text, fontWeight = FontWeight.Medium)
            FadingSettingLabel(detail, Rex.textDim)
        }
        Spacer(Modifier.width(12.dp))
        // The menu drops from the value it changes.
        Box {
            AnimatedContent(label(value), Modifier.widthIn(max = 170.dp), transitionSpec = { Motion.crossFade() }, label = title) {
                Text(it, color = Rex.accent, fontSize = 14.sp, maxLines = 1)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { c ->
                    DropdownMenuItem(
                        text = { Text(label(c)) },
                        trailingIcon = { if (c == value) Icon(Icons.Outlined.Check, "Chosen", tint = Rex.accent) },
                        onClick = {
                            open = false
                            onChoose(c)
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun Stepper(value: String, canDown: Boolean, canUp: Boolean, onStep: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onStep(-1) }, enabled = canDown) {
            Icon(Icons.Outlined.Remove, "Smaller", tint = if (canDown) Rex.text else Rex.textFaint)
        }
        AnimatedContent(value, Modifier.widthIn(min = 24.dp), transitionSpec = { Motion.crossFade() }, label = "Text size") {
            Text(it, color = Rex.text, fontFamily = Rex.mono, fontSize = 15.sp)
        }
        IconButton(onClick = { onStep(1) }, enabled = canUp) {
            Icon(Icons.Outlined.Add, "Larger", tint = if (canUp) Rex.text else Rex.textFaint)
        }
    }
}

/** A toggle shaped like the key bar's keys: lit when on, outlined and faint when off. */
@Composable
internal fun SettingsChip(label: String, on: Boolean, mono: Boolean = false, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    val fill by animateColorAsState(if (on) Rex.keyActive else Color.Transparent, Motion.fade())
    val border by animateColorAsState(if (on) Rex.accent else Rex.divider, Motion.fade())
    val ink by animateColorAsState(if (on) Rex.text else Rex.textFaint, Motion.fade())
    Box(
        Modifier.height(36.dp).widthIn(min = 42.dp).clip(shape)
            .background(fill).border(0.5.dp, border, shape)
            .toggleable(value = on, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, color = ink, fontSize = 13.sp,
            fontFamily = if (mono) Rex.mono else null,
        )
    }
}

/** A way into another screen, shaped like [SettingsChip], with an arrow to say so. */
@Composable
internal fun LinkChip(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    Row(
        Modifier.height(36.dp).clip(shape)
            .border(0.5.dp, Rex.divider, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 11.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FadingSettingLabel(label, Rex.text)
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Rex.textDim, modifier = Modifier.size(18.dp))
    }
}

/** Plain pages under Settings, with their own back arrow. */
@Composable
internal fun SubPage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(Rex.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Rex.text) }
            Text(title, style = MaterialTheme.typography.titleLarge, color = Rex.text, modifier = Modifier.weight(1f))
        }
        content()
    }
}
