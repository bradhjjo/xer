package com.jeffarese.rexmobile.model

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import com.jeffarese.rexmobile.WatchService
import com.jeffarese.rexmobile.ui.importHosts
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.putJsonArray
import java.util.concurrent.CompletableFuture
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.FakeRex
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.time.Duration

/** The app's terminals across returns to the app and changes to the hosts, against a fake server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppModelTest {
    private val rex = FakeRex("b1", "b2")
    // An empty saved list, so the store doesn't seed this build's preset hosts beside the fake one.
    private val context: Context = ApplicationProvider.getApplicationContext<Context>().also {
        it.getSharedPreferences("hosts", Context.MODE_PRIVATE).edit().putString("list", "[]").commit()
    }
    private val model = AppModel(context, rex)
    private val config = model.hostStore.add("fake", "fake.test")

    @After
    fun tearDown() {
        model.dropTerminal("b1")
        model.dropTerminal("b2")
        model.connections.value.forEach { it.disconnect() }
        model.scope.cancel()
    }

    private fun host(): HostConnection {
        waitFor("the host's connection") { model.connection(config.id) != null }
        return model.connection(config.id)!!
    }

    @Test
    fun onReturnOnlyTheTerminalOnScreenStreamsAgain() {
        val host = host()
        val shown = model.terminal(host, "s1", "b1")
        val other = model.terminal(host, "s1", "b2")
        // As after "Stay connected after leaving" ran out.
        shown.pause()
        other.pause()
        model.visibleBlockId = "b1"

        model.onForeground()
        assertFalse(shown.paused)
        assertTrue("one not on screen waits until opened", other.paused)

        assertSame(other, model.terminal(host, "s1", "b2"))
        assertFalse(other.paused)
    }

    @Test
    fun aPhoneSizedBlockIsTakenBackAfterAReconnectAndOnReturn() {
        model.onForeground()
        val host = host()
        waitFor("online") { host.state.value.status == ConnStatus.ONLINE }
        val t = model.terminal(host, "s1", "b1")
        t.setPhoneSized(true)
        waitFor("the take") { rex.count("session.own_block") == 1 }

        // A connection made again, maybe as a new client, which Rex gives no blocks back to.
        rex.controls.last().drop()
        waitFor("the take after reconnecting") { rex.count("session.own_block") == 2 }

        // The desktop may have taken it while the phone was away, within the time it stays connected.
        model.onBackground()
        model.onForeground()
        waitFor("the take on return") { rex.count("session.own_block") == 3 }
    }

    @Test
    fun importedHostsGetTheChecksATypedAddressDoes() {
        val host = host()
        model.onForeground()
        waitFor("online") { host.state.value.status == ConnStatus.ONLINE }
        val reported = listOf("ftp://odd.example", "http://203.0.113.5:7297", "http://mini-rex.tail1234.ts.net", "https://studio-rex.tail1234.ts.net")
        rex.handle = { method, payload ->
            if (method != "hosts.list") rex.answer(method, payload)
            else CompletableFuture.completedFuture(buildJsonObject {
                putJsonArray("hosts") {
                    reported.forEachIndexed { i, e -> add(buildJsonObject { put("label", "h$i"); putJsonArray("endpoints") { add(JsonPrimitive(e)) } }) }
                }
            })
        }
        runBlocking { importHosts(model) }
        val urls = model.hostStore.hosts.value.map { it.url }
        // Not a scheme to open, and plain http:// off a tailnet or this network.
        assertFalse(urls.toString(), urls.any { it.startsWith("ftp:") || "203.0.113.5" in it })
        assertTrue(urls.toString(), "http://mini-rex.tail1234.ts.net" in urls)
        assertTrue(urls.toString(), "https://studio-rex.tail1234.ts.net" in urls)
    }

    @Test
    fun aRenamedHostKeepsItsConnectionAndTerminals() {
        val host = host()
        val t = model.terminal(host, "s1", "b1")
        model.hostStore.update(config.copy(label = "renamed", icon = "desktop"))
        waitFor("the new name") { host.config.label == "renamed" }
        assertEquals("desktop", host.config.icon)
        assertSame(host, model.connection(config.id))
        assertSame(t, model.terminal(host, "s1", "b1"))
    }

    @Test
    fun aHostAtANewAddressHasItsTerminalsClosed() {
        val host = host()
        val t = model.terminal(host, "s1", "b1")
        model.hostStore.update(config.copy(url = "https://other.test"))
        waitFor("the new connection") { model.connection(config.id).let { it != null && it !== host } }
        // Forgotten, so asking again for the old connection's starts another. The model closes them on the main
        // thread a moment after the new connection is in, which a busy machine can draw out.
        waitFor("the old terminal forgotten") { model.terminal(host, "s1", "b1") !== t }
    }

    @Test
    fun watchingKeepsTheHostsConnectedAndNotifiesWhileAway() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        model.settings.watchInBackground.value = true
        model.settings.stayConnectedSeconds.value = 0
        model.onForeground()
        val host = host()
        waitFor("online") { host.state.value.status == ConnStatus.ONLINE }
        val started = shadowOf(context).nextStartedService
        assertEquals(WatchService::class.java.name, started?.component?.className)

        model.onBackground()
        pump(500)
        assertEquals(ConnStatus.ONLINE, host.state.value.status)

        rex.controls.last().blockEvent("b1", "program_status_changed", buildJsonObject {
            putJsonObject("record") { put("id", "claude"); put("state", "blocked"); put("title", "Fix the tests") }
        })
        val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))
        waitFor("the notification") { notifications.allNotifications.isNotEmpty() }
        val posted = notifications.allNotifications.single()
        assertEquals("Fix the tests", posted.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Needs you · fake", posted.extras.getString(Notification.EXTRA_SUB_TEXT))

        // Coming back, Home's dots say it instead.
        model.onForeground()
        assertTrue(notifications.allNotifications.isEmpty())
    }

    @Test
    fun aQuestionInThePaneOnScreenRaisesNoBanner() {
        model.onForeground()
        val host = host()
        waitFor("online") { host.state.value.status == ConnStatus.ONLINE }
        val raised = java.util.concurrent.CopyOnWriteArrayList<Alert>()
        // Listening before the events go: an alert raised with no one listening is gone.
        val listening = model.scope.launch(start = CoroutineStart.UNDISPATCHED) { model.alerts.collect { raised += it } }
        model.visibleBlockId = "b1"
        fun blocked(bid: String) = rex.controls.last().blockEvent(bid, "program_status_changed", buildJsonObject {
            putJsonObject("record") { put("id", "claude"); put("state", "blocked"); put("kind", "question") }
        })

        blocked("b1")
        blocked("b2")
        waitFor("the other pane's alert") { raised.isNotEmpty() }
        pump(200)
        assertEquals(listOf("b2"), raised.map { it.blockId })
        listening.cancel()
    }

    @Test
    fun withoutWatchingLeavingClosesTheConnectionsAndNothingIsNotified() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        model.settings.stayConnectedSeconds.value = 0
        model.onForeground()
        val host = host()
        waitFor("online") { host.state.value.status == ConnStatus.ONLINE }
        model.onBackground()
        waitFor("disconnected") { host.state.value.status == ConnStatus.IDLE }
        assertTrue(shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.isEmpty())
    }

    @Test
    fun whileWatchingANetworkChangeChecksTheHostsAndRetriesOneThatIsDownAtOnce() {
        model.settings.watchInBackground.value = true
        model.settings.stayConnectedSeconds.value = 0
        model.onForeground()
        val host = host()
        waitFor("online") { host.state.value.status == ConnStatus.ONLINE }
        model.onBackground()
        pump(300)
        val network = networkCallback()
        network.onCapabilitiesChanged(wifi, caps(NetworkCapabilities.TRANSPORT_WIFI))

        val before = rex.count("server.version")
        network.onCapabilitiesChanged(cellular, caps(NetworkCapabilities.TRANSPORT_CELLULAR))
        waitFor("the check") { rex.count("server.version") > before }
        waitFor("the log entry") { model.returnLog.read()?.contains("network changed to cellular while away") == true }

        // Down and waiting 4 s to try again, it tries at once.
        val tries = java.util.concurrent.atomic.AtomicInteger()
        rex.refuses = { tries.incrementAndGet(); true }
        rex.controls.last().drop()
        waitFor("four tries") { tries.get() == 4 }
        pump(200)
        network.onCapabilitiesChanged(wifi, caps(NetworkCapabilities.TRANSPORT_WIFI))
        // Well below the 8 s next backoff, with headroom for 2-core CI scheduling.
        waitFor("a try at once", timeoutMs = 4_000) { tries.get() == 5 }
    }

    @Test
    fun withoutANetworkNoHostIsTriedUntilOneIsBack() {
        model.onForeground()
        val host = host()
        waitFor("online") { host.state.value.status == ConnStatus.ONLINE }
        val network = networkCallback()
        network.onCapabilitiesChanged(wifi, caps(NetworkCapabilities.TRANSPORT_WIFI))

        network.onLost(wifi)
        rex.controls.last().drop()
        waitFor("no network") { host.state.value.error == "No network" }
        pump(2_000)
        assertEquals(1, rex.controls.size)

        network.onCapabilitiesChanged(cellular, caps(NetworkCapabilities.TRANSPORT_CELLULAR))
        // At once when a network is back, with headroom for slow CI runners.
        waitFor("online again", timeoutMs = 5_000) { host.state.value.status == ConnStatus.ONLINE }
        assertEquals(2, rex.controls.size)
    }

    private val wifi = ShadowNetwork.newInstance(1)
    private val cellular = ShadowNetwork.newInstance(2)

    private fun caps(transport: Int): NetworkCapabilities =
        ShadowNetworkCapabilities.newInstance().also { shadowOf(it).addTransportType(transport) }

    /** The app's own, as Android would call it. */
    private fun networkCallback(): ConnectivityManager.NetworkCallback =
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).networkCallbacks.single()

    /** Robolectric runs the main looper only when told, so keep it going while real time passes. */
    private fun pump(ms: Long) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            Thread.sleep(25)
        }
    }

    // 30 s default gives headroom over real-time backoff (e.g. 0.5+1+2+4 = 7.5 s) on slow CI runners.
    private fun waitFor(what: String, timeoutMs: Long = 30_000, done: () -> Boolean) {
        val until = System.currentTimeMillis() + timeoutMs
        while (!done()) {
            if (System.currentTimeMillis() > until) throw AssertionError("timed out waiting for $what")
            pump(25)
        }
    }
}
