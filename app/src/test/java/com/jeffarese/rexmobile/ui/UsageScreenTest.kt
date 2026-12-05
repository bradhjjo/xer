package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.chat.HostUsageAgent
import com.jeffarese.rexmobile.chat.MergedUsage
import com.jeffarese.rexmobile.chat.UsageAccount
import com.jeffarese.rexmobile.chat.UsageAgent
import com.jeffarese.rexmobile.chat.UsageProvider
import com.jeffarese.rexmobile.chat.UsageWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class UsageScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun showUsage(vararg claudeAccountAgents: String) {
        val usage = MergedUsage(
            providers = listOf(
                UsageProvider("claude", "Claude", accounts = listOf(
                    UsageAccount("work", "Work account", plan = "Enterprise", windows = listOf(UsageWindow("7d", 30))),
                )),
                UsageProvider("codex", "Codex", accounts = listOf(
                    UsageAccount("personal", "Personal account", plan = "Plus", active = true,
                        windows = listOf(UsageWindow("5h", 10), UsageWindow("7d", 25))),
                )),
                UsageProvider("antigravity", "Antigravity", accounts = listOf(
                    UsageAccount("agy-main", "Pool account", profile = "main", active = true),
                )),
            ),
            agents = listOf(
                HostUsageAgent("desk", "Desk", UsageAgent("pi", "Pi", "personal")),
                HostUsageAgent("laptop", "Laptop", UsageAgent("pi", "Pi", "personal")),
                HostUsageAgent("desk", "Desk", UsageAgent("omp", "Oh My Pi", "personal")),
            ) + claudeAccountAgents.map { program ->
                HostUsageAgent("desk", "Desk", UsageAgent(program, program, "work"))
            },
            multiHost = true,
        )
        showUsage(usage)
    }

    private fun showUsage(usage: MergedUsage) {
        rule.setContent {
            RexTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) { HeadroomContent(usage, now = 0L) }
            }
        }
    }

    @Test fun tilesWithoutAgentsUseTheProviderIcon() {
        showUsage()
        assertHeaderIcon("Enterprise", "7d 30%", "claude")
        assertHeaderIcon("main", "Signed in now", "antigravity")
        assertEndsAtSummary("7d 30%")
        assertEndsAtSummary("Signed in now")
    }

    @Test fun claudeTileShowsOnlyTheClaudeIconEvenWithOtherAgents() {
        showUsage("pi", "claude-code")
        val summary = "7d 30%"
        assertHeaderIcon("Enterprise", summary, "claude")
        rule.onNode(iconInTile(summary, "pi"), useUnmergedTree = true).assertDoesNotExist()
        rule.onNode(iconInTile(summary, "claude-code"), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun codexTileWithAgentsUsesOneIconPerProgramAndNoProviderFallback() {
        showUsage()
        val summary = "5h 10% · 7d 25%"
        assertHeaderIcon("Plus", summary, "pi")
        assertHeaderIcon("Plus", summary, "omp")
        rule.onNode(iconInTile(summary, "codex"), useUnmergedTree = true).assertDoesNotExist()
        assertEndsAtSummary(summary)
    }

    @Test fun usageTileShowsTheFiveHourWindowPercentUsed() {
        showUsage()
        val inTile = hasAnyAncestor(tile("5h 10% · 7d 25%"))
        rule.onNode(hasText("10%") and inTile, useUnmergedTree = true).assertIsDisplayed()
        rule.onNode(hasText("used") and inTile, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun mostRoomShowsTheLeastUsedActiveAccountsBindingPercent() {
        showUsage(MergedUsage(
            providers = listOf(UsageProvider("claude", "Claude", accounts = listOf(
                UsageAccount("busy", "Busy", active = true,
                    windows = listOf(UsageWindow("5h", 10), UsageWindow("7d", 84))),
                UsageAccount("work", "Work", active = true,
                    windows = listOf(UsageWindow("5h", 44), UsageWindow("7d", 20))),
                UsageAccount("idle", "Idle", windows = listOf(UsageWindow("7d", 5))),
            ))),
            agents = emptyList(),
            multiHost = false,
        ))
        rule.onNodeWithText("Most room").assertIsDisplayed()
        rule.onNodeWithText("Work · 44% used").assertIsDisplayed()
    }

    // Identify the card by its summary, since plan and profile names also appear elsewhere.
    private fun tile(summary: String) = hasClickAction() and hasAnyDescendant(hasText(summary))

    private fun iconInTile(summary: String, program: String) =
        hasAnyAncestor(tile(summary)) and hasTestTag("usage-tile-icon:$program")

    private fun assertHeaderIcon(title: String, summary: String, program: String) {
        // A single-node assertion also rejects duplicate icons for the same program.
        val icon = rule.onNode(iconInTile(summary, program), useUnmergedTree = true)
            .assertIsDisplayed().getUnclippedBoundsInRoot()
        val text = rule.onNode(hasText(title) and hasAnyAncestor(tile(summary)), useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val card = rule.onNode(tile(summary), useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(icon.right < text.left)
        assertEquals((icon.top + icon.bottom).value / 2, (text.top + text.bottom).value / 2, 1f)
        assertEquals(14.dp, icon.top - card.top)
    }

    private fun assertEndsAtSummary(summary: String) {
        val card = rule.onNode(tile(summary), useUnmergedTree = true).getUnclippedBoundsInRoot()
        val line = rule.onNode(hasText(summary) and hasAnyAncestor(tile(summary)), useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertEquals(14.dp, card.bottom - line.bottom)
    }
}
