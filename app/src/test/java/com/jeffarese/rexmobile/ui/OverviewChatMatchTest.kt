package com.jeffarese.rexmobile.ui

import android.content.Context
import android.graphics.Typeface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.chat.ChatFeedState
import com.jeffarese.rexmobile.chat.ChatFeedStatus
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.chat.ChatTool
import com.jeffarese.rexmobile.terminal.TerminalViewport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class OverviewChatMatchTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun copiedViewportMatchesTheLiveEdgeAndScrolledHistoryAndBothZoomEndpoints() {
        val rowTexts = (1..12).map { "Answer $it — the same screen width must wrap this at the same spots, even in an overview card." }
        val state = ChatFeedState(ChatFeedStatus.Live, agent = "claude", items = rowTexts.flatMapIndexed { index, text ->
            listOf(ChatItem("prompt$index", role = "user", text = "Question $index")) +
                (if (index == 11) (1..3).map {
                    ChatItem("tool$it", role = "tool", text = "", tool = ChatTool("Bash", status = "done"))
                } else emptyList()) + ChatItem("answer$index", role = "assistant", text = text)
        })
        val pane = PaneChatState().apply { draft = "Composer draft" }
        val grid = TerminalViewport(ApplicationProvider.getApplicationContext<Context>(), Typeface.MONOSPACE).previewGrid(null)
        var chat by mutableStateOf<OverviewChat?>(null)
        var showZoom by mutableStateOf(false)
        var progress by mutableFloatStateOf(0f)
        var full by mutableStateOf(Rect.Zero)
        var card by mutableStateOf(Rect.Zero)
        val composer = ChatComposerPreview(true, false, false, false, null, null, false, true)
        rule.setContent {
            RexTheme {
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.absoluteOffset(8.dp, 40.dp).size(355.dp, 698.dp).testTag("live")) {
                        ChatCardLayout(Modifier.fillMaxWidth().weight(1f), preview = pane.preview, transcript = { cardBelow ->
                            ChatView(state, pane.scroll, working = false, {}, null, Modifier.fillMaxSize(),
                                composerUnderlay = !cardBelow, backgroundTask = "1 running task", preview = pane.preview,
                                showReadAloud = true)
                        }, card = {})
                        Box(Modifier.testTag("composer")) { ChatComposer(pane, true, false, false, {}) }
                    }
                    Box(Modifier.absoluteOffset(12.dp, 110.dp).size(175.dp, 224.dp).testTag("card")) {
                        chat?.let { OverviewChatCanvas(it) }
                    }
                    if (showZoom) OverviewZoomLayer(OverviewZoom(full, card, null, null, null, true, chat), grid) { progress }
                }
            }
        }
        fun bounds(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        fun refreshPreview() {
            val composerHeight = bounds("composer").height.toInt()
            rule.runOnIdle {
                pane.preview.composerHeight = composerHeight
                pane.preview.composer = composer
                chat = pane.overviewChat(state, false, null)
            }
        }
        val labels = rowTexts + (0..11).map { "Question $it" } + listOf("Ran 3 commands", "1 running task", "Composer draft")
        fun rows(tag: String): List<Pair<String, Rect>> = labels.mapNotNull { label ->
            val node = rule.onAllNodes(hasText(label) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
                .fetchSemanticsNodes().singleOrNull() ?: return@mapNotNull null
            node.boundsInRoot.takeUnless { it.isEmpty }?.let { label to it }
        }.sortedBy { it.second.top }
        fun assertRect(expected: Rect, actual: Rect) {
            assertEquals(expected.left, actual.left, 1f)
            assertEquals(expected.top, actual.top, 1f)
            assertEquals(expected.right, actual.right, 1f)
            assertEquals(expected.bottom, actual.bottom, 1f)
        }
        fun matchRows(from: List<Pair<String, Rect>>, to: List<Pair<String, Rect>>, source: Rect, frame: Rect) {
            val scale = maxOf(frame.width / source.width, frame.height / source.height)
            val origin = Offset(frame.center.x - source.width * scale / 2f, frame.bottom - source.height * scale)
            val expected = from.mapNotNull { (label, rect) ->
                val clipped = Rect(
                    origin + (rect.topLeft - source.topLeft) * scale,
                    origin + (rect.bottomRight - source.topLeft) * scale,
                ).intersect(frame)
                if (clipped.isEmpty) null else label to clipped
            }
            assertEquals(expected.map { it.first }, to.map { it.first })
            expected.zip(to).forEach { (live, small) ->
                assertRect(live.second, small.second)
            }
        }

        refreshPreview()
        val live = bounds("live")
        val thumbnail = bounds("card")
        val previewTranscript = rule.onNode(hasTestTag("chat-transcript") and hasAnyAncestor(hasTestTag("card")),
            useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(thumbnail.left, previewTranscript.left, 1f)
        assertEquals(thumbnail.right, previewTranscript.right, 1f)
        val edge = rows("live")
        assertTrue(edge.size < labels.size)
        assertEquals(listOf("1 running task", "Composer draft"), edge.takeLast(2).map { it.first })
        assertTrue(rule.onAllNodes(hasTestTag("chat-turn-actions") and hasAnyAncestor(hasTestTag("card")),
            useUnmergedTree = true).fetchSemanticsNodes().any { !it.boundsInRoot.isEmpty })
        rule.onNode(hasText("1 running task") and hasAnyAncestor(hasTestTag("card")), useUnmergedTree = true).assert(!hasClickAction())
        matchRows(edge, rows("card"), live, thumbnail)

        rule.onNode(hasTestTag("chat-transcript") and hasAnyAncestor(hasTestTag("live")), useUnmergedTree = true)
            .performScrollToIndex(10)
        refreshPreview()
        val scrolled = rows("live")
        assertTrue(scrolled != edge)
        val cardRows = rows("card")
        matchRows(scrolled, cardRows, live, thumbnail)

        rule.runOnIdle {
            full = live
            card = thumbnail
            showZoom = true
        }
        assertRect(live, bounds("overview-zoom"))
        matchRows(scrolled, rows("overview-zoom"), live, live)
        rule.runOnIdle { progress = 1f }
        assertRect(thumbnail, bounds("overview-zoom"))
        matchRows(cardRows, rows("overview-zoom"), thumbnail, thumbnail)
        rule.runOnIdle { progress = 0f }
        assertRect(live, bounds("overview-zoom"))
        matchRows(scrolled, rows("overview-zoom"), live, live)
        rule.runOnIdle { assertEquals(10, pane.scroll.firstVisibleItemIndex) }
    }
}
