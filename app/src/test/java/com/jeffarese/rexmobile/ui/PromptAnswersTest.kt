package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.terminal.AnswerDelivery
import com.jeffarese.rexmobile.terminal.PromptOption
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptAnswersTest {
    private val menu = ScreenPrompt(ScreenPrompt.Kind.MENU, "Continue?", listOf(PromptOption(2, "No")))

    @Test
    fun lostDeliveryBlocksAcrossACacheClearButNotAcrossALiveGap() {
        val answers = PromptAnswers()
        val identical = menu.copy()
        answers.mark(menu, CompletableDeferred(AnswerDelivery.UNKNOWN))
        answers.observe(null, live = false) // disconnect
        answers.observe(identical, live = true) // reconnect, same menu still up
        assertTrue(answers.blocks(identical))

        answers.observe(null, live = true) // the old menu really left
        answers.observe(identical, live = true) // separate approval with identical text
        assertFalse(answers.blocks(identical))
    }

    @Test
    fun aDifferentLivePromptAlsoClearsLostDelivery() {
        val answers = PromptAnswers()
        answers.mark(menu, CompletableDeferred(AnswerDelivery.UNKNOWN))
        answers.observe(menu.copy(question = "Other command?"), live = true)
        assertFalse(answers.blocks(menu))
    }

    @Test
    fun anUnconfirmedVerifiedAgentAnswerBecomesUsableAgain() = runBlocking {
        val approval = menu.copy(agentMenu = ScreenPrompt.AgentMenu.AGY_APPROVAL)
        for (delivery in listOf(AnswerDelivery.UNKNOWN, AnswerDelivery.SENT)) {
            val answers = PromptAnswers()
            answers.mark(approval, CompletableDeferred(delivery))
            withTimeout(3_500L) { answers.recheckAfterDelivery(answers.pending!!) { null } }
            assertFalse(answers.blocks(approval))
        }
    }

    @Test
    fun postDeliveryRefreshStopsPollingOfflineWithoutRearmingTheMenu() = runBlocking {
        val answers = PromptAnswers()
        answers.mark(menu, CompletableDeferred(AnswerDelivery.SENT))
        var reads = 0
        withTimeout(3500L) {
            answers.recheckAfterDelivery(answers.pending!!) { reads++; null }
        }
        assertEquals(5, reads)
        assertTrue(answers.blocks(menu))
    }

    @Test
    fun notSentClearsAnOfflineBlockWithoutPollingEvenIfTheSameMenuReturns() = runBlocking {
        val answers = PromptAnswers()
        answers.mark(menu, CompletableDeferred(AnswerDelivery.NOT_SENT))
        answers.observe(null, live = false)
        answers.recheckAfterDelivery(answers.pending!!) { error("Not-sent replies must not refresh") }
        answers.observe(menu.copy(), live = true)
        assertFalse(answers.blocks(menu))
    }

    @Test
    fun aToggleWithoutARedrawCanBeRetriedAfterTheShortWindow() {
        var now = 0L
        val answers = PromptAnswers { now }
        val option = menu.options.first().copy(checked = false)
        val question = menu.copy(options = listOf(option))
        answers.markChoice(question, option, CompletableDeferred(AnswerDelivery.SENT))
        assertTrue(answers.blocksToggle(question, option))
        now = 500
        assertFalse(answers.blocksToggle(question, option))
    }
}
