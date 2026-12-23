package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.ScreenPrompt

internal data class ChatApproval(
    val title: String,
    val subject: String,
    val actions: List<Action>,
    val additionalContext: String? = null,
    val question: String? = null,
) {
    data class Action(val label: String, val option: PromptOption, val primary: Boolean = false)
}

internal enum class ApprovalTool(val title: String) {
    BASH("Bash wants to run:"),
    EDIT("Edit wants to change:"),
    WRITE("Write wants to create:"),
    WEB("Web Fetch wants to open:"),
    OTHER("Tool wants approval:"),
}

private val permissionQuestion = Regex(
    "do you want to (?:proceed|(?:run|create|edit|overwrite|write|fetch|allow|use|read) .+)\\?",
    RegexOption.IGNORE_CASE,
)

/** Only relabel the unambiguous one-time approval and denial. Other choices keep the scope
 * and order stated by the terminal. The feed can identify a tool, but not its complete input. */
internal fun chatApproval(prompt: ScreenPrompt, runningToolName: String?): ChatApproval? {
    if (prompt.kind != ScreenPrompt.Kind.MENU || prompt.chatQuestion || prompt.multiSelect) return null
    if (prompt.agentMenu != null) return agentChatApproval(prompt)
    val question = prompt.question?.trim()?.replace(Regex("\\s+"), " ") ?: return null
    if (!permissionQuestion.matches(question)) return null
    if (prompt.options.any { it.hidden || it.label.isBlank() || it.role != PromptOption.Role.ANSWER || it.number !in 1..9 } ||
        prompt.options.distinctBy { it.number }.size != prompt.options.size) return null

    val once = prompt.options.singleOrNull { it.meaning() in setOf("yes", "allow once", "yes, allow once") } ?: return null
    val deny = prompt.denial() ?: return null
    if (!prompt.contextHasTopRule || question.isElided() || prompt.context.any(String::isElided) ||
        prompt.options.any { it.label.isElided() || it.detail?.isElided() == true }) return null
    val header = prompt.context.firstOrNull()?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
    val kind = when (header) {
        "bash command" -> ApprovalTool.BASH
        "edit file", "update file", "overwrite file" -> ApprovalTool.EDIT
        "create file", "write file" -> ApprovalTool.WRITE
        "web fetch", "webfetch", "fetch url" -> ApprovalTool.WEB
        else -> when (runningToolName?.lowercase()) {
            "bash" -> ApprovalTool.BASH
            "edit", "multiedit", "notebookedit" -> ApprovalTool.EDIT
            "write" -> ApprovalTool.WRITE
            "webfetch" -> ApprovalTool.WEB
            else -> ApprovalTool.OTHER
        }
    }
    val subject = when (kind) {
        ApprovalTool.EDIT, ApprovalTool.WRITE, ApprovalTool.WEB -> prompt.context.getOrNull(1)
        else -> prompt.context.drop(1).joinToString("\n")
    }?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val additionalContext = when (kind) {
        ApprovalTool.EDIT, ApprovalTool.WRITE, ApprovalTool.WEB -> prompt.context.drop(2).joinToString("\n").ifBlank { null }
        else -> null
    }
    return ChatApproval(kind.title, subject, prompt.options.map { option ->
        when (option) {
            once -> ChatApproval.Action("Allow once", option, primary = true)
            deny -> ChatApproval.Action("Deny", option)
            else -> ChatApproval.Action(
                if (option.meaning() in setOf("yes, allow for this session", "allow for this session", "always allow for this session"))
                    "Always allow for this session" else option.label,
                option,
            )
        }
    }, additionalContext, question = question.takeUnless { it.equals("Do you want to proceed?", ignoreCase = true) })
}

private fun agentChatApproval(prompt: ScreenPrompt): ChatApproval? {
    val (tool, subject) = prompt.context.takeIf { it.size >= 2 } ?: return null
    if (subject.isBlank() || prompt.context.any(String::isElided) || prompt.options.any { it.label.isElided() }) return null
    val raw = prompt.options.map(PromptOption::label)
    val labels = when (prompt.agentMenu) {
        ScreenPrompt.AgentMenu.CODEX_APPROVAL -> listOf("Allow once", raw[1].removePrefix("Yes, and don't ask again ").removeSuffix(" (p)")
            .replaceFirstChar(Char::uppercase) + " (Always allow)", "Deny")
        ScreenPrompt.AgentMenu.OMP_APPROVAL -> listOf("Allow once", "Always allow for this session", "Deny")
        ScreenPrompt.AgentMenu.AGY_APPROVAL -> if (tool == "Create file") listOf("Allow once", "Deny") else listOf(
            "Allow once", raw[1].agyScope(), raw[2].agyScope(), "Deny",
        ) + raw.drop(4).map(String::agyScope)
        else -> return null
    }
    val title = when (tool.lowercase()) {
        "bash", "bash command" -> ApprovalTool.BASH.title
        "write", "create file" -> ApprovalTool.WRITE.title
        "edit" -> ApprovalTool.EDIT.title
        else -> "$tool wants approval:"
    }
    return ChatApproval(title, subject, prompt.options.zip(labels).mapIndexed { i, (option, label) ->
        ChatApproval.Action(label, option, primary = i == 0)
    }, prompt.context.drop(2).joinToString("\n").ifBlank { null }, prompt.question)
}

/** Agy states what each rule covers, such as a command prefix, so keep its own words. */
private fun String.agyScope() = removePrefix("Yes, and ").removePrefix("No, and ").replaceFirstChar(Char::uppercase)

private fun String.isElided() = '…' in this || "..." in this
private fun PromptOption.meaning() = label.trim().replace('’', '\'').replace(Regex("\\s+"), " ").lowercase()

private fun PromptOption.isDenial() = !hidden && role == PromptOption.Role.ANSWER &&
    meaning().removeSuffix(" (esc)") in setOf("no", "deny", "no, and tell claude what to do differently")

private fun ScreenPrompt.denial(): PromptOption? {
    if (multiSelect) return null
    val no = options.singleOrNull(PromptOption::isDenial) ?: return null
    if (kind == ScreenPrompt.Kind.YES_NO) return no.takeIf { it.answer in setOf("n", "no", null) && it.meaning() == "no" }
    return no.takeUnless { it.number in 1..9 && options.count { o -> o.number == it.number } > 1 }
}

/** An unverified menu never falls through to the terminal's tappable choices in Chat. */
internal fun unreadableChatApproval(prompt: ScreenPrompt, allowDeny: Boolean = true) = ChatApproval(
    prompt.question ?: "Review this prompt",
    prompt.context.joinToString("\n"),
    if (allowDeny && prompt.agentMenu == null) listOfNotNull(prompt.denial()?.let { ChatApproval.Action("Deny", it) }) else emptyList(),
)

@Composable
internal fun ChatApprovalCard(
    approval: ChatApproval?,
    fallback: ChatApproval,
    onChoose: (PromptOption) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onReviewInTerminal: () -> Unit,
    readOnly: Boolean = false,
    workingDirectory: String? = null,
) {
    val overflow = remember(approval) { mutableStateOf(false) }
    val reviewOnly = approval == null || overflow.value
    val card = if (reviewOnly) fallback else checkNotNull(approval)
    val checkLayout: (TextLayoutResult) -> Unit = {
        if (!reviewOnly && it.hasVisualOverflow) overflow.value = true
    }
    val shape = RoundedCornerShape(32.dp)
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp)
            .then(if (readOnly) Modifier else Modifier.maxHeightFraction(0.60f)).clip(shape)
            .background(ChatLook.composer).border(1.dp, approvalEdge, shape)
            .semantics { paneTitle = card.title }
            .verticalScroll(rememberScrollState(), enabled = !readOnly).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(36.dp).background(ChatLook.composerButton, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center) {
                Icon(CommandGlyph, null, Modifier.size(18.dp), tint = ChatLook.text)
            }
            Column(Modifier.weight(1f)) {
                Text(card.title, color = ChatLook.text, fontWeight = FontWeight.Medium, fontSize = 16.5.sp,
                    onTextLayout = checkLayout)
                val path = if (reviewOnly) null else remember(workingDirectory) { prettyPath(workingDirectory) }
                if (path != null) {
                    Text(path, color = ChatLook.muted, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val subject = listOfNotNull(card.subject, card.additionalContext).joinToString("\n")
        if (!reviewOnly) {
            ApprovalSubject(subject, checkLayout)
            card.question?.let { Text(it, Modifier.fillMaxWidth(), color = ChatLook.text, fontSize = 14.sp, onTextLayout = checkLayout) }
        }
        if (reviewOnly) Text(
            "The full prompt cannot be verified in Chat.", color = ChatLook.muted, fontSize = 13.sp,
        )
        val action: @Composable (ChatApproval.Action, Modifier) -> Unit = { (label, option, primary), space ->
            ApprovalButton(label, primary, space, enabled, readOnly, option.detail, checkLayout) {
                if (reviewOnly) {
                    if (option.isDenial() && fallback.actions.any { it.option == option }) onChoose(option)
                } else if (!overflow.value) onChoose(option)
            }
        }
        val deny = card.actions.singleOrNull { it.option.isDenial() }
        val allow = card.actions.singleOrNull { it.primary }
        if (!reviewOnly && card.actions.size == 2 && deny != null && allow != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                action(deny, Modifier.weight(1f))
                action(allow, Modifier.weight(1f))
            }
        } else Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            if (reviewOnly) ApprovalButton("Review in Terminal", true, Modifier.fillMaxWidth(),
                enabled = true, readOnly = readOnly, onClick = onReviewInTerminal)
            for (choice in card.actions) {
                if (!reviewOnly || choice.option.isDenial()) action(choice, Modifier.fillMaxWidth())
            }
        }
        if (reviewOnly) ApprovalSubject(subject, checkLayout)
    }
}

@Composable
private fun ApprovalSubject(subject: String, onTextLayout: (TextLayoutResult) -> Unit) {
    if (subject.isNotBlank()) Text(
        subject, color = ChatLook.text, fontFamily = Rex.mono, fontSize = 13.sp, lineHeight = 19.sp,
        modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp)
            .background(ChatLook.composerButton, RoundedCornerShape(16.dp))
            .wrapContentHeight(Alignment.CenterVertically).padding(horizontal = 12.dp, vertical = 8.dp),
        onTextLayout = onTextLayout,
    )
}

private val approvalEdge get() = if (Rex.palette.dark) Color(0xFF545454) else ChatLook.panelEdge

@Composable
private fun ApprovalButton(
    label: String, primary: Boolean, modifier: Modifier, enabled: Boolean, readOnly: Boolean,
    detail: String? = null, onTextLayout: (TextLayoutResult) -> Unit = {}, onClick: () -> Unit,
) {
    val shape = CircleShape
    val color = if (!enabled) ChatLook.disabledText else if (primary) ChatLook.actionInk else ChatLook.text
    Column(
        modifier.heightIn(min = 48.dp).clip(shape)
            .then(if (readOnly) Modifier else Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick))
            .padding(vertical = 5.5.dp).clip(shape)
            .then(when {
                !enabled -> Modifier.background(ChatLook.disabledFill)
                primary -> Modifier.background(ChatLook.actionFill)
                else -> Modifier.border(1.dp, approvalEdge, shape)
            })
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, color = color, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
            textAlign = TextAlign.Center, onTextLayout = onTextLayout)
        if (!detail.isNullOrBlank()) Text(detail, color = color, fontSize = 12.sp, lineHeight = 16.sp,
            textAlign = TextAlign.Center, onTextLayout = onTextLayout)
    }
}
