package com.jeffarese.rexmobile.terminal

import kotlin.math.abs

/** What the bottom of a terminal's screen shows, read from its text. */
data class ScreenInfo(
    /** A menu or question the program is waiting on, if one is showing. */
    val prompt: ScreenPrompt? = null,
    /** Claude Code's permission mode from its footer, such as "plan mode" or "accept edits"; null if none shows. */
    val claudeMode: String? = null,
    /** Claude Code's effort level from its footer, such as "high"; null if none shows. */
    val claudeEffort: String? = null,
    /** True while the screen offers to interrupt the program, as Claude Code's "esc to interrupt". */
    val interruptible: Boolean = false,
    /** What is typed in Claude Code's input box, less the dimmed suggestion it shows in an empty one; null if no box shows. */
    val claudeInput: String? = null,
    /** The next prompt Claude Code suggests, dimmed in its empty input box; null if none, or if something is typed. */
    val claudeSuggestion: String? = null,
    val agentInput: String? = null,
    val agentFooter: String? = null,
    /**
     * True while the program draws on the alternate screen and takes the mouse, as Claude Code's
     * fullscreen mode does: the terminal keeps no history of it, so scrolling goes to the program.
     */
    val fullscreen: Boolean = false,
    /** The note Claude Code's "You should know" plugin shows above its input box, if one shows. */
    val fyi: FyiNote? = null,
    /** The survey Claude Code shows over its input box and any note, such as "How is Claude doing this session?", if one shows. */
    val survey: ClaudeSurvey? = null,
    /** The verb, including ellipsis, in Claude Code's visible spinner. */
    val claudeSpinnerVerb: String? = null,
    /** What follows the verb, such as "(1m 26s · ↓ 2.1k tokens · thinking)", possibly cut off at the edge. */
    val claudeSpinnerStatus: String? = null,
    /** Foreground activity around a visible Claude input box. Null if unobserved. */
    val claudeTaskTurnActive: Boolean? = null,
    /** Positive count of background shells from the live footer, not from scrollback. */
    val claudeBackgroundShells: Int? = null,
    /** Claude Code’s model display name, when visible on screen. */
    val claudeModel: String? = null,
    /** Positive count from agy’s task panel below the editor. */
    val agyBackgroundTasks: Int? = null,
) {
    internal val agyBackgroundOnly: Boolean
        get() = (agyBackgroundTasks ?: 0) > 0 && agentInput != null && prompt == null && survey == null &&
            agentFooter?.substringAfterLast('\n')?.startsWith("? for shortcuts") == true
}

/**
 * A note from Claude Code's built-in "You should know" plugin, read from the panel it draws just
 * above the input box: a line about the work, such as "Heads up · …", its explanation once asked
 * for, and buttons that Claude presses when their digit is typed into the empty input box.
 *
 * The panel scrolls when it is taller than the room Claude gives it, so a note can keep the rows
 * earlier reads saw ([mergedWith]) as well as the ones on screen now ([shown]).
 */
data class FyiNote(
    /**
     * The panel's rows top down, as far as they have been read; null for one not seen. Those over
     * the ✦ are blank: the note's blank first row, and any rows another plugin draws over the note.
     */
    val rows: List<FyiRow?>,
    /** The rows on screen now, as indices in [rows]. */
    val shown: IntRange,
    /** The screen row that shows the first of [shown]. */
    val screenRow: Int,
    /** How wide a row of the panel's text is at most, which tells a wrapped line from one that ended. */
    val width: Int,
) {
    private val parts by lazy { ClaudeFyi.fyiParts(rows, width) }

    /** "You should know" or "Heads up"; null for a note without one, such as "Dismissed.", or one not seen yet. */
    val tag: String? get() = parts.tag
    /** The text after the ✦ and the tag, such as the note, "One moment…" or "Dismissed."; null if not seen yet. */
    val headline: String? get() = parts.headline
    /** The explanation, once open. */
    val body: List<FyiLine> get() = parts.body
    /** The buttons, in the panel's order. */
    val actions: List<FyiAction> get() = parts.actions
    /** A link the note offers, such as its learning page. */
    val link: String? get() = parts.link
    /** True once every row of the panel has been read. */
    val complete: Boolean get() = rows.none { it == null }

    /** True if [action]'s button is on screen now: Claude only takes the digits of the buttons it shows. */
    fun shows(action: FyiAction): Boolean = parts.actionRows[action]?.let { it in shown } == true

    /** True if [other] reads as the same panel: as many rows, and the same text in every row both have seen. */
    fun sameNote(other: FyiNote): Boolean =
        rows.size == other.rows.size && rows.indices.all { i ->
            val a = rows[i]
            val b = other.rows[i]
            a == null || b == null || (a.text == b.text && a.actions == b.actions)
        }

    /** This read with the rows of [previous] it didn't see, if [previous] was the same panel scrolled elsewhere. */
    fun mergedWith(previous: FyiNote?): FyiNote =
        if (previous == null || complete || !sameNote(previous)) this
        else copy(rows = rows.mapIndexed { i, r -> r ?: previous.rows[i] })
}

/** A row of a "You should know" panel. */
data class FyiRow(
    /** The row's text up to its buttons, with its indent, without trailing spaces. */
    val text: String,
    /** The buttons on the row. */
    val actions: List<FyiAction> = emptyList(),
    /** True if the row is bold throughout, as a title in an explanation is; null when the style isn't known. */
    val bold: Boolean? = null,
    /** True if the row is all in one colour of its own, as a sketch in an explanation is; null when the style isn't known. */
    val sketch: Boolean? = null,
)

/** A button on a "You should know" panel, pressed by typing [key] into Claude's empty input box. */
data class FyiAction(val key: Int, val label: String)

/** A line of an open explanation. */
data class FyiLine(val kind: Kind, val text: String = "") {
    enum class Kind {
        /** A card's title. */
        TITLE,
        /** A paragraph, its wrapped lines joined. */
        TEXT,
        /** A line of a sketch, to show in a fixed-width font as it is. */
        SKETCH,
        /** The space between cards. */
        GAP,
        /** Rows scrolled out of sight that haven't been read yet. */
        MISSING,
    }
}

/**
 * One of Claude Code's surveys, such as "How is Claude doing this session?", or the question a
 * rating may bring, "Can Anthropic look at your session transcript…". Claude takes an answer when
 * its key is typed into the empty input box, as it does a note's buttons; while a survey shows, a
 * note under it has no buttons.
 */
data class ClaudeSurvey(
    /** The question, without its "(optional)". */
    val question: String,
    /** The answers, in the survey's order. */
    val answers: List<SurveyAnswer>,
    /** A page the survey links to, such as what sharing a transcript means. */
    val link: String? = null,
) {
    /** The answer that closes the survey without rating, if it offers one. */
    val dismiss: SurveyAnswer? get() = answers.firstOrNull { it.label.equals("Dismiss", ignoreCase = true) }
}

/** An answer to one of Claude Code's surveys, given by typing [key] into Claude's empty input box. */
data class SurveyAnswer(val key: Char, val label: String)

/** A question on screen that the user answers by picking one of a few options. */
data class ScreenPrompt(
    val kind: Kind,
    /** The question above the options, such as "Do you want to proceed?". */
    val question: String?,
    val options: List<PromptOption>,
    /** What the question is about, shown above it, such as "Bash command" and the command itself. */
    val context: List<String> = emptyList(),
    /**
     * The tabs over a question Claude Code asks with its AskUserQuestion tool: one per question,
     * then Submit. Empty for any other menu.
     */
    val tabs: List<QuestionTab> = emptyList(),
    /** The answers Claude Code shows for review on its Submit tab, before they are sent. */
    val review: List<ReviewedAnswer> = emptyList(),
    /**
     * For one of Claude Code's questions whose options have previews, the preview it shows beside
     * them, the highlighted option's, line by line as its box shows it; null for any other menu.
     */
    val preview: List<String>? = null,
    /** False when the permission context's opening border wasn't visible on screen. */
    val contextHasTopRule: Boolean = true,
    /** Context separated from the menu by a Bash approval notice. */
    internal val recoveredContext: List<String> = emptyList(),
    val agentMenu: AgentMenu? = null,
    internal val agentIdentity: List<String> = emptyList(),
) {
    enum class AgentMenu { CODEX_APPROVAL, OMP_APPROVAL, AGY_APPROVAL, AGY_QUESTION, CODEX_PERMISSIONS, CLAUDE_MODEL_SWITCH, UNVERIFIED }

    val chatQuestion: Boolean get() = claudeQuestion || agentMenu == AgentMenu.AGY_QUESTION
    /** Highlights and their previews can change without changing what the card answers. */
    internal fun sameAnswerMenu(other: ScreenPrompt, ignoreChecks: Boolean = false): Boolean =
        this == other || withoutHighlight(ignoreChecks) == other.withoutHighlight(ignoreChecks)

    private fun withoutHighlight(ignoreChecks: Boolean) = copy(
        options = options.map { it.copy(selected = false, checked = it.checked?.let { checked -> !ignoreChecks && checked }) },
        preview = preview?.let { emptyList() },
    )

    /** True when picking an option ticks or unticks it, as in a multi-select question, rather than answering. */
    val multiSelect: Boolean get() = options.any { it.checked != null }

    /**
     * True for a question Claude Code asks with its AskUserQuestion tool, rather than a permission prompt or another menu:
     * its tabs, its previews, or, when the screen is too short for its top, its "Chat about this".
     */
    val claudeQuestion: Boolean get() = tabs.isNotEmpty() || preview != null || options.any { it.role == PromptOption.Role.CHAT }

    /** The end of [question] in at most about [max] characters, from the start of a sentence, for where only a line or two fits. */
    fun questionEnd(max: Int = 200): String? {
        val q = question?.substringAfterLast('\n')?.trim() ?: return null
        if (q.length <= max) return q
        val starts = Regex("""[.?!:;] +(?=\S)""").findAll(q).map { it.range.last + 1 }
        val from = starts.firstOrNull { q.length - it <= max } ?: return "…" + q.takeLast(max).trimStart()
        return "…" + q.substring(from)
    }

    /**
     * This prompt with what Claude Code told Rex it asks filled in, if it cut off the top of the screen:
     * the question, and the labels of the options above the screen. Only when the answers on screen are
     * the ones [asked] gives the same numbers, as Rex only hears of a question set's first question.
     */
    fun withAsked(asked: AskedQuestion?): ScreenPrompt {
        if (asked == null || kind != Kind.MENU || tabs.isNotEmpty() || !claudeQuestion || review.isNotEmpty()) return this
        val answers = options.filter { it.role == PromptOption.Role.ANSWER }
        if (answers.size != asked.labels.size || answers.withIndex().any { (k, o) -> o.number != k + 1 }) return this
        val seen = answers.filter { !it.hidden }
        if (seen.isEmpty() || seen.any { squash(it.label) != squash(asked.labels[it.number!! - 1]) }) return this
        if (question != null && !squash(asked.question).endsWith(squash(question))) return this
        return copy(
            question = asked.question,
            options = options.map { o -> if (o.hidden && o.role == PromptOption.Role.ANSWER) o.copy(label = asked.labels[o.number!! - 1]) else o },
        )
    }

    /** The tab on screen, by index in [tabs]; null when the screen's colours weren't read. */
    val currentTab: Int? get() = tabs.indexOfFirst { it.current == true }.takeIf { it >= 0 }

    /**
     * The keys that pick option [index] of this menu as it is on screen. A numbered option is picked
     * by its number, which in Claude Code picks it at once (or ticks it, in a multi-select question)
     * whatever is highlighted; others are reached with the arrow keys from the highlighted one, then
     * Enter. Beside previews a number only moves the highlight, and does nothing at all while "Chat
     * about this" is highlighted, so every option there is reached with the arrow keys. Null if there
     * is no such option, or nothing is highlighted to count from.
     */
    fun menuKeys(index: Int): List<RemoteKey>? {
        val number = (options.getOrNull(index) ?: return null).number
        if (agentMenu != null) {
            if (agentMenu == AgentMenu.UNVERIFIED ||
                agentMenu == AgentMenu.AGY_QUESTION && options[index].label == "Write-in...") return null
            return moveKeys(index)?.plus(RemoteKey.ENTER)
        }
        if (preview == null && number != null && number in 1..9) return listOf(RemoteKey.digit(number))
        return moveKeys(index)?.plus(RemoteKey.ENTER)
    }

    /**
     * The arrow keys that move the highlight to option [index] from the one highlighted on screen now,
     * which may have moved since the option was offered: in a question with previews, to show that
     * option's preview. Null if there is no such option, or nothing is highlighted to count from.
     */
    fun moveKeys(index: Int): List<RemoteKey>? {
        if (index !in options.indices) return null
        val from = options.indexOfFirst { it.selected }
        if (from < 0) return null
        return List(abs(index - from)) { if (index > from) RemoteKey.DOWN else RemoteKey.UP }
    }

    enum class Kind {
        /** A numbered menu, such as Claude Code's permission prompts and questions. */
        MENU,
        /** A shell-style yes/no question, such as "[y/N]". */
        YES_NO,
    }
}

/**
 * What Claude Code tells Rex while it waits on one of its questions, "answer: <question> (<label> ·
 * <label> · …)": the question and its options' labels, numbered from 1 in that order. Of a set of
 * questions, the first only, whichever is on screen.
 */
data class AskedQuestion(val question: String, val labels: List<String>) {
    companion object {
        private const val PREFIX = "answer:"

        /** Rex's status message for a question; null for any other. */
        fun parse(msg: String?): AskedQuestion? {
            val text = msg?.trim()?.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)?.trim() ?: return null
            if (!text.endsWith(")")) return null
            // The labels are in the last parentheses, which may hold some of their own, as "(Recommended)".
            var depth = 0
            var open = -1
            for (k in text.indices.reversed()) {
                when (text[k]) {
                    ')' -> depth++
                    '(' -> if (--depth == 0) {
                        open = k
                        break
                    }
                }
            }
            if (open <= 0) return null
            val question = text.substring(0, open).trim()
            val labels = text.substring(open + 1, text.length - 1).split(" · ").map { it.trim() }
            if (question.isEmpty() || labels.isEmpty() || labels.any { it.isEmpty() }) return null
            return AskedQuestion(question, labels)
        }
    }
}

/** [text] without its spaces, to compare what wrapping may have joined with or without one. */
private fun squash(text: String) = text.filterNot { it.isWhitespace() }

/** A tab over one of Claude Code's questions. */
data class QuestionTab(
    val label: String,
    val state: State,
    /** True for the tab on screen, which Claude draws on a background of its own; null when colours aren't known. */
    val current: Boolean? = null,
) {
    enum class State {
        /** ☐: not answered yet. */
        OPEN,
        /** ☒: answered. */
        ANSWERED,
        /** ✔ Submit: the review of every answer. */
        SUBMIT,
    }
}

/** A question and the answer given to it, as Claude Code's review lists them. */
data class ReviewedAnswer(val question: String, val answer: String)

data class PromptOption(
    /** The number shown beside the option, if any. */
    val number: Int?,
    val label: String,
    /** Lines under the option that describe it, if the program showed any. */
    val detail: String? = null,
    /** True for the option the menu currently highlights. */
    val selected: Boolean = false,
    /** Whether a checkbox option is ticked; null for an option without a checkbox. */
    val checked: Boolean? = null,
    /** What to type to pick this option, for a question answered by typing, such as "y". */
    val answer: String? = null,
    /** What the option does in one of Claude Code's questions; [Role.ANSWER] in any other menu. */
    val role: Role = Role.ANSWER,
    /**
     * True for an option above the top of the screen, as when a long question doesn't fit it: only
     * its number is known, and its label is blank unless Claude told Rex what it is.
     */
    val hidden: Boolean = false,
) {
    enum class Role {
        /** One of the answers offered. */
        ANSWER,
        /** "Type something.": an answer of one's own, typed while the option is highlighted. */
        OWN,
        /** "Submit", under a multi-select question's options: done with this question. */
        SUBMIT,
        /** "Chat about this": no answer; talk it over with Claude instead. */
        CHAT,
    }

    /** The answer typed into an [Role.OWN] option, if any. */
    val typed: String? get() = label.takeIf { role == Role.OWN && !hidden && !OWN_PLACEHOLDER.matches(it) }

    companion object {
        /** What an [Role.OWN] option shows until something is typed into it. */
        val OWN_PLACEHOLDER = Regex("""Type something\.?""")
    }
}
