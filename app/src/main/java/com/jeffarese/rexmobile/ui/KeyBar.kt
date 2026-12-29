package com.jeffarese.rexmobile.ui

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardHide
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private data class BarKey(
    val label: String,
    val code: Int? = null,
    val text: String? = null,
    val repeat: Boolean = false,
    val shift: Boolean = false,
    val description: String? = null,
    val modifier: StickyKey? = null,
    val paste: Boolean = false,
    /** What Settings saves it as: the label, which hidden keys were always saved under. */
    val id: String = label,
)

private val SHIFT_TAB = BarKey("⇧⇥", KeyEvent.KEYCODE_TAB, shift = true, description = "Shift Tab")

/**
 * Every key, in the bar's own order. What stops a program comes first, as the first two stay put;
 * then the keys that move around menus and lists, so a phone-width bar shows them without scrolling.
 */
private val ALL_KEYS = listOf(
    BarKey("esc", KeyEvent.KEYCODE_ESCAPE, description = "Escape"),
    BarKey("^C", text = "\u0003", description = "Control C"),
    BarKey("end", KeyEvent.KEYCODE_MOVE_END),
    BarKey("↑", KeyEvent.KEYCODE_DPAD_UP, repeat = true, description = "Up"),
    BarKey("↓", KeyEvent.KEYCODE_DPAD_DOWN, repeat = true, description = "Down"),
    BarKey("home", KeyEvent.KEYCODE_MOVE_HOME),
    BarKey("←", KeyEvent.KEYCODE_DPAD_LEFT, repeat = true, description = "Left"),
    BarKey("→", KeyEvent.KEYCODE_DPAD_RIGHT, repeat = true, description = "Right"),
    BarKey("⏎", KeyEvent.KEYCODE_ENTER, description = "Enter"),
    BarKey("tab", KeyEvent.KEYCODE_TAB),
    SHIFT_TAB,
    BarKey("⌫", KeyEvent.KEYCODE_DEL, repeat = true, description = "Backspace"),
    BarKey("⇧", description = "Shift", modifier = StickyKey.SHIFT),
    BarKey("ctrl", modifier = StickyKey.CTRL),
    BarKey("alt", modifier = StickyKey.ALT),
    BarKey("/", text = "/"),
    BarKey("|", text = "|"),
    BarKey("~", text = "~"),
    BarKey("-", text = "-"),
    BarKey("^D", text = "\u0004", description = "Control D"),
    BarKey("^R", text = "\u0012", description = "Control R"),
    BarKey("^Z", text = "\u001a", description = "Control Z"),
    BarKey("^L", text = "\u000c", description = "Control L"),
    BarKey("pgup", KeyEvent.KEYCODE_PAGE_UP, repeat = true),
    BarKey("pgdn", KeyEvent.KEYCODE_PAGE_DOWN, repeat = true),
    BarKey("paste", description = "Paste", paste = true),
)

private val KEYS_BY_ID = ALL_KEYS.associateBy { it.id }
private val SWIPE_KEYS = mapOf("↑" to "pgup", "↓" to "pgdn", "←" to "home", "→" to "end", "-" to "|")
    .mapValues { (_, id) -> KEYS_BY_ID.getValue(id) }

/**
 * Which of [count] keys go in each column of two rows, top to bottom, when [visible] columns fit on
 * screen. A screenful at a time reads like lines of text: the first keys fill the top row, the next
 * ones the row under it, so the keys the user put first show without scrolling.
 */
internal fun twoRows(count: Int, visible: Int): List<List<Int>> {
    val perRow = visible.coerceAtLeast(1)
    return (0 until count).chunked(perRow * 2).flatMap { screen ->
        val top = if (screen.size == perRow * 2) perRow else (screen.size + 1) / 2
        screen.take(top).mapIndexed { i, key -> listOfNotNull(key, screen.getOrNull(top + i)) }
    }
}

/** How many of the bar's first keys stay put while the rest scroll. */
const val PINNED_KEYS = 2

/** Every key the bar can show, in its own order, for Settings to arrange. */
val KEY_BAR_IDS: List<String> = ALL_KEYS.map { it.id }

/** What Settings shows for a key: its label, and what it is when that isn't plain. */
fun keyBarLabel(id: String): String = KEYS_BY_ID[id]?.let { k -> k.description?.takeIf { it != k.label }?.let { "${k.label}  ·  $it" } ?: k.label } ?: id

/**
 * Keys a phone keyboard lacks: [keys], in order, of [KEY_BAR_IDS]. The first [PINNED_KEYS] stay
 * put at the start; the rest scroll.
 * Without [shiftTab] the bar leaves out Shift+Tab, as when the Claude strip's mode chip sends it.
 * With [onToggleStrip], a button beside the keyboard's shows or hides Claude's strip.
 * Unless [enabled], as while the screen isn't known to be current, the keys are dimmed and send
 * nothing; the keyboard and strip buttons still work.
 */
@Composable
fun KeyBar(
    controls: TerminalControls,
    directTyping: Boolean,
    onPaste: () -> Unit,
    onToggleTyping: () -> Unit,
    shiftTab: Boolean = true,
    keys: List<String> = KEY_BAR_IDS,
    stripShown: Boolean = false,
    onToggleStrip: (() -> Unit)? = null,
    enabled: Boolean = true,
    attach: (@Composable () -> Unit)? = null,
) {
    val haptics = rememberViewHaptics()
    val mods = controls.modifiers
    fun press(k: BarKey) {
        haptics.keyTap()
        val modifier = k.modifier
        when {
            modifier != null -> mods.tap(modifier)
            k.paste -> onPaste()
            k.code != null -> controls.key(k.code, shift = k.shift)
            else -> controls.type(k.text.orEmpty())
        }
    }

    val shown = keys.mapNotNull { KEYS_BY_ID[it] }.filter { shiftTab || it != SHIFT_TAB }
    val pinned = shown.take(PINNED_KEYS)
    val rest = shown.drop(PINNED_KEYS)

    // Both keys of a column are this wide, with room for "ctrl" and "home" in a larger font.
    val compactWidth = 42.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)

    /** A column of the bar: the keys of [shown] at [indices], top to bottom. */
    @Composable
    fun column(indices: List<Int>) {
        Column(
            Modifier.fillMaxHeight().padding(top = if (directTyping) 6.dp else 0.dp),
            verticalArrangement = if (directTyping) Arrangement.spacedBy(12.dp) else Arrangement.Center,
        ) {
            for (i in indices) {
                val k = shown[i]
                val modifier = k.modifier
                val secondary = SWIPE_KEYS[k.id]
                val lock: (() -> Unit)? = modifier?.let { { haptics.keyTap(); mods.lock(it) } }
                KeyCap(
                    key = k, secondary = secondary, width = compactWidth.takeIf { directTyping },
                    // End buttons use the default index of zero, after the ordered keys.
                    order = i - shown.size.toFloat(),
                    active = modifier?.let(mods::isActive) == true,
                    locked = modifier?.let(mods::isLocked) == true,
                    enabled = enabled, onRefused = haptics::reject, onLock = lock,
                    onSwipe = secondary?.let { { press(it) } }, onPress = { press(k) },
                )
            }
        }
    }

    Row(
        Modifier.fillMaxWidth().height(if (directTyping) 100.dp else 48.dp).semantics { isTraversalGroup = true },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (pinned.isNotEmpty()) {
            Row(Modifier.padding(start = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pinned.indices.chunked(if (directTyping) 2 else 1).forEach { column(it) }
            }
            if (rest.isNotEmpty()) Box(Modifier.padding(horizontal = 7.dp).width(1.dp)
                .height(if (directTyping) 76.dp else 22.dp).background(Rex.divider))
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val start = if (pinned.isEmpty()) 8.dp else 0.dp
            val columns = ((maxWidth - start + 6.dp) / (compactWidth + 6.dp)).toInt()
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(start = start),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val placed = if (directTyping) twoRows(rest.size, columns) else rest.indices.map { listOf(it) }
                placed.forEach { c -> column(c.map { it + pinned.size }) }
                Spacer(Modifier.width(4.dp))
            }
        }
        if (onToggleStrip != null) {
            IconButton(onClick = onToggleStrip) {
                Icon(
                    Icons.Outlined.Tune,
                    if (stripShown) "Hide Claude's controls" else "Show Claude's controls",
                    tint = if (stripShown) Rex.accent else Rex.text,
                )
            }
        }
        Column(
            Modifier.fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (directTyping) Arrangement.SpaceAround else Arrangement.Center,
        ) {
            if (directTyping) {
                if (attach != null) attach() else Spacer(Modifier.height(44.dp))
            }
            IconButton(onClick = onToggleTyping) {
                Icon(
                    if (directTyping) Icons.Outlined.KeyboardHide else Icons.Outlined.Keyboard,
                    if (directTyping) "Use the message box" else "Type straight into the terminal",
                    tint = if (directTyping) Rex.accent else Rex.text,
                )
            }
        }
    }
}

@Composable
private fun KeyCap(
    key: BarKey,
    secondary: BarKey?,
    width: Dp?,
    order: Float,
    active: Boolean,
    locked: Boolean,
    enabled: Boolean,
    onRefused: () -> Unit,
    onLock: (() -> Unit)?,
    onSwipe: (() -> Unit)?,
    onPress: () -> Unit,
) {
    var pressed by remember(key.id) { mutableStateOf(false) }
    var swiping by remember(key.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val press by rememberUpdatedState(onPress)
    val refused by rememberUpdatedState(onRefused)
    val lock by rememberUpdatedState(onLock)
    val swipe by rememberUpdatedState(onSwipe)
    // The corner label keeps its size in a larger font, so it stays clear of the key's own.
    val hintSize = with(LocalDensity.current) { 8.dp.toSp() }
    val touch = Modifier
        .semantics(mergeDescendants = true) {
            key.description?.let { contentDescription = it }
            traversalIndex = order
            if (key.modifier != null) {
                role = Role.Switch
                toggleableState = ToggleableState(active)
                if (locked) stateDescription = "Locked"
            } else role = Role.Button
            if (!enabled) disabled()
            onClick { if (enabled) press(); enabled }
            if (onLock != null) onLongClick("Lock") { if (enabled) lock?.invoke(); enabled }
            if (secondary != null) customActions = listOf(
                CustomAccessibilityAction("Send ${secondary.label}") { if (enabled) swipe?.invoke(); enabled },
            )
        }
        .pointerInput(key.id, enabled) {
            if (!enabled) return@pointerInput detectTapGestures(onTap = { refused() })
            if (secondary == null && !key.repeat && key.modifier == null) {
                return@pointerInput detectTapGestures(
                    onPress = {
                        pressed = true
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                        }
                    },
                    onTap = { press() },
                )
            }
            val swipeDistance = 16.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                pressed = true
                var held = false
                var moved = false
                var verticalSwipe = false
                val hold = if (key.repeat || key.modifier != null) scope.launch {
                    delay(if (key.repeat) 400 else viewConfiguration.longPressTimeoutMillis)
                    held = true
                    if (key.repeat) {
                        while (true) {
                            press()
                            delay(55)
                        }
                    } else lock?.invoke()
                } else null

                try {
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        val offset = change.position - down.position
                        if (!held) {
                            val upward = -offset.y >= swipeDistance && -offset.y > abs(offset.x)
                            if (secondary != null && upward) verticalSwipe = true
                            swiping = verticalSwipe && upward
                            if (!moved && (verticalSwipe || offset.getDistance() > viewConfiguration.touchSlop)) {
                                moved = true
                                hold?.cancel()
                                pressed = false
                            }
                        }
                        if (!change.pressed) {
                            if (!held && swiping) swipe?.invoke()
                            else if (!held && !moved) press()
                            if (held || verticalSwipe || !moved) change.consume()
                            break
                        }
                        // Let the horizontal scroller claim a drag unless a swipe or hold already won.
                        if (verticalSwipe || held) change.consume()
                        else if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed }) break
                    }
                } finally {
                    hold?.cancel()
                    pressed = false
                    swiping = false
                }
            }
        }
    Box(
        Modifier.reaching(touch)
            .height(38.dp).then(if (width != null) Modifier.width(width) else Modifier.widthIn(min = 42.dp))
            .alpha(if (enabled) 1f else 0.4f).clip(RoundedCornerShape(9.dp))
            .background(if (locked) Rex.accent else if (active || pressed || swiping) Rex.keyActive else Rex.keyBg)
            .border(0.5.dp, if (active) Rex.accent else Color.Transparent, RoundedCornerShape(9.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (key.paste) Icon(Icons.Outlined.ContentPaste, null, tint = Rex.text, modifier = Modifier.size(18.dp))
        else Text(
            if (swiping && secondary != null) secondary.label else key.label,
            modifier = if (width != null) Modifier else Modifier.padding(horizontal = 11.dp),
            color = if (locked) Rex.onAccent else if (active) Rex.accent else Rex.text,
            fontFamily = Rex.mono, fontSize = 13.sp, maxLines = 1, softWrap = false,
        )
        // The arrows go without one, to stay plain.
        if (secondary != null && key.code == null && !swiping) Text(
            secondary.label, color = Rex.textDim, fontFamily = Rex.mono, fontSize = hintSize, lineHeight = hintSize,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 3.dp).clearAndSetSemantics {},
        )
    }
}
