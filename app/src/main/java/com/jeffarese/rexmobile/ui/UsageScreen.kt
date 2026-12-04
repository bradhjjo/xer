package com.jeffarese.rexmobile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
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

internal val UsageAccount.isError get() = status == "error"

/** Pool accounts use their reported reset; other accounts use their limiting window. */
internal fun UsageAccount.out(now: Long): Boolean =
    !isError && if (profile != null || outUntil != null) {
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

/** Green while there is room, red once a window is all but gone; past its reset, a window shows as empty again. */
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

internal fun gaugeColor(percent: Int) = if (percent >= 90) Rex.error else Rex.done

/** Account and agent usage across configured hosts, using the Headroom ring layout. */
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
    val left = { a: UsageAccount -> a.binding(now)?.let { 100 - shown(it, now) } }

    usage.providers.forEach { provider ->
        val accounts = provider.accounts
        val hasError = !provider.error.isNullOrBlank()
        if (accounts.isEmpty() && !hasError) return@forEach

        SectionHeader(provider.title, provider.updatedAt?.let { "Updated ${ago(now - it)}" })
        provider.error?.takeIf { it.isNotBlank() }?.let { err ->
            Text(
                err, color = Rex.textDim, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        val pool = provider.id == "antigravity"
        if (pool && accounts.isNotEmpty()) {
            val next = accounts.firstOrNull { !it.out(now) && !it.isError }
            val text = next?.let { listOfNotNull(it.profile, it.label.ifBlank { null }).joinToString(" · ") } ?: run {
                val outAccounts = accounts.filter { it.out(now) }
                val outCount = outAccounts.size
                val errCount = accounts.count { it.isError }
                if (outCount == accounts.size) {
                    val allOut = when (outCount) {
                        1 -> "One account is out"
                        4 -> "All four are out"
                        else -> "All $outCount are out"
                    }
                    val earliest = outAccounts.mapNotNull { it.outUntil }.minOrNull()
                    if (earliest != null) "$allOut · first back in ${formatUntil(earliest - now)}" else allOut
                } else {
                    "$outCount out · $errCount need attention"
                }
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background((if (next != null) Rex.done else Rex.error).copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val label = when {
                    next != null -> "Next in pool"
                    accounts.any { it.isError } -> "Pool unavailable"
                    else -> "Pool empty"
                }
                Text(label, color = if (next != null) Rex.done else Rex.error, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(10.dp))
                Text(text, color = Rex.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
        } else if (!pool) {
            val activeAccounts = accounts.filter { it.active }
            val best = activeAccounts.ifEmpty { accounts }
                .mapNotNull { account -> left(account)?.let { account to it } }
                .maxByOrNull { (_, remaining) -> remaining }
            if (best != null && accounts.size > 1) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Rex.done.copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (activeAccounts.isEmpty()) "Most room (inactive)" else "Most room", color = Rex.done, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "${best.first.label} · ${best.second}% left", color = Rex.text, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        accounts.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { account ->
                    RingTile(provider.id, account, usage.agentsOf(account), now, Modifier.weight(1f)) {
                        detail = provider.id to account
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }

    if (usage.agents.isNotEmpty()) {
        SectionHeader("Agents", null)
        AgentTable(usage, now) { account ->
            val providerId = usage.providers.firstOrNull { p -> p.accounts.any { it.key == account.key } }?.id ?: "terminal"
            detail = providerId to account
        }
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
                        val back = account.outUntil?.let { formatUntil(it - now) }
                        Text(
                            when {
                                isOut && back != null -> "Out of quota · back in $back"
                                isOut -> "Out of quota"
                                else -> "Has quota (agy shows no percentage)"
                            },
                            color = if (isOut) Rex.error else Rex.done, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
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
private fun SectionHeader(title: String, detail: String?) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.Bottom) {
        Text(title, color = Rex.text, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.weight(1f))
        detail?.let { Text(it, color = Rex.textFaint, fontSize = 13.sp) }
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
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).height(height.dp).clip(RoundedCornerShape(50)).background(gaugeColor(percent)))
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

@Composable
private fun AgentTable(usage: MergedUsage, now: Long, onAccount: (UsageAccount) -> Unit) {
    val agentWidth = 114.dp
    val accountWeight = 1.4f
    UsageCard {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)) {
            Text("Agent", color = Rex.textFaint, fontSize = 12.sp, modifier = Modifier.width(agentWidth))
            Text("Active account", color = Rex.textFaint, fontSize = 12.sp, modifier = Modifier.weight(accountWeight))
            Text("Plan", color = Rex.textFaint, fontSize = 12.sp, modifier = Modifier.weight(0.6f), textAlign = TextAlign.End)
        }
        usage.agents.forEachIndexed { i, entry ->
            val account = usage.account(entry.agent.accountKey)
            if (i > 0) HorizontalDivider(color = Rex.divider, thickness = 0.5.dp, modifier = Modifier.padding(start = 16.dp))
            Row(
                Modifier.fillMaxWidth().then(if (account != null) Modifier.clickable { onAccount(account) } else Modifier)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.width(agentWidth), verticalAlignment = Alignment.CenterVertically) {
                    ProgramIcon(entry.agent.program, size = 22.dp)
                    Spacer(Modifier.width(8.dp))
                    Column {
                        if (usage.multiHost) {
                            Text(entry.hostLabel, color = Rex.textFaint, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(
                            entry.agent.name.ifBlank { entry.agent.program },
                            color = Rex.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(Modifier.weight(accountWeight), verticalAlignment = Alignment.CenterVertically) {
                    if (account != null) {
                        val warning = account.isError || account.out(now)
                        Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(if (warning) Rex.error else Color.Transparent))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            listOfNotNull(account.profile, account.label.ifBlank { null }).joinToString(" · ").ifEmpty { "—" },
                            color = Rex.textDim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text("—", color = Rex.textFaint, fontSize = 14.sp)
                    }
                }
                Text(
                    account?.plan.orEmpty(),
                    color = Rex.textDim, fontSize = 14.sp, modifier = Modifier.weight(0.6f), textAlign = TextAlign.End,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun UsageTileHeader(providerId: String, account: UsageAccount, agents: List<HostUsageAgent>) {
    val programs = if (providerId == "claude") listOf("claude") else
        agents.map { it.agent.program }.distinct().ifEmpty { listOf(providerId) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                programs.forEach { program ->
                    ProgramIcon(program, size = 18.dp, modifier = Modifier.testTag("usage-tile-icon:$program"))
                }
            }
            Spacer(Modifier.width(5.dp))
            Text(
                account.profile ?: account.plan.orEmpty(), color = Rex.textDim, fontSize = 12.sp,
                fontFamily = if (account.profile != null) Rex.mono else null,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (account.active) {
            Spacer(Modifier.width(4.dp))
            Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(Rex.unseen))
        }
    }
}

@Composable
private fun RingTile(providerId: String, account: UsageAccount, agents: List<HostUsageAgent>, now: Long, modifier: Modifier, onClick: () -> Unit) {
    if (account.profile != null) return PoolTile(providerId, account, agents, now, modifier, onClick)
    val error = account.isError
    val five = if (error) null else account.windows.find { it.id == "5h" }?.let { shown(it, now) }
    val credits = if (error || !account.creditsOnly) null else account.spend
    val week = if (error) null else account.windows.find { it.id == "7d" }?.let { shown(it, now) } ?: credits?.percent
    val binding = if (error) null else account.binding(now)?.let { shown(it, now) } ?: credits?.percent
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(Rex.surface).clickable(onClick = onClick).padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        UsageTileHeader(providerId, account, agents)
        Box(Modifier.padding(vertical = 8.dp).size(96.dp), contentAlignment = Alignment.Center) {
            Rings(week, five)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    binding?.let { "${100 - it}%" } ?: "—",
                    color = if (binding != null && binding >= 100) Rex.error else Rex.text, fontSize = 20.sp, fontFamily = Rex.mono, fontWeight = FontWeight.SemiBold,
                )
                Text("left", color = Rex.textFaint, fontSize = 11.sp, modifier = Modifier.alpha(if (binding != null) 1f else 0f))
            }
        }
        Text(account.label.ifBlank { "Account" }, color = Rex.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (error) {
            Text("Error", color = Rex.error, fontSize = 11.sp, fontFamily = Rex.mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            Text(
                credits?.text() ?: listOfNotNull(five?.let { "5h $it%" }, week?.let { "7d $it%" }).joinToString(" · ").ifEmpty { "Not seen yet" },
                color = Rex.textFaint, fontSize = 11.sp, fontFamily = Rex.mono,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The week outside, the five hours inside, each drawn around from the top as it fills. */
@Composable
private fun Rings(outer: Int?, inner: Int?, statusColor: Color? = null) {
    val track = Rex.surfaceHigh
    val o by animateFloatAsState((outer ?: 0) / 100f, Motion.size(), label = "Week ring")
    val i by animateFloatAsState((inner ?: 0) / 100f, Motion.size(), label = "5h ring")
    val oc = statusColor ?: gaugeColor(outer ?: 0)
    val ic = gaugeColor(inner ?: 0)
    Canvas(Modifier.fillMaxSize()) {
        val w = 7.dp.toPx()
        fun ring(inset: Float, fraction: Float, color: Color) {
            val topLeft = Offset(inset + w / 2, inset + w / 2)
            val s = Size(size.width - 2 * inset - w, size.height - 2 * inset - w)
            drawArc(track, 0f, 360f, false, topLeft, s, style = Stroke(w))
            if (fraction > 0f) drawArc(color, -90f, 360f * fraction, false, topLeft, s, style = Stroke(w, cap = StrokeCap.Round))
        }
        ring(0f, if (statusColor != null) 1f else o, oc)
        if (statusColor == null) ring(w + 3.dp.toPx(), i, ic)
    }
}

/** An agy profile: a full ring, green while it has quota and red until it comes back, as agy reports no percentage. */
@Composable
private fun PoolTile(providerId: String, account: UsageAccount, agents: List<HostUsageAgent>, now: Long, modifier: Modifier, onClick: () -> Unit) {
    val error = account.isError
    val out = account.out(now)
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(Rex.surface).clickable(onClick = onClick).padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        UsageTileHeader(providerId, account, agents)
        Box(Modifier.padding(vertical = 8.dp).size(96.dp), contentAlignment = Alignment.Center) {
            if (error) {
                Rings(null, null)
                Text("—", color = Rex.text, fontSize = 20.sp, fontFamily = Rex.mono, fontWeight = FontWeight.SemiBold)
            } else {
                Rings(if (out) 100 else 0, null, statusColor = if (out) Rex.error else Rex.done)
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (out) "Out" else "OK", color = if (out) Rex.error else Rex.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (out) account.outUntil?.let { formatUntil(it - now) }.orEmpty() else "quota",
                        color = Rex.textFaint, fontSize = 11.sp, fontFamily = Rex.mono,
                        modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 1,
                    )
                }
            }
        }
        Text(account.label.ifBlank { "Account" }, color = Rex.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            when {
                error -> "Error"
                account.active -> "Signed in now"
                account.seenAt != null -> "Seen ${ago(now - account.seenAt)}"
                else -> "Not seen yet"
            },
            color = if (error) Rex.error else Rex.textFaint, fontSize = 11.sp, fontFamily = Rex.mono,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
