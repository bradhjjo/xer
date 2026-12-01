package com.jeffarese.rexmobile.ui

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
        answers.mark(menu, CompletableDeferred(false))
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
        answers.mark(menu, CompletableDeferred(false))
        answers.observe(menu.copy(question = "Other command?"), live = true)
        assertFalse(answers.blocks(menu))
    }

    @Test
    fun postDeliveryRefreshStopsPollingOfflineWithoutRearmingTheMenu() = runBlocking {
        val answers = PromptAnswers()
        answers.mark(menu, CompletableDeferred(true))
        var reads = 0
        withTimeout(3500L) {
            answers.recheckAfterDelivery(answers.pending!!) { reads++; null }
        }
        assertEquals(5, reads)
        assertTrue(answers.blocks(menu))
    }
}
