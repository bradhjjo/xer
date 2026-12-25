package com.jeffarese.rexmobile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.model.HostState
import com.jeffarese.rexmobile.rex.SessionSummary
import kotlin.math.abs
import kotlin.math.min

/** How much further apart two hosts' pages are than two sessions', with the next host's name between them. */
internal val HOST_GAP = 72.dp
/** How far across the overview a slow swipe goes before it changes the session. */
internal const val SESSION_SWIPE = 0.28f
/** How far up or down it a slow swipe goes before it changes the host. */
internal const val HOST_SWIPE = 0.2f
/** Past the first or last host, the page gives this much of the finger's way. */
private const val END_RESISTANCE = 0.22f

/** A page of the tab overview: a session of a host, or a host with none to show. */
internal class OverviewPage(val host: HostConnection, val state: HostState, val session: SessionSummary?) {
    val key = "${host.id}/${session?.sessionId.orEmpty()}"
}

/** Every host's sessions in Home's order, so the page after a host's last session is the next host's first. */
internal fun overviewPages(hosts: List<Pair<HostConnection, HostState>>): List<OverviewPage> = hosts.flatMap { (host, state) ->
    if (state.sessions.isEmpty()) listOf(OverviewPage(host, state, null)) else state.sessions.map { OverviewPage(host, state, it) }
}

/** The page of [hostId] to show: [sessionId]'s, or its first if that session has gone; -1 if the host has. */
internal fun overviewPageOf(pages: List<OverviewPage>, hostId: String, sessionId: String?): Int =
    pages.indexOfFirst { it.host.id == hostId && it.session?.sessionId == sessionId }
        .takeIf { it >= 0 && sessionId != null } ?: pages.indexOfFirst { it.host.id == hostId }

/** 1 to go to the next host, -1 to the one before, 0 to stay: a fling goes its own way, a slow release by distance. */
internal fun hostSwipeStep(distance: Float, velocity: Float, height: Float, fling: Float): Int {
    val way = if (distance < 0f) 1 else -1
    return when {
        distance == 0f || height <= 0f -> 0
        abs(velocity) > fling -> if ((velocity < 0f) == (distance < 0f)) way else 0
        abs(distance) > height * HOST_SWIPE -> way
        else -> 0
    }
}

/** How far pages of two hosts are pushed apart when [fraction] of the way from one to the other: all of it but near the ends. */
internal fun hostGapOpen(fraction: Float): Float = min(1f, 5f * min(fraction, 1f - fraction)).coerceAtLeast(0f)

/** The overview's page being pulled up or down to another host. */
internal class HostPull {
    /** Where the page is, down from its place, in pixels. */
    var offset by mutableFloatStateOf(0f)
        private set
    /** The way being pulled: 1 to the next host, -1 to the one before, 0 when not. */
    val step by derivedStateOf { if (offset < 0f) 1 else if (offset > 0f) -1 else 0 }
    /** Set while the page moves by itself, when it takes no new pull. */
    var settling by mutableStateOf(false)
        private set

    fun drag(distance: Float, hasNext: Boolean, hasPrevious: Boolean) {
        val open = if (distance < 0f) hasNext else hasPrevious
        offset = if (open) distance else distance * END_RESISTANCE
    }

    /** Moves the page to [target], then calls [landed] in the same snapshot as it goes back to its place. */
    suspend fun settle(target: Float, landed: () -> Unit) {
        settling = true
        try {
            Animatable(offset).animateTo(target, tween(Motion.SLIDE_MS, easing = FastOutSlowInEasing)) { offset = value }
        } finally {
            if (target != 0f) landed()
            offset = 0f
            settling = false
        }
    }
}

/**
 * Pulls the overview to the host before or after. Only a swipe that starts with the tabs already scrolled to that
 * end does, so scrolling a long page doesn't run on into another host. It takes the touch before the tabs see it,
 * and leaves sideways swipes and taps to them.
 */
internal fun Modifier.pullForHost(
    enabled: () -> Boolean,
    canScroll: (forward: Boolean) -> Boolean,
    onDrag: (Float) -> Unit,
    onRelease: (velocity: Float) -> Unit,
): Modifier = composed {
    val takes by rememberUpdatedState(enabled)
    val scrolls by rememberUpdatedState(canScroll)
    val drag by rememberUpdatedState(onDrag)
    val release by rememberUpdatedState(onRelease)
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!takes()) return@awaitEachGesture
            val atEnd = !scrolls(true)
            val atStart = !scrolls(false)
            val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
            var start = 0f
            var pulling = false
            var velocity = 0f
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.singleOrNull()?.takeIf { it.id == down.id } ?: break
                    val travel = change.position - down.position
                    if (!change.pressed) {
                        if (pulling) {
                            change.consume()
                            velocity = tracker.calculateVelocity().y
                        }
                        break
                    }
                    tracker.addPosition(change.uptimeMillis, change.position)
                    if (!pulling) {
                        if (change.isConsumed) break
                        val slop = viewConfiguration.touchSlop
                        if (abs(travel.x) > slop && abs(travel.x) >= abs(travel.y)) break
                        if (abs(travel.y) <= slop) continue
                        if (!takes() || !(if (travel.y < 0f) atEnd else atStart)) break
                        pulling = true
                        // From where it was taken, so the page doesn't jump by the slop.
                        start = if (travel.y < 0f) -slop else slop
                    }
                    change.consume()
                    // Back past where it began, it stops there rather than pull the other way.
                    val distance = travel.y - start
                    drag(if (start < 0f) distance.coerceAtMost(0f) else distance.coerceAtLeast(0f))
                }
            } finally {
                if (pulling) release(velocity)
            }
        }
    }
}

/** The next host's name between its page and this one's, lit once letting go would go there. */
@Composable
internal fun HostSeam(name: String, ready: Boolean, upright: Boolean, modifier: Modifier = Modifier) {
    val ink = if (ready) Rex.palette.onAccent else Rex.text
    Row(
        modifier.clearAndSetSemantics {}.then(if (upright) Modifier.turnedDown() else Modifier)
            .clip(CircleShape).background(if (ready) Rex.accent else Rex.surfaceHigh)
            .height(48.dp).widthIn(min = 200.dp, max = 300.dp).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Computer, null, Modifier.size(20.dp), tint = ink)
        Text(name, color = ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Lays a row out reading downward, a quarter turn from its own way. */
private fun Modifier.turnedDown() = layout { measurable, constraints ->
    val row = measurable.measure(constraints.copy(
        minWidth = 0, maxWidth = constraints.maxHeight, minHeight = 0, maxHeight = constraints.maxWidth))
    layout(row.height, row.width) {
        row.placeWithLayer((row.height - row.width) / 2, (row.width - row.height) / 2) { rotationZ = 90f }
    }
}

/** Which of [count] hosts this is, up the side the way they're swiped through. */
@Composable
internal fun HostRail(count: Int, selected: Int, modifier: Modifier = Modifier) {
    Column(modifier.clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { i ->
            Box(Modifier.width(4.dp).height(if (i == selected) 26.dp else 10.dp)
                .background(if (i == selected) Rex.text else Rex.textFaint.copy(alpha = .6f), CircleShape))
        }
    }
}

/** More dots than this don't fit a phone, so only the host's own are shown. */
private const val MAX_DOTS = 20

/** A dot for each session, the hosts' in groups, since the pages run on from one host to the next. */
@Composable
internal fun OverviewDots(pages: List<OverviewPage>, selected: OverviewPage, modifier: Modifier = Modifier) {
    val groups = pages.groupBy { it.host.id }.values
    val shown = if (pages.size <= MAX_DOTS) groups else groups.filter { it.first().host.id == selected.host.id }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        shown.forEach { group ->
            val own = group.first().host.id == selected.host.id
            Row(
                Modifier.background(if (own && shown.size > 1) Rex.surfaceHigh else Color.Transparent, CircleShape)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                group.forEach { Box(Modifier.size(6.dp).background(if (it.key == selected.key) Rex.text else Rex.textFaint, CircleShape)) }
            }
        }
    }
}
