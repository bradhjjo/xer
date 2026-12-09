package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.terminal.ScreenInfo

/** The last visible Claude settings, shared by the terminal strip and chat composer. */
internal class ClaudePickerState(private val app: AppModel, private val blockId: String?) {
    var model by mutableStateOf(blockId?.let { app.models[it] })
        private set
    var effort by mutableStateOf(blockId?.let { app.efforts[it] })
        private set
    var ultracode by mutableStateOf(false)
        private set
    /** Held here, not in the pill, so the sheet stays open when the composer folds to one row behind it. */
    var sheetOpen by mutableStateOf(false)

    private var observedModel: String? = null
    private var observedEffort: String? = null
    private var answeredModel: String? = null
    private var answeredEffort: String? = null

    fun observe(screen: ScreenInfo) {
        if (screen.prompt != null) return
        screen.claudeModel?.takeIf { it != observedModel }?.let {
            observedModel = it
            rememberModel(it)
        }
        screen.claudeEffort?.takeIf { it != observedEffort }?.let {
            observedEffort = it
            rememberEffort(it)
        }
    }

    /** The model and effort of the session's latest answer, for when the status line is cut off. */
    fun observeFeed(items: List<ChatItem>) {
        val latest = items.lastOrNull { it.model != null || it.effort != null } ?: return
        latest.model?.let(::claudeModelName)?.takeIf { it != answeredModel }?.let {
            answeredModel = it
            rememberModel(it)
        }
        latest.effort?.takeIf { it in EFFORT_LEVELS && it != answeredEffort }?.let {
            answeredEffort = it
            rememberEffort(it)
        }
    }

    fun sent(command: String) {
        modelSetBy(command)?.let { if (model?.substringBefore(' ') != it) rememberModel(it) }
        effortSetBy(command)?.let(::rememberEffort)
        when (command.trim()) {
            "/effort ultracode on" -> ultracode = true
            "/effort ultracode off" -> ultracode = false
        }
    }

    private fun rememberModel(value: String) {
        model = value
        if (blockId != null) app.models[blockId] = value
    }

    private fun rememberEffort(value: String) {
        effort = value
        if (blockId != null) app.efforts[blockId] = value
    }
}

@Composable
internal fun rememberClaudePicker(
    app: AppModel, blockId: String?, info: State<ScreenInfo>, isClaude: Boolean, feed: List<ChatItem>? = null,
): ClaudePickerState {
    val picker = remember(app, blockId) { ClaudePickerState(app, blockId) }
    LaunchedEffect(picker, info, isClaude) {
        if (isClaude) snapshotFlow { info.value }.collect(picker::observe)
    }
    LaunchedEffect(picker, feed, isClaude) {
        if (isClaude && feed != null) picker.observeFeed(feed)
    }
    return picker
}

private val CLAUDE_MODEL_ID = Regex("""claude-(opus|sonnet|haiku|fable)-(\d+)(?:-(\d{1,2}))?(?:-\d{8})?(?:\[[^]]*])?""")

/** "Opus 5.5" for an API model id such as "claude-opus-5-5", or null for one it doesn't know. */
internal fun claudeModelName(id: String): String? = CLAUDE_MODEL_ID.matchEntire(id)?.destructured?.let { (family, major, minor) ->
    family.replaceFirstChar { it.uppercaseChar() } + " " + major + minor.takeIf { it.isNotEmpty() }?.let { ".$it" }.orEmpty()
}

private fun effortLabel(level: String): String =
    if (level == "xhigh") "Extra" else level.replaceFirstChar { it.uppercaseChar() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelPicker(
    picker: ClaudePickerState,
    enabled: Boolean,
    onCommand: (String) -> Unit,
    compact: Boolean,
    readOnly: Boolean = false,
) {
    var open by picker::sheetOpen
    var effortPage by remember { mutableStateOf(false) }
    if (!readOnly) LaunchedEffect(enabled) { if (!enabled) open = false }
    // As in the Claude app, the effort is muted after the model's name.
    val label = buildAnnotatedString {
        append(picker.model ?: if (picker.effort == null) "Model" else "")
        picker.effort?.let {
            if (picker.model != null) append(" ")
            withStyle(SpanStyle(color = ChatLook.muted)) { append(effortLabel(it)) }
        }
    }
    Box(Modifier.heightIn(min = 48.dp)
        .then(if (readOnly) Modifier else Modifier.clickable(enabled = enabled, role = Role.Button, onClickLabel = "Select model") {
            effortPage = false
            open = true
        }), contentAlignment = Alignment.Center) {
        Text(label, Modifier.alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(50)).background(ChatLook.composerButton)
            .padding(horizontal = 12.dp, vertical = if (compact) 4.dp else 8.dp),
            color = ChatLook.text, fontSize = if (compact) 12.sp else 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (!readOnly && open && enabled) {
        ModalBottomSheet(
            onDismissRequest = { open = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = ChatLook.panel,
            contentColor = ChatLook.text,
        ) {
            Box(Modifier.fillMaxWidth().height(48.dp)) {
                Text(if (effortPage) "Effort" else "Select model", Modifier.align(Alignment.Center), fontSize = 18.sp)
                IconButton(
                    onClick = { if (effortPage) effortPage = false else open = false },
                    modifier = Modifier.align(Alignment.CenterStart),
                ) {
                    if (effortPage) Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back to models")
                    else Icon(Icons.Outlined.Close, "Close")
                }
            }
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                    .padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (effortPage) {
                    PickerGroup {
                        EFFORT_LEVELS.forEachIndexed { index, level ->
                            if (index > 0) HorizontalDivider(color = Rex.divider)
                            PickerRow(
                                effortLabel(level), selected = level == picker.effort,
                                warning = if (level == "max") "Uses limits much faster" else null,
                            ) {
                                open = false
                                onCommand("/effort $level")
                            }
                        }
                    }
                    PickerGroup {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 54.dp)
                                .toggleable(picker.ultracode, role = Role.Switch) {
                                    onCommand("/effort ultracode ${if (it) "on" else "off"}")
                                }.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Ultracode", Modifier.weight(1f))
                            Switch(checked = picker.ultracode, onCheckedChange = null)
                        }
                    }
                } else {
                    PickerGroup {
                        CLAUDE_MODELS.entries.forEachIndexed { index, (name, description) ->
                            if (index > 0) HorizontalDivider(color = Rex.divider)
                            val current = picker.model?.substringBefore(' ').equals(name, ignoreCase = true)
                            PickerRow(
                                name = picker.model?.takeIf { current } ?: name,
                                description = description, selected = current,
                            ) {
                                open = false
                                onCommand("/model ${name.lowercase()}")
                            }
                        }
                    }
                    PickerGroup {
                        PickerRow("Effort", value = picker.effort?.let(::effortLabel) ?: "Unknown") { effortPage = true }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ChatLook.composer),
        content = content,
    )
}

@Composable
private fun PickerRow(
    name: String,
    description: String? = null,
    selected: Boolean = false,
    warning: String? = null,
    value: String? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 16.sp)
            if (description != null) Text(description, color = ChatLook.muted, fontSize = 13.sp)
            if (warning != null) Text(
                warning, color = ChatLook.working, fontSize = 11.sp,
                modifier = Modifier.background(ChatLook.working.copy(alpha = 0.12f), RoundedCornerShape(50))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (selected) Icon(Icons.Outlined.Check, "Current", tint = Rex.accent)
        if (value != null) {
            Text(value, color = ChatLook.muted)
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = ChatLook.muted)
        }
    }
}
