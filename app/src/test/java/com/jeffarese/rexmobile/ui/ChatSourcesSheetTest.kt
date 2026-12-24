package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.jeffarese.rexmobile.chat.ChatFeedState
import com.jeffarese.rexmobile.chat.ChatFeedStatus
import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.chat.ChatSource
import com.jeffarese.rexmobile.chat.ChatTool
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w384dp-h832dp-495dpi")
class ChatSourcesSheetTest {
    @get:Rule val rule = createComposeRule()

    @Test fun opensFromAReadOnlyAnswerWithoutReadAloudAndOpensTheSelectedUrl() {
        val source = ChatSource("Search result", "https://preview.local/guide?q=example")
        val tool = ChatTool("WebSearch", status = "completed", sources = listOf(source))
        val feed = ChatFeedState(ChatFeedStatus.Live, items = listOf(
            ChatItem("prompt", role = "user", text = "Find a guide"),
            ChatItem("search", role = "tool", tool = tool),
            ChatItem("answer", role = "assistant", text = "Here's the guide."),
        ))
        val opened = mutableListOf<String>()
        val browser = object : UriHandler {
            override fun openUri(uri: String) { opened.add(uri) }
        }
        rule.setContent {
            RexTheme {
                CompositionLocalProvider(LocalUriHandler provides browser) {
                    ChatView(feed, rememberLazyListState(), false, {}, null, Modifier.fillMaxSize(), readOnly = true)
                }
            }
        }
        rule.onNodeWithContentDescription("Read aloud").assertDoesNotExist()
        rule.onNodeWithText("1 source").performClick()
        rule.onNodeWithText("Sources").assertIsDisplayed()
        rule.onNodeWithText("preview.local").assertIsDisplayed()
        rule.onNodeWithText("Search result").performSemanticsAction(SemanticsActions.OnClick)
        rule.runOnIdle { assertEquals(listOf(source.url), opened) }
        rule.onNodeWithContentDescription("Close sources").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Sources").assertDoesNotExist()
    }
}
