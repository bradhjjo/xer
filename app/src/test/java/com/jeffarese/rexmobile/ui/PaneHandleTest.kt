package com.jeffarese.rexmobile.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.jeffarese.rexmobile.model.BlockMeta
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class PaneHandleTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun aSinglePaneStillHasItsIconAndASplitButton() {
        val actions = mutableListOf<String>()
        rule.setContent {
            RexTheme {
                PaneHandle(
                    panes = listOf("shell"), selected = "shell",
                    metas = mapOf("shell" to BlockMeta("session", process = "bash")),
                    onSelect = { actions += it }, onSplit = { actions += "split" }, canSplit = true,
                )
            }
        }
        rule.onNodeWithContentDescription("Pane 1, bash").assertIsDisplayed().assertIsSelected().performClick()
        rule.onNodeWithContentDescription("Split pane").assertIsDisplayed().performClick()
        assertEquals(listOf("shell", "split"), actions)
    }
}
