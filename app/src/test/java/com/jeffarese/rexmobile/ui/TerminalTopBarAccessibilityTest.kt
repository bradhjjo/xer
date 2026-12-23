package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp-xxhdpi")
class TerminalTopBarAccessibilityTest {
    @get:Rule val rule = createComposeRule()

    @Test fun portraitAtLargeFontScaleKeepsBothLabelsAndAllActionsAvailable() = checkHeader(1.8f, chat = false)

    @Test
    @Config(sdk = [34], qualifiers = "w832dp-h384dp-land-xxhdpi")
    fun landscapeAtDoubleFontScaleKeepsBothLabelsAndChatBelowTheHeader() = checkHeader(2f, chat = true)

    private fun checkHeader(fontScale: Float, chat: Boolean) {
        val density = Density(rule.density.density, fontScale)
        val title = "A long terminal title"
        val session = "Product"
        val toggle = if (chat) "Show terminal" else "Show chat"
        val bounds = ChatModeBounds()
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides density) {
                RexTheme {
                    ChatCurtainLayout(
                        chatShown = chat,
                        terminal = { Box(Modifier.fillMaxSize()) },
                        input = {},
                        curtain = {
                            ChatModeLayer(chat, bounds, fromOverview = true) {
                                Box(Modifier.size(1.dp).testTag("transcript-start"))
                            }
                        },
                        topBar = {
                            TerminalTopBar(
                                title, session, "claude", {}, {}, null, {},
                                chat = chat,
                                gauge = AgentGauge(60, 30, "30", false, false, "Claude usage"),
                                chatToggle = PaletteCommand("mode", toggle, run = {}),
                            )
                        },
                    )
                }
            }
        }

        val bar = rule.onNodeWithTag("terminal-top-bar").getUnclippedBoundsInRoot()
        for (label in listOf(title, session)) {
            val text = rule.onNodeWithText(label, useUnmergedTree = true)
            val layouts = mutableListOf<TextLayoutResult>()
            text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            val labelBounds = text.getUnclippedBoundsInRoot()
            assertFalse("$label is clipped vertically: $labelBounds", layout.didOverflowHeight)
            assertTrue("$label has no visible text: $labelBounds", layout.getLineEnd(0, visibleEnd = true) > 0)
            assertTrue("$label extends outside the bar: $labelBounds", labelBounds.top >= bar.top && labelBounds.bottom <= bar.bottom)
        }
        val overview = rule.onNodeWithText(title).assertHasClickAction()
        rule.onNodeWithText(session).assertHasClickAction()
        val actions = listOf(rule.onNodeWithContentDescription("Back"), overview,
            rule.onNodeWithContentDescription("Claude usage"), rule.onNodeWithContentDescription(toggle),
            rule.onNodeWithContentDescription("More"))
        var edge = bar.left + 8.dp
        for (action in actions) {
            val target = action.assertHasClickAction().getUnclippedBoundsInRoot()
            assertTrue("Target overlaps or loses side padding: $target", target.left >= edge)
            with(density) {
                val minimum = 48.dp.roundToPx()
                assertTrue("Target is too small: $target",
                    (target.right - target.left).roundToPx() >= minimum &&
                        (target.bottom - target.top).roundToPx() >= minimum)
            }
            edge = target.right
        }
        assertTrue("Trailing side padding is missing", edge <= bar.right - 8.dp)
        if (chat) {
            val transcript = rule.onNodeWithTag("transcript-start").getUnclippedBoundsInRoot()
            assertEquals(bar.bottom, transcript.top)
        }
    }
}
