package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.chat.ChatFeedStatus
import com.jeffarese.rexmobile.terminal.ScreenPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptPlacementTest {
    @Test
    fun slotsByFeedAndChatVisibility() {
        val feedsWithoutSlot = listOf(ChatFeedStatus.NotConfigured, ChatFeedStatus.Unsupported("shell"))
        val feedsWithSlot = listOf(null, ChatFeedStatus.Connecting, ChatFeedStatus.Live, ChatFeedStatus.Offline("retrying"))
        for ((feeds, hasSlot) in listOf(feedsWithoutSlot to false, feedsWithSlot to true)) {
            for (feed in feeds) {
                val hidden = placement(feed, chatShown = false)
                assertEquals("$feed", BottomOverlayMode.Terminal, hidden.floatingOverlay)
                assertTrue(hidden.floatingOverlay.showsTerminalExtras)
                assertTrue(hidden.floatingOverlay.showsPrompt(claudeQuestion = true))
                assertTrue(hidden.floatingOverlay.showsPrompt(claudeQuestion = false))
                assertFalse(hidden.chatLowerLive)

                val shown = placement(feed)
                assertEquals("$feed", hasSlot, shown.hasComposerSlot)
                assertEquals(hidden.chatLowerOverlay, shown.chatLowerOverlay)
                assertFalse(shown.floatingOverlay.showsTerminalExtras)
                assertTrue(shown.floatingOverlay.showsPrompt(claudeQuestion = true))
                assertEquals("$feed", !hasSlot, shown.floatingOverlay.showsPrompt(claudeQuestion = false))
                assertEquals("$feed", if (hasSlot) BottomOverlayMode.ChatLowerApproval else null, shown.chatLowerOverlay)
            }
        }
        assertFalse(BottomOverlayMode.ChatLowerApproval.showsTerminalExtras)
        assertFalse(BottomOverlayMode.ChatLowerApproval.showsPrompt(claudeQuestion = true))
        assertTrue(BottomOverlayMode.ChatLowerApproval.showsPrompt(claudeQuestion = false))
    }

    @Test
    fun liveSlotsFollowTheTerminalAndChatInputGates() {
        val coveredViewport = placement(ready = false)
        assertTrue(coveredViewport.floatingLive)
        assertTrue(coveredViewport.chatLowerLive)
        assertFalse(placement(chatShown = false, ready = false).floatingLive)
        assertFalse(placement(ready = false, acceptsInput = false).floatingLive)
        assertFalse(placement(ready = false, catchingUp = true).floatingLive)

        for (p in listOf(placement(acceptsInput = false), placement(catchingUp = true))) {
            assertTrue(p.floatingLive)
            assertFalse(p.chatLowerLive)
        }
        for (p in listOf(placement(live = false), placement(syncing = true))) {
            assertFalse(p.floatingLive)
            assertFalse(p.chatLowerLive)
        }
    }

    @Test
    fun composerCoverageAndTranscriptBlockedTrackDifferentInputs() {
        val approval = ScreenPrompt(ScreenPrompt.Kind.MENU, "Approve?", emptyList())
        val question = approval.copy(question = "Which one?", preview = emptyList())
        val p = placement()
        assertTrue(p.composerCovered(approval))
        assertFalse(p.composerCovered(question))
        assertFalse(p.composerCovered(null))
        assertFalse(p.transcriptBlocked)

        val blocked = placement(statusState = "blocked", syncing = true)
        assertTrue(blocked.transcriptBlocked)
        assertFalse(blocked.composerCovered(approval))
        assertTrue(placement(chatShown = false, statusState = "blocked").transcriptBlocked)
        assertFalse(placement(statusState = "blocked", live = false).transcriptBlocked)
        assertFalse(placement(chatShown = false).composerCovered(approval))
        assertFalse(placement(acceptsInput = false).composerCovered(approval))
        assertFalse(placement(catchingUp = true).composerCovered(approval))
    }

    private fun placement(
        feed: ChatFeedStatus? = ChatFeedStatus.Live,
        chatShown: Boolean = true,
        live: Boolean = true,
        syncing: Boolean = false,
        ready: Boolean = true,
        acceptsInput: Boolean = true,
        catchingUp: Boolean = false,
        statusState: String? = null,
    ) = promptPlacement(chatShown, feed, live, syncing, ready, acceptsInput, catchingUp, statusState)
}
