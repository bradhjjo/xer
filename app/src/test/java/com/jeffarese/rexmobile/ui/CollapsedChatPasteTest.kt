package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.rex.UploadedChatFile
import com.jeffarese.rexmobile.terminal.ScreenReader
import com.jeffarese.rexmobile.terminal.sendChatSequence
import com.jeffarese.rexmobile.terminal.view.TestSession
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class CollapsedChatPasteTest {
    private val long = List(40) { "x".repeat(if (it == 0) 75 else 74) }.joinToString("\n").also {
        assertEquals(3000, it.length)
    }

    // Visible composer rows captured on the demo Rex server via bracketed paste, without Enter.
    @Test fun claudeCapturedLineCountMarker() {
        val rule = "─".repeat(58)
        val lines = listOf(rule, "❯\u00a0[Pasted text #14 +39 lines]", rule,
            "  master · ctx 120.0k/1M (12%) · 5h 24% (3m) · Sonnet 5…",
            "  paste again to expand", "              Update available · run mise upgrade claude")
        val echo = ScreenReader.read(lines, cursorRow = 1).claudeInput
        val step = chatPasteSteps(emptyList(), long, "claude").single()
        assertTrue(step.visibleIn(echo, ""))
        assertTrue(step.visibleIn("[Pasted text #14 +39\n  lines]", ""))
        assertFalse(step.visibleIn(echo, echo))
        assertFalse(step.visibleIn("[Pasted text #14 +40 lines]", ""))
        assertFalse(step.visibleIn("[Pasted text #14]", ""))
        assertFalse(step.visibleIn("$echo and a desktop draft", ""))
        assertFalse(step.visibleIn("desktop draft $echo", ""))
        assertFalse(step.visibleIn("$echo$echo", ""))
    }

    @Test fun codexCapturedCharacterCountMarkerAndWholeEditor() {
        val row = "› [Pasted Content 3000 chars]"
        val footer = "  Context 0% used · 5h 100% left · GPT-6.2-Sol low"
        val session = TestSession(80, 8)
        session.print("$row\r\n\r\n$footer\u001b[1;${row.length + 1}H")
        val echo = ScreenReader.codexChatInput(session.emulator, allowMultiline = true)
        val step = chatPasteSteps(emptyList(), long, "codex").single()
        assertTrue(step.visibleIn(echo, ""))
        assertFalse(step.visibleIn(echo, echo))
        assertFalse(step.visibleIn("$echo #2", ""))
        assertFalse(step.visibleIn("[Pasted Content 2961 chars]", ""))
        session.print("\u001b[2;1H  desktop draft\r\n\r\n$footer\u001b[1;3H")
        assertNull(ScreenReader.codexChatInput(session.emulator, allowMultiline = true))
    }

    @Test fun piCapturedLineAndCharacterCountMarkers() {
        val rule = "─".repeat(80)
        val lines = listOf(rule, "❯ [paste #1 +40 lines]", rule,
            "hero · ctx 0/500k (0%) · 5h 15% (4h19m) · gpt-6.2-sol medium", "⏵⏵ thinking (shift+tab to cycle)")
        val step = chatPasteSteps(emptyList(), long, "pi").single()
        val echo = piEditorInput(lines, 80) { it == 1 }
        assertTrue(step.visibleIn(echo, ""))
        assertFalse(step.visibleIn(echo, echo))
        assertFalse(step.visibleIn("[paste #1 3000 chars]", ""))
        assertNull(piEditorInput(lines, 80) { it == 3 })
        assertEquals("", piEditorInput(lines.toMutableList().apply { this[1] = "❯" }, 80) { it == 1 })
        val chars = chatPasteSteps(emptyList(), "x".repeat(3000), "pi").single()
        assertTrue(chars.visibleIn("[paste #1 3000 chars]", ""))
        assertFalse(chars.visibleIn("[paste #1 3000 chars] extra", ""))
    }

    @Test fun realThresholdsAndUnicodeCounting() {
        fun accepts(agent: String, paste: String, marker: String) =
            chatPasteSteps(emptyList(), paste, agent).single().visibleIn(marker, "")
        assertFalse(accepts("claude", "a\nb\nc", "[Pasted text #18 +2 lines]"))
        assertTrue(accepts("claude", "a\n\n\nb", "[Pasted text #38 +3 lines]"))
        assertFalse(accepts("claude", "x".repeat(798) + "\nx", "[Pasted text #36 +1 lines]"))
        assertTrue(accepts("claude", "x".repeat(799) + "\nx", "[Pasted text #36 +1 lines]"))
        assertFalse(accepts("claude", "x".repeat(3000), "[Pasted text #15]"))
        assertFalse(accepts("codex", "🦊".repeat(1000), "[Pasted Content 1000 chars]"))
        assertTrue(accepts("codex", "🦊".repeat(1001), "[Pasted Content 1001 chars]"))
        assertFalse(accepts("pi", "🦊".repeat(500), "[paste #1 1000 chars]"))
        assertTrue(accepts("pi", "🦊".repeat(501), "[paste #1 1002 chars]"))
        assertTrue(accepts("pi", "x".repeat(1001) + "\tx\r\nx", "[paste #1 1008 chars]"))
        assertFalse(accepts("pi", "a\n".repeat(9) + "b", "[paste #1 +10 lines]"))
        assertTrue(accepts("pi", "a\n".repeat(10) + "b", "[paste #1 +11 lines]"))
        assertFalse(accepts("unknown", long, "[Pasted text #14 +39 lines]"))
    }

    @Test fun pathsAndImagesMustRemainInFrontOfTheMarker() {
        val path = "/tmp/file.txt"
        val files = listOf(UploadedChatFile("/tmp/photo.png", true), UploadedChatFile(path, false))
        val steps = chatPasteSteps(files, long, "claude")
        val image = "[Image #13]"
        val before = "$image $path"
        val marker = "[Pasted text #14 +39 lines]"
        assertEquals(listOf("/tmp/photo.png", " $path", " $long"), steps.map { it.text })
        assertTrue(steps[1].visibleIn(before, image))
        assertTrue(steps[2].visibleIn(before + marker, before))
        assertFalse(steps[2].visibleIn(marker, before))
        assertFalse(steps[2].visibleIn(image + marker, before))
        assertFalse(steps[2].visibleIn(before + marker, before + marker))
        assertFalse(steps[2].visibleIn("[Image #2] $path$marker", before))
        assertFalse(steps[2].visibleIn("$image $marker$path", before))
        val codex = chatPasteSteps(listOf(files[1]), long, "codex").last()
        assertTrue(codex.visibleIn("$path[Pasted Content 3001 chars]", path))
        assertFalse(codex.visibleIn("$path[Pasted Content 3000 chars]", path))
    }

    @Test fun claudeUncountedMarkerIgnoresTranscriptAndFooterButRequiresLiveComposer() {
        val rule = "─".repeat(58)
        val before = listOf(
            "  [Pasted text #999999]", "  [Image #999998]",
            rule, "❯\u00a0", rule, "  [Image #999997]",
        )
        val after = before.toMutableList().apply {
            this[3] = "❯\u00a0[Pasted text #15]"
        }
        val floor = ScreenReader.claudeComposerMarkerFloor(before, cursorRow = 3)
        assertEquals(0.toBigInteger(), floor)
        assertNull(ScreenReader.claudeComposerMarkerFloor(before, cursorRow = 0))
        assertNull(ScreenReader.claudeComposerMarkerFloor(listOf("❯\u00a0"), cursorRow = 0))
        val empty = ScreenReader.read(before, cursorRow = 3).claudeInput
        val echo = ScreenReader.read(after, cursorRow = 3).claudeInput
        val step = chatPasteSteps(emptyList(), "x".repeat(3000), "claude").single()
        assertTrue(step.visibleIn(echo, empty, floor))
        assertFalse(step.visibleIn(echo, empty))
        assertFalse(step.visibleIn(echo, echo, floor))
        assertFalse(step.visibleIn(echo, "desktop draft", floor))
        val withImages = listOf(rule, "❯\u00a0[Image #14] [Pasted text #13 +39", "  lines]", rule)
        val imageFloor = ScreenReader.claudeComposerMarkerFloor(withImages, cursorRow = 2)
        assertEquals(14.toBigInteger(), imageFloor)
        assertFalse(step.visibleIn("[Pasted text #14]", empty, imageFloor))
        assertFalse(step.visibleIn("[Pasted text #9]", empty, imageFloor))
        assertFalse(step.visibleIn("[Pasted text #15 +0 lines]", empty, floor))
        assertFalse(step.visibleIn("$echo and a desktop draft", empty, floor))
        assertFalse(step.visibleIn("[Pasted text #15] [Pasted text #16]", empty, floor))
        for (body in listOf("x".repeat(800), "x".repeat(1500) + "\ny")) {
            assertFalse(chatPasteSteps(emptyList(), body, "claude").single().visibleIn(echo, empty, floor))
        }
        assertTrue(chatPasteSteps(emptyList(), "x".repeat(801), "claude").single().visibleIn(echo, empty, floor))
    }

    @Test fun uncountedMarkerRequiresTheVerifiedImageAndPathPrefix() {
        val files = listOf(UploadedChatFile("/tmp/photo.png", true), UploadedChatFile("/tmp/file.txt", false))
        val steps = chatPasteSteps(files, "x".repeat(1500), "claude")
        val before = "[Image #13] /tmp/file.txt"
        val marker = "[Pasted text #15]"
        assertEquals(3, steps.size)
        val step = steps.last()
        assertTrue(step.visibleIn(before + marker, before, 14.toBigInteger()))
        assertFalse(step.visibleIn(before + marker, before, 15.toBigInteger()))
        assertFalse(step.visibleIn("[Image #14] /tmp/file.txt$marker", before, 14.toBigInteger()))
        assertFalse(step.visibleIn("[Image #13] $marker", before, 14.toBigInteger()))
        assertFalse(step.visibleIn(before + marker, "$before unrelated", 14.toBigInteger()))
    }

    @Test fun sequenceSamplesLiveFloorBeforePastingAndNeverEntersForStaleMarker() = runBlocking {
        val step = chatPasteSteps(emptyList(), "x".repeat(1500), "claude").single()
        for (echo in listOf("[Pasted text #15]", "[Pasted text #14]")) {
            val calls = mutableListOf<String>()
            val outcome = runCatching {
                sendChatSequence(listOf(step), read = { pasted -> if (pasted) echo else "" },
                    onProgress = {}, paste = { calls += "paste" }, enter = { calls += "enter" },
                    confirmationMs = 100, visibleMarkerFloor = { calls += "floor"; 14.toBigInteger() })
            }
            if (echo == "[Pasted text #15]") {
                outcome.getOrThrow()
                assertEquals(listOf("floor", "paste", "enter"), calls)
            } else {
                assertTrue(outcome.exceptionOrNull() is IOException)
                assertEquals(listOf("floor", "paste"), calls)
            }
        }
        var reads = 0
        val changed = runCatching {
            sendChatSequence(listOf(step), read = { if (reads++ == 0) "" else "desktop draft" },
                onProgress = {}, paste = { fail("must not paste") }, enter = { fail("must not enter") },
                visibleMarkerFloor = { error("must not sample after failed composer check") })
        }
        assertTrue(changed.exceptionOrNull() is IOException)
    }

    @Test fun sequenceEntersOnceOnlyIfTheSameMarkerIsStillLive() = runBlocking {
        val valid = "[Pasted text #14 +39 lines]"
        for (last in listOf(valid, valid.replace("#14", "#15"), "$valid desktop draft")) {
            val calls = mutableListOf<String>()
            var reads = 0
            val outcome = runCatching {
                sendChatSequence(chatPasteSteps(emptyList(), long, "claude"), read = { pasted ->
                    if (!pasted) "" else if (reads++ == 0) valid else last
                }, onProgress = {}, paste = { calls += it }, enter = { calls += "enter" })
            }
            if (last == valid) {
                outcome.getOrThrow()
                assertEquals(listOf(long, "enter"), calls)
            } else {
                assertTrue(outcome.exceptionOrNull() is IOException)
                assertEquals(listOf(long), calls)
            }
        }
    }
}
