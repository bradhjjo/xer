package com.jeffarese.rexmobile

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import kotlin.concurrent.thread
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Each test leaves a state write from another thread behind, and the one after it still has to run. */
@RunWith(RobolectricTestRunner::class)
class TestRexMobileAppTest {
    private val rule = createComposeRule()
    private val lateWrite = object : ExternalResource() {
        override fun after() = thread { leftover++ }.join()
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(lateWrite).around(rule)

    @Test fun first() = updates()
    @Test fun second() = updates()

    private fun updates() {
        var count by mutableStateOf(0)
        rule.setContent { Text("count $count") }
        rule.onNodeWithText("count 0").assertIsDisplayed()
        count = 1
        rule.onNodeWithText("count 1").assertIsDisplayed()
    }

    private companion object {
        var leftover by mutableStateOf(0)
    }
}
