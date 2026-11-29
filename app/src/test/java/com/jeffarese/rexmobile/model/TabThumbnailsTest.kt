package com.jeffarese.rexmobile.model

import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.rex.TERMINAL_CREATOR
import com.jeffarese.rexmobile.rex.str
import com.jeffarese.rexmobile.terminal.emulator.TextStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CompletableFuture

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TabThumbnailsTest {
    private val rex = FakeRex("b1", "b2", "b3", "b4", "b5")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val host = HostConnection(HostConfig(label = "fake", url = "https://fake.test"), rex, scope) {}
    private val cache = TabThumbnails(parallelism = 2)

    @Before
    fun connect() = runBlocking {
        host.connect()
        withTimeout(5_000) { host.state.first { it.status == ConnStatus.ONLINE } }
        Unit
    }

    @After
    fun tearDown() {
        host.disconnect()
        scope.cancel()
    }

    @Test
    fun lastStyledScreenIsAvailableWhileRefreshingAndOnFailure() = runBlocking {
        val key = ThumbnailKey(host.id, "s1", "b1")
        rex.block("b1").screen = "\u001b[1;31mfirst\u001b[0m"
        cache.request(host, "s1", listOf("b1"))
        val old = cache.screens.value.getValue(key)
        assertEquals(80, old.columns)
        assertEquals(24, old.rows)
        val first = old.lines[0].first()
        assertEquals("first", first.text)
        assertEquals(1, TextStyle.decodeForeColor(first.style))
        assertTrue(TextStyle.decodeEffect(first.style) and TextStyle.CHARACTER_ATTRIBUTE_BOLD != 0)

        val held = holdFormats()
        rex.block("b1").screen = "second"
        val refresh = launch { cache.request(host, "s1", listOf("b1")) }
        val reply = held.next()
        assertSame(old, cache.screens.value.getValue(key))
        reply.answer()
        refresh.join()
        val fresh = cache.screens.value.getValue(key)
        assertEquals("second", fresh.lines[0].first().text.trimEnd())
        assertTrue(fresh.readAt >= old.readAt)

        val failure = launch { cache.request(host, "s1", listOf("b1")) }
        held.next().future.completeExceptionally(FakeRex.Fail("gone", "pane closed"))
        failure.join()
        assertSame(fresh, cache.screens.value.getValue(key))
        assertNull(cache.screens.value[key.copy(sessionId = "other")])
        assertNull(cache.screens.value[key.copy(hostId = "other")])
        assertTrue(rex.datas.isEmpty())
    }

    @Test
    fun onlyRequestedPanesReadWithTwoInFlightAcrossRequests() = runBlocking {
        val held = holdFormats()
        val page = launch { cache.request(host, "s1", listOf("b1", "b2", "b3", "b3")) }
        val secondRequest = launch { cache.request(host, "s1", listOf("b4")) }
        val first = held.next()
        val second = held.next()
        assertNull(kotlinx.coroutines.withTimeoutOrNull(200) { held.replies.receive() })
        first.answer()
        val third = held.next()
        second.answer()
        val fourth = held.next()
        third.answer()
        fourth.answer()
        page.join()
        secondRequest.join()
        assertEquals(setOf("b1", "b2", "b3", "b4"), listOf(first, second, third, fourth).map { it.blockId }.toSet())
        assertEquals(4, rex.count("$TERMINAL_CREATOR.size"))
        assertEquals(4, rex.count("$TERMINAL_CREATOR.format"))
        assertTrue(rex.datas.isEmpty())
    }

    @Test
    fun cancellationStopsActiveAndQueuedReadsWithoutReplacingTheCache() = runBlocking {
        cache.request(host, "s1", listOf("b1"))
        val firstKey = ThumbnailKey(host.id, "s1", "b1")
        val old = cache.screens.value.getValue(firstKey)
        val held = holdFormats()
        val page = launch { cache.request(host, "s1", listOf("b1", "b2", "b3")) }
        val outstanding = listOf(held.next(), held.next())
        withTimeout(1_000) { page.cancelAndJoin() }
        outstanding.forEach { it.answer() }
        assertEquals(3, rex.count("$TERMINAL_CREATOR.size"))
        assertSame(old, cache.screens.value.getValue(firstKey))
        assertEquals(setOf(firstKey), cache.screens.value.keys)

        rex.handle = rex::answer
        cache.request(host, "s1", listOf("b4"))
        assertFalse(cache.screens.value.keys.any { it.blockId == "b3" })
        assertTrue(cache.screens.value.containsKey(firstKey.copy(blockId = "b4")))
    }

    @Test
    fun aLongScreenReadUsesTheTailNotTheWholeHistory() = runBlocking {
        val history = (1..6_000).joinToString("") { "history line $it\r\n" }
        rex.block("b1").screen = history + "end of screen"
        cache.request(host, "s1", listOf("b1"))
        val screen = cache.screens.value.getValue(ThumbnailKey(host.id, "s1", "b1"))
        assertTrue(screen.lines.flatten().any { it.text.contains("end of screen") })
        val bytes = rex.blobReads.sumOf { it.last - it.first + 1 }
        assertTrue("Read $bytes bytes of ${history.length}", bytes in 1 until history.length / 4L)
        assertTrue(rex.datas.isEmpty())
    }

    private fun holdFormats() = HeldFormats().also { held ->
        rex.handle = { method, payload ->
            if (method != "$TERMINAL_CREATOR.format") rex.answer(method, payload)
            else Reply(payload).also { check(held.replies.trySend(it).isSuccess) }.future
        }
    }

    private inner class HeldFormats {
        val replies = Channel<Reply>(Channel.UNLIMITED)
        suspend fun next() = withTimeout(3_000) { replies.receive() }
    }

    private inner class Reply(private val payload: JsonObject) {
        val blockId get() = payload.str("block_id")!!
        val future = CompletableFuture<JsonElement>()
        fun answer() { future.complete(rex.answer("$TERMINAL_CREATOR.format", payload).join()) }
    }
}
