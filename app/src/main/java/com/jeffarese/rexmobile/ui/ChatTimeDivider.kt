package com.jeffarese.rexmobile.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.jeffarese.rexmobile.chat.ChatItem
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle

internal fun chatTimeDividers(
    items: List<ChatItem>, zone: ZoneId = ZoneId.systemDefault(), now: Instant = Instant.now(),
): Map<String, String> = buildMap {
    val today = now.atZone(zone).toLocalDate()
    val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    var prior: Instant? = null
    for (item in items) {
        val time = chatItemTime(item.ts) ?: continue
        val previous = prior
        if (item.role == "user" && (previous == null || Duration.between(previous, time) >= Duration.ofHours(1))) {
            val local = time.atZone(zone)
            val date = if (local.toLocalDate() == today) "Today" else dateFormat.format(local)
            put(item.id, "$date at ${timeFormat.format(local)}")
        }
        prior = maxOf(previous ?: time, time)
    }
}

private fun chatItemTime(timestamp: String?): Instant? = try {
    timestamp?.let(Instant::parse)
} catch (_: DateTimeParseException) {
    null
}

@Composable
internal fun ChatTimeDivider(label: String) {
    Text(label, Modifier.fillMaxWidth().padding(bottom = 12.dp),
        textAlign = TextAlign.Center, style = ChatLook.toolLine)
}
