package com.jeffarese.rexmobile.chat

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

internal data class QA(val question: String, val answer: String, val notes: String? = null)

private val answerFooter = Regex("""\.\s+You can now continue\b[^"\r\n]*$""")
private const val QUOTED_CONTENT = """(?:[^"\\]++|\\.)*+"""
private val annotationStart = Regex(""""\s+(selected preview:|(?:user )?notes:)""")
private val notesStart = Regex("""\s+user notes: """)
private val selection = Regex("""("$QUOTED_CONTENT"|.*?)(?:, |\z)""", RegexOption.DOT_MATCHES_ALL)

/** Recovers answered questions from the feed's tool text, or leaves the original row intact. */
internal fun answeredQuestions(tool: ChatTool): List<QA>? {
    if (tool.questions.isNotEmpty()) return tool.questions.map { QA(it.question, it.answers.joinToString(", ")) }
    if (tool.name != "AskUserQuestion" || tool.status != "completed" || tool.inputTruncated || tool.outputTruncated) return null
    val output = tool.outputDetail ?: tool.output?.takeUnless { it.endsWith('…') } ?: return null
    val prefix = when {
        output.startsWith("User has answered your questions:") -> "User has answered your questions:"
        output.startsWith("Your questions have been answered:") -> "Your questions have been answered:"
        else -> return null
    }
    val input = parseJson(tool.inputDetail ?: tool.input ?: return null) as? JsonObject ?: return null
    val questions = (input["questions"] as? JsonArray)?.takeIf { it.isNotEmpty() }?.map { entry ->
        val fields = entry as? JsonObject ?: return null
        val text = (fields["question"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        if (text.isBlank()) return null
        Question(text, (fields["multiSelect"] as? JsonPrimitive)?.booleanOrNull == true)
    } ?: return null
    val body = output.substring(prefix.length).trim()
    val payload = answerFooter.find(body)?.let { body.substring(0, it.range.first) }
        ?: if (body.endsWith("\".")) body.dropLast(1) else body

    // The CLI interpolates text without escaping it. Known questions let us find real pair
    // boundaries without mistaking quotes and commas in a free-text answer for separators.
    val knownQuestions = questions.joinToString("|") { Regex.escape(it.text) }
    val pairs = readPairs(payload, pairStart(knownQuestions), questions.size)
        ?: readPairs(payload, pairStart("$knownQuestions|$QUOTED_CONTENT"), questions.size)
        ?: return null
    val remaining = pairs.toMutableList()
    val matched = questions.map { question ->
        val index = remaining.indexOfFirst { it.question == question.text }
        if (index >= 0) remaining.removeAt(index) else null
    }
    // Reserve all exact matches before assigning unmatched answers in their original order.
    var next = 0
    return questions.mapIndexed { i, question ->
        val pair = matched[i] ?: remaining[next++]
        QA(question.text, if (question.multiple) displaySelections(pair.answer) else pair.answer, pair.notes)
    }
}

private data class Question(val text: String, val multiple: Boolean)

private fun pairStart(question: String) = Regex("""(?:^|,\s*)"($question)"\s*=\s*(?=")""")

private fun readPairs(payload: String, pattern: Regex, count: Int): List<QA>? {
    val matches = pattern.findAll(payload).take(count + 1).toList()
    if (matches.size != count || matches.first().range.first != 0) return null
    val seen = HashSet<String>(count)
    return matches.mapIndexed { i, match ->
        val question = match.groupValues[1]
        if (question.isBlank() || !seen.add(question)) return null
        val end = matches.getOrNull(i + 1)?.range?.first ?: payload.length
        val quoted = payload.substring(match.range.last + 1, end).trimEnd()
        val annotation = annotationStart.find(quoted, startIndex = 1)
        val close = annotation?.range?.first ?: quoted.lastIndex
        if (close <= 1 || quoted[close] != '"') return null
        val answer = quoted.substring(1, close)
        if (answer.isBlank()) return null
        val notes = annotation?.let {
            val start = it.range.last + 1
            if (it.groupValues[1] == "selected preview:") {
                notesStart.find(quoted, start)?.let { marker -> quoted.substring(marker.range.last + 1) }
            } else quoted.substring(start).removePrefix(" ")
        }?.takeUnless { it.isBlank() }
        QA(question, answer, notes)
    }
}

/** Multi-select already uses comma-space; only unquote individual serialized selections. */
private fun displaySelections(answer: String): String {
    if ('"' !in answer) return answer
    return buildString {
        var start = 0
        while (start < answer.length) {
            val match = selection.matchAt(answer, start) ?: return answer
            val item = match.groupValues[1]
            if (start != 0) append(", ")
            val decoded = if (item.startsWith('"')) (parseJson(item) as? JsonPrimitive)?.takeIf { it.isString } else null
            append(decoded?.content ?: item)
            start = match.range.last + 1
        }
    }
}

private fun parseJson(text: String) = try {
    Json.parseToJsonElement(text)
} catch (_: SerializationException) {
    null
}
