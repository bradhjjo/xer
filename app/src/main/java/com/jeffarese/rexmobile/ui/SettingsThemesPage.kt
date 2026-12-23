package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.model.Appearance
import com.jeffarese.rexmobile.model.RexTheme
import com.jeffarese.rexmobile.model.Themes
import com.jeffarese.rexmobile.terminal.RemoteTerminal
import com.jeffarese.rexmobile.model.AppModel

/**
 * The app's themes, dark then light, each with a swatch of its colors. Choosing one wears it at once,
 * and a light one chosen while the app is dark (or a dark one while light) makes it so.
 */
@Composable
internal fun ThemesPage(model: AppModel, onBack: () -> Unit) {
    val settings = model.settings
    val themeDark by settings.themeDark.flow.collectOnMain()
    val themeLight by settings.themeLight.flow.collectOnMain()
    val blurredChat by settings.blurredChatBackground.flow.collectOnMain()
    val appearance by settings.appearance.flow.collectOnMain()
    val (dark, light) = remember { model.themes.all.partition { it.dark } }
    fun choose(theme: RexTheme?) {
        val isDark = theme?.dark ?: true
        if (isDark) settings.themeDark.value = theme?.id ?: Themes.DEFAULT else settings.themeLight.value = theme.id
        if (appearance != Appearance.SYSTEM) settings.appearance.value = if (isDark) Appearance.DARK else Appearance.LIGHT
    }
    SubPage("Theme", onBack) {
        LazyColumn(contentPadding = readableListPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(
                    "Each theme colors the terminals too. With Appearance as the phone is, the app wears your dark one or your light one.",
                    color = Rex.textDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                )
            }
            item { SectionTitle("Chat background") }
            item {
                Card {
                    ChatBackgroundOption("Solid", !blurredChat) { settings.blurredChatBackground.value = false }
                    Divider()
                    ChatBackgroundOption("Blurred terminal", blurredChat) { settings.blurredChatBackground.value = true }
                }
            }
            item { SectionTitle("Dark") }
            item {
                Card {
                    ThemeRow(Themes.DEFAULT_NAME, "This app's own", Palette.Default.bg, Palette.Default.accent, DEFAULT_SWATCH, themeDark == Themes.DEFAULT) { choose(null) }
                    dark.forEach { t ->
                        Divider()
                        ThemeRow(t.name, null, Color(t.color("canvas")), Color(t.color("accent")), swatchOf(t), themeDark == t.id) { choose(t) }
                    }
                }
            }
            item { SectionTitle("Light") }
            item {
                Card {
                    light.forEachIndexed { i, t ->
                        if (i > 0) Divider()
                        ThemeRow(t.name, null, Color(t.color("canvas")), Color(t.color("accent")), swatchOf(t), themeLight == t.id) { choose(t) }
                    }
                }
            }
        }
    }
}

/** The Glass terminal's red, green, yellow and blue. */
private val DEFAULT_SWATCH = (1..4).map { Color(RemoteTerminal.DEFAULT_COLORS[it]) }

/** A theme's red, green, yellow and blue, as its terminals show them. */
private fun swatchOf(t: RexTheme) = (1..4).map { Color(RexTheme.argb(t.terminal.palette[it])) }

@Composable
private fun ThemeRow(name: String, detail: String?, bg: Color, accent: Color, dots: List<Color>, chosen: Boolean, onChoose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .selectable(selected = chosen, role = Role.RadioButton, onClick = onChoose)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.size(width = 64.dp, height = 36.dp).clip(RoundedCornerShape(9.dp)).background(bg)
                .border(0.5.dp, Rex.divider, RoundedCornerShape(9.dp)).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(width = 3.dp, height = 16.dp).clip(RoundedCornerShape(2.dp)).background(accent))
            dots.forEach { Box(Modifier.size(8.dp).clip(CircleShape).background(it)) }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = Rex.text, fontWeight = FontWeight.Medium)
            detail?.let { Text(it, color = Rex.textDim, fontSize = 13.sp) }
        }
        Box(Modifier.size(24.dp)) {
            androidx.compose.animation.AnimatedVisibility(chosen, enter = fadeIn(Motion.fade()), exit = fadeOut(Motion.fade())) {
                Icon(Icons.Outlined.Check, "Chosen", tint = Rex.accent)
            }
        }
    }
}

@Composable
private fun ChatBackgroundOption(label: String, chosen: Boolean, onChoose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected = chosen, role = Role.RadioButton, onClick = onChoose)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), color = Rex.text)
        if (chosen) Icon(Icons.Outlined.Check, null, tint = Rex.accent)
    }
}
