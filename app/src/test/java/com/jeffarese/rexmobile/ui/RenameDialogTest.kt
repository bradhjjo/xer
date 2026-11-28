package com.jeffarese.rexmobile.ui

import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class RenameDialogTest {
    @get:Rule val rule = createComposeRule()

    private fun show(initial: String, onRename: (String) -> Unit) {
        rule.setContent {
            RexTheme { RenameField(rememberRenameName(initial), onRename) }
        }
    }

    @Test
    fun typingReplacesThePrefilledName() {
        var saved: String? = null
        show("Build") { saved = it }
        val field = rule.onNode(hasSetTextAction())
        field.assertIsFocused().assertTextContains("Build")
        field.performTextInput("Deploy")
        field.performImeAction()
        rule.runOnIdle { assertEquals("Deploy", saved) }
    }

    @Test
    fun clearingTheNameSubmitsAnEmptyLabel() {
        var saved: String? = null
        show("Workspace") { saved = it }
        val field = rule.onNode(hasSetTextAction())
        field.performTextClearance()
        field.performImeAction()
        rule.runOnIdle { assertEquals("", saved) }
    }

    @Test
    fun aLongNameIsLimitedWithoutSplittingAnEmoji() {
        var saved: String? = null
        val expected = "x".repeat(127) + "🦖"
        show("Build") { saved = it }
        val field = rule.onNode(hasSetTextAction())
        field.performTextInput(expected + "y")
        field.performImeAction()
        rule.runOnIdle { assertEquals(expected, saved) }
    }
}
