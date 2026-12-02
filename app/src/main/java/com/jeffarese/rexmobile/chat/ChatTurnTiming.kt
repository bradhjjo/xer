package com.jeffarese.rexmobile.chat

import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException

internal fun latestTurnDone(items: List<ChatItem>): String? {
    var start = items.indexOfLast { it.role == "user" || it.isSessionNotice }
    if (start < 0 || items[start].role != "user") return null
    // A message sent mid-turn shares the turn of the prompt that opened it, which holds the turn's timing.
    val turn = items[start].turn
    if (turn != null) start = items.indexOfFirst { it.role == "user" && it.turn == turn }
    val user = items[start]
    val elapsed = user.durationMs?.takeIf { it >= 0 } ?: elapsedFromItems(items, start) ?: return null
    val thinking = user.thinkingDurationMs?.takeIf { it >= 0 }?.let { (it + 500) / 1000 }
    return if (thinking == null || thinking == 0L) formatElapsed(elapsed)
    else "${formatElapsed(elapsed)} · thought for ${thinking}s"
}

private fun elapsedFromItems(items: List<ChatItem>, start: Int): Long? {
    val user = items[start]
    val began = parseTimestamp(user.ts) ?: return null
    for (index in items.lastIndex downTo start + 1) {
        val item = items[index]
        if (user.turn != null && item.turn != user.turn) continue
        val ended = parseTimestamp(item.ts) ?: continue
        if (ended >= began) return Duration.between(began, ended).toMillis()
    }
    return null
}

private fun parseTimestamp(value: String?): Instant? = try {
    value?.let(Instant::parse)
} catch (_: DateTimeParseException) {
    null
}

private fun formatElapsed(ms: Long): String {
    val seconds = ms / 1000
    val hours = seconds / 3600
    val minutes = seconds / 60 % 60
    return buildString {
        if (hours != 0L) append(hours).append("h ")
        if (minutes != 0L || hours != 0L) append(minutes).append("m ")
        append(seconds % 60).append('s')
    }
}
