package com.jeffarese.rexmobile.ui

private const val PANE_ROW_TOLERANCE = 0.01

/** The tab's panes in reading order, top row first and left to right in a row, as a swipe walks them. */
internal fun paneOrder(placed: List<Pair<String, List<Double>>>): List<String> {
    val byTop = placed.sortedBy { it.second[1] }
    return buildList {
        var start = 0
        while (start < byTop.size) {
            val rowTop = byTop[start].second[1]
            var end = start + 1
            // Compare with the first top so small differences can't chain separate rows together.
            while (end < byTop.size && byTop[end].second[1] - rowTop <= PANE_ROW_TOLERANCE) end++
            byTop.subList(start, end).sortedBy { it.second[0] }.forEach { add(it.first) }
            start = end
        }
    }
}

/** The pane [step] places after [current] in reading order, or null past either end: a swipe doesn't wrap. */
internal fun neighbourPane(placed: List<Pair<String, List<Double>>>, current: String?, step: Int): String? {
    val order = paneOrder(placed)
    val index = order.indexOf(current)
    return if (index < 0) null else order.getOrNull(index + step)
}
