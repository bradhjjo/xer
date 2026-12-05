package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.onConsumedWindowInsetsChanged
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset

private class TerminalMeasure {
    var last: Constraints? = null
    var held = false
}

/** Measure the pane independently of the moving input panel and the chat curtain. */
@OptIn(ExperimentalLayoutApi::class)
internal fun Modifier.terminalCurtain(
    chatShown: Boolean,
    bounds: ChatModeBounds?,
    paneOffset: (visibleHeight: Int, paneWidth: Int, paneHeight: Int) -> Int = { visible, _, pane -> visible - pane },
): Modifier = composed {
    val measure = remember { TerminalMeasure() }
    val ime = WindowInsets.ime
    val imeTarget = WindowInsets.imeAnimationTarget
    val navigation = WindowInsets.navigationBars
    var consumed by remember { mutableStateOf(WindowInsets(0, 0, 0, 0)) }
    onConsumedWindowInsetsChanged { consumed = it }.clipToBounds().layout { measurable, constraints ->
        val currentBottom = ime.getBottom(this)
        val targetBottom = imeTarget.getBottom(this)
        // Release only after the actual curtain exit and any in-flight IME hide. A different
        // terminal size then takes effect once, rather than moving the grid under the curtain.
        val held = chatShown || bounds?.curtainVisible == true ||
            (measure.held && currentBottom != targetBottom)
        measure.held = held
        val paneConstraints = if (held) {
            // An initial overview → chat handoff may not have a terminal measurement yet.
            measure.last ?: constraints
        } else {
            // The input uses the greater of the IME and navigation padding. Replace its
            // animated contribution with the destination while measuring the terminal.
            val floor = maxOf(navigation.getBottom(this), consumed.getBottom(this))
            constraints.offset(vertical = terminalImeHeightDelta(constraints.maxHeight, currentBottom, targetBottom, floor))
        }
        measure.last = paneConstraints
        val pane = measurable.measure(paneConstraints)
        val height = constraints.constrainHeight(pane.height)
        layout(constraints.constrainWidth(pane.width), height) {
            // The offset reaches zero as the animated slot catches up to its measured size.
            pane.place(0, if (held || height == pane.height) 0 else paneOffset(height, pane.width, pane.height))
        }
    }
}

internal fun terminalImeHeightDelta(visibleHeight: Int, currentBottom: Int, targetBottom: Int, floor: Int): Int {
    // A very tall keyboard can use up the entire slot in landscape. While the slot is fully
    // clipped, wait for room before inferring its target height from the animated inset.
    if (visibleHeight == 0) return 0
    return maxOf(currentBottom, floor) - maxOf(targetBottom, floor)
}
