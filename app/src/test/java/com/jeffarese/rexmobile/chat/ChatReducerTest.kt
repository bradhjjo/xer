package com.jeffarese.rexmobile.chat

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatReducerTest {
    private fun item(id: String, seq: Long, text: String = id) = ChatEvent.Item(ChatItem(id = id, role = "tool", text = text, seq = seq))

    @Serializable
    private data class LegacyTool(val name: String, val input: String, val output: String, val status: String)

    @Serializable
    private data class LegacyItem(val id: String, val role: String, val text: String, val seq: Long)

    @Serializable
    private data class LegacyUnsupported(val reason: String)

    @Test fun `Claude waiting marker enables a first transcript but a legacy reason stays unsupported`() {
        val reason = "No Claude transcript matches the process start"
        val before = ChatTimeline().reduce(listOf(ChatEvent.Hello("claude", 1), item("old", 1), ChatEvent.Synced(1, 1)))
        val legacy = before.reduce(ChatSseEvent("unsupported", """{"reason":"$reason"}""").decode()!!)
        assertEquals(ChatFeedStatus.Unsupported(reason), legacy.state.status)
        assertNull(legacy.state.agent)

        val frame = """{"reason":"$reason","waitingAgent":"claude"}"""
        assertEquals(LegacyUnsupported(reason), Json { ignoreUnknownKeys = true }.decodeFromString<LegacyUnsupported>(frame))
        val waiting = before.reduce(ChatSseEvent("unsupported", frame).decode()!!)
        assertEquals(ChatFeedStatus.WaitingForClaude(reason), waiting.state.status)
        assertEquals("claude", waiting.state.agent)
        assertTrue(waiting.state.items.isEmpty())
        assertNull(waiting.cursor)
        val live = waiting.reduce(listOf(ChatEvent.Hello("claude", 2), item("first", 1), ChatEvent.Synced(2, 1)))
        assertEquals(ChatFeedStatus.Live, live.state.status)
        assertEquals(listOf("first"), live.state.items.map { it.id })
    }

    @Test fun `Codex can wait for its first rollout and then start streaming`() {
        val before = ChatTimeline().reduce(listOf(ChatEvent.Hello("claude", 1), item("old", 1), ChatEvent.Synced(1, 1)))
        val frame = """{"reason":"Send a message","waiting":true}"""
        assertEquals(LegacyUnsupported("Send a message"), Json { ignoreUnknownKeys = true }.decodeFromString<LegacyUnsupported>(frame))
        val waiting = before.reduce(ChatSseEvent("unsupported", frame).decode()!!)
        assertEquals(ChatFeedStatus.WaitingForCodex("Send a message"), waiting.state.status)
        assertEquals("codex", waiting.state.agent)
        assertTrue(waiting.state.items.isEmpty())
        assertNull(waiting.cursor)
        val live = waiting.reduce(listOf(ChatEvent.Hello("codex", 2), item("new", 1), ChatEvent.Synced(2, 1)))
        assertEquals(ChatFeedStatus.Live, live.state.status)
        assertEquals(listOf("new"), live.state.items.map { it.id })
    }

    @Test fun `Antigravity clear drops the old transcript while the first message can start another`() {
        val before = ChatTimeline().reduce(listOf(ChatEvent.Hello("antigravity", 1), item("old", 1), ChatEvent.Synced(1, 1)))
        val waiting = before.reduce(ChatEvent.Unsupported("No Antigravity transcript is owned by the pane process"))
        assertTrue(waiting.state.status is ChatFeedStatus.WaitingForAntigravity)
        assertEquals("antigravity", waiting.state.agent)
        assertTrue(waiting.state.items.isEmpty())
        assertNull(waiting.cursor)
        val live = waiting.reduce(listOf(ChatEvent.Hello("antigravity", 2), item("new", 1), ChatEvent.Synced(2, 1)))
        assertEquals(ChatFeedStatus.Live, live.state.status)
        assertEquals(listOf("new"), live.state.items.map { it.id })
    }

    @Test fun `omp lets the first message start a transcript without showing the previous one`() {
        val before = ChatTimeline().reduce(listOf(ChatEvent.Hello("omp", 1), item("old", 1), ChatEvent.Synced(1, 1)))
        val waiting = before.reduce(ChatEvent.Unsupported("No OMP session matches the process"))
        assertTrue(waiting.state.status is ChatFeedStatus.WaitingForOmp)
        assertEquals("omp", waiting.state.agent)
        assertTrue(waiting.state.items.isEmpty())
        val live = waiting.reduce(listOf(ChatEvent.Hello("omp", 2), item("new", 1), ChatEvent.Synced(2, 1)))
        assertEquals(ChatFeedStatus.Live, live.state.status)
        assertEquals(listOf("new"), live.state.items.map { it.id })
    }

    @Test fun `old app ignores new image metadata while new app reads it`() {
        val frame = """{"id":"u","role":"user","text":"Two views","seq":1,"imageCount":2,"images":[
            {"id":"one","mediaType":"image/png","width":800,"height":600},
            {"id":"two","mediaType":"image/webp"}]}"""
        assertEquals(LegacyItem("u", "user", "Two views", 1), Json { ignoreUnknownKeys = true }.decodeFromString<LegacyItem>(frame))
        val item = (ChatSseEvent("item", frame).decode() as ChatEvent.Item).item
        assertEquals(listOf(ChatImage("one", "image/png", 800, 600), ChatImage("two", "image/webp")), item.images)
    }

    @Test fun `tool detail is optional and backward compatible`() {
        val legacy = """{"name":"Read","input":"file","output":"42 x","status":"completed"}"""
        val modern = legacy.dropLast(1) + ""","outputDetail":"   42\t x\n","outputTruncated":true}"""
        val json = Json { ignoreUnknownKeys = true }
        val oldTool = json.decodeFromString<ChatTool>(legacy)
        assertNull(oldTool.outputDetail)
        assertFalse(oldTool.outputTruncated)
        val newTool = (ChatSseEvent("item", """{"id":"a","role":"tool","tool":$modern}""").decode() as ChatEvent.Item).item.tool!!
        assertEquals("42 x", newTool.output)
        assertEquals("   42\t x\n", newTool.outputDetail)
        assertTrue(newTool.outputTruncated)
        assertEquals(json.decodeFromString<LegacyTool>(legacy), json.decodeFromString<LegacyTool>(modern))
    }

    @Test fun `older details leave the cache but summaries and published snapshots survive`() {
        val tool = ChatTool("Read", output = "short", status = "completed", outputDetail = "long", outputTruncated = true)
        fun reading(seq: Long, id: String = "t$seq") = ChatEvent.Item(ChatItem(id, role = "tool", tool = tool, seq = seq))
        val original = ChatTimeline().reduce(listOf(ChatEvent.Hello("claude", 1)) + (1L..64L).map { reading(it) })
        val newer = original.reduce(listOf(reading(65, "t1"), reading(66)))
        assertEquals(65, newer.state.items.size)
        assertEquals(64, newer.state.items.count { it.tool?.hasDetail == true })
        assertEquals(tool, newer.state.items[0].tool)
        assertEquals(tool.withoutDetail(), newer.state.items[1].tool)
        assertEquals(tool, original.state.items[1].tool)
        val reset = newer.reduce(listOf(ChatEvent.Reset(2), reading(1)))
        assertEquals(tool, reset.state.items.single().tool)
    }

    @Test fun `new timing fields override timestamps but old feed items still give elapsed time`() {
        fun user(extra: String = "") = (ChatSseEvent("item",
            """{"id":"u","role":"user","ts":"2026-01-01T00:00:00Z"$extra}""").decode() as ChatEvent.Item).item
        val answer = ChatItem("a", role = "assistant", ts = "2026-01-01T00:00:39Z")
        val utc = java.time.ZoneOffset.UTC
        assertEquals("Worked 39s. 12:00 AM", latestTurnDone(listOf(user(), answer), utc))
        assertEquals("Worked 1m 12s · thought for 6s. 12:00 AM",
            latestTurnDone(listOf(user(""","durationMs":72500,"thinkingDurationMs":6000"""), answer), utc))
        assertEquals("Worked 39s · thought for 6s. 12:00 AM",
            latestTurnDone(listOf(user(""","thinkingDurationMs":6000"""), answer), utc))
        assertEquals("Worked 1m 12s", latestTurnDone(listOf(user(""","durationMs":72500"""), answer.copy(ts = "invalid")), utc))
        assertEquals("Worked 2s. 1:21 PM", latestTurnDone(listOf(user(), answer.copy(ts = "2026-01-01T13:21:02Z")).let {
            listOf(it[0].copy(ts = "2026-01-01T13:21:00Z"), it[1]) }, utc))
        assertNull(latestTurnDone(listOf(user(), answer.copy(ts = "invalid"))))
        assertNull(latestTurnDone(listOf(user(), answer, user().copy(id = "next"))))
        assertNull(latestTurnDone(listOf(user().copy(turn = "current"), answer.copy(turn = "previous"))))
        val midTurn = ChatItem("m", turn = "t", role = "user", ts = "2026-01-01T00:00:30Z")
        assertEquals("Worked 39s. 12:00 AM", latestTurnDone(listOf(user().copy(turn = "t"), midTurn, answer.copy(turn = "t")), utc))
    }

    @Test fun `session notices stop the elapsed footer but legacy and unknown notices still decode`() {
        fun notice(text: String, extra: String = "") = (ChatSseEvent("item",
            """{"id":"n","role":"notice","text":"$text","seq":2$extra}""").decode() as ChatEvent.Item).item
        val user = ChatItem("u", role = "user", durationMs = 5000, seq = 1)
        val cleared = notice("Context cleared", ""","noticeKind":"context_cleared"""")
        val interrupted = notice("[Request interrupted by user]")
        val unknown = notice("New notice", ""","noticeKind":"future_kind"""")
        assertNull(latestTurnDone(listOf(user, cleared)))
        assertNull(latestTurnDone(listOf(user, interrupted)))
        assertEquals("Worked 5s", latestTurnDone(listOf(user, unknown)))
        assertEquals("Worked 2s", latestTurnDone(listOf(user, cleared, user.copy(id = "next", durationMs = 2000))))
        val state = ChatTimeline().reduce(listOf(ChatEvent.Hello("claude", 1), ChatEvent.Item(user), ChatEvent.Item(cleared)))
        assertEquals(listOf("u", "n"), state.state.items.map { it.id })
        assertEquals("1:2", state.cursor)
    }

    @Test fun `thinking time rounds to the nearest second and a zero part is omitted`() {
        fun user(thinking: Long) = ChatItem(
            "u", role = "user", ts = "2026-01-01T00:00:00Z", durationMs = 39000, thinkingDurationMs = thinking,
        )
        val answer = ChatItem("a", role = "assistant", ts = "2026-01-01T00:00:39Z")
        assertEquals("Worked 39s. 12:00 AM", latestTurnDone(listOf(user(426), answer), java.time.ZoneOffset.UTC))
        assertEquals("Worked 39s · thought for 1s. 12:00 AM", latestTurnDone(listOf(user(1499), answer), java.time.ZoneOffset.UTC))
        assertEquals("Worked 39s · thought for 6s. 12:00 AM", latestTurnDone(listOf(user(6000), answer), java.time.ZoneOffset.UTC))
    }

    @Test fun `replacements keep position without changing earlier snapshots`() {
        val original = ChatTimeline().reduce(listOf(ChatEvent.Hello("pi", 4), item("a", 1), item("b", 2)))
        val updated = original.reduce(listOf(item("a", 3, "updated"), item("c", 4), item("c", 5, "finished")))
        assertEquals(listOf("a", "b", "c"), updated.state.items.map { it.id })
        assertEquals(listOf("updated", "b", "finished"), updated.state.items.map { it.text })
        assertEquals(listOf("a", "b"), original.state.items.map { it.text })
        assertEquals("4:5", updated.cursor)
    }

    @Test fun `generation change and explicit reset both clear history and cursor`() {
        val original = ChatTimeline().reduce(listOf(ChatEvent.Hello("pi", 4), item("a", 1)))
        val changed = original.reduce(ChatEvent.Hello("codex", 5))
        assertTrue(changed.state.items.isEmpty())
        assertEquals("codex", changed.state.agent)
        assertEquals("5:0", changed.cursor)
        val reset = original.reduce(listOf(ChatEvent.Reset(4), item("a", 1, "replayed"), ChatEvent.Synced(4, 1)))
        assertEquals(listOf("replayed"), reset.state.items.map { it.text })
        assertEquals(ChatFeedStatus.Live, reset.state.status)
        assertEquals("4:1", reset.cursor)
    }

    @Test fun `only matching synced publishes initial history readiness and a reset clears it`() {
        val initial = ChatTimeline()
        assertFalse(initial.state.synced)
        val loading = initial.reduce(listOf(ChatEvent.Hello("pi", 4), item("a", 1)))
        assertFalse(loading.state.synced)
        assertFalse(loading.reduce(ChatEvent.Synced(3, 1)).state.synced)
        val synced = loading.reduce(ChatEvent.Synced(4, 1))
        assertTrue(synced.state.synced)
        assertTrue(synced.reduce(ChatEvent.Hello("pi", 4)).state.synced)
        assertFalse(synced.reduce(ChatEvent.Reset(4)).reduce(item("b", 1)).state.synced)
        assertFalse(synced.reduce(ChatEvent.Hello("pi", 5)).reduce(item("c", 1)).state.synced)
    }

    @Test fun `an unsupported pane cannot carry its previous session through a disconnect`() {
        val live = ChatTimeline().reduce(listOf(ChatEvent.Hello("pi", 4), item("old", 1), ChatEvent.Synced(4, 1)))
        val unsupported = live.reduce(ChatEvent.Unsupported("The pane is a shell"))
        assertEquals(ChatFeedStatus.Unsupported("The pane is a shell"), unsupported.state.status)
        assertFalse(unsupported.state.synced)
        assertTrue(unsupported.state.items.isEmpty())
        assertNull(unsupported.cursor)

        val stale = unsupported.reduce(listOf(item("late", 2), ChatEvent.Synced(4, 2)))
        assertEquals(unsupported.state, stale.state)
        val recovered = stale.reduce(listOf(ChatEvent.Hello("codex", 5), item("new", 1), ChatEvent.Synced(5, 1)))
        assertEquals(ChatFeedStatus.Live, recovered.state.status)
        assertEquals(listOf("new"), recovered.state.items.map { it.id })
    }

    @Test fun `resume hello retains the cursor and ignores already seen sequence numbers`() {
        val empty = ChatTimeline()
        assertNull(empty.cursor)
        val caughtUp = empty.reduce(listOf(ChatEvent.Hello("pi", 8), item("a", 1), ChatEvent.Synced(8, 5)))
        assertEquals("8:5", caughtUp.cursor)
        val resumed = caughtUp.reduce(listOf(ChatEvent.Hello("pi", 8), item("a", 3, "stale")))
        assertEquals("8:5", resumed.cursor)
        assertEquals("a", resumed.state.items.single().text)
        val live = resumed.reduce(listOf(item("a", 6, "new"), ChatEvent.Synced(8, 6)))
        assertEquals("8:6", live.cursor)
        assertEquals("new", live.state.items.single().text)
    }
}
