package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.model.BlockMeta
import com.jeffarese.rexmobile.model.HOME_RECENT_LIMIT
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.model.HomePane
import com.jeffarese.rexmobile.model.HomeShortcutState
import com.jeffarese.rexmobile.model.HomeTab
import com.jeffarese.rexmobile.model.Target
import com.jeffarese.rexmobile.model.programOf
import com.jeffarese.rexmobile.rex.WindowView
import java.net.URI

internal fun initialHomePaneGone(target: Target, state: HostState): Boolean = target.blockId?.let {
    HomePane(HomeTab(target.hostId, target.sessionId, target.windowId), it).isGone(state)
} ?: false

/** Keep saved names, but give ambiguous names and legacy IP prefixes the actual address. */
internal fun homeHostAddresses(hosts: List<HostConfig>): Map<String, String> {
    val labels = hosts.groupingBy { it.label.trim().lowercase() }.eachCount()
    val endpoints = hosts.map { cfg ->
        val authority = cfg.url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        authority.substringAfterLast('@')
    }
    val counts = endpoints.groupingBy { it.lowercase() }.eachCount()
    return buildMap {
        hosts.forEachIndexed { index, cfg ->
            val endpoint = endpoints[index]
            val host = runCatching { URI(cfg.url).host }.getOrNull().orEmpty()
            val isIp = ':' in host || host.count { it == '.' } == 3 && host.all { it.isDigit() || it == '.' }
            val legacy = isIp && cfg.label == host.substringBefore('.').substringBefore(':')
            if (legacy || labels.getValue(cfg.label.trim().lowercase()) > 1) {
                val scheme = cfg.url.substringBefore("://", "")
                val address = if (counts.getValue(endpoint.lowercase()) > 1 && scheme.isNotEmpty()) "$scheme://$endpoint" else endpoint
                if (address.isNotBlank() && !address.equals(cfg.label, ignoreCase = true)) put(cfg.id, address)
            }
        }
    }
}

internal fun homeTabMatches(w: WindowView, metas: Map<String, BlockMeta>, q: String, watchOnly: Boolean): Boolean {
    if (watchOnly && w.blocks.none { metas[it.blockId]?.statuses?.isNotEmpty() == true }) return false
    if (q.isBlank()) return true
    val needle = q.trim().lowercase()
    return w.label?.contains(needle, ignoreCase = true) == true || w.blocks.any { b ->
        val m = metas[b.blockId] ?: return@any false
        listOfNotNull(m.title, m.taskTitle, m.process, prettyPath(m.pwd), displayProgram(m)).any { it.contains(needle, ignoreCase = true) }
    }
}

internal data class HomeWorkRow(
    val pane: HomePane,
    val title: String,
    val source: String,
    val address: String?,
    val program: String,
)

internal data class HomeWork(val favorites: List<HomeWorkRow>, val recent: List<HomeWorkRow>)

internal fun homeWork(
    shortcuts: HomeShortcutState,
    hosts: List<Pair<HostConfig, HostState>>,
    addresses: Map<String, String>,
    matches: (WindowView, Map<String, BlockMeta>) -> Boolean,
): HomeWork {
    val byId = hosts.associateBy { it.first.id }
    fun resolve(pane: HomePane): HomeWorkRow? {
        val (cfg, state) = byId[pane.tab.hostId] ?: return null
        val window = pane.liveWindow(state) ?: return null
        if (!matches(window, state.blocks)) return null
        val block = state.blocks[pane.blockId]
        val title = windowTitle(window, block)
        val session = state.views[pane.tab.sessionId]?.label ?: state.sessions.firstOrNull { it.sessionId == pane.tab.sessionId }?.label
        val source = listOfNotNull(cfg.label, session?.takeUnless { it.isBlank() || it.equals(title, true) }).joinToString(" · ")
        return HomeWorkRow(pane, title, source, addresses[cfg.id], programOf(block))
    }
    val favorites = shortcuts.favorites.mapNotNull(::resolve)
    // Keep one shortcut per tab; if a pinned pane is unavailable, the pin should not hide an exact, live recent.
    val pinned = favorites.mapTo(HashSet()) { it.pane.tab }
    val recent = shortcuts.recent.asSequence().filterNot { it.tab in pinned }.mapNotNull(::resolve).take(HOME_RECENT_LIMIT).toList()
    return HomeWork(favorites, recent)
}

private const val COLLAPSED_FAVORITES = 3

@Composable
internal fun HomeWorkSection(work: HomeWork, onOpen: (HomePane) -> Unit, onUnpin: (HomeTab) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        if (work.favorites.isNotEmpty()) {
            WorkGroup("Favorites", if (expanded) work.favorites else work.favorites.take(COLLAPSED_FAVORITES), onOpen, onUnpin)
            if (work.favorites.size > COLLAPSED_FAVORITES) {
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.padding(start = 12.dp)) {
                    Text(if (expanded) "Show fewer favorites" else "Show all favorites (${work.favorites.size})", color = Rex.accent)
                }
            }
        }
        if (work.recent.isNotEmpty()) WorkGroup("Recently opened", work.recent, onOpen)
    }
}

@Composable
private fun WorkGroup(title: String, rows: List<HomeWorkRow>, onOpen: (HomePane) -> Unit, onUnpin: ((HomeTab) -> Unit)? = null) {
    Text(title, Modifier.padding(start = 20.dp, top = 10.dp, bottom = 4.dp).semantics { heading() },
        color = Rex.textDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Rex.surface)) {
        rows.forEachIndexed { index, row ->
            key(row.pane.tab) {
                if (index != 0) HorizontalDivider(Modifier.padding(start = 48.dp), thickness = 0.5.dp, color = Rex.divider)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button) { onOpen(row.pane) }
                            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProgramIcon(row.program, size = 22.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            TitleText(row.title, color = Rex.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(row.source, color = Rex.textDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            row.address?.let { Text(it, color = Rex.textDim, fontSize = 12.sp) }
                        }
                        if (onUnpin == null) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp), tint = Rex.textFaint)
                    }
                    if (onUnpin != null) {
                        IconButton(onClick = { onUnpin(row.pane.tab) }) {
                            Icon(Icons.Filled.PushPin, "Unpin ${row.title}", Modifier.size(18.dp), tint = Rex.accent)
                        }
                    }
                }
            }
        }
    }
}
