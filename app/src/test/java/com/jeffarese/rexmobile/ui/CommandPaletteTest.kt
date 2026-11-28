package com.jeffarese.rexmobile.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CommandPaletteTest {
    @Test
    fun blankSearchPreservesTheDefaultOrder() {
        val commands = listOf(command("Settings"), command("Copy screen"), command("New session"))

        assertEquals(commands, rankPaletteCommands(commands, " \t "))
    }

    @Test
    fun exactTitlesAndPrefixesRankBeforeWordsAndSubstrings() {
        val commands = listOf(
            command("Ecology"),
            command("All connections"),
            command("Connections"),
            command("Co"),
            command("Copy screen"),
        )

        assertEquals(
            listOf("Co", "Connections", "Copy screen", "All connections", "Ecology"),
            rankPaletteCommands(commands, " cO ").map { it.title },
        )
    }

    @Test
    fun eachTermCanMatchASeparateField() {
        val tab = command("Billing logs", "Payments · Studio", "archive")
        val otherTab = command("Billing logs", "Payments · Laptop", "archive")

        assertEquals(listOf(tab), rankPaletteCommands(listOf(otherTab, tab), "STU  bill arch pay"))
        assertEquals(emptyList<PaletteCommand>(), rankPaletteCommands(listOf(tab, otherTab), "bill missing"))
    }

    private fun command(title: String, subtitle: String? = null, vararg keywords: String) =
        PaletteCommand(title, title, subtitle, keywords.toList()) {}
}
