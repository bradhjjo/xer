package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import com.jeffarese.rexmobile.chat.HostUsageAgent
import com.jeffarese.rexmobile.chat.MergedUsage
import com.jeffarese.rexmobile.chat.UsageAccount
import com.jeffarese.rexmobile.chat.UsageAgent
import com.jeffarese.rexmobile.chat.UsageProvider
import com.jeffarese.rexmobile.chat.UsageWindow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class UsageGaugeTest {
    @get:Rule val rule = createComposeRule()

    private val now = 1_000_000_000L
    private val hour = 3_600_000L
    private val usage = MergedUsage(
        providers = listOf(
            UsageProvider("claude", accounts = listOf(
                UsageAccount("c-work", "work", active = true, status = "ok",
                    windows = listOf(UsageWindow("5h", 62, now + hour), UsageWindow("7d", 30, now + 48 * hour))),
                UsageAccount("c-home", "home", status = "ok",
                    windows = listOf(UsageWindow("5h", 95, now - 1), UsageWindow("7d", 40, now + hour))),
            )),
            UsageProvider("codex", accounts = listOf(
                UsageAccount("x-1", "codex acct", active = true, status = "ok",
                    windows = listOf(UsageWindow("5h", 100, now + 2 * hour), UsageWindow("7d", 80, now + 72 * hour))),
            )),
            UsageProvider("antigravity", accounts = listOf(
                UsageAccount("a-main", "a", profile = "main", status = "ok", outUntil = now + 3 * hour),
                UsageAccount("a-sub1", "b", profile = "sub1", active = true, status = "ok"),
            )),
        ),
        agents = listOf(
            HostUsageAgent("desk", "Desk", UsageAgent("claude", "Claude Code", "c-home")),
            HostUsageAgent("desk", "Desk", UsageAgent("pi", "Pi", "x-1")),
            HostUsageAgent("desk", "Desk", UsageAgent("antigravity", "agy", "a-main")),
        ),
        multiHost = false,
    )

    @Test fun eachAgentShowsTheAccountItsHostBindsAndWhatIsUsed() {
        // Bound to "home": its 5h window already reset, so the week is what binds.
        val claude = agentGauge(usage, "desk", "claude", now)!!
        assertEquals(AgentGauge(40, 0, "40", out = false, pool = false, claude.description), claude)
        // Another host has no binding: the provider's active account.
        assertEquals("62", agentGauge(usage, "laptop", "claude-code", now)!!.center)
        val pi = agentGauge(usage, "desk", "pi", now)!!
        assertEquals("100", pi.center)
        assertTrue(pi.out)
        val agy = agentGauge(usage, "desk", "agy", now)!!
        assertEquals(AgentGauge(100, null, "M", out = true, pool = true, agy.description), agy)
        assertTrue(agy.description, agy.description.contains("out of quota for 3h"))
        assertEquals("1", agentGauge(usage, "laptop", "antigravity", now)!!.center)
    }

    @Test fun agyShowsTheLimitsOfTheModelInUse() {
        val live = usage.copy(providers = usage.providers.map { provider ->
            provider.copy(accounts = provider.accounts.map { if (it.key != "a-main") it else it.copy(outUntil = null, windows = listOf(
                UsageWindow("5h", 3, now + hour, "Gemini"), UsageWindow("7d", 5, now + 72 * hour, "Gemini"),
                UsageWindow("7d", 100, now + 72 * hour, "Claude and GPT"))) })
        })
        val gemini = agentGauge(live, "desk", "agy", now)!!
        assertEquals(AgentGauge(5, 3, "5", out = false, pool = false, "Usage: 5% used on a for Gemini. 5 hours 3% used, 7 days 5% used"), gemini)
        assertEquals(gemini, agentGauge(live, "desk", "agy", now, "Gemini Carbon"))
        val claude = agentGauge(live, "desk", "agy", now, "Claude Opus 5.5")!!
        assertEquals("100", claude.center)
        assertTrue(claude.out)
    }

    @Test fun shellsUnknownProgramsAndErrorsShowNoGauge() {
        assertNull(agentGauge(usage, "desk", "zsh", now))
        assertNull(agentGauge(null, "desk", "claude", now))
        val broken = usage.copy(agents = emptyList(), providers = listOf(UsageProvider("claude",
            accounts = listOf(UsageAccount("c", active = true, status = "error")))))
        assertNull(agentGauge(broken, "desk", "claude", now))
        assertEquals("omp", usageAgentId("oh-my-pi"))
    }

    @Test fun theGaugeButtonOpensUsage() {
        var opened = 0
        val gauge = agentGauge(usage, "laptop", "claude", now)!!
        rule.setContent { RexTheme {
            TerminalTopBar("Build", "main", "claude", onBack = {}, onOverview = {}, onPalette = null, onMore = {},
                gauge = gauge, onUsage = { opened++ })
        } }
        rule.onNodeWithText("62", useUnmergedTree = true).assertExists()
        rule.onNodeWithContentDescription(gauge.description).performClick()
        assertEquals(1, opened)
        rule.onAllNodesWithContentDescription("More").assertCountEquals(1)
    }

    @Test fun theGaugeDisplaysUsedPercentAndDescribesItsWindows() {
        val gauge = agentGauge(usage, "desk", "claude", now)!!
        rule.setContent { RexTheme { UsageGaugeButton(gauge, onClick = {}) } }
        rule.onNodeWithText("40", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithContentDescription("Usage: 40% used on home. 5 hours 0% used, 7 days 40% used")
            .assertIsDisplayed()
    }

    @Test fun gaugeColorsChangeAtTheWarningAndErrorBoundaries() {
        assertEquals(Rex.done, gaugeColor(0))
        assertEquals(Rex.done, gaugeColor(49))
        assertEquals(Rex.usageWarn, gaugeColor(50))
        assertEquals(Rex.usageWarn, gaugeColor(79))
        assertEquals(Rex.error, gaugeColor(80))
        assertEquals(Rex.error, gaugeColor(100))
    }

    @Test fun theCenterTurnsRedAt80WithoutChangingPoolLabels() {
        val at79 = AgentGauge(79, 60, "79", out = false, pool = false, "79% used")
        val at80 = AgentGauge(60, 80, "80", out = false, pool = false, "80% used")
        val poolWithQuota = AgentGauge(0, null, "81", out = false, pool = true, "has quota")
        val poolWithoutQuota = agentGauge(usage, "desk", "agy", now)!!
        rule.setContent { RexTheme {
            Row {
                listOf(at79, at80, poolWithQuota, poolWithoutQuota).forEach { UsageGaugeButton(it, onClick = {}) }
            }
        } }

        fun centerColor(label: String) = mutableListOf<TextLayoutResult>().apply {
            rule.onNodeWithText(label, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(this) }
        }.single().layoutInput.style.color

        assertEquals(Rex.text, centerColor("79"))
        assertEquals(Rex.error, centerColor("80"))
        assertEquals(Rex.text, centerColor("81"))
        assertEquals(Rex.error, centerColor("M"))
    }

    @Test fun theChatHeaderShowsTheGaugeToo() {
        var opened = 0
        val gauge = agentGauge(usage, "desk", "agy", now)!!
        rule.setContent { RexTheme {
            TerminalTopBar("Build", "main", "agy", onBack = {}, onOverview = {}, onPalette = null, onMore = {},
                chat = true, gauge = gauge, onUsage = { opened++ })
        } }
        rule.onNodeWithContentDescription(gauge.description).performClick()
        assertEquals(1, opened)
    }
}
