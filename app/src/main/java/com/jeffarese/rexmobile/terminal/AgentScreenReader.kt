package com.jeffarese.rexmobile.terminal

import com.jeffarese.rexmobile.terminal.emulator.TerminalEmulator
import com.jeffarese.rexmobile.terminal.emulator.TextStyle

internal object AgentScreenReader {
    /** Codex draws its prompt like this at ultra effort. Its popup selection keeps "›". */
    const val CODEX_ULTRA_PROMPT = "»"
    private val rule = Regex("─{3,}")
    private val context = Regex("""\bContext \d+(?:\.\d+)?% (?:used|left)\b""")
    private val ompStatus = Regex("""\s*(π|[\u2800-\u28ff] \d+[smh](?:\d+[sm])?) · ⬢ (.+?) · (\S+(?: \w+)?)(?: · (.*))?""")
    private val agyStatus = Regex("""(?:(auto|plan|accept-edits) · )?([^·]+) · (none|low|medium|high|xhigh|max)(?: · \d+ task\(s\) · /tasks)?(?: · ⚑ .*)?$""")
    private val agyQueue = Regex("""▸ .+ \(alt\+m to send immediately\)""")
    private val agyRunningTask = Regex("""\s*● \[\d{2}:\d{2}:\d{2}\] .+ running""")
    private val agyMoreTasks = Regex("""  ↓ ([1-9]\d*) more""")
    private val spinner = Regex("""[\u2800-\u28ff] .+""")
    private val media = Regex("""\s*▸ 📎 (\d+) media attached \(file, .+, image/[\w.+-]+\).*""")
    private val agyPlaceholders = listOf(
        "Auto mode: edits & safe commands auto-approved",
        "Plan mode: research & plan only",
        "Accept-edits mode: file edits auto-approved",
    )
    private val hyphenBreak = Regex("""[\p{L}\p{N}]-$""")
    private val codexPlaceholder = "Ask Codex to do anything"
    private val codexLocal = "  Local  ^x b cycle"
    private val codexFooterHint = Regex("""  ← for agents(?: · \? for shortcuts)?(?:\s+⚠ \d+ warnings? · f2 to view)?""")
    private val codexPermissionsChoice = "› /permissions  choose what Codex is allowed to do"
    private val codexWorking = Regex("""• Working \(\d+s • esc to interrupt\)(.*)""")
    private val codexBackgroundCount = Regex(""" · ([1-9]\d*)""")
    private val rowOption = Regex("""\s*([›>])?\s*(\d+)\. (.+)""")
    private val ompPasteId = Regex("""📄 #(\d+)""")
    private val ompPasteCount = Regex("""╰ [─ ]*((?:\d+ chars|\+\d+ lines))[─ ]*╯""")
    private val codexApproval = "Would you like to run the following command?"
    private val permissionNames = listOf("Ask for approval", "Approve for me", "Full Access", "Read Only")
    private val agyModelKeys = "Keyboard: ↑/↓ Navigate  ←/→ Effort  enter Select  esc Go Back"
    private val agyEffortSlider = Regex("""  Effort  ◂ +[●◉○━─]+(?: +▸)?""")
    private val agyEffortLabels = Regex("""\b(?:none|low|medium|high|xhigh|max)\b""")
    private val agyModelRange = Regex("""\[(\d+)-(\d+) of (\d+) items]""")
    private val bareSlash = Regex("""/[\w:-]+""")
    private val slashChoice = Regex("""[/]([\w:-]+)(?=\s|$).*""")
    private val ompSlashChoice = Regex("""\S+\s+([\w:-]+)\s{2,}.*""")

    data class Editor(
        val text: String?,
        val working: Boolean,
        val footer: String,
        val top: Int,
        val bottom: Int,
        val suggestion: String? = null,
        val model: String? = null,
        val effort: String? = null,
        val mode: String? = null,
        val agyBackgroundTasks: Int? = null,
    )

    fun editor(emulator: TerminalEmulator, agent: String, lines: List<String> = ScreenReader.visibleLines(emulator)): Editor? {
        if (emulator.isAlternateBufferActive) return null
        val last = lines.indexOfLast(String::isNotBlank)
        if (last < 3) return null
        val prompts = when (agent) {
            "codex" -> listOf("›", CODEX_ULTRA_PROMPT); "omp" -> listOf("❯"); "antigravity" -> listOf(">")
            else -> return null
        }
        val footer = lines[last].trim()
        val omp = if (agent == "omp") ompStatus.matchEntire(lines[last]) ?: return null else null
        val agy = if (agent == "antigravity") agyStatus.find(footer.removePrefix("? for shortcuts").removePrefix("esc to cancel").trim()) else null
        val queued = agent == "antigravity" && footer == "Press up to edit queued messages"
        if (agent == "antigravity" && agy == null && !queued) return null
        val codexFrame = if (agent == "codex") {
            (last - 1 downTo maxOf(2, last - 4)).firstOrNull { row ->
                rule.matches(lines[row]) && lines.subList(row + 1, last + 1).all { it.isBlank() || it.startsWith("  ") } &&
                    lines.subList(row + 1, last + 1).any { context.containsMatchIn(it) || it.contains("? for shortcuts") || it.contains("Plan mode") }
            }
        } else null
        val unframedCodex = agent == "codex" && codexFrame == null
        val agyPanel = if (agent == "antigravity") agyEditorBottom(lines, last) ?: return null else null
        val bottom = if (agent == "codex") {
            codexFrame ?: (last - 1 downTo maxOf(3, last - 2)).firstOrNull { codexCompactFooter(lines, it, last) }
                ?: return null
        } else if (agyPanel != null) {
            agyPanel.first
        } else {
            (last - 1).takeIf { rule.matches(lines[it]) } ?: return null
        }
        val first = (bottom - 1 downTo 1).firstOrNull { row ->
            prompts.any { lines[row] == it || lines[row].startsWith("$it ") }
        } ?: return null
        var top = first - 1
        // Agy sometimes splits the upper rule across two rows. Omp can put its activity badge on it.
        if (unframedCodex) {
            if (top == 0 || lines[top].isNotBlank() || lines[top - 1] != codexLocal) return null
            top--
        } else if (!rule.matches(lines[top]) && !(agent == "omp" && lines[top].startsWith("───") && lines[top].endsWith("─"))) return null
        if (agent == "antigravity" && lines[top].length < lines[bottom].length && top > 0 &&
            rule.matches(lines[top - 1]) && lines[top - 1].length + lines[top].length == lines[bottom].length) top--
        if ((first + 1 until bottom).any { lines[it].isNotEmpty() && !lines[it].startsWith("  ") }) return null
        val aboveRow = (top - 1 downTo maxOf(0, top - 3)).firstOrNull { lines[it].isNotBlank() }
        val above = aboveRow?.let(lines::get).orEmpty()
        val working = when (agent) {
            "codex" -> codexTurnActive(above, emulator.mColumns)
            "omp" -> omp!!.groupValues[1] != "π" && above.trimStart().startsWith("⎋ ")
            else -> footer.startsWith("esc to cancel") || queued && agyQueue.matches(above) &&
                lines.getOrNull(top - 2)?.matches(spinner) == true
        }
        val atEditor = emulator.isCursorEnabled && emulator.cursorRow in first until bottom
        val origin = emulator.cursorRow == first && emulator.cursorCol == 2
        val head = lines[first].drop(2)
        fun styled(row: Int, color: Int) = lines[row].length > 2 && (2 until lines[row].length).all {
            TextStyle.decodeForeColor(ScreenReader.styleAt(emulator, row, it)) == color
        }
        val suggestion = when {
            !origin -> null
            agent == "omp" && (first until bottom).all { styled(it, 0xff9786a6.toInt()) } ->
                lines.subList(first, bottom).joinToString("\n") { it.drop(2) }
            first != bottom - 1 -> null
            agent == "codex" && head == codexPlaceholder && (2 until lines[first].length).all {
                TextStyle.decodeEffect(ScreenReader.styleAt(emulator, first, it)) and TextStyle.CHARACTER_ATTRIBUTE_DIM != 0
            } -> head
            agent == "antigravity" && styled(first, 0xff7e86ad.toInt()) && agyPlaceholder(head) -> head
            else -> null
        }
        val attachment = if (agent == "antigravity") media.matchEntire(above)?.groupValues?.get(1)?.toIntOrNull() else null
        val text = if (!atEditor) null else buildString {
            repeat(attachment ?: 0) {
                if (it > 0) append(' ')
                append("[Agy media #${it + 1}]")
            }
            if (attachment != null && suggestion == null && head.isNotEmpty()) append(' ')
            if (suggestion == null) append(if (agent == "omp") ompPasteId.replace(head) { match ->
                val card = (top - 1 downTo maxOf(0, top - 25)).firstOrNull {
                    lines[it].startsWith("╭── ${match.value} ─")
                }
                val count = card?.let {
                    (it + 1 until top).firstOrNull { row -> !lines[row].startsWith('│') }
                }?.let { ompPasteCount.matchEntire(lines[it]) }?.groupValues?.get(1)
                if (count == null) match.value else "[OMP paste #${match.groupValues[1]} $count]"
            } else head)
            if (suggestion == null) for (row in first + 1 until bottom) append('\n').append(lines[row].drop(2))
        }.ifEmpty { " ".repeat((emulator.cursorCol - 2).coerceAtLeast(0)) }
        return Editor(text, working, lines.subList(bottom + 1, last + 1).joinToString("\n"), top, bottom, suggestion,
            model = omp?.groupValues?.get(2) ?: agy?.groupValues?.get(2)?.trim(),
            effort = omp?.groupValues?.get(3)?.let { it.substringAfter(' ', it).let { value -> when (value) {
                "med" -> "medium"; "∞" -> "persistent"; else -> value
            } } } ?: agy?.groupValues?.get(3),
            mode = when (agent) {
                "codex" -> if (lines.subList(bottom + 1, last + 1).any { "Plan mode" in it }) "plan" else "default"
                "omp" -> if (omp!!.groupValues[4].split(" · ").any { it == "🗺 Plan" || it == "🗺️ Plan" }) "plan" else "default"
                else -> agy?.groupValues?.get(1)?.ifEmpty { "default" }
            }, agyBackgroundTasks = agyPanel?.second)
    }

    // Running tasks sit in their own framed rows below the editor, during a turn and after it.
    private fun agyEditorBottom(lines: List<String>, last: Int): Pair<Int, Int?>? {
        val end = last - 1
        if (!rule.matches(lines[end])) return null
        var row = end - 1
        val overflow = agyMoreTasks.matchEntire(lines[row])
        if (overflow != null) row--
        val lastTask = row
        while (row >= 0 && agyRunningTask.matches(lines[row])) row--
        if (row == lastTask) return if (overflow == null) end to null else null
        if (row < 0 || lines[row] != lines[end]) return null
        val more = overflow?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return row to (lastTask - row + more)
    }

    private fun codexTurnActive(line: String, columns: Int): Boolean {
        val suffix = codexWorking.matchEntire(line.trim())?.groupValues?.get(1) ?: return false
        if (suffix.isEmpty()) return true
        val clipped = line.length == columns && suffix.endsWith('…')
        val count = codexBackgroundCount.matchAt(suffix, 0)?.groupValues?.get(1) ?: "1"
        val terminals = if (count == "1") "terminal" else "terminals"
        val full = " · $count background $terminals running · /ps to view · /stop to close"
        return if (clipped) full.startsWith(suffix.dropLast(1)) else suffix == full
    }

    private fun codexCompactFooter(lines: List<String>, bottom: Int, last: Int): Boolean {
        if (last - bottom !in 1..2 || lines[bottom].isNotBlank() ||
            !lines[bottom + 1].startsWith("  Context ") || !context.containsMatchIn(lines[bottom + 1])) return false
        return last == bottom + 1 || codexFooterHint.matches(lines[last])
    }

    private fun codexCompactPermissionsDraft(emulator: TerminalEmulator, lines: List<String>, last: Int): String? {
        val cursor = emulator.cursorRow
        val draft = "/permissions"
        if (cursor < 2 || lines[cursor] != "› $draft" && lines[cursor] != "$CODEX_ULTRA_PROMPT $draft" || emulator.cursorCol != draft.length + 2 ||
            lines[cursor - 1].isNotBlank()) return null
        val choice = (cursor - 2 downTo maxOf(0, cursor - 3)).firstOrNull { lines[it].startsWith("› /permissions  ") }
            ?: return null
        if (TextStyle.decodeEffect(ScreenReader.styleAt(emulator, choice, 0)) and TextStyle.CHARACTER_ATTRIBUTE_INVERSE == 0 ||
            lines.subList(choice, cursor - 1).joinToString(" ", transform = String::trim) != codexPermissionsChoice) return null
        // In the popup, the status line can wrap its final effort instead of clipping it.
        val footerEnd = if (lines.getOrNull(last) in setOf("  low", "  medium", "  high", "  xhigh", "  max", "  ultra")) last - 1 else last
        return draft.takeIf { codexCompactFooter(lines, cursor + 1, footerEnd) }
    }

    data class AgyModelMenu(
        val models: List<String>, val selected: Int, val first: Int, val total: Int,
        val efforts: List<String>, val effort: Int, val footer: String,
    )

    fun agyModelMenu(lines: List<String>): AgyModelMenu? {
        val last = lines.indexOfLast(String::isNotBlank)
        if (last < 12) return null
        val footer = lines[last].trim()
        if (!agyStatus.matches(footer) || lines[last - 1].isNotBlank()) return null
        val keys = (last - 2 downTo last - 3).firstOrNull { lines[it].startsWith("Keyboard: ") } ?: return null
        if (lines.subList(keys, last - 1).joinToString("  ", transform = String::trim) != agyModelKeys) return null
        val header = (keys - 1 downTo 3).firstOrNull {
            lines[it] == "Switch Model" && rule.matches(lines[it - 1]) && lines[it - 2] == ">" && rule.matches(lines[it - 3])
        } ?: return null
        if (lines.getOrNull(header + 2)?.trim() != "Search:" ||
            lines.getOrNull(header + 1)?.isBlank() != true || lines.getOrNull(header + 4)?.isBlank() != true ||
            !rule.matches(lines.getOrNull(header + 3).orEmpty().trim())) return null
        val rows = lines.drop(header + 5).takeWhile(String::isNotBlank)
        if (rows.any { !it.startsWith("> ") && !it.startsWith("  ") }) return null
        val selected = rows.indices.singleOrNull { rows[it].startsWith("> ") } ?: return null
        val names = rows.map { it.drop(2).removeSuffix(" (current)").trim() }
        if (names.any { it.isEmpty() || '…' in it || "..." in it } || names.toSet().size != names.size) return null
        val sliderRow = header + 6 + rows.size
        val slider = lines.getOrNull(sliderRow)?.takeIf(agyEffortSlider::matches) ?: return null
        val dots = slider.indices.filter { slider[it] in "●◉○" }
        val effort = dots.indices.singleOrNull { slider[dots[it]] == '◉' } ?: return null
        val effortRow = lines.getOrNull(sliderRow + 1) ?: return null
        val labels = agyEffortLabels.findAll(effortRow).toList()
        if (dots.size != labels.size || dots.indices.any { dots[it] !in labels[it].range } ||
            agyEffortLabels.replace(effortRow, "").isNotBlank() || labels.map { it.value }.toSet().size != labels.size) return null
        if (sliderRow + 2 >= keys || lines[keys - 1].isNotBlank()) return null
        val extras = lines.subList(sliderRow + 2, keys - 1)
        val range = extras.lastOrNull()?.let { agyModelRange.matchEntire(it.trim()) }
        val description = if (range == null) extras else extras.dropLast(1)
        if (description.size > 1 || description.any { !it.startsWith("  ") || it.trimStart().startsWith('[') }) return null
        val first = if (range == null) 1 else range.groupValues[1].toIntOrNull() ?: return null
        val total = if (range == null) names.size else range.groupValues[3].toIntOrNull() ?: return null
        if (first !in 1..total || total !in names.size..100 || first + names.lastIndex > total ||
            range != null && range.groupValues[2].toIntOrNull() != first + names.lastIndex) return null
        return AgyModelMenu(names, selected, first, total, labels.map { it.value }, effort, footer)
    }

    // Use the framed single-line editor even while its slash popup covers the regular footer.
    fun agyOwnDraft(emulator: TerminalEmulator, draft: String): Boolean {
        if (!emulator.isCursorEnabled || emulator.isAlternateBufferActive || emulator.cursorCol != draft.length + 2) return false
        val lines = ScreenReader.visibleLines(emulator)
        val row = emulator.cursorRow
        return lines.getOrNull(row) == "> $draft" && rule.matches(lines.getOrNull(row - 1).orEmpty()) &&
            rule.matches(lines.getOrNull(row + 1).orEmpty())
    }

    private fun agyPlaceholder(text: String): Boolean = agyPlaceholders.any { message ->
        val full = "$message (shift+tab to cycle)"
        text.startsWith("$message (shift+") || text.endsWith("...") &&
            text.length > message.indexOf(':') + 4 && full.startsWith(text.dropLast(3))
    }

    private val ompModelCompletionRow = Regex("""❯ .+? {2,}[\w.-]+/[\w.-]+…?(?: {2,}.*)?""")

    fun ompModelCompletion(emulator: TerminalEmulator, command: String): Boolean {
        if (!emulator.isCursorEnabled || emulator.isAlternateBufferActive || emulator.cursorCol != command.length + 2) return false
        val lines = ScreenReader.visibleLines(emulator)
        val row = emulator.cursorRow
        val last = lines.indexOfLast(String::isNotBlank)
        return last == row + 2 && lines.getOrNull(row) == "❯ $command" &&
            lines.getOrNull(row - 1)?.let { it.startsWith("───") && it.endsWith("─") } == true &&
            rule.matches(lines[row + 1]) && ompModelCompletionRow.matches(lines[last])
    }

    /** A completion popup can consume Enter instead of submitting the editor's text. */
    fun submissionInput(emulator: TerminalEmulator, agent: String, lines: List<String>, editor: Editor?): String? {
        if (!emulator.isCursorEnabled || emulator.isAlternateBufferActive) return null
        val cursor = emulator.cursorRow
        val last = lines.indexOfLast(String::isNotBlank)
        val prefix = when (agent) { "codex" -> "›"; "omp" -> "❯"; else -> ">" }
        val draft = lines.getOrNull(cursor)?.takeIf {
            it.startsWith("$prefix ") || agent == "codex" && it.startsWith("$CODEX_ULTRA_PROMPT ")
        }?.drop(2)
        if (draft == null || !bareSlash.matches(draft) || !rule.matches(lines.getOrNull(cursor - 1).orEmpty()) ||
            !rule.matches(lines.getOrNull(cursor + 1).orEmpty()) || emulator.cursorCol != draft.length + 2) {
            return editor?.text ?: if (agent == "codex") codexCompactPermissionsDraft(emulator, lines, last) else null
        }
        val choice = when (agent) {
            "antigravity" -> {
                if (last <= cursor + 2 || !lines[last].trimStart().startsWith("esc to cancel") ||
                    lines[last - 1].trim() != "↑/↓ Navigate · enter Select · tab Complete") return editor?.text
                lines.subList(cursor + 2, last - 1).singleOrNull { it.startsWith("> ") }
                    ?.removePrefix("> ")?.let(slashChoice::matchEntire)
            }
            "omp" -> {
                if (editor != null) return editor.text
                lines.subList(cursor + 2, last + 1).singleOrNull { it.startsWith("❯ ") }
                    ?.removePrefix("❯ ")?.let(ompSlashChoice::matchEntire)
            }
            else -> {
                val popup = lines.take(cursor - 1).takeLastWhile(String::isNotBlank)
                if (popup.none { it.startsWith("› /") }) return editor?.text
                popup.singleOrNull { it.startsWith("› /") }?.removePrefix("› ")?.let(slashChoice::matchEntire)
            }
        }
        return draft.takeIf { choice?.groupValues?.get(1) == draft.drop(1) }
    }

    fun prompt(lines: List<String>, editor: Editor?): ScreenPrompt? {
        val end = lines.indexOfLast(String::isNotBlank)
        if (end < 0) return null
        val last = lines[end].trim()
        val rows = lines.take(end + 1).map(String::trim)
        if (last == "Press enter to confirm or esc to cancel") {
            val start = rows.indexOfLast { it == codexApproval }
            if (start >= 0) return verified(codexPrompt(rows.subList(start, end).filter(String::isNotBlank)),
                lines.subList(start, end), codexApproval)
        }
        if (last == "enter select · esc back") {
            val start = rows.indexOfLast { it == "Update Model Permissions" }
            if (start >= 0) {
                val options = numbered(rows.subList(start + 1, end))?.mapIndexed { i, option ->
                    val name = permissionNames.getOrNull(i) ?: return unverified(rows[start])
                    if (!option.label.startsWith("$name ") && option.label != name) return unverified(rows[start])
                    option.copy(label = name, detail = if (option.label.removePrefix(name).trimStart().startsWith("(current)")) "current" else null)
                }
                if (options?.size == permissionNames.size) return menu(rows[start], emptyList(), options, ScreenPrompt.AgentMenu.CODEX_PERMISSIONS)
                return unverified(rows[start])
            }
        }
        if (last.startsWith("esc to cancel") && end >= 3) {
            val hint = rows[end - 1]
            if (hint.startsWith("↑/↓ Navigate · ")) {
                val start = (end - 2 downTo 0).firstOrNull { rows[it] in setOf("Command", "Create file", "Question") &&
                    rows.getOrNull(it + 1)?.matches(rule) == true }
                if (start != null) return verified(agyPrompt(rows.subList(start, end - 1).filter(String::isNotBlank), hint),
                    lines.subList(start, end - 1), rows[start])
            }
        }
        if (editor != null && editor.top >= 2 && rows[editor.top - 1].startsWith("╰─")) {
            val start = (editor.top - 2 downTo 0).firstOrNull { rows[it].startsWith("╭─ Allow tool: ") || rows[it].startsWith("╭") }
            if (start != null && rows[start].startsWith("╭─ Allow tool: ")) {
                return verified(ompPrompt(rows.subList(start, editor.top)), lines.subList(start, editor.top),
                    rows[start].trim('╭', '─', '╮', ' '))
            }
        }
        return null
    }

    private fun codexPrompt(rows: List<String>): ScreenPrompt? {
        val command = rows.indexOfFirst { it.startsWith("$ ") }
        val first = rows.indexOfFirst { rowOption.matches(it) }
        if (command < 2 || first <= command || !rows[1].startsWith("Environment: ") ||
            command > 2 && !rows[2].startsWith("Reason: ")) return null
        val options = numbered(rows.drop(first), hyphenWraps = true) ?: return null
        if (options.size != 3 || options[0].label != "Yes, proceed (y)" ||
            !options[1].label.matches(Regex("""Yes, and don't ask again for commands that start with `.+` \(p\)""")) ||
            options[2].label != "No, and tell Codex what to do differently (esc)") return null
        val subject = rows.subList(command, first).joinToString(" ").removePrefix("$ ")
        val context = listOf("Bash command", subject, rows[1]) +
            listOfNotNull(rows.subList(2, command).takeIf { it.isNotEmpty() }?.joinToString(" "))
        return menu(rows[0], context, options,
            ScreenPrompt.AgentMenu.CODEX_APPROVAL)
    }

    private fun ompPrompt(rows: List<String>): ScreenPrompt? {
        val tool = rows[0].substringAfter("Allow tool: ").substringBefore(' ')
        if (!tool.matches(Regex("[A-Za-z0-9_-]+"))) return null
        val body = rows.drop(1).takeWhile { it.startsWith('│') }.map { it.trim('│', ' ') }
        val labels = listOf("Approve", "Approve $tool for this session", "Deny")
        if (body.size < 4 || body.takeLast(3).map { it.removePrefix("❯ ") } != labels ||
            !rows.any { it.contains("↑/↓ choose · ⏎ select") }) return null
        val options = body.takeLast(3).mapIndexed { i, row -> PromptOption(i + 1, labels[i], selected = row.startsWith("❯ ")) }
        return menu("Allow tool: $tool", listOf(tool, body.dropLast(3).joinToString("\n")), options, ScreenPrompt.AgentMenu.OMP_APPROVAL)
    }

    private fun agyPrompt(rows: List<String>, hint: String): ScreenPrompt? {
        val first = rows.indexOfFirst { rowOption.matches(it) }
        if (first < 3) return null
        val question = rows[first - 1]
        val options = numbered(rows.drop(first), hyphenWraps = rows[0] == "Command") ?: return null
        val labels = options.map(PromptOption::label)
        return when (rows[0]) {
            "Command" -> {
                if (!hint.contains("tab Amend") || rows.getOrNull(2) != "Requesting permission for:" || question != "Run this command?" ||
                    labels.size !in setOf(4, 6) || labels[0] != "Yes, run command" || !labels[1].startsWith("Yes, and always allow in this conversation ") ||
                    !labels[2].startsWith("Yes, and always allow for ") || !labels[2].endsWith(" (Persist to settings.json)") ||
                    labels[3] != "No, cancel") return null
                if (labels.size == 6 && (
                    !labels[4].startsWith("No, and always deny ") || !labels[4].endsWith(" in this conversation") ||
                    !labels[5].startsWith("No, and always deny ") || !labels[5].endsWith(" (Persist to settings.json)")
                )) return null
                menu(question, listOf("Bash command", rows.subList(3, first - 1).joinToString("\n")), options, ScreenPrompt.AgentMenu.AGY_APPROVAL)
            }
            "Create file" -> {
                if (!hint.contains("f full diff") || first < 4 || question != "Allow creation of this file?" ||
                    labels != listOf("Yes, allow creation", "No, deny creation")) return null
                menu(question, listOf("Create file") + rows.subList(2, first - 1), options, ScreenPrompt.AgentMenu.AGY_APPROVAL)
            }
            "Question" -> {
                if (hint != "↑/↓ Navigate · enter Select · esc Skip" || first != 3 || labels.last() != "Write-in..." ||
                    !question.matches(Regex("""Question \d+/\d+: .+"""))) return null
                menu(question, emptyList(), options, ScreenPrompt.AgentMenu.AGY_QUESTION)
            }
            else -> null
        }
    }

    /** [hyphenWraps]: Codex also wraps a long word after its hyphen, so no space belongs there. */
    private fun numbered(rows: List<String>, hyphenWraps: Boolean = false): List<PromptOption>? {
        val options = mutableListOf<PromptOption>()
        for (row in rows.filter(String::isNotBlank)) {
            val match = rowOption.matchEntire(row)
            if (match != null) {
                val (focus, number, label) = match.destructured
                if (number.toIntOrNull() != options.size + 1) return null
                options += PromptOption(number.toInt(), label, selected = focus.isNotEmpty())
            } else {
                val previous = options.lastOrNull() ?: return null
                val gap = if (hyphenWraps && hyphenBreak.containsMatchIn(previous.label)) "" else " "
                options[options.lastIndex] = previous.copy(label = previous.label + gap + row)
            }
        }
        return options.takeIf { it.size >= 2 && it.count(PromptOption::selected) == 1 }
    }

    private fun verified(prompt: ScreenPrompt?, raw: List<String>, title: String): ScreenPrompt {
        fun cut(text: String) = '…' in text || "..." in text
        if (prompt == null || prompt.question?.let(::cut) == true || prompt.context.any(::cut) ||
            prompt.options.any { it.label != "Write-in..." && cut(it.label) }) return unverified(title)
        // Preserve command whitespace and wrapping exactly. Exclude only the rows whose focus marker can change.
        val identity = raw.takeWhile { line -> !rowOption.matches(line.trim()) &&
            !(line.trim().startsWith('│') && line.trim('│', ' ').removePrefix("❯ ") == "Approve") }
        return prompt.copy(agentIdentity = identity)
    }

    private fun unverified(question: String) = menu(question, emptyList(), emptyList(), ScreenPrompt.AgentMenu.UNVERIFIED)

    private fun menu(question: String, context: List<String>, options: List<PromptOption>, type: ScreenPrompt.AgentMenu) =
        ScreenPrompt(ScreenPrompt.Kind.MENU, question, options, context, agentMenu = type)
}
