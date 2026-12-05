package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth

private class TerminalMeasure {
    var last: Constraints? = null
    var held = false
}

/** Keep the pane itself at terminal size without imposing that size on the chat layout. */
@OptIn(ExperimentalLayoutApi::class)
internal fun Modifier.terminalCurtain(chatShown: Boolean, bounds: ChatModeBounds?): Modifier = composed {
    val measure = remember { TerminalMeasure() }
    val ime = WindowInsets.ime
    val imeTarget = WindowInsets.imeAnimationTarget
    clipToBounds().layout { measurable, constraints ->
        // Release only after the actual curtain exit and any in-flight IME hide. A different
        // terminal size then takes effect once, rather than moving the grid under the curtain.
        measure.held = chatShown || bounds?.curtainVisible == true ||
            (measure.held && ime.getBottom(this) != imeTarget.getBottom(this))
        // An initial overview → chat handoff may not have a terminal measurement yet.
        val paneConstraints = if (measure.held) measure.last ?: constraints else constraints
        measure.last = paneConstraints
        val pane = measurable.measure(paneConstraints)
        layout(constraints.constrainWidth(pane.width), constraints.constrainHeight(pane.height)) {
            pane.place(0, 0)
        }
    }
}
