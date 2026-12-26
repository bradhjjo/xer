package com.jeffarese.rexmobile.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeffarese.rexmobile.chat.MergedUsage
import com.jeffarese.rexmobile.chat.UsageAccount
import com.jeffarese.rexmobile.model.AppModel
import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.agentProgramOf
import kotlinx.coroutines.delay

/** What the top bar's gauge shows for one agent's account. */
internal data class AgentGauge(
    /** The 7-day window used, outside; for an agy profile without figures, 100 while it is out of quota. */
    val outer: Int?,
    /** The 5-hour window used, inside. */
    val inner: Int?,
    /** The middle: used percent of the window that runs out first, or the agy profile. */
    val center: String,
    /** Red: the account can't run now. */
    val out: Boolean,
    /** An agy profile known only to have quota or not. */
    val pool: Boolean,
    val description: String,
)

/** The sidecar's agent id for a pane's program, or null for one it reports no usage for. */
internal fun usageAgentId(program: String): String? = agentProgramOf(program)?.usageId

private fun providerOf(agent: String) = when (agent) {
    "claude" -> "claude"
    "antigravity" -> "antigravity"
    else -> "codex"
}

/**
 * The gauge for [program] on [hostId]: the account that host says the agent signs in with, or else the
 * provider's active account. Null when there is nothing to show, so the bar leaves it out.
 * agy limits its Gemini and other models apart: [modelName] picks which, or else the first, its own.
 */
internal fun agentGauge(usage: MergedUsage?, hostId: String, program: String, now: Long, modelName: String? = null): AgentGauge? {
    usage ?: return null
    val agent = usageAgentId(program) ?: return null
    val account = usage.agents.firstOrNull { it.hostId == hostId && it.agent.program == agent }
        ?.agent?.accountKey?.let(usage::account)
        ?: usage.providers.firstOrNull { it.id == providerOf(agent) }?.accounts?.firstOrNull { it.active }
        ?: return null
    if (account.isError) return null
    val name = account.label.ifBlank { account.profile ?: "account" }
    val groups = account.groups
    if (groups.isEmpty() && (account.profile != null || agent == "antigravity")) {
        val out = account.out(now)
        val profile = account.profile.orEmpty()
        val short = when {
            profile == "main" -> "M"
            profile.startsWith("sub") -> profile.removePrefix("sub").ifEmpty { "S" }
            else -> profile.take(1).uppercase().ifEmpty { "•" }
        }
        val until = account.outUntil?.takeIf { out }?.let { " for ${formatUntil(it - now)}" }.orEmpty()
        return AgentGauge(if (out) 100 else 0, null, short, out, pool = true,
            "Usage: ${profile.ifEmpty { name }} ${if (out) "out of quota$until" else "has quota"}")
    }
    val family = modelName?.substringBefore(' ')?.takeIf { it.isNotBlank() }
    val group = family?.let { groups.keys.firstOrNull { name -> name.contains(it, ignoreCase = true) } } ?: groups.keys.firstOrNull()
    val shownWindows = groups[group] ?: account.windows
    val five = shownWindows.find { it.id == "5h" }?.let { shown(it, now) }
    val week = shownWindows.find { it.id == "7d" }?.let { shown(it, now) }
    val binding = shownWindows.maxOfOrNull { shown(it, now) } ?: return null
    val windows = listOfNotNull(five?.let { "5 hours $it% used" }, week?.let { "7 days $it% used" }).joinToString(", ")
    return AgentGauge(week, five, "$binding", binding >= 100, pool = false,
        "Usage: $binding% used on $name${group?.let { " for $it" }.orEmpty()}. $windows")
}

/** Keeps the usage feed fresh while a terminal shows its gauge: about once a minute, from the sidecar's cache. */
@Composable
internal fun KeepUsageFresh(model: AppModel, active: Boolean) {
    val hosts by model.hostStore.hosts.collectOnMain()
    val states by model.hostStates.collectOnMain()
    val ready = states.map { (connection, state) ->
        connection.id to (state.status == ConnStatus.ONLINE && state.sessions.isNotEmpty())
    }
    LaunchedEffect(hosts, active, ready) {
        if (!active || hosts.isEmpty()) return@LaunchedEffect
        var first = true
        while (true) {
            val state = model.usageFeed.state.value
            val age = state.lastSuccessAt?.let { System.currentTimeMillis() - it } ?: Long.MAX_VALUE
            if (!state.loading && (first || age >= USAGE_FRESH_MS)) model.usageFeed.load(hosts)
            first = false
            delay(USAGE_FRESH_MS)
        }
    }
}

private const val USAGE_FRESH_MS = 60_000L

/** The gauge for [program] on [hostId], or null; it reads the time every 15 seconds so resets show. */
@Composable
internal fun rememberAgentGauge(model: AppModel, hostId: String?, program: String, modelName: String? = null): AgentGauge? {
    val feed by model.usageFeed.state.collectOnMain()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            now = System.currentTimeMillis()
        }
    }
    return hostId?.let { agentGauge(feed.usage, it, program, now, modelName) }
}

/** A round button with the week ring outside, the five hours inside, and used percent in the middle. */
@Composable
internal fun UsageGaugeButton(gauge: AgentGauge, onClick: () -> Unit, size: Dp = 40.dp, background: Color = Rex.surfaceHigh, shape: Shape = CircleShape, segmented: Boolean = false, cellOffset: Dp = 0.dp) {
    val label: @Composable () -> Unit = {
        Box(
            Modifier.offset(x = cellOffset).size(size, if (segmented) HeaderCellHeight else size).background(background, shape).semantics { contentDescription = gauge.description },
            contentAlignment = Alignment.Center,
        ) {
            if (segmented) HeaderGaugeRing(gauge, Modifier.offset(x = 1.8.dp, y = (-0.3).dp).size(28.7.dp))
            else GaugeRings(gauge, Modifier.size(size - 6.dp))
            val redCenter = gauge.out || (!gauge.pool && (gauge.center.toIntOrNull() ?: 0) >= USAGE_RED_PERCENT)
            Text(
                gauge.center, Modifier.offset(x = if (segmented) 1.8.dp else 0.dp), color = if (redCenter) Rex.error else Rex.text,
                fontSize = if (!segmented && gauge.center.length > 2) 9.sp else 11.sp,
                fontFamily = if (segmented) ChatLook.font else Rex.mono,
                fontWeight = if (segmented) FontWeight.Medium else FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
    if (segmented) Box(Modifier.size(48.dp).roundClickable(gauge.description, onClick = onClick),
        contentAlignment = Alignment.Center) { label() }
    else IconButton(onClick = onClick, modifier = Modifier.size(size + 8.dp)) { label() }
}

@Composable
private fun GaugeRings(gauge: AgentGauge, modifier: Modifier) {
    val track = Rex.bg.copy(alpha = 0.55f)
    val o by animateFloatAsState((gauge.outer ?: 0) / 100f, Motion.size(), label = "Week gauge")
    val i by animateFloatAsState((gauge.inner ?: 0) / 100f, Motion.size(), label = "5h gauge")
    val outerColor = if (gauge.pool) (if (gauge.out) Rex.error else Rex.done) else gaugeColor(gauge.outer ?: 0)
    val innerColor = gaugeColor(gauge.inner ?: 0)
    Canvas(modifier) {
        val w = 2.5.dp.toPx()
        drawUsageRing(if (gauge.pool) 1f else o, outerColor, track, w, 0f)
        if (!gauge.pool) drawUsageRing(i, innerColor, track, w, w + 1.5.dp.toPx())
    }
}

@Composable
private fun HeaderGaugeRing(gauge: AgentGauge, modifier: Modifier) {
    val used = if (gauge.out) 100 else gauge.center.toIntOrNull() ?: gauge.inner ?: gauge.outer ?: 0
    val fraction by animateFloatAsState(used.coerceIn(0, 100) / 100f, Motion.size(), label = "Chat usage")
    val color = when {
        used >= USAGE_RED_PERCENT -> ChatLook.error
        used >= 75 -> ChatLook.warning
        else -> ChatLook.usageRing
    }
    Canvas(modifier) {
        val width = 2.4.dp.toPx()
        val start = Offset(width / 2, width / 2)
        val diameter = Size(size.width - width, size.height - width)
        val stroke = Stroke(width, cap = StrokeCap.Round)
        val sweep = 360f * fraction
        // Leave room for the two round caps and keep the remaining track visible near 100%.
        val gap = minOf(22f, (360f - sweep) / 3f)
        val track = ChatLook.icon.copy(alpha = 0.38f)
        when {
            sweep == 0f -> drawCircle(track, diameter.width / 2, style = stroke)
            sweep == 360f -> drawCircle(color, diameter.width / 2, style = stroke)
            else -> {
                drawArc(track, -90f + sweep + gap, 360f - sweep - 2 * gap, false, start, diameter, style = stroke)
                drawArc(color, -90f, sweep, false, start, diameter, style = stroke)
            }
        }
    }
}
