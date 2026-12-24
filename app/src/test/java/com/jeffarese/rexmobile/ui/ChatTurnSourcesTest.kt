package com.jeffarese.rexmobile.ui

import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.chat.ChatSource
import com.jeffarese.rexmobile.chat.ChatTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatTurnSourcesTest {
    private val first = ChatSource("First", "https://example.org/one")
    private val second = ChatSource("Second", "https://example.org/two")
    private val third = ChatSource("Third", "https://example.org/three")

    private fun search(id: String, turn: String?, vararg sources: ChatSource) = ChatItem(
        id, turn, "tool", tool = ChatTool("web_search", status = "completed", sources = sources.toList()),
    )

    @Test fun combinesOrderedSearchesOnTheFinalAnswerAndKeepsTurnsSeparate() {
        val items = listOf(
            ChatItem("prompt", "1", "user"),
            search("s1", "1", first),
            ChatItem("progress", "1", "assistant"),
            ChatItem("queued", "1", "user"),
            search("s2", "1", first.copy(title = "Duplicate"), second),
            ChatItem("c", "1", "notice"),
            ChatItem("answer", "1", "assistant"),
            ChatItem("next", "2", "user"),
            search("s3", "2", third),
            ChatItem("nextAnswer", "2", "assistant"),
        )
        assertEquals(mapOf("answer" to listOf(first, second)), chatTurnSources(items, working = true))
        assertEquals(mapOf("answer" to listOf(first, second), "nextAnswer" to listOf(third)),
            chatTurnSources(items, working = false))
    }

    @Test fun oldTurnsWithoutIdsUsePromptBoundariesAndPartialAnswersWait() {
        val items = listOf(
            ChatItem("prompt", role = "user"),
            search("s1", null, first),
            ChatItem("answer", role = "assistant"),
            ChatItem("next", role = "user"),
            search("s2", null, second),
            ChatItem("partial", role = "assistant", partial = true),
        )
        assertEquals(mapOf("answer" to listOf(first)), chatTurnSources(items, working = false))
        assertTrue(chatTurnSources(items.filter { it.tool == null }, working = false).isEmpty())
    }

    @Test fun thumbnailsFitAtReferenceAndNarrowWidths() {
        assertEquals(140.dp, userThumbnailSize(344.dp, 2))
        assertEquals(140.dp, userThumbnailSize(344.dp, 4))
        assertEquals(116.dp, userThumbnailSize(240.dp, 2))
        assertEquals(130.dp, userThumbnailSize(130.dp, 1))
    }
}
