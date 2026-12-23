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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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
                Box(Modifier.size(36.dp).background(ChatLook.composerButton, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Shield, null, Modifier.size(18.dp),
                        tint = if (controls.currentMode?.warning == true) ChatLook.warning else ChatLook.text)
                }
            }
        }
        if (controls.models.isNotEmpty() || controls.efforts.isNotEmpty()) {
            Box(Modifier.heightIn(min = 48.dp)
                .then(if (readOnly) Modifier else Modifier.roundClickable("Model and effort") { open(AgentPage.MODEL) }
                    .semantics { contentDescription = "Model and effort" }),
                contentAlignment = Alignment.Center) {
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(color = ChatLook.pillModel)) { append(controls.currentModel?.label ?: "Model") }
                    controls.currentEffort?.let {
                        withStyle(SpanStyle(color = ChatLook.pillEffort)) { append(" · ${it.label}") }
                    }
                }, Modifier.background(ChatLook.composerButton, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp), fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    ModalBottomSheet(
        onDismissRequest = { if (idle) close() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = {
            idle || it != androidx.compose.material3.SheetValue.Hidden
        }),
        containerColor = ChatLook.sheet, contentColor = ChatLook.text,
    ) {
        BackHandler(enabled = !idle || page.isModelDetail) {
            if (idle && page.isModelDetail) change(AgentPage.MODEL)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(enabled = idle, onClick = { if (page.isModelDetail) change(AgentPage.MODEL) else close() }) {
                if (page.isModelDetail) Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back to models")
                else Icon(Icons.Outlined.Close, "Close")
            }
            Text(page.title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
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
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (visible == AgentPage.MODE) {
                    Text("Choose how ${controls.agentName} should work", color = ChatLook.muted, fontSize = 14.sp)
                }
                for (option in options) {
                    val selected = current?.id == option.id
                    AgentPickerRow(option, selected, applying == (visible to option.id),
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
                if (visible == AgentPage.MODEL) {
                    if (controls.efforts.isNotEmpty()) AgentPageLink("Effort", idle, controls.currentEffort?.label) {
                        change(AgentPage.EFFORT)
                    }
                    if (controls.models.any { !it.primary }) AgentPageLink("More models", idle) { change(AgentPage.MORE) }
                    if (controls.modelPersistsGlobally) Text("Applies to all sessions of this agent",
                        color = ChatLook.muted, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun AgentPickerRow(option: AgentOption, selected: Boolean, applying: Boolean, enabled: Boolean, change: () -> Unit) {
    val labelColor = when {
        selected -> ChatLook.activityLink
        option.warning -> ChatLook.warning
        else -> ChatLook.text
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ChatLook.sheetCard)
        .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = change)
        .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(option.label, color = labelColor, fontWeight = FontWeight.Medium)
            option.description?.let { Text(it, color = ChatLook.muted, fontSize = 13.sp) }
            option.note?.let {
                Text(it, Modifier.padding(top = 3.dp).background(ChatLook.chip, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp), color = ChatLook.muted, fontSize = 11.sp)
            }
        }
        if (applying) CircularProgressIndicator(Modifier.size(18.dp), color = ChatLook.activityLink, strokeWidth = 2.dp)
        else if (selected) Icon(Icons.Outlined.Check, "Current", tint = ChatLook.activityLink, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun AgentPageLink(name: String, enabled: Boolean, value: String? = null, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ChatLook.sheetCard)
        .clickable(enabled = enabled, role = Role.Button, onClick = open).heightIn(min = 48.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f))
        value?.let { Text(it, color = ChatLook.muted) }
        ToolChevron()
    }
}
