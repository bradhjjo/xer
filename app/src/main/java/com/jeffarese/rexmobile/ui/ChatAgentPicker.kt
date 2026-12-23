package com.jeffarese.rexmobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PanTool
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal enum class AgentPage(val title: String) {
    MODE("Select mode"), MODEL("Model"), EFFORT("Effort"), MORE("More models");

    val isModelDetail get() = this == EFFORT || this == MORE
}

@Composable
internal fun AgentPickerButtons(
    controls: AgentControls,
    open: (AgentPage) -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (controls.modes.isNotEmpty()) {
            Box(
                Modifier.size(48.dp).then(if (readOnly) Modifier else Modifier
                    .roundClickable("Select mode") { open(AgentPage.MODE) }.semantics {
                        contentDescription = "Permission mode: ${controls.currentMode?.label ?: "Unknown"}"
                    }),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(36.dp).background(ChatLook.composerButton, CircleShape),
                    contentAlignment = Alignment.Center) {
                    ModeGlyph(controls.currentMode, ChatLook.composerButton, Modifier.size(20.dp))
                }
            }
        }
        if (controls.models.isNotEmpty() || controls.efforts.isNotEmpty()) {
            Box(Modifier.padding(start = 2.dp).widthIn(max = 210.dp).heightIn(min = 48.dp)
                .then(if (readOnly) Modifier else Modifier.roundClickable("Model and effort") { open(AgentPage.MODEL) }
                    .semantics { contentDescription = "Model and effort" }),
                contentAlignment = Alignment.Center) {
                Row(Modifier.heightIn(min = 36.dp).background(ChatLook.composerButton, CircleShape)
                    .layout { measurable, constraints ->
                        // Keep the reference padding unless less of it would save text.
                        val wanted = measurable.maxIntrinsicWidth(constraints.maxHeight)
                        val side = ((constraints.maxWidth - wanted) / 2).coerceIn(8.dp.roundToPx(), 15.5.dp.roundToPx())
                            .coerceAtMost(constraints.maxWidth / 2)
                        val text = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth - 2 * side))
                        layout(text.width + 2 * side, text.height) { text.placeRelative(side, 0) }
                    }, verticalAlignment = Alignment.CenterVertically) {
                    val effort = controls.currentEffort
                    Text(controls.currentModel?.label ?: "Model",
                        if (effort != null) Modifier.weight(1f, fill = false) else Modifier,
                        color = ChatLook.pillModel, fontSize = 13.3.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (effort != null) Text(effort.label, Modifier.padding(start = 4.dp),
                        color = ChatLook.pillEffort, fontSize = 13.3.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AgentPickerSheet(
    controls: AgentControls,
    page: AgentPage,
    canChange: Boolean,
    navigate: (AgentPage) -> Unit,
    close: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { keyboard?.hide() }
    var applying by remember(controls) { mutableStateOf<Pair<AgentPage, String>?>(null) }
    var error by remember(controls) { mutableStateOf<String?>(null) }
    val idle = applying == null
    fun change(destination: AgentPage) {
        error = null
        navigate(destination)
    }
    ChatModalBottomSheet(
        onDismissRequest = { if (idle) close() },
        modifier = if (page == AgentPage.MODE) {
            Modifier.heightIn(min = (LocalConfiguration.current.screenHeightDp.dp - 48.dp).coerceAtLeast(0.dp))
        } else Modifier,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = {
            idle || it != androidx.compose.material3.SheetValue.Hidden
        }),
        containerColor = ChatLook.sheet, contentColor = ChatLook.text,
        scrimColor = Color.Black.copy(alpha = 0.64f),
        dragHandle = null,
    ) {
        BackHandler(enabled = !idle || page.isModelDetail) {
            if (idle && page.isModelDetail) change(AgentPage.MODEL)
        }
        if (page == AgentPage.MODE) {
            Box(Modifier.fillMaxWidth().height(12.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(32.dp, 4.dp).background(ChatLook.panelEdge, CircleShape))
            }
        }
        Box(Modifier.fillMaxWidth().heightIn(min = if (page == AgentPage.MODE) 52.dp else 56.dp).padding(horizontal = 12.dp)) {
            IconButton(modifier = Modifier.align(Alignment.CenterStart), enabled = idle,
                onClick = { if (page.isModelDetail) change(AgentPage.MODEL) else close() }) {
                if (page.isModelDetail) Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back to models")
                else Icon(ChatClose, "Close", Modifier.size(17.dp))
            }
            Column(Modifier.align(Alignment.Center).padding(horizontal = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(page.title, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
                if (page == AgentPage.MODE) Text("Choose how ${controls.agentName} should work",
                    color = ChatLook.muted, fontSize = 13.sp, lineHeight = 17.sp)
            }
        }
        error?.let {
            Text(it, Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }, color = ChatLook.error, fontSize = 13.sp)
        }
        AnimatedContent(page, Modifier.weight(1f, fill = false), transitionSpec = {
            val direction = if (targetState.isModelDetail) 1 else -1
            (slideInHorizontally { it * direction / 3 } + fadeIn())
                .togetherWith(slideOutHorizontally { -it * direction / 3 } + fadeOut())
        }, label = "Agent settings page") { visible ->
            val (options, current) = when (visible) {
                AgentPage.MODE -> controls.modes to controls.currentMode
                AgentPage.MODEL -> controls.models.filter { it.primary } to controls.currentModel
                AgentPage.MORE -> controls.models.filterNot { it.primary } to controls.currentModel
                AgentPage.EFFORT -> controls.efforts to controls.currentEffort
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (options.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(ChatLook.sheetCard)) {
                    for ((index, option) in options.withIndex()) {
                        if (index > 0) PickerDivider()
                        val selected = current?.id == option.id
                        AgentPickerRow(option, visible, selected, applying == (visible to option.id),
                            enabled = idle && canChange && controls.canChange && !selected) {
                            if (applying != null || !controls.canChange) return@AgentPickerRow
                            error = null
                            applying = visible to option.id
                            scope.launch {
                                try {
                                    val confirmed = when (visible) {
                                        AgentPage.MODE -> controls.setMode(option)
                                        AgentPage.MODEL, AgentPage.MORE -> controls.setModel(option)
                                        AgentPage.EFFORT -> controls.setEffort(option)
                                    }
                                    if (!confirmed) error = "Couldn’t confirm the change to ${option.label}."
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    error = "Couldn’t apply ${option.label}."
                                } finally {
                                    applying = null
                                }
                            }
                        }
                    }
                }
                if (visible == AgentPage.EFFORT) Text(
                    "Higher effort means more thorough responses, but takes longer and uses your limits faster.",
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp), color = ChatLook.muted, fontSize = 13.sp,
                )
                if (visible == AgentPage.MODEL) {
                    if (controls.efforts.isNotEmpty()) AgentPageLink("Effort", idle, controls.currentEffort?.label) {
                        change(AgentPage.EFFORT)
                    }
                    if (controls.models.any { !it.primary }) AgentPageLink("More models", idle) {
                        change(AgentPage.MORE)
                    }
                    if (controls.modelPersistsGlobally) Text("Applies to all sessions of this agent",
                        color = ChatLook.muted, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun ModeGlyph(option: AgentOption?, on: Color, modifier: Modifier) {
    val (icon, tint) = when (option?.id) {
        "manual" -> Icons.Outlined.PanTool to ChatLook.text
        "accept edits" -> ChatCodeMode to ChatLook.acceptEditsGlyph(on)
        "plan" -> ChatPlanMode to ChatLook.planGlyph(on)
        "auto" -> ChatAutoMode to ChatLook.autoGlyph(on)
        else -> if (option?.warning == true) ChatWarning to ChatLook.bypassGlyph
            else Icons.Outlined.CheckCircle to ChatLook.muted
    }
    Icon(icon, null, modifier, tint = tint)
}

@Composable
private fun PickerDivider() {
    HorizontalDivider(thickness = 1.5.dp, color = ChatLook.sheet)
}

@Composable
private fun AgentPickerRow(
    option: AgentOption, page: AgentPage, selected: Boolean, applying: Boolean, enabled: Boolean, change: () -> Unit,
) {
    val labelColor = if (selected) ChatLook.pickerSelectionText else ChatLook.text
    val warning = page == AgentPage.EFFORT && option.warning
    val rowHeight = when {
        page == AgentPage.MODE -> 63.5.dp
        option.description != null -> 60.5.dp
        else -> 56.5.dp
    }
    Row(Modifier.fillMaxWidth().selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = change)
        .heightIn(min = rowHeight).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (page == AgentPage.MODE) ModeGlyph(option, ChatLook.sheetCard, Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(option.label, color = labelColor, fontSize = 16.5.sp, lineHeight = 21.sp,
                    fontWeight = if (selected && page != AgentPage.MODE) FontWeight.Medium else FontWeight.Normal,
                    modifier = Modifier.weight(1f, fill = false))
                val note = if (warning) "⚠ 5× or more usage" else option.note
                note?.let {
                    Text(it, Modifier.background(ChatLook.chip, CircleShape)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                        color = if (warning) ChatLook.warning else ChatLook.muted, fontSize = 11.sp, lineHeight = 13.sp)
                }
            }
            option.description?.let {
                Text(it, color = if (selected) labelColor else ChatLook.muted, fontSize = if (page == AgentPage.MODE) 14.sp else 13.5.sp, lineHeight = 17.sp)
            }
        }
        if (applying) CircularProgressIndicator(Modifier.size(22.dp), color = ChatLook.pickerSelectionMark, strokeWidth = 2.dp)
        else if (selected) Icon(ChatCheck, "Current", tint = ChatLook.pickerSelectionMark, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun AgentPageLink(name: String, enabled: Boolean, value: String? = null, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(ChatLook.sheetCard)
        .clickable(enabled = enabled, role = Role.Button, onClick = open).heightIn(min = 58.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), fontSize = 16.5.sp)
        value?.let { Text(it, color = ChatLook.muted) }
        ToolChevron()
    }
}
