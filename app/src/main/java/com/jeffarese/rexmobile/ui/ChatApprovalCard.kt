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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import com.jeffarese.rexmobile.terminal.ScreenReader

internal data class ChatApproval(
    val title: String,
    val glyph: String,
    val subject: String,
    val actions: List<Action>,
    val additionalContext: String? = null,
    val question: String? = null,
) {
    data class Action(val label: String, val option: PromptOption, val primary: Boolean = false)
}

private enum class ApprovalTool(val title: String, val glyph: String) {
    BASH("Bash wants to run:", ">_"),
    EDIT("Edit wants to change:", "✎"),
    WRITE("Write wants to create:", "+"),
    WEB("Web Fetch wants to open:", "↗"),
    OTHER("Tool wants approval:", "◇"),
}

private val permissionQuestion = Regex(
    "do you want to (?:proceed|(?:run|create|edit|overwrite|write|fetch|allow|use|read) .+)\\?",
    RegexOption.IGNORE_CASE,
)

/** A Bash risk notice can separate the usual context block from its question. Reuse the
 * screen reader without that notice, but only trust the context of the exact live menu. */
internal fun approvalContext(prompt: ScreenPrompt, lines: List<String>): List<String> {
    if (prompt.context.isNotEmpty()) return prompt.context
    val notice = lines.indexOfLast { it.trim() == "This command requires approval" }
    if (notice < 1 || lines[notice - 1].trim().let { it.length < 3 || it.any { c -> c != '╌' } }) return emptyList()
    val read = ScreenReader.read(lines.filterIndexed { i, _ -> i != notice }, cursorRow = -1).prompt ?: return emptyList()
    return read.context.takeIf {
        read.contextHasTopRule && read.copy(context = emptyList()) == prompt && it.firstOrNull() == "Bash command"
    }.orEmpty()
}

/** Only relabel the unambiguous one-time approval and denial. Other choices keep the scope
 * and order stated by the terminal. The feed can identify a tool, but not its complete input. */
internal fun chatApproval(prompt: ScreenPrompt, runningToolName: String?): ChatApproval? {
    if (prompt.kind != ScreenPrompt.Kind.MENU || prompt.claudeQuestion || prompt.multiSelect) return null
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
    return ChatApproval(kind.title, kind.glyph, subject, prompt.options.map { option ->
        when (option) {
            once -> ChatApproval.Action("Allow once", option, primary = true)
            deny -> ChatApproval.Action("Deny", option)
            else -> ChatApproval.Action(option.label, option)
        }
    }, additionalContext, question = question.takeUnless { it.equals("Do you want to proceed?", ignoreCase = true) })
}

private fun String.isElided() = '…' in this || "..." in this
private fun PromptOption.meaning() = label.trim().replace('’', '\'').replace(Regex("\\s+"), " ").lowercase()

private fun ScreenPrompt.denial(): PromptOption? {
    if (multiSelect) return null
    val no = options.singleOrNull {
        !it.hidden && it.role == PromptOption.Role.ANSWER &&
            it.meaning().removeSuffix(" (esc)") in setOf("no", "deny", "no, and tell claude what to do differently")
    } ?: return null
    if (kind == ScreenPrompt.Kind.YES_NO) return no.takeIf { it.answer in setOf("n", "no", null) && it.meaning() == "no" }
    return no.takeUnless { it.number in 1..9 && options.count { o -> o.number == it.number } > 1 }
}

/** An unverified menu never falls through to the terminal's tappable choices in Chat. */
internal fun unreadableChatApproval(prompt: ScreenPrompt) = ChatApproval(
    prompt.question ?: "Review this prompt", "◇",
    prompt.context.joinToString("\n"),
    listOfNotNull(prompt.denial()?.let { ChatApproval.Action("Deny", it) }),
)

@Composable
internal fun ChatApprovalCard(
    approval: ChatApproval?,
    fallback: ChatApproval,
    onChoose: (PromptOption) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onReviewInTerminal: () -> Unit,
    onCollapse: () -> Unit,
) {
    val overflow = remember(approval) { mutableStateOf(false) }
    val reviewOnly = approval == null || overflow.value
    val card = if (reviewOnly) fallback else checkNotNull(approval)
    val checkLayout: (TextLayoutResult) -> Unit = {
        if (!reviewOnly && it.hasVisualOverflow) overflow.value = true
    }
    val shape = RoundedCornerShape(32.dp)
    val tile = Color(0xff2b2b2b)
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp)
            .maxHeightFraction(0.60f).clip(shape)
            .background(Color(0xff212121)).border(1.dp, Color(0xff545454), shape)
            .semantics { paneTitle = card.title }
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            Modifier.padding(start = 4.dp, top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(36.dp).background(tile, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Text(card.glyph, color = ChatLook.text, fontFamily = Rex.mono, fontSize = 18.sp)
            }
            Text(card.title, color = ChatLook.text, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                modifier = Modifier.weight(1f), onTextLayout = checkLayout)
            IconButton(onClick = onCollapse) { Icon(Icons.Outlined.ExpandMore, "Hide the answers", tint = ChatLook.text) }
        }
        val subject = listOfNotNull(card.subject, card.additionalContext).joinToString("\n")
        if (!reviewOnly) {
            ApprovalSubject(subject, tile, checkLayout)
            card.question?.let { Text(it, Modifier.fillMaxWidth(), color = ChatLook.text, fontSize = 14.sp, onTextLayout = checkLayout) }
        }
        if (reviewOnly) Text(
            "The full prompt cannot be verified in Chat.", color = ChatLook.muted, fontSize = 13.sp,
        )
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (reviewOnly) {
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 38.dp).clip(RoundedCornerShape(18.dp))
                        .background(Color.White).clickable(role = Role.Button, onClick = onReviewInTerminal)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Review in Terminal", color = Color.Black, fontSize = 14.sp,
                        fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                }
            }
            for ((label, option, primary) in card.actions) {
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 38.dp).clip(RoundedCornerShape(18.dp))
                        .then(if (primary) Modifier.background(Color.White) else Modifier.border(1.dp, Color(0xff414141), RoundedCornerShape(18.dp)))
                        .clickable(enabled = enabled, role = Role.Button) {
                            if (reviewOnly || !overflow.value) onChoose(option)
                        }.padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val color = if (primary) Color.Black else Color.White
                    Column(Modifier.fillMaxWidth()) {
                        Text(label, Modifier.fillMaxWidth(), color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center, onTextLayout = checkLayout)
                        option.detail?.takeIf { it.isNotBlank() }?.let {
                            Text(it, Modifier.fillMaxWidth(), color = color, fontSize = 12.sp,
                                textAlign = TextAlign.Center, onTextLayout = checkLayout)
                        }
                    }
                }
            }
        }
        if (reviewOnly) ApprovalSubject(subject, tile, checkLayout)
    }
}

@Composable
private fun ApprovalSubject(subject: String, tile: Color, onTextLayout: (TextLayoutResult) -> Unit) {
    if (subject.isNotBlank()) Text(
        subject, color = ChatLook.text, fontFamily = Rex.mono, fontSize = 13.sp, lineHeight = 18.sp,
        modifier = Modifier.fillMaxWidth().background(tile, RoundedCornerShape(16.dp)).padding(12.dp),
        onTextLayout = onTextLayout,
    )
}
