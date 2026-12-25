package com.jeffarese.rexmobile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.chat.HostUsageAgent
import com.jeffarese.rexmobile.chat.MergedUsage
import com.jeffarese.rexmobile.chat.UsageAccount
import com.jeffarese.rexmobile.chat.UsageSpend
import com.jeffarese.rexmobile.chat.UsageWindow
import com.jeffarese.rexmobile.model.AppModel
import kotlinx.coroutines.delay

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR
/** Younger figures count as current, so their age is left out. */
private const val STALE = 5 * MIN

internal val UsageAccount.isError get() = status == "error"

/** An agy profile's limits by the models they cover, or empty when only its pool state is known. */
internal val UsageAccount.groups: Map<String, List<UsageWindow>>
    get() = windows.filter { it.group != null }.groupBy { it.group!! }

/** When every group of an agy profile is out, the time until the first is back; else its reported reset. */
internal fun UsageAccount.backAt(now: Long): Long? {
    val groups = groups.values.ifEmpty { return outUntil }
    return groups.mapNotNull { group ->
        val full = group.filter { shown(it, now) >= 100 }.map { it.resetsAt }
        if (null in full) null else full.filterNotNull().maxOrNull()
    }.minOrNull()
}

/** Pool accounts are out when all their model groups are, or by their reported reset; others by their limiting window. */
internal fun UsageAccount.out(now: Long): Boolean =
    !isError && if (groups.isNotEmpty()) {
        groups.values.all { group -> group.any { shown(it, now) >= 100 } }
    } else if (profile != null || outUntil != null) {
        outUntil?.let { it > now } == true
    } else {
        binding(now)?.let { shown(it, now) >= 100 } ?: (creditsOnly && spend?.percent?.let { it >= 100 } == true)
    }

/** An account with credits and no plan windows, such as an enterprise seat: its credits are its only limit. */
internal val UsageAccount.creditsOnly get() = windows.isEmpty() && spend != null

private fun amount(value: Double): String =
    if (value == Math.floor(value) && value < 1e12) value.toLong().toString() else String.format(java.util.Locale.US, "%.2f", value)

/** "0 of 16 credits spent", as the Claude app puts it; money shows its currency. */
internal fun UsageSpend.text(): String {
    val name = if (unit == "credits") "credits" else unit
    return if (limit == null) "${amount(used)} $name spent" else "${amount(used)} of ${amount(limit)} $name spent"
}

/** Past its reset, a window shows as empty again. */
internal fun shown(w: UsageWindow, now: Long): Int =
    if (w.resetsAt != null && w.resetsAt <= now) 0 else w.usedPercent.coerceIn(0, 100)

/** The window that runs out first, which is the one that stops the account. */
internal fun UsageAccount.binding(now: Long): UsageWindow? =
    if (isError) null else windows.maxByOrNull { shown(it, now) }

internal fun formatUntil(ms: Long): String {
    if (ms <= 0) return "now"
    val minutes = ms / MIN + if (ms % MIN == 0L) 0 else 1
    val hours = minutes / 60
    val days = hours / 24
    return when {
        days > 0 -> "${days}d ${hours % 24}h"
        hours > 0 -> if (minutes % 60 == 0L) "${hours}h" else "${hours}h ${minutes % 60}m"
        else -> "${minutes}m"
    }
}

private fun ago(ms: Long): String = when {
    ms < MIN -> "just now"
    ms < HOUR -> "${ms / MIN}m ago"
    ms < DAY -> "${ms / HOUR}h ago"
    else -> "${ms / DAY}d ago"
}

internal const val USAGE_RED_PERCENT = 80

internal fun gaugeColor(percent: Int) = when {
    percent >= USAGE_RED_PERCENT -> Rex.error
    percent >= 50 -> Rex.usageWarn
    else -> Rex.done
}

/** Account usage across configured hosts, a row an account, so that all of it fits one page. */
@Composable
fun UsagePage(model: AppModel, onBack: () -> Unit) {
    val hosts by model.hostStore.hosts.collectOnMain()
    val feedState by model.usageFeed.state.collectOnMain()
    var loadSeq by remember { mutableIntStateOf(0) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            now = System.currentTimeMillis()
        }
    }
    LaunchedEffect(hosts, loadSeq) {
        now = System.currentTimeMillis()
        model.usageFeed.load(hosts, refresh = loadSeq > 0)
        now = System.currentTimeMillis()
    }

    val spin = remember { Animatable(0f) }
    LaunchedEffect(feedState.loading) {
        if (feedState.loading) {
            while (true) {
                spin.animateTo(spin.value + 360f, tween(700, easing = LinearEasing))
            }
        } else if (spin.value % 360f != 0f) {
            val target = ((spin.value / 360f).toInt() + 1) * 360f
            spin.animateTo(target, tween(Motion.SIZE_MS, easing = FastOutSlowInEasing))
            spin.snapTo(0f)
        }
    }

    Column(Modifier.fillMaxSize().background(Rex.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Rex.text) }
            Text("Usage", style = MaterialTheme.typography.titleLarge, color = Rex.text, modifier = Modifier.weight(1f))
            IconButton(onClick = { loadSeq++ }, enabled = !feedState.loading) {
                Icon(
                    Icons.Outlined.Refresh, "Refresh", tint = Rex.textDim,
                    modifier = Modifier.graphicsLayer { rotationZ = spin.value },
                )
            }
        }

        val usage = feedState.usage
        when {
            usage != null -> {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (feedState.error != null) {
                        feedState.lastSuccessAt?.let { lastSuccessAt ->
                            val age = now - lastSuccessAt
                            val ageText = if (age < MIN) "moments ago" else ago(age)
                            Text(
                                "Couldn't refresh · showing data from $ageText",
                                color = Rex.textDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            )
                        }
                    }
                    feedState.protocolWarning?.let { warning ->
                        Text(warning, color = Rex.textDim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
                    }
                    HeadroomContent(usage, now)
                }
            }
            feedState.loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Rex.accent)
                }
            }
            feedState.error != null -> {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(feedState.error!!, color = Rex.textDim, fontSize = 14.sp, textAlign = TextAlign.Center)
                        TextButton(onClick = { loadSeq++ }) { Text("Retry", color = Rex.accent) }
                    }
                }
            }
            else -> Spacer(Modifier.fillMaxSize())
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HeadroomContent(usage: MergedUsage, now: Long) {
    var detail by remember { mutableStateOf<Pair<String, UsageAccount>?>(null) }

    usage.providers.forEach { provider ->
        val accounts = provider.accounts
        val hasError = !provider.error.isNullOrBlank()
        if (accounts.isEmpty() && !hasError) return@forEach

        SectionHeader(provider.id, provider.title,
            provider.updatedAt?.let { now - it }?.takeIf { it >= STALE }?.let { "Updated ${ago(it)}" })
        provider.error?.takeIf { it.isNotBlank() }?.let { err ->
            Text(
                err, color = Rex.textDim, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        if (accounts.isEmpty()) return@forEach

        val next = if (provider.id == "antigravity") accounts.firstOrNull { !it.out(now) && !it.isError } else null
        // The dot tells the account in use from the others, so it says nothing when every account is in use.
        val markActive = accounts.any { !it.active }
        UsageCard {
            accounts.forEachIndexed { i, account ->
                if (i > 0) HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 14.dp))
                AccountRow(provider.id, account, usage.agentsOf(account), now, markActive, next = account === next) {
                    detail = provider.id to account
                }
            }
        }
    }

    val unlinked = usage.agents.filter { usage.account(it.agent.accountKey) == null }
    if (unlinked.isNotEmpty()) {
        Text(
            "No account known: " + unlinked.joinToString(" · ") { entry ->
                val name = entry.agent.name.ifBlank { entry.agent.program }
                if (usage.multiHost) "${entry.hostLabel}: $name" else name
            },
            color = Rex.textDim, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
    } else if (usage.providers.all { it.accounts.isEmpty() && it.error.isNullOrBlank() }) {
        Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
            Text("No usage data yet", color = Rex.textDim, fontSize = 14.sp)
        }
    }

    detail?.let { (providerId, selected) ->
        val account = usage.account(selected.key) ?: selected
        ModalBottomSheet(onDismissRequest = { detail = null }, containerColor = Rex.surface) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProgramIcon(providerId, size = 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(account.label.ifBlank { "Account" }, color = Rex.text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                        account.plan?.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = Rex.textDim, fontSize = 14.sp)
                        }
                    }
                    if (account.active) ActiveBadge()
                }
                Box(Modifier.padding(start = 68.dp, top = 8.dp, bottom = 8.dp)) {
                    AgentChips(usage.agentsOf(account), usage.multiHost)
                }
                if (account.isError || !account.error.isNullOrBlank()) {
                    Text(
                        account.error?.takeIf { it.isNotBlank() } ?: "Account error",
                        color = Rex.error, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                if (account.profile != null) {
                    if (!account.isError) {
                        val isOut = account.out(now)
                        val back = account.backAt(now)?.let { formatUntil(it - now) }
                        if (isOut || account.groups.isEmpty()) Text(
                            when {
                                isOut && back != null -> "Out of quota · back in $back"
                                isOut -> "Out of quota"
                                else -> "Has quota (agy shows no percentage)"
                            },
                            color = if (isOut) Rex.error else Rex.done, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                        account.groups.forEach { (group, windows) ->
                            Text(group, color = Rex.text, fontSize = 14.sp, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
                            windows.forEach { WindowRow(it.id, it, now) }
                        }
                    }
                    Text("Pool profile ${account.profile} · used in order main → sub1 → sub2 → sub3", color = Rex.textDim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
                } else {
                    if (!account.creditsOnly) {
                        WindowRow("5h", account.windows.find { it.id == "5h" }, now)
                        WindowRow("7d", account.windows.find { it.id == "7d" }, now)
                    }
                    account.spend?.let { SpendRow(it) }
                }
                val seenText = when {
                    account.active -> "Signed in now"
                    account.seenAt != null -> "Last seen ${ago(now - account.seenAt)}"
                    else -> "Not seen yet"
                }
                Text(seenText, color = Rex.textFaint, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
            }
        }
    }
}

@Composable
private fun UsageCard(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Rex.surface), content = content)
}

@Composable
private fun SectionHeader(providerId: String, title: String, detail: String?) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        ProgramIcon(providerId, size = 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(title, color = Rex.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
        detail?.let { Text(it, color = Rex.textFaint, fontSize = 12.sp) }
    }
}

@Composable
private fun ActiveBadge() {
    Text(
        "Active", color = Rex.unseen, fontSize = 12.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Rex.unseen.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

@Composable
private fun Bar(percent: Int?, modifier: Modifier = Modifier, height: Int = 8) {
    val fraction by animateFloatAsState((percent ?: 0) / 100f, Motion.size(), label = "Usage bar")
    Box(modifier.height(height.dp).clip(RoundedCornerShape(50)).background(Rex.surfaceHigh)) {
        if (percent != null && percent > 0) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).height(height.dp).clip(RoundedCornerShape(50)).background(if (percent < 50) ChatLook.usageRing else gaugeColor(percent)))
        }
    }
}

@Composable
private fun WindowRow(label: String, window: UsageWindow?, now: Long) {
    val percent = window?.let { shown(it, now) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Rex.textDim, fontSize = 15.sp, modifier = Modifier.width(34.dp))
            Bar(percent, Modifier.weight(1f))
            Text(
                percent?.let { "$it%" } ?: "—", color = Rex.text, fontSize = 15.sp, fontFamily = Rex.mono,
                modifier = Modifier.width(56.dp), textAlign = TextAlign.End,
            )
        }
        val resetsAt = window?.resetsAt
        if (resetsAt != null) {
            Text(
                if (resetsAt <= now) "Reset (last seen before it)" else "Resets in ${formatUntil(resetsAt - now)}",
                color = Rex.textFaint, fontSize = 13.sp, modifier = Modifier.padding(start = 34.dp, top = 2.dp),
            )
        }
    }
}

/** The account's monthly usage credits, as Settings › Usage › Credits shows them in the Claude app. */
@Composable
private fun SpendRow(spend: UsageSpend) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Credits", color = Rex.textDim, fontSize = 15.sp, modifier = Modifier.width(64.dp))
            Bar(spend.percent, Modifier.weight(1f))
            Text(
                spend.percent?.let { "$it%" } ?: "—", color = Rex.text, fontSize = 15.sp, fontFamily = Rex.mono,
                modifier = Modifier.width(56.dp), textAlign = TextAlign.End,
            )
        }
        Text(
            "${spend.text()} this month", color = Rex.textFaint, fontSize = 13.sp,
            modifier = Modifier.padding(start = 64.dp, top = 2.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentChips(agents: List<HostUsageAgent>, multiHost: Boolean) {
    if (agents.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        agents.forEach { entry ->
            val label = entry.agent.name.ifBlank { entry.agent.program }
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(Rex.surfaceHigh).padding(start = 3.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProgramIcon(entry.agent.program, size = 18.dp)
                Spacer(Modifier.width(5.dp))
                Text(if (multiHost) "${entry.hostLabel} · $label" else label, color = Rex.textDim, fontSize = 12.sp)
            }
        }
    }
}

/** One account: who it is, then how full its limits are and when they reset. Tapping it opens the details. */
@Composable
private fun AccountRow(
    providerId: String, account: UsageAccount, agents: List<HostUsageAgent>, now: Long,
    markActive: Boolean, next: Boolean, onClick: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = if (account.groups.isEmpty()) 9.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                account.profile?.let {
                    Text(it, color = Rex.textDim, fontSize = 12.sp, fontFamily = Rex.mono, maxLines = 1, modifier = Modifier.padding(end = 10.dp).widthIn(min = 30.dp))
                }
                Text(
                    account.label.ifBlank { "Account" }, color = Rex.text, fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (markActive && account.active) {
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(Rex.unseen).semantics { contentDescription = "Active" })
                }
            }
            // Several agents share the Codex accounts; the other providers have one agent, which the header shows.
            if (providerId != "claude" && account.profile == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    agents.map { it.agent.program }.distinct().forEach { program ->
                        ProgramIcon(program, size = 16.dp, modifier = Modifier.testTag("usage-agent:$program"))
                    }
                }
            }
            if (account.profile != null) PoolStatus(account, next, now)
            else account.plan?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Rex.textDim, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
            }
        }
        if (account.isError) {
            Text(
                account.error?.takeIf { it.isNotBlank() } ?: "Account error",
                color = Rex.error, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        } else if (account.groups.isNotEmpty()) {
            // A meter a group, for the window that runs out first; the details have the others.
            val meters = @Composable { modifier: Modifier ->
                account.groups.forEach { (group, windows) ->
                    val window = windows.maxBy { shown(it, now) }
                    val percent = shown(window, now)
                    // "resets" would be cut off beside a group's name and "100%".
                    val verb = if (percent >= 100) "back" else "resets"
                    Meter(
                        group.substringBefore(' '), percent,
                        window.resetsAt?.takeIf { it > now }?.let { "$verb ${formatUntil(it - now)}" }, modifier,
                    )
                }
            }
            if (LocalDensity.current.fontScale > 1.1f) meters(Modifier.fillMaxWidth())
            else Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) { meters(Modifier.weight(1f)) }
        } else if (account.profile == null) {
            val spend = account.spend?.takeIf { account.creditsOnly }
            when {
                spend != null -> Meter("Credits", spend.percent, spend.text(), Modifier.fillMaxWidth())
                account.windows.isEmpty() -> Text("Not seen yet", color = Rex.textFaint, fontSize = 12.sp)
                account.windows.none { it.id == "5h" || it.id == "7d" } -> account.binding(now)?.let { window ->
                    Meter(
                        window.id, shown(window, now),
                        window.resetsAt?.takeIf { it > now }?.let { "resets ${formatUntil(it - now)}" }, Modifier.fillMaxWidth(),
                    )
                }
                else -> {
                    val window = @Composable { id: String, modifier: Modifier ->
                        val window = account.windows.find { it.id == id }
                        Meter(
                            id, window?.let { shown(it, now) },
                            window?.resetsAt?.takeIf { it > now }?.let { "resets ${formatUntil(it - now)}" }, modifier,
                        )
                    }
                    // Side by side, large text would cut the resets off.
                    if (LocalDensity.current.fontScale > 1.1f) {
                        window("5h", Modifier.fillMaxWidth())
                        window("7d", Modifier.fillMaxWidth())
                    } else Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        window("5h", Modifier.weight(1f))
                        window("7d", Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** Where an agy profile stands in the pool: next to be used, or out and when it comes back. */
@Composable
private fun PoolStatus(account: UsageAccount, next: Boolean, now: Long) {
    val out = account.out(now)
    val text = when {
        account.isError -> "Error"
        out -> account.backAt(now)?.let { "Out · ${formatUntil(it - now)}" } ?: "Out"
        next -> "Next"
        account.groups.isNotEmpty() -> return
        else -> "OK"
    }
    Text(
        text, color = if (out || account.isError) Rex.error else if (next) Rex.done else Rex.textDim, fontSize = 12.sp,
        fontWeight = if (next) FontWeight.SemiBold else null, maxLines = 1,
    )
}

/** A limit's name, how much of it is used and [note], over its bar. */
@Composable
private fun Meter(label: String, percent: Int?, note: String?, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Rex.textDim, fontSize = 12.sp, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            Text(
                percent?.let { "$it%" } ?: "—", color = if (percent != null && percent >= 100) Rex.error else Rex.text,
                fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            )
            Text(
                note.orEmpty(), color = Rex.textFaint, fontSize = 11.sp, textAlign = TextAlign.End,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 6.dp),
            )
        }
        Bar(percent, Modifier.fillMaxWidth(), height = 5)
    }
}
