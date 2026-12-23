package com.jeffarese.rexmobile.terminal

/** Claude Code's footer, and the mode, effort and model it shows. */
internal object ClaudeFooter {

    private val MODE = Regex("""^\s*[⏵⏸⏩▶►⇥]+\s*([a-z][a-z ]{1,30}?) on\b""")
    private val MODE_HINT = Regex("""^\s*([a-z][a-z ]{1,30}?) on \(shift\+tab to cycle\)""")
    private val EFFORT_BADGE = Regex("""[○◐◑◒◓●◉◔◕]\s+([a-z]+)\s+·\s+/effort""")
    private const val LEVELS = "low|medium|high|xhigh|max"
    private val WITH_EFFORT = Regex("""\bwith ($LEVELS) effort\b""")
    private val AT_EFFORT = Regex("""@($LEVELS)\b""")

    private const val MODEL_NAME = """(?:Claude\s+)?((?:Opus|Sonnet|Haiku|Fable)(?:\s+\d+(?:\.\d+)*)?)"""
    private val MODEL_CONFIRMATION = Regex("""^\s*(?:[⎿╰└│]\s*)?Set model to\s+`?$MODEL_NAME\b""", RegexOption.IGNORE_CASE)
    private val MODEL_STATUS = Regex("""(?:^\s*(?:[│┃]\s*)?(?:Model:\s*)?|[·|│]\s*)$MODEL_NAME(?:\s*\([^)]*context\))?@(?:$LEVELS|auto)\b""", RegexOption.IGNORE_CASE)
    /** A status line segment such as "· Opus 5.5 medium", or "· Opus 5.5" ending its line or segment. */
    private val MODEL_SEGMENT = Regex("""[·|│]\s*$MODEL_NAME(?:\s*\([^)]*context\))?(?=\s+(?:$LEVELS|auto)\b|\s*(?:[·|│]|$))""", RegexOption.IGNORE_CASE)
    private val MODEL_LABEL = Regex("""^\s*(?:[│┃⎿]\s*)?Model:\s*$MODEL_NAME\b""", RegexOption.IGNORE_CASE)
    private val MODEL_BANNER = Regex("""^\s*(?:[│┃║▐▝▜█▀▛▟▌▄▘]+\s*)?$MODEL_NAME\s*(?:\([^)]*context\)|·\s*Claude\b|with (?:$LEVELS) effort\b)""", RegexOption.IGNORE_CASE)

    fun modeOf(line: String): String? =
        (MODE.find(line) ?: MODE_HINT.find(line))?.groupValues?.get(1)

    /**
     * The badge Claude Code shows briefly after a change wins, then the spinner's "thinking with high
     * effort", then a status line's "Model@high", then the banner at the top.
     */
    fun effortOf(all: List<String>, bottom: List<String>, footer: List<String>, wrappedSpinnerStatus: String?): String? =
        bottom.asReversed().firstNotNullOfOrNull { EFFORT_BADGE.find(it)?.groupValues?.get(1) }
            ?: wrappedSpinnerStatus?.let { WITH_EFFORT.find(it)?.groupValues?.get(1) }
            ?: bottom.asReversed().firstNotNullOfOrNull { WITH_EFFORT.find(it)?.groupValues?.get(1) }
            ?: footer.firstNotNullOfOrNull { AT_EFFORT.find(it)?.groupValues?.get(1) }
            ?: all.asReversed().firstNotNullOfOrNull { WITH_EFFORT.find(it)?.groupValues?.get(1) }

    /** Prefer recent model confirmations to the footer or an older welcome banner. */
    fun modelOf(rows: List<String>, footer: List<String>): String? =
        rows.asReversed().firstNotNullOfOrNull { MODEL_CONFIRMATION.find(it)?.groupValues?.get(1) }
            ?: footer.firstNotNullOfOrNull { MODEL_STATUS.find(it)?.groupValues?.get(1) }
            ?: footer.firstNotNullOfOrNull { MODEL_SEGMENT.find(it)?.groupValues?.get(1) }
            ?: rows.asReversed().firstNotNullOfOrNull {
                (MODEL_LABEL.find(it) ?: MODEL_BANNER.find(it))?.groupValues?.get(1)
            }

    fun isReadableStatus(line: String): Boolean =
        MODEL_STATUS.containsMatchIn(line) || MODEL_SEGMENT.containsMatchIn(line) ||
            line.trim() == "? for shortcuts"

    fun isEffortBadge(line: String): Boolean = EFFORT_BADGE.containsMatchIn(line)
}
