package com.jeffarese.rexmobile.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jeffarese.rexmobile.rex.BlockInfo
import com.jeffarese.rexmobile.rex.Layer
import com.jeffarese.rexmobile.rex.SessionSummary
import com.jeffarese.rexmobile.rex.SessionView
import com.jeffarese.rexmobile.rex.WindowView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeShortcutsTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("home-shortcuts-test", Context.MODE_PRIVATE)
        .also { it.edit().clear().commit() }
    private val left = HomePane(HomeTab("left", "s1", "w1"), "b1")
    private val right = left.copy(tab = left.tab.copy(hostId = "right"))

    @Test
    fun pinsPersistIndependentlyOfCollidingRemoteIds() {
        val store = HomeShortcuts(prefs)
        store.pin(left)
        store.pin(right)

        val reloaded = HomeShortcuts(prefs)
        assertEquals(listOf(left, right), reloaded.state.value.favorites)
        reloaded.unpin(left.tab)
        assertEquals(listOf(right), HomeShortcuts(prefs).state.value.favorites)
        reloaded.forgetHosts(setOf("right"))
        assertEquals(HomeShortcutState(), HomeShortcuts(prefs).state.value)
    }

    /** Versions up to 0.4.64 also kept the recently opened tabs. */
    @Test
    fun pinsSavedBesideRecentTabsAreKept() {
        val pane = """{"tab":{"hostId":"left","sessionId":"s1","windowId":"w1"},"blockId":"b1"}"""
        prefs.edit().putString("homeShortcuts", """{"favorites":[$pane],"recent":[$pane]}""").commit()
        assertEquals(HomeShortcutState(listOf(left)), HomeShortcuts(prefs).state.value)
    }

    @Test
    fun missingPaneDoesNotResolveToASiblingOrToTheSameIdInAnotherWindow() {
        val sibling = WindowView("w1", focusedBlockId = "b2", layers = listOf(Layer(blocks = listOf(BlockInfo("b2")))))
        val exact = WindowView("w1", focusedBlockId = "b2", layers = listOf(Layer(blocks = listOf(BlockInfo("b1"), BlockInfo("b2")))))
        fun online(vararg windows: WindowView) = HostState(
            status = ConnStatus.ONLINE,
            sessions = listOf(SessionSummary("s1")),
            views = mapOf("s1" to SessionView(windows = windows.toList())),
        )
        assertEquals(exact, left.liveWindow(online(exact)))
        assertNull(left.liveWindow(online(sibling, exact.copy(windowId = "w2"))))
        assertTrue(left.isGone(online(sibling, exact.copy(windowId = "w2"))))
        assertTrue(left.isGone(online()))
        assertFalse(left.isGone(online(sibling.copy(layers = null))))
        assertFalse(left.isGone(online().copy(views = emptyMap())))
        assertFalse(left.isGone(online(sibling).copy(status = ConnStatus.OFFLINE)))
        assertNull(left.liveWindow(online(exact).copy(status = ConnStatus.OFFLINE)))
    }
}
