package com.jeffarese.rexmobile.ui

import com.jeffarese.rexmobile.chat.ChatItem
import com.jeffarese.rexmobile.chat.ChatSource

/** Use feed turn IDs so an interleaved queued prompt doesn't split a turn's sources. */
internal fun chatTurnSources(items: List<ChatItem>, working: Boolean): Map<String, List<ChatSource>> {
    if (items.none { it.tool?.sources?.isNotEmpty() == true }) return emptyMap()
    val searches = mutableMapOf<Pair<String?, Int>, MutableMap<String, ChatSource>>()
    val answers = mutableMapOf<Pair<String?, Int>, ChatItem>()
    var prompt = 0
    var activeTurn: Pair<String?, Int>? = null
    for (item in items) {
        if (item.role == "user") prompt++
        val turn = item.turn to if (item.turn == null) prompt else 0
        when (item.role) {
            "user" -> activeTurn = turn
            "assistant" -> {
                activeTurn = turn
                answers[turn] = item
            }
            "tool" -> {
                activeTurn = turn
                val sources = item.tool?.sources.orEmpty()
                if (sources.isNotEmpty()) {
                    val byUrl = searches.getOrPut(turn) { linkedMapOf() }
                    sources.forEach { byUrl.putIfAbsent(it.url, it) }
                }
            }
        }
    }
    return buildMap {
        for ((turn, sources) in searches) {
            val answer = answers[turn] ?: continue
            if (!answer.partial && !(working && turn == activeTurn)) {
                put(answer.id, sources.values.toList())
            }
        }
    }
}
