package com.jeffarese.rexmobile.ui.onboarding

import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.RexMobileApp
import com.jeffarese.rexmobile.ui.RexTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w640dp-h300dp-land")
class OnboardingShortcutsTest {
    @get:Rule val rule = createComposeRule()
    private val model = ApplicationProvider.getApplicationContext<RexMobileApp>().model

    @Test fun scanStartsOnFirstTapAndCancelFailureAndBackDoNotRestartIt() {
        var attempts = 0
        rule.setContent {
            RexTheme {
                OnboardingFlow(model, onDone = {}, scanner = { _, _, result, problem ->
                    when (++attempts) {
                        1 -> Unit // Play services cancelled without callbacks.
                        2 -> problem("Scanner unavailable")
                        3 -> result("http://127.0.0.1:7297")
                    }
                })
            }
        }
        rule.onNodeWithText("Scan pairing code").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(1, attempts) }
        rule.onNodeWithText("Enter address").assertExists()
        rule.onNodeWithText("Scan pairing code").performScrollTo().performClick()
        rule.onNodeWithText("Scanner unavailable").assertExists()
        rule.runOnIdle { assertEquals(2, attempts) }
        rule.onNodeWithText("Scan pairing code").performScrollTo().performClick()
        rule.onNodeWithText("http://127.0.0.1:7297").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Enter address").assertExists()
        rule.runOnIdle { assertEquals(3, attempts) }
    }

    @Test fun guidedBackReturnsToGuideAndManualBackReturnsToWelcomeAtLargeFont() {
        rule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 1.8f)) {
                RexTheme { OnboardingFlow(model, onDone = {}) }
            }
        }
        rule.onNodeWithText("Enter address").performScrollTo().performClick()
        rule.onNode(hasSetTextAction() and hasText("Address")).performScrollTo().performTextReplacement("http://127.0.0.1:7297")
        shadowOf(Looper.getMainLooper()).idle()
        rule.onNodeWithText("http://127.0.0.1:7297").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Set up Rex on your computer").performScrollTo().performClick()
        rule.onNodeWithText("I've done this").performScrollTo().performClick()
        rule.onNodeWithText("Add a host").assertExists()
        rule.onNode(hasSetTextAction() and hasText("http://127.0.0.1:7297")).assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("I've done this").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Enter address").assertExists()
    }
}
