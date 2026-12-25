package com.jeffarese.rexmobile.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkInfo
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.ThumbnailKey
import com.jeffarese.rexmobile.rex.StreamState
import com.jeffarese.rexmobile.rex.TERMINAL_CREATOR
import com.jeffarese.rexmobile.rex.str
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkInfo
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TabOverviewLiveTest {
    @get:Rule val rule = createComposeRule()

    private val blocks = listOf("b1", "b2", "b3", "b4")
    private val rex = FakeRex(*blocks.toTypedArray())
    private val context = ApplicationProvider.getApplicationContext<Context>().also {
        it.getSharedPreferences("hosts", Context.MODE_PRIVATE).edit().putString("list", "[]").commit()
    }
    private val model = AppModel(context, rex)
    private lateinit var host: HostConnection
    private val panes = mutableStateOf(listOf("b1"))
    private val active = mutableStateOf(true)
    private val composed = mutableStateOf(true)
    private val owner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    @Before
    fun connect() {
        val config = model.hostStore.add("fake", "fake.test")
        rule.waitUntil(5_000) { model.connection(config.id) != null }
        host = model.connection(config.id)!!
        host.connect()
        rule.waitUntil(5_000) { host.state.value.status == ConnStatus.ONLINE }
    }

    @After
    fun tearDown() {
        rule.runOnIdle { blocks.forEach { model.dropTerminal(host, it) } }
        model.connections.value.forEach { it.disconnect() }
        model.scope.cancel()
    }

    @Test
    fun livePaneCapturesLatestFrameAtMostFourTimesPerSecondWithoutControlReads() {
        rex.block("b1").screen = "initial"
        val terminal = rule.runOnIdle { model.terminal(host, "s1", "b1") }
        rule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            terminal.streamState.value == StreamState.LIVE && !terminal.syncing.value
        }
        val readsBefore = rex.count(format)
        show()
        val initial = screen("b1")!!
        assertEquals("initial", text("b1"))

        fun feed(vt: String) {
            rule.runOnIdle { vt.toByteArray().let { terminal.session.feed(it, it.size) } }
        }
        feed("\rfirst\u001b[K")
        tick(80)
        feed("\rsecond\u001b[K")
        tick(128)
        assertSame(initial, screen("b1"))
        tick(64)
        assertEquals("second", text("b1"))
        val latest = screen("b1")
        tick(750)
        assertSame(latest, screen("b1"))
        assertEquals(readsBefore, rex.count(format))

        rule.runOnIdle { composed.value = false }
        tick(32)
        feed("\rafter close\u001b[K")
        tick(1_000)
        assertSame(latest, screen("b1"))
    }

    @Test
    fun compressedHostPrewarmsOnlyPanesOfTheSettledPage() {
        val tickets = CopyOnWriteArrayList<String>()
        val pendingTicket = CompletableFuture<JsonElement>()
        rex.handle = { method, payload ->
            if (method == "data.connect") {
                tickets += payload.str("block_id")!!
                pendingTicket
            } else rex.answer(method, payload)
        }
        rule.runOnIdle {
            val info = ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_WIFI,
                0, true, NetworkInfo.State.CONNECTED)
            shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(info)
            model.onForeground()
            host.noteDataCompression(true)
            panes.value = listOf("b2", "b3", "b2")
        }
        show()
        rule.waitUntil(5_000) { tickets.size >= 2 }
        tick(2_000)
        assertEquals(listOf("b2", "b3"), tickets.sorted())
        assertEquals(0, rex.count(format))
    }

    @Test
    fun uncompressedPaneRefreshesAfterOneSecondWithoutOverlappingItsReads() {
        val held = holdFormats()
        host.noteDataCompression(false)
        show()
        rule.waitUntil(5_000) { held.size == 1 }
        tick(2_000)
        assertEquals(1, rex.count(format))
        assertNull(screen("b1"))
        rex.block("b1").screen = "first"
        held[0].answer()
        rule.waitUntil(5_000) { text("b1") == "first" }
        tick(128)
        tick(800)
        assertEquals(1, rex.count(format))
        // The text shows before the read returns and the second starts, so keep the clock going until it's over.
        tickUntil { held.size == 2 }
        rex.block("b1").screen = "second"
        held[1].answer()
        rule.waitUntil(5_000) { text("b1") == "second" }
        assertTrue(rex.datas.isEmpty())
    }

    @Test
    fun changingPageAndDeactivatingIgnoreOldRepliesAndStopSchedulingReads() {
        val held = holdFormats()
        show()
        rule.waitUntil(5_000) { held.size == 1 }
        rule.runOnIdle { panes.value = listOf("b4") }
        tick(32)
        rule.waitUntil(5_000) { held.size == 2 }
        assertEquals(listOf("b1", "b4"), held.map { it.blockId })
        rule.runOnIdle { active.value = false }
        tick(32)
        held.forEach { it.answer() }
        tick(2_000)
        assertTrue(model.tabThumbnails.screens.value.isEmpty())
        assertEquals(2, rex.count(format))
    }

    @Test
    fun stoppedLifecycleDoesNotPollAndStartingRestartsRefresh() {
        rex.block("b1").screen = "before"
        show()
        rule.waitUntil(5_000) { text("b1") == "before" }
        rule.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        rex.block("b1").screen = "after"
        tick(2_000)
        assertEquals("before", text("b1"))
        assertEquals(1, rex.count(format))
        rule.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        rule.waitUntil(5_000) { text("b1") == "after" }
    }

    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                if (composed.value) KeepTabScreensLive(model, host, "s1", panes.value, active.value)
            }
        }
        rule.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        tick(16)
    }

    private fun tick(ms: Long) {
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    /** Advances the clock with real time, for a wait that another thread may start late. */
    private fun tickUntil(done: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!done()) {
            assertTrue("timed out", System.currentTimeMillis() < until)
            tick(50)
            Thread.sleep(10)
        }
    }

    private fun screen(id: String) = model.tabThumbnails.screens.value[ThumbnailKey(host.id, "s1", id)]
    private fun text(id: String) = screen(id)?.lines?.first()?.joinToString("") { it.text }?.trimEnd()

    private fun holdFormats() = CopyOnWriteArrayList<Read>().also { held ->
        rex.handle = { method, payload ->
            if (method == format) Read(payload).also { held += it }.reply else rex.answer(method, payload)
        }
    }

    private inner class Read(private val payload: JsonObject) {
        val blockId get() = payload.str("block_id")!!
        val reply = CompletableFuture<JsonElement>()
        fun answer() { reply.complete(rex.answer(format, payload).join()) }
    }

    private val format = "$TERMINAL_CREATOR.format"
}
