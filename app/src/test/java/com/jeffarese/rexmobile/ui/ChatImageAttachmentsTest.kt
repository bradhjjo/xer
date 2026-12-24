package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.jeffarese.rexmobile.chat.ChatFeedState
import com.jeffarese.rexmobile.chat.ChatFeedStatus
import com.jeffarese.rexmobile.chat.ChatImage
import com.jeffarese.rexmobile.chat.ChatItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w384dp-h832dp-495dpi")
class ChatImageAttachmentsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun fourImagesFitInTwoRowsAboveTheTextOnANarrowTranscript() {
        val images = (1..4).map { ChatImage(it.toString().repeat(32), "image/png") }
        val state = ChatFeedState(ChatFeedStatus.Live, items = listOf(
            ChatItem("prompt", role = "user", text = "Compare these", images = images),
        ))
        rule.setContent {
            RexTheme {
                ChatView(state, rememberLazyListState(), false, {}, null, Modifier.width(280.dp).height(560.dp))
            }
        }
        val (first, second, third, fourth) = (1..4).map {
            rule.onNodeWithContentDescription("Image attachment $it").getUnclippedBoundsInRoot()
        }
        assertTrue(first.width in 115.dp..117.dp)
        assertEquals(first.width.value, first.height.value, 0.5f)
        assertEquals(first.top, second.top)
        assertEquals(third.top, fourth.top)
        assertEquals(second.right, fourth.right)
        assertTrue(second.left - first.right in 7.dp..9.dp)
        assertTrue(third.top - first.bottom in 7.dp..9.dp)
        val text = rule.onNodeWithTag("chat-user-bubble").getUnclippedBoundsInRoot()
        assertTrue(text.top - fourth.bottom in 7.dp..9.dp)
        assertEquals(fourth.right, text.right)
    }
}
