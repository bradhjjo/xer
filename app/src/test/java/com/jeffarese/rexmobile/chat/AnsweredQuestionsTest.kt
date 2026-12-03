package com.jeffarese.rexmobile.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnsweredQuestionsTest {
    @Test
    fun decodesShortLegacyFieldsWhenDetailsAreAbsent() {
        val tool = ChatTool("AskUserQuestion", input = colourQuestion, status = "completed",
            output = """User has answered your questions: "Pick a colour?"="Blue". You can now continue with these answers in mind.""")
        assertEquals(listOf(QA("Pick a colour?", "Blue")), answeredQuestions(tool))
    }

    @Test
    fun preservesTypedQuotesAndWhitespaceAndMatchesReorderedQuestions() {
        val tool = completed(
            """{"questions":[{"question":"Use \"standard\" mode?"},{"question":"Pick a colour?"}]}""",
            """
            Your questions have been answered: "Pick a colour?"="Blue", "Use "standard" mode?"="Use "wide",  please
            keep this line too". You can now continue with these answers in mind.
            """.trimIndent(),
        ).copy(output = "User has answered your questions: …")
        assertEquals(listOf(QA("Use \"standard\" mode?", "Use \"wide\",  please\nkeep this line too"), QA("Pick a colour?", "Blue")),
            answeredQuestions(tool))
    }

    @Test
    fun reservesTextMatchesBeforeFallingBackToOrder() {
        val input = """{"questions":[{"question":"First?"},{"question":"Use \"second\"?"},{"question":"Third?"}]}"""
        val tool = completed(input, """User has answered your questions: "Use "second"?"="B", "Header one"="A", "Header three"="C".""")
        assertEquals(listOf(QA("First?", "A"), QA("Use \"second\"?", "B"), QA("Third?", "C")), answeredQuestions(tool))
    }

    @Test
    fun joinsMultiSelectLabelsAndUnquotesSerializedOtherEntries() {
        val input = """{"questions":[{"question":"Pick colours?","multiSelect":true,"options":[{"label":"Blue"},{"label":"Green"}]}]}"""
        val tool = completed(input,
            "User has answered your questions: \"Pick colours?\"=\"Blue, Green, \"red, not pink\", \"use \\\"dark\\\"\"\".")
        assertEquals(listOf(QA("Pick colours?", "Blue, Green, red, not pink, use \"dark\"")), answeredQuestions(tool))
    }

    @Test
    fun readsPerQuestionNotesWithoutDisplayingTheSelectedPreview() {
        val input = """{"questions":[{"question":"Pick a colour?"},{"question":"Which layout?"}]}"""
        val tool = completed(input, """
            User has answered your questions: "Pick a colour?"="Blue" selected preview:
            <div class="sample">Blue</div> user notes: On buttons, not links., "Which layout?"="Wide" user notes: Use "wide"
            even on tablets. You can now continue with the user's answers in mind.
        """.trimIndent())
        assertEquals(listOf(QA("Pick a colour?", "Blue", "On buttons, not links."),
            QA("Which layout?", "Wide", "Use \"wide\"\neven on tablets")), answeredQuestions(tool))
    }

    @Test
    fun neverTreatsClippedDetailsOrPreviewAsComplete() {
        val tool = completed(colourQuestion, """User has answered your questions: "Pick a colour?"="Blue".""")
        assertNull(answeredQuestions(tool.copy(inputTruncated = true)))
        assertNull(answeredQuestions(tool.copy(outputTruncated = true)))
        assertNull(answeredQuestions(tool.copy(outputDetail = null, output = "${tool.outputDetail} You can now…")))
    }

    @Test
    fun leavesPendingDeclinedUnparseableAndIncompleteToolsAsRows() {
        val tool = completed(colourQuestion, """User has answered your questions: "Pick a colour?"="Blue".""")
        assertNull(answeredQuestions(tool.copy(status = "running")))
        assertNull(answeredQuestions(tool.copy(status = "denied")))
        assertNull(answeredQuestions(tool.copy(status = "error")))
        assertNull(answeredQuestions(tool.copy(name = "OtherTool")))
        assertNull(answeredQuestions(tool.copy(outputDetail = null)))
        assertNull(answeredQuestions(tool.copy(outputDetail = "User declined to answer questions")))
        assertNull(answeredQuestions(tool.copy(outputDetail = "User has answered your questions: ")))
        assertNull(answeredQuestions(tool.copy(outputDetail = """User has answered your questions: "Pick a colour?"="Blue""")))
        assertNull(answeredQuestions(tool.copy(inputDetail = """{"questions":[""")))
        assertNull(answeredQuestions(tool.copy(inputDetail = """{"questions":[{"question":"Pick a colour?"},{"question":"Missing?"}]}""")))
    }

    private fun completed(input: String, output: String) = ChatTool(
        "AskUserQuestion", status = "completed", inputDetail = input, outputDetail = output,
    )

    private val colourQuestion = """{"questions":[{"question":"Pick a colour?","header":"Colour","options":[{"label":"Blue"}]}]}"""
}
