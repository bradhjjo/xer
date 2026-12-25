package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.jeffarese.rexmobile.chat.HostUsageAgent
import com.jeffarese.rexmobile.chat.MergedUsage
import com.jeffarese.rexmobile.chat.UsageAccount
import com.jeffarese.rexmobile.chat.UsageAgent
import com.jeffarese.rexmobile.chat.UsageProvider
import com.jeffarese.rexmobile.chat.UsageSpend
import com.jeffarese.rexmobile.chat.UsageWindow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w384dp-h832dp-xxhdpi")
class UsageScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun showUsage(usage: MergedUsage) {
        rule.setContent {
            RexTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Column(Modifier.padding(horizontal = 16.dp).testTag("usage")) { HeadroomContent(usage, now = 0L) }
                }
            }
        }
    }

    private fun windows(five: Int, week: Int) =
        listOf(UsageWindow("5h", five, 205 * MINUTE), UsageWindow("7d", week, 141 * HOUR))

    private fun usage(vararg providers: UsageProvider, agents: List<Pair<String, String>> = emptyList()) = MergedUsage(
        providers.toList(), agents.map { (program, key) -> HostUsageAgent("desk", "Desk", UsageAgent(program, program, key)) }, multiHost = false)

    private fun agyWindows(gemini: Int, claude: Int) = listOf(
        UsageWindow("5h", 0, 205 * MINUTE, "Gemini"), UsageWindow("7d", gemini, 94 * HOUR, "Gemini"),
        UsageWindow("5h", 0, group = "Claude and GPT"), UsageWindow("7d", claude, 141 * HOUR, "Claude and GPT"))

    /** Nine accounts over three providers, two of them with an error. */
    private val full = usage(
        UsageProvider("claude", "Claude Code", updatedAt = 0L, accounts = listOf(
            UsageAccount("c1", "first@example.com", plan = "Pro", active = true, windows = windows(14, 19)),
            UsageAccount("c2", "second@example.edu", plan = "Enterprise", status = "error", error = "Sign-in expired. Open Claude Code."))),
        UsageProvider("codex", "Codex", updatedAt = 0L, accounts = listOf(
            UsageAccount("x0", "System default", active = true, status = "error", error = "Sign-in expired. Open Codex."),
            UsageAccount("x1", "third@example.com", plan = "Plus", active = true, windows = windows(16, 38)),
            UsageAccount("x2", "fourth@example.com", plan = "Plus", active = true, windows = windows(28, 72)))),
        UsageProvider("antigravity", "Antigravity (agy)", updatedAt = -HOUR, accounts = listOf(
            UsageAccount("a0", "third@example.com", profile = "main", active = true, outUntil = 3 * HOUR),
            UsageAccount("a1", "first@example.com", profile = "sub1"),
            UsageAccount("a2", "fourth@example.com", profile = "sub2"),
            UsageAccount("a3", "fifth@example.com", profile = "sub3"))),
        agents = listOf("claude" to "c1", "codex" to "x0", "pi" to "x1", "omp" to "x2", "antigravity" to "a0"),
    )

    @Test fun everyAccountFitsOnePage() {
        showUsage(full)
        // What an 832dp phone leaves under the status bar and the title and over the navigation bar.
        val height = rule.onNodeWithTag("usage").getUnclippedBoundsInRoot().height
        assertTrue("$height", height <= 684.dp)
    }

    private val live = full.copy(providers = full.providers.map { provider ->
        if (provider.id != "antigravity") provider
        else provider.copy(accounts = provider.accounts.mapIndexed { i, it -> it.copy(outUntil = null, windows = agyWindows(i * 5 + 95, 100 - i)) })
    })

    @Test fun everyAccountFitsOnePageWithAgyLimits() {
        showUsage(live)
        val height = rule.onNodeWithTag("usage").getUnclippedBoundsInRoot().height
        assertTrue("$height", height <= 684.dp)
    }

    @Test fun agyShowsTheLimitsOfEachModelGroup() {
        showUsage(usage(UsageProvider("antigravity", "Antigravity (agy)", accounts = listOf(
            UsageAccount("a0", "third@example.com", profile = "main", windows = agyWindows(100, 100)),
            UsageAccount("a1", "first@example.com", profile = "sub1", windows = agyWindows(100, 2)),
            UsageAccount("a2", "fourth@example.com", profile = "sub2", windows = agyWindows(5, 7))))))
        // Out until the first group is back; one group left keeps a profile in use.
        inRow("main", hasText("Out · 3d 22h")).assertIsDisplayed()
        inRow("sub1", hasText("Next")).assertIsDisplayed()
        for (text in listOf("Gemini", "5%", "resets 3d 22h", "Claude", "7%", "resets 5d 21h")) inRow("sub2", hasText(text)).assertIsDisplayed()
        rule.onAllNodesWithText("OK").assertCountEquals(0)
        rule.onNodeWithText("sub2").performClick()
        rule.onNodeWithText("Claude and GPT").assertIsDisplayed()
        rule.onNodeWithText("Has quota (agy shows no percentage)").assertDoesNotExist()
    }

    @Test fun aRowShowsBothLimitsAndTheirResets() {
        showUsage(full)
        for (text in listOf("14%", "19%", "resets 3h 25m", "resets 5d 21h", "Pro")) inRow("14%", hasText(text)).assertIsDisplayed()
        inRow("Sign-in expired. Open Claude Code.", hasText("Enterprise")).assertIsDisplayed()
        rule.onAllNodesWithText("Most room").assertCountEquals(0)
    }

    @Test fun aPassedResetShowsAnEmptyWindow() {
        showUsage(usage(UsageProvider("claude", "Claude", accounts = listOf(
            UsageAccount("a", "Work", windows = listOf(UsageWindow("5h", 90, resetsAt = -1L), UsageWindow("7d", 41)))))))
        inRow("41%", hasText("0%")).assertIsDisplayed()
        rule.onAllNodesWithText("resets", substring = true).assertCountEquals(0)
    }

    @Test fun codexRowsShowTheAgentsThatUseThem() {
        showUsage(usage(
            UsageProvider("claude", "Claude", accounts = listOf(UsageAccount("c", "Work", windows = windows(1, 2)))),
            UsageProvider("codex", "Codex", accounts = listOf(UsageAccount("x", "Personal", windows = windows(3, 4)))),
            agents = listOf("pi" to "x", "pi" to "x", "omp" to "x", "claude" to "c"),
        ))
        // A single-node assertion also rejects duplicate icons for the same program.
        inRow("3%", hasTestTag("usage-agent:pi")).assertIsDisplayed()
        inRow("3%", hasTestTag("usage-agent:omp")).assertIsDisplayed()
        rule.onNodeWithTag("usage-agent:claude", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun theActiveDotShowsOnlyWhereAccountsDiffer() {
        showUsage(full)
        inRow("14%", hasContentDescription("Active")).assertIsDisplayed()
        inRow("16%", hasContentDescription("Active")).assertDoesNotExist()
    }

    @Test fun thePoolShowsWhichProfileIsNextAndWhenOneIsBack() {
        showUsage(full)
        inRow("main", hasText("Out · 3h")).assertIsDisplayed()
        inRow("sub1", hasText("Next")).assertIsDisplayed()
        inRow("sub2", hasText("OK")).assertIsDisplayed()
        rule.onAllNodesWithText("Next").assertCountEquals(1)
    }

    @Test fun onlyOldFiguresShowTheirAge() {
        showUsage(full)
        rule.onNodeWithText("Updated 1h ago").assertIsDisplayed()
        rule.onAllNodesWithText("Updated", substring = true).assertCountEquals(1)
    }

    @Test fun anAccountWithOnlyCreditsShowsThem() {
        showUsage(usage(UsageProvider("claude", "Claude", accounts = listOf(
            UsageAccount("a", "Seat", plan = "Enterprise", spend = UsageSpend(4.0, 16.0, percent = 25))))))
        inRow("25%", hasText("4 of 16 credits spent")).assertIsDisplayed()
    }

    @Test fun anUnusualWindowStillShows() {
        showUsage(usage(UsageProvider("codex", "Codex", accounts = listOf(
            UsageAccount("a", "Free", windows = listOf(UsageWindow("30d", 64, 2 * HOUR)))))))
        inRow("30d", hasText("64%")).assertIsDisplayed()
        inRow("30d", hasText("resets 2h")).assertIsDisplayed()
    }

    @Test fun anAgentWithoutAKnownAccountIsStillListed() {
        showUsage(usage(
            UsageProvider("codex", "Codex", accounts = listOf(UsageAccount("x", "Personal", windows = windows(3, 4)))),
            agents = listOf("pi" to "x", "omp" to "gone")))
        rule.onNodeWithText("No account known: omp").assertIsDisplayed()
    }

    @Test fun tappingARowOpensItsDetails() {
        showUsage(full)
        rule.onNodeWithText("sub1").performClick()
        rule.onNodeWithText("Has quota (agy shows no percentage)").assertIsDisplayed()
    }

    private fun row(text: String) = hasClickAction() and hasAnyDescendant(hasText(text))
    private fun inRow(text: String, matcher: androidx.compose.ui.test.SemanticsMatcher) =
        rule.onNode(matcher and hasAnyAncestor(row(text)), useUnmergedTree = true)
}
