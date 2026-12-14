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
    fun pinsPersistIndependentlyOfCollidingRemoteIdsAndRecentFocus() {
        val store = HomeShortcuts(prefs)
        val secondPane = left.copy(blockId = "b2")
        store.pin(left)
        store.pin(right)
        store.viewed(left)
        store.viewed(right)
        store.viewed(secondPane)

        val reloaded = HomeShortcuts(prefs)
        assertEquals(listOf(left, right), reloaded.state.value.favorites)
        assertEquals(listOf(secondPane.target(), right.target()), reloaded.state.value.recent.map { it.target() })
        reloaded.unpin(left.tab)
        assertEquals(listOf(right), HomeShortcuts(prefs).state.value.favorites)
        reloaded.forgetHosts(setOf("right"))
        assertEquals(HomeShortcutState(recent = listOf(secondPane)), HomeShortcuts(prefs).state.value)
    }

    @Test
    fun recentHistoryKeepsNewestTabsByHostAndSessionRatherThanEachPane() {
        val store = HomeShortcuts(prefs)
        val tabs = (1..24).map { left.copy(tab = left.tab.copy(sessionId = "s$it")) }
        tabs.forEach(store::viewed)
        val revisited = tabs[19].copy(blockId = "b2")
        store.viewed(revisited)
        val restored = HomeShortcuts(prefs).state.value.recent
        assertEquals(listOf(revisited, tabs[23], tabs[22]), restored.take(HOME_RECENT_LIMIT))
        assertFalse(tabs.first() in restored)
        assertFalse(tabs[19] in restored)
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
