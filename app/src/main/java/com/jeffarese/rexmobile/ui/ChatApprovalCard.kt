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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.chat.ChatTool
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import com.jeffarese.rexmobile.terminal.ScreenReader

internal data class ChatApproval(
    val title: String,
    val glyph: String,
    val subject: String,
    val actions: List<Action>,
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
private val rememberPermission = Regex("yes,? and (?:don't ask again|do not ask again)(?: (?:for|in) .+)?")

/** A Bash risk notice can separate the usual context block from its question. Reuse the
 * screen reader without that notice, but only trust the context of the exact live menu. */
internal fun approvalContext(prompt: ScreenPrompt, lines: List<String>): List<String> {
    if (prompt.context.isNotEmpty()) return prompt.context
    val notice = lines.indexOfLast { it.trim() == "This command requires approval" }
    if (notice < 1 || lines[notice - 1].trim().let { it.length < 3 || it.any { c -> c != '╌' } }) return emptyList()
    val read = ScreenReader.read(lines.filterIndexed { i, _ -> i != notice }, cursorRow = -1).prompt ?: return emptyList()
    return read.context.takeIf { read.copy(context = emptyList()) == prompt && it.firstOrNull() == "Bash command" }.orEmpty()
}

/** Only relabel an option when its meaning is explicit. In particular, a mode change or a
 * persistent project rule is not an 'always allow for this session' answer. */
internal fun chatApproval(prompt: ScreenPrompt, runningTool: ChatTool?): ChatApproval? {
    if (prompt.kind != ScreenPrompt.Kind.MENU || prompt.claudeQuestion || prompt.multiSelect) return null
    val question = prompt.question?.trim()?.replace(Regex("\\s+"), " ") ?: return null
    if (!permissionQuestion.matches(question)) return null
    if (prompt.options.any { it.hidden || it.label.isBlank() || it.role != PromptOption.Role.ANSWER || it.number !in 1..9 } ||
        prompt.options.distinctBy { it.number }.size != prompt.options.size) return null

    fun PromptOption.meaning() = label.trim().replace('’', '\'').replace(Regex("\\s+"), " ").lowercase()
    val once = prompt.options.singleOrNull { it.meaning() in setOf("yes", "allow once", "yes, allow once") } ?: return null
    val deny = prompt.options.singleOrNull {
        it.meaning().removeSuffix(" (esc)") in setOf("no", "deny", "no, and tell claude what to do differently")
    } ?: return null
    val always = prompt.options.singleOrNull {
        val label = it.meaning()
        rememberPermission.matches(label) || label in setOf("always allow for this session", "yes, and always allow for this session")
    }

    val tool = runningTool?.takeIf { it.status == "running" }
    val header = prompt.context.firstOrNull()?.trim()?.lowercase()
    val kind = when (header) {
        "bash command" -> ApprovalTool.BASH
        "edit file", "update file", "overwrite file" -> ApprovalTool.EDIT
        "create file", "write file" -> ApprovalTool.WRITE
        "web fetch", "webfetch", "fetch url" -> ApprovalTool.WEB
        else -> when (tool?.name?.lowercase()) {
            "bash" -> ApprovalTool.BASH
            "edit", "multiedit", "notebookedit" -> ApprovalTool.EDIT
            "write" -> ApprovalTool.WRITE
            "webfetch" -> ApprovalTool.WEB
            null -> if (header == null) return null else ApprovalTool.OTHER
            else -> ApprovalTool.OTHER
        }
    }
    val subject = when (kind) {
        ApprovalTool.EDIT, ApprovalTool.WRITE, ApprovalTool.WEB -> prompt.context.getOrNull(1)
        else -> prompt.context.drop(1).joinToString("\n").takeIf { it.isNotBlank() && it != "…" }
    }?.trim()?.takeIf { it.isNotEmpty() } ?: tool?.input?.takeIf { it.isNotBlank() } ?: return null
    return ChatApproval(kind.title, kind.glyph, subject, buildList {
        add(ChatApproval.Action("Allow once", once, primary = true))
        if (always != null) add(ChatApproval.Action("Always allow for this session", always))
        add(ChatApproval.Action("Deny", deny))
        prompt.options.filterNot { it == once || it == always || it == deny }.forEach {
            add(ChatApproval.Action(it.label, it))
        }
    })
}

@Composable
internal fun ChatApprovalCard(
    approval: ChatApproval,
    onChoose: (PromptOption) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(32.dp)
    val tile = Color(0xff2b2b2b)
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp)
            .maxHeightFraction(0.60f).clip(shape)
            .background(Color(0xff212121)).border(1.dp, Color(0xff545454), shape)
            .semantics { paneTitle = approval.title }
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            Modifier.padding(start = 4.dp, top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(36.dp).background(tile, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Text(approval.glyph, color = ChatLook.text, fontFamily = Rex.mono, fontSize = 18.sp)
            }
            Text(approval.title, color = ChatLook.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        Text(
            approval.subject, color = ChatLook.text, fontFamily = Rex.mono, fontSize = 13.sp, lineHeight = 18.sp,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(tile)
                .heightIn(max = 112.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 12.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((label, option, primary) in approval.actions) {
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 38.dp).clip(CircleShape)
                        .then(if (primary) Modifier.background(Color.White) else Modifier.border(1.dp, Color(0xff414141), CircleShape))
                        .clickable(enabled = enabled, role = Role.Button) { onChoose(option) }.padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val color = if (primary) Color.Black else Color.White
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(label, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                        option.detail?.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = color, fontSize = 12.sp, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}
