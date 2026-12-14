package com.jeffarese.rexmobile.model

import android.content.SharedPreferences
import com.jeffarese.rexmobile.rex.RexJson
import com.jeffarese.rexmobile.rex.WindowView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

@Serializable
internal data class HomeTab(val hostId: String, val sessionId: String, val windowId: String)

/** Only opaque Rex IDs are kept; everything shown on Home is resolved from the live host. */
@Serializable
internal data class HomePane(val tab: HomeTab, val blockId: String) {
    fun target() = Target(tab.hostId, tab.sessionId, tab.windowId, blockId)

    fun windowIn(state: HostState): WindowView? = state.views[tab.sessionId]?.windows
        ?.firstOrNull { it.windowId == tab.windowId }

    fun liveWindow(state: HostState): WindowView? = if (state.status == ConnStatus.ONLINE) {
        windowIn(state)?.takeIf { it.hasHomePane(blockId) }
    } else null

    /** A missing snapshot isn't evidence of closure. Neither is any offline snapshot. */
    fun isGone(state: HostState): Boolean {
        if (state.status != ConnStatus.ONLINE) return false
        val view = state.views[tab.sessionId] ?: return state.sessions.none { it.sessionId == tab.sessionId }
        val windows = view.windows ?: return false
        val window = windows.firstOrNull { it.windowId == tab.windowId } ?: return true
        return window.layers != null && !window.hasHomePane(blockId)
    }
}

internal fun WindowView.hasHomePane(blockId: String): Boolean = layers.orEmpty().any { layer ->
    layer.blocks.orEmpty().any { it.blockId == blockId && it.isTerminal }
}

internal const val HOME_RECENT_LIMIT = 3
private const val RECENT_HISTORY_LIMIT = 12

@Serializable
internal data class HomeShortcutState(
    val favorites: List<HomePane> = emptyList(),
    val recent: List<HomePane> = emptyList(),
)

internal class HomeShortcuts(private val prefs: SharedPreferences) {
    private val current = MutableStateFlow(prefs.getString("homeShortcuts", null)?.let {
        runCatching { RexJson.decodeFromString(HomeShortcutState.serializer(), it) }.getOrNull()
    } ?: HomeShortcutState())
    val state = current.asStateFlow()

    fun pin(pane: HomePane) = update { old ->
        if (old.favorites.any { it.tab == pane.tab }) old
        else old.copy(favorites = old.favorites + pane)
    }

    fun unpin(tab: HomeTab) = update { old -> old.copy(favorites = old.favorites.filterNot { it.tab == tab }) }

    fun viewed(pane: HomePane) = update { old ->
        if (old.recent.firstOrNull() == pane) old
        else old.copy(recent = buildList {
            add(pane)
            for (previous in old.recent) {
                if (size == RECENT_HISTORY_LIMIT) break
                if (previous.tab != pane.tab) add(previous)
            }
        })
    }

    fun forgetHosts(ids: Set<String>) = update { old ->
        old.copy(favorites = old.favorites.filterNot { it.tab.hostId in ids },
            recent = old.recent.filterNot { it.tab.hostId in ids })
    }

    @Synchronized
    private fun update(change: (HomeShortcutState) -> HomeShortcutState) {
        val old = current.value
        val next = change(old)
        if (old != next) {
            prefs.edit().putString("homeShortcuts", RexJson.encodeToString(HomeShortcutState.serializer(), next)).apply()
            current.value = next
        }
    }
}
