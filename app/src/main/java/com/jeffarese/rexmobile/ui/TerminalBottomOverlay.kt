package com.jeffarese.rexmobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.VerticalAlignmentLine
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.jeffarese.rexmobile.terminal.AnswerDelivery
import com.jeffarese.rexmobile.terminal.ClaudeSurvey
import com.jeffarese.rexmobile.terminal.FyiAction
import com.jeffarese.rexmobile.terminal.FyiNote
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.ScreenInfo
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import com.jeffarese.rexmobile.terminal.SurveyAnswer
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay

/** How long a card that just appeared ignores taps: the enter animation, and then some. */
private const val CARD_ARM_MS = 500L

/** Claude Code ignores a note's digits for 600 ms after its buttons show, and a survey's keys after it does. */
private const val FYI_ARM_MS = 700L

/**
 * How long a pressed note button waits for the note to change before it can be pressed again: past
 * the time the press may take to scroll Claude's panel to the button and wait for its digits.
 */
private const val FYI_PRESSED_MS = 3500L

/**
 * What sits over the bottom of the terminal: the answers to a prompt on screen (or the blocked
 * notice), else Claude's survey and its "You should know" note, and the jump back to the live
 * screen while reading history. The cards show only while the screen is [live]. Touches on any of
 * it stay off the terminal, which would pass them to the program as mouse clicks.
 *
 * @param onHighlight moves the highlight of one of Claude's questions with previews, to show another option's.
 * @param onTab moves one of Claude's questions to another of its tabs.
 * @param onOwn answers one of Claude's questions in the user's own words.
 * @param onFyi presses a button of the note.
 * @param onReadFyi has the rest of a note that doesn't fit Claude's panel read.
 * @param onSurvey answers Claude's survey.
 */
@Composable
internal fun BottomOverlay(
    info: State<ScreenInfo>,
    live: Boolean,
    blocked: String?,
    scrolledBack: () -> Boolean,
    onJump: () -> Unit,
    onChoose: (ScreenPrompt, PromptOption) -> Deferred<AnswerDelivery>?,
    modifier: Modifier = Modifier,
    onHighlight: (ScreenPrompt, PromptOption) -> Unit = { _, _ -> },
    onTab: (ScreenPrompt, Int) -> Unit = { _, _ -> },
    onOwn: (ScreenPrompt, String) -> Deferred<AnswerDelivery>? = { _, _ -> null },
    onFyi: (FyiNote, FyiAction) -> Unit = { _, _ -> },
    onReadFyi: () -> Unit = {},
    onSurvey: (ClaudeSurvey, SurveyAnswer) -> Unit = { _, _ -> },
    mode: BottomOverlayMode = BottomOverlayMode.Terminal,
    claudeApprovals: Boolean = false,
    chatToolName: String? = null,
    chatContext: (ScreenPrompt) -> List<String> = { it.context },
    chatCanChoose: (ScreenPrompt) -> Boolean = { true },
    answers: PromptAnswers = rememberPromptAnswers(info),
    onReviewInTerminal: (() -> Unit)? = null,
    chatPreview: ChatPreviewState? = null,
    chatWorkingDirectory: String? = null,
) {
    val current = info.value.prompt?.takeIf { mode.showsPrompt(it.chatQuestion) }
    val prompt = current?.takeIf { live }
    val latestLive by rememberUpdatedState(live)
    val latestCanChoose by rememberUpdatedState(chatCanChoose)
    val latestToolName by rememberUpdatedState(chatToolName)
    val latestContext by rememberUpdatedState(chatContext)
    val chatContextNow = if (claudeApprovals) current?.let(chatContext) else null
    val haptics = rememberViewHaptics()
    // Claude's note shows when no prompt does. The same note opened or scrolled is the same card; a
    // new one opens again, and new buttons wait a moment, as Claude ignores their digits at first.
    val fyi = info.value.fyi?.takeIf { mode.showsTerminalExtras && live && prompt == null }
    var fyiCollapsed by remember(fyi?.headline) { mutableStateOf(false) }
    val fyiButtons = fyi?.let { it.headline to it.actions }
    var fyiReady by remember(fyiButtons) { mutableStateOf(false) }
    LaunchedEffect(fyiButtons) {
        delay(FYI_ARM_MS)
        fyiReady = true
    }
    // The button pressed, until the note changes, or for a while if it doesn't, as when the press was lost.
    var fyiPressed by remember { mutableStateOf<Pair<FyiNote, FyiAction>?>(null) }
    LaunchedEffect(fyi) { if (fyiPressed?.let { (n, a) -> fyi != null && fyi.sameNote(n) && a in fyi.actions } != true) fyiPressed = null }
    LaunchedEffect(fyiPressed) {
        if (fyiPressed != null) {
            delay(FYI_PRESSED_MS)
            fyiPressed = null
        }
    }
    // Claude's survey shows when no prompt does, over any note, which has no buttons meanwhile. Its
    // answers wait a moment too, and one tapped holds the rest until the survey changes, or for a
    // while if it doesn't.
    val survey = info.value.survey?.takeIf { mode.showsTerminalExtras && live && prompt == null }
    var surveyReady by remember(survey) { mutableStateOf(false) }
    LaunchedEffect(survey) {
        delay(FYI_ARM_MS)
        surveyReady = true
    }
    var surveyPressed by remember { mutableStateOf<Pair<ClaudeSurvey, SurveyAnswer>?>(null) }
    LaunchedEffect(survey) { if (surveyPressed?.first != survey) surveyPressed = null }
    LaunchedEffect(surveyPressed) {
        if (surveyPressed != null) {
            delay(FYI_PRESSED_MS)
            surveyPressed = null
        }
    }
    val surveyBlocked = "Claude's message box has text. Send or clear it to answer.".takeIf {
        survey != null && surveyPressed == null && !info.value.claudeInput.isNullOrEmpty()
    }
    val lastSurvey = remember { arrayOfNulls<ClaudeSurvey>(1) }
    if (survey != null) lastSurvey[0] = survey
    // Claude's classic panel is only scrolled while Claude is idle, where an Esc that missed it
    // interrupts nothing: until then, buttons out of its sight can't be read or pressed.
    val fyiOutOfReach = fyi != null && !info.value.fullscreen && info.value.interruptible &&
        fyi.actions.none { fyi.shows(it) } && !(fyi.complete && fyi.actions.isEmpty())
    val fyiBlocked = when {
        fyi == null || fyiPressed != null -> null
        !info.value.claudeInput.isNullOrEmpty() -> "Claude's message box has text. Send or clear it to use these buttons."
        survey != null && fyi.actions.isEmpty() -> "Claude brings back the note's buttons once its survey is answered or dismissed."
        fyiOutOfReach && !fyi.complete -> "Claude is working. The rest of the note and its buttons come once it stops."
        fyiOutOfReach -> "Claude is working, so its panel can't scroll to these buttons. They work once it stops."
        else -> null
    }
    val lastFyi = remember { arrayOfNulls<FyiNote>(1) }
    if (fyi != null) lastFyi[0] = fyi
    // A note longer than Claude's panel has the rest read, by scrolling the panel; again once Claude
    // stops working, as the classic panel isn't scrolled while it works.
    LaunchedEffect(fyi?.headline, fyi?.rows?.size, fyi?.complete, fyiCollapsed, info.value.interruptible) {
        if (fyi != null && !fyi.complete && !fyiCollapsed) onReadFyi()
    }
    // A new question opens the card again; the highlight or ticks changing within the same one don't.
    // However the question wrapped, or whether Rex filled in its top, as the keyboard shrinks the screen and back.
    val key = prompt?.let { p -> Triple(p.question?.filterNot { it.isWhitespace() }, p.options.map { it.label }, chatContextNow ?: p.context) }
    val inChat = onReviewInTerminal != null
    val armKey = if (inChat) Triple(key, prompt?.options?.map { it.copy(selected = false) }, chatToolName) else key
    // Cancel an in-progress tap when the approval is replaced, even if the same labels return later.
    val cardToken = remember(armKey) { Any() }.takeIf { inChat }
    val latestCardToken by rememberUpdatedState(cardToken)
    var collapsed by remember(key) { mutableStateOf(false) }
    // Nor can the second tap answer a prompt that appeared right after the first.
    var ready by remember(armKey) { mutableStateOf(false) }
    LaunchedEffect(armKey) {
        delay(CARD_ARM_MS)
        ready = true
    }
    val shown = prompt?.takeIf { p -> (onReviewInTerminal != null && !p.chatQuestion) || !answers.blocks(p) }
    val lastShown = remember { arrayOfNulls<ScreenPrompt>(1) }
    if (shown != null) lastShown[0] = shown
    if (chatPreview != null) SideEffect {
        chatPreview.approval = shown?.takeUnless { collapsed }?.let { p ->
            val display = p.copy(context = chatContextNow ?: p.context)
            ChatApprovalPreview(if (claudeApprovals || p.agentMenu != null) chatApproval(display, chatToolName) else null,
                unreadableChatApproval(display, allowDeny = claudeApprovals), chatWorkingDirectory)
        }
    }

    Column(
        modifier.fillMaxWidth().then(if (onReviewInTerminal != null) Modifier.keepTapsOffTerminal() else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedVisibility(
            scrolledBack(), enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut(),
            modifier = Modifier.align(Alignment.End),
        ) {
            val interaction = remember { MutableInteractionSource() }
            Box(
                Modifier.keepTapsOffTerminal().padding(end = 12.dp, bottom = 8.dp)
                    .reaching(Modifier.clickable(interaction, indication = null, role = Role.Button, onClick = onJump))
                    .size(42.dp).shadow(6.dp, CircleShape).clip(CircleShape)
                    .background(Rex.surfaceHigh).border(0.5.dp, Rex.divider, CircleShape).indication(interaction, ripple()),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.ArrowDownward, "Jump to the bottom", tint = Rex.text, modifier = Modifier.size(20.dp)) }
        }
        key(cardToken) {
            AnimatedVisibility(shown != null && !collapsed, enter = slideInVertically { it / 3 } + fadeIn(), exit = fadeOut()) {
                lastShown[0]?.let { p ->
                    // Only the card the screen still shows, once settled, and not after it was answered.
                    val context = chatContextNow ?: p.context
                    val displayPrompt = p.copy(context = context)
                    val approval = if (claudeApprovals || p.agentMenu != null) chatApproval(displayPrompt, chatToolName) else null
                    fun live() = ready && !answers.blocks(p) && info.value.prompt == p && latestLive && latestCanChoose(p) &&
                        (!inChat || (claudeApprovals || p.agentMenu != null) && !collapsed && latestCardToken === cardToken &&
                            (!claudeApprovals || latestContext(p) == context && chatApproval(displayPrompt, latestToolName) == approval))
                    val choose: (PromptOption) -> Unit = choose@{ option ->
                        if (!live() || answers.blocksToggle(p, option)) return@choose
                        val delivery = onChoose(p, option) ?: return@choose
                        haptics.confirm()
                        answers.markChoice(p, option, delivery)
                    }
                    when {
                        p.chatQuestion && (!inChat || claudeApprovals || p.agentMenu != null) -> QuestionCard(
                            p,
                            onChoose = choose,
                            // Shows another option's preview: no answer, so the card stays.
                            onHighlight = highlight@{ option ->
                                if (!live() || option.selected) return@highlight
                                haptics.keyTap()
                                onHighlight(p, option)
                            },
                            onTab = tab@{ i ->
                                if (!live()) return@tab
                                onTab(p, i)
                            },
                            // A single choice is answered with it; in a multi-select question it is one more tick.
                            onOwn = own@{ text ->
                                if (!live()) return@own
                                val delivery = onOwn(p, text) ?: return@own
                                haptics.confirm()
                                if (!p.multiSelect) answers.mark(p, delivery)
                            },
                            onCollapse = { collapsed = true },
                            modifier = Modifier.keepTapsOffTerminal(),
                        )
                        onReviewInTerminal != null -> ChatApprovalCard(
                            approval, fallback = unreadableChatApproval(displayPrompt, allowDeny = claudeApprovals), onChoose = choose,
                            modifier = Modifier.keepTapsOffTerminal(), enabled = ready && !answers.blocks(p),
                            onReviewInTerminal = onReviewInTerminal,
                            onCollapse = { collapsed = true },
                            workingDirectory = chatWorkingDirectory,
                        )
                        else -> PromptCard(
                            displayPrompt, onChoose = choose, onCollapse = { collapsed = true }, modifier = Modifier.keepTapsOffTerminal(),
                        )
                    }
                }
            }
        }
        AnimatedVisibility(survey != null, enter = slideInVertically { it / 3 } + fadeIn(), exit = fadeOut()) {
            lastSurvey[0]?.let { s ->
                SurveyCard(
                    s,
                    pressed = surveyPressed?.second,
                    blocked = surveyBlocked,
                    onAnswer = answer@{ answer ->
                        // Only the survey the screen still shows, once Claude takes its keys, one answer at a time.
                        if (!surveyReady || surveyPressed != null || surveyBlocked != null || info.value.survey != s) return@answer
                        haptics.confirm()
                        surveyPressed = s to answer
                        onSurvey(s, answer)
                    },
                    modifier = Modifier.keepTapsOffTerminal(),
                )
            }
        }
        AnimatedVisibility(fyi != null && !fyiCollapsed, enter = slideInVertically { it / 3 } + fadeIn(), exit = fadeOut()) {
            lastFyi[0]?.let { n ->
                FyiCard(
                    n,
                    pressed = fyiPressed?.second,
                    blocked = fyiBlocked,
                    onPress = press@{ action ->
                        // Only the note the screen still shows, once Claude takes its digits, one press at a time.
                        val now = info.value.fyi ?: return@press
                        if (!fyiReady || fyiPressed != null || fyiBlocked != null || !now.sameNote(n)) return@press
                        haptics.confirm()
                        fyiPressed = now to action
                        onFyi(now, action)
                    },
                    onCollapse = { fyiCollapsed = true },
                    modifier = Modifier.keepTapsOffTerminal(),
                )
            }
        }
        when {
            shown != null && collapsed -> CollapsedPrompt(shown, onExpand = { collapsed = false })
            fyi != null && fyiCollapsed -> CollapsedFyi(fyi, onExpand = { fyiCollapsed = false })
            prompt == null && blocked != null -> Text(
                blocked,
                color = Rex.onBlocked, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2,
                modifier = Modifier.keepTapsOffTerminal().padding(10.dp).clip(RoundedCornerShape(12.dp))
                    .background(Rex.blocked).padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * Says why scrolling lags once it does with Claude Code in fullscreen: every scroll goes to Claude and waits for it
 * to redraw. Only says so: changing Claude's renderer is the user's call. [onNever] stops it everywhere.
 */
@Composable
internal fun ScrollLagNote(onDismiss: () -> Unit, onNever: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.keepTapsOffTerminal().fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp).shadow(6.dp, shape).clip(shape)
            .background(Rex.surfaceHigh).border(0.5.dp, Rex.divider, shape).padding(start = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                "Scrolling lags because Claude is in fullscreen: every scroll waits for Claude to redraw over the network. " +
                    "In Claude's classic mode, the conversation scrolls on the phone.",
                color = Rex.text, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(top = 12.dp),
            )
            IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Dismiss", tint = Rex.textDim) }
        }
        Row(Modifier.fillMaxWidth().padding(end = 4.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onNever) { Text("Don't show again", color = Rex.textDim) }
        }
    }
}

/** Takes taps that land here, so they don't reach the terminal under it as mouse clicks for the program. */
internal fun Modifier.keepTapsOffTerminal(): Modifier = pointerInput(Unit) { detectTapGestures { } }

/** A pill saying why the terminal isn't live, with dots while something is on its way, and an [action] such as Retry. */
@Composable
internal fun StatusOverlay(text: String?, spinning: Boolean, modifier: Modifier = Modifier, action: Pair<String, () -> Unit>? = null) {
    val status = text?.let { Triple(it, spinning, action?.first) }
    AnimatedContent(status, modifier.padding(top = 12.dp), transitionSpec = { Motion.crossFade() }, label = "terminal status") { shown ->
        if (shown != null) {
            Row(
                Modifier.keepTapsOffTerminal().clip(RoundedCornerShape(50)).background(Rex.surfaceHigh)
                    .padding(start = 14.dp, end = if (shown.third != null) 4.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (shown.second) {
                    WorkingDots(color = Rex.textDim)
                    Spacer(Modifier.width(8.dp))
                }
                Text(shown.first, color = Rex.text, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
                shown.third?.let { label ->
                    TextButton(enabled = shown == status, onClick = { action?.second?.invoke() }) {
                        Text(label, color = Rex.accent, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** The size a touch target should have at least, each way, as Android's accessibility guidelines ask. */
internal val TOUCH_MIN = 48.dp

/**
 * Takes touches over at least [TOUCH_MIN] each way, centred on what is drawn, without taking more room:
 * [touch], such as a click and its semantics, gets the larger area, and the reach is put over the
 * neighbours. What follows in the chain is what is drawn, where a press should show.
 */
internal fun Modifier.reaching(touch: Modifier): Modifier =
    zIndex(1f)
        .layout { measurable, constraints ->
            val p = measurable.measure(constraints.loosenedBy(TOUCH_MIN.roundToPx()))
            // The drawn size, which the touch area passes out, so this takes only that room.
            val w = p[DrawnWidth].takeIf { it != AlignmentLine.Unspecified } ?: p.width
            val h = p[DrawnHeight].takeIf { it != AlignmentLine.Unspecified } ?: p.height
            layout(w, h) { p.place((w - p.width) / 2, (h - p.height) / 2) }
        }
        .then(touch)
        .layout { measurable, constraints ->
            val reach = TOUCH_MIN.roundToPx()
            val p = measurable.measure(constraints.loosenedBy(-reach))
            val w = max(p.width, reach)
            val h = max(p.height, reach)
            layout(w, h, mapOf(DrawnWidth to p.width, DrawnHeight to p.height)) { p.place((w - p.width) / 2, (h - p.height) / 2) }
        }

/** What [reaching] draws, passed out of its touch area as alignment lines: they carry a size, not a position. */
private val DrawnWidth = VerticalAlignmentLine { a, b -> min(a, b) }
private val DrawnHeight = HorizontalAlignmentLine { a, b -> min(a, b) }

/** These constraints with [by] more room at most, each way, where they have a limit. */
private fun Constraints.loosenedBy(by: Int) = copy(
    maxWidth = if (hasBoundedWidth) maxWidth + by else maxWidth,
    maxHeight = if (hasBoundedHeight) maxHeight + by else maxHeight,
)
