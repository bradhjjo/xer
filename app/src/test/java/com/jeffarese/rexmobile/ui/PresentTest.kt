package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.rex.ProgramStatus
import com.jeffarese.rexmobile.rex.WindowView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PresentTest {
    @Test
    fun aNamedTabShowsItsLabelInsteadOfTheProgramTitle() {
        val meta = BlockMeta(sessionId = "s", title = "Running tests", process = "zsh")
        val window = WindowView(windowId = "w", label = "Build")
        assertEquals("Build", windowTitle(window, meta))
        assertEquals("Running tests", windowTitle(window.copy(label = "Window abcdef12"), meta))
    }

    @Test
    fun piSpinnerFramesProduceTheSameTitleAsIdle() {
        val idle = "π - a - b"
        val window = WindowView("w")
        for (frame in "⠋⠙⠹⠸⠼⠴⠦⠧⠇⠏") {
            assertEquals(idle, windowTitle(window, BlockMeta("s", title = "$frame $idle")))
        }
        assertEquals(idle, windowTitle(window, BlockMeta("s", title = idle)))
    }

    @Test
    fun codexSpinnerIsRemovedFromStartupAndPromptTitles() {
        for (idle in listOf("codex-empty", "Reply with OK. Do not use tools. | codex-empty")) {
            assertEquals(idle, blockTitle(BlockMeta("s", title = "⠹ $idle", process = "codex")))
        }
    }

    @Test
    fun opencodeTitlesWithoutSpinnersStayUnchanged() {
        for (title in listOf("OpenCode", "OC | Simple OK reply")) {
            assertEquals(title, blockTitle(BlockMeta("s", title = title)))
        }
    }

    @Test
    fun onlyTheInitialSeparatedBrailleRunIsRemovedAndTabNamesAreKept() {
        val window = WindowView("w", label = "⠋ My tab ⠙")
        assertEquals("⠋ My tab ⠙", windowTitle(window, BlockMeta("s", title = "⠹ Other")))
        assertEquals("⠿ work ⠇", blockTitle(BlockMeta("s", title = "\u2800\u28ff\t\u2003⠿ work ⠇")))
        assertEquals("⠋name ⠙", blockTitle(BlockMeta("s", title = "⠋name ⠙")))
    }

    @Test
    fun spinnerOnlyTitlesUseTheUsualFallbacks() {
        fun status(title: String) = ProgramStatus(state = "working", title = title)
        val meta = BlockMeta("s", title = "⠸ Terminal job", statuses = listOf(status("⠦ \t")))
        assertEquals("Terminal job", blockTitle(meta))
        assertEquals("Agent job", blockTitle(meta.copy(statuses = meta.statuses + status("⠧ Agent job"))))
        assertEquals("Codex", blockTitle(meta.copy(title = "⠙⠹", process = "codex")))
        assertEquals("Terminal", blockTitle(meta.copy(title = "⠙⠹ \t")))
    }

    @Test
    fun fileUrlsBecomeHomeRelativePaths() {
        assertEquals("~/src/app", prettyPath("file://studio/Users/alex/src/app"))
        assertEquals("~/My Project", prettyPath("file://studio/Users/alex/My%20Project"))
        assertEquals("~/café", prettyPath("file://studio/home/alex/caf%C3%A9"))
        assertEquals("~/x", prettyPath("file://box/root/x"))
        assertNull(prettyPath(""))
    }

    @Test
    fun plusAndStrayPercentSurvive() {
        // URLDecoder turned "c++" into "c  " and threw on a stray '%', while Home was drawing.
        assertEquals("~/src/c++", prettyPath("file://studio/Users/alex/src/c++"))
        assertEquals("~/100%", prettyPath("file://studio/Users/alex/100%"))
        assertEquals("~/50%off", prettyPath("file://studio/Users/alex/50%off"))
        assertEquals("~/a%2", prettyPath("file://studio/Users/alex/a%2"))
    }

    @Test
    fun plainPathsAreNotDecoded() {
        assertEquals("~/100%20done", prettyPath("/Users/alex/100%20done"))
        assertEquals("~/c++", prettyPath("/home/alex/c++"))
    }

    @Test
    fun percentDecodeKeepsWhatIsNotAnEscape() {
        assertEquals("a b", percentDecode("a%20b"))
        assertEquals("%zz", percentDecode("%zz"))
        assertEquals("%", percentDecode("%"))
        assertEquals("emoji 🦖", percentDecode("emoji%20🦖"))
        // Bytes that aren't UTF-8 don't throw.
        assertEquals("�", percentDecode("%FF"))
    }
}
