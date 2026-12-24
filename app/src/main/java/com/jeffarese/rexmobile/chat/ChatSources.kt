package com.jeffarese.rexmobile.chat

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI

@Serializable
data class ChatSource(val title: String, val url: String)

internal val ChatSource.retainedBytes: Int
    get() = 32 + title.toByteArray().size + url.toByteArray().size

internal fun ChatSource.httpUrl() = runCatching { URI(url) }.getOrNull()
    ?.takeIf { it.rawAuthority != null && '@' !in it.rawAuthority && !it.rawAuthority.endsWith(':') }
    ?.let { url.toHttpUrlOrNull() }

internal fun boundedChatSources(sources: List<ChatSource>, budget: Int): List<ChatSource> {
    if (sources.isEmpty()) return sources
    return buildList {
        var remaining = minOf(budget, 16 * 1024)
        for (source in sources) {
            if (source.title.isBlank() || source.title.codePointCount(0, source.title.length) > 320 ||
                source.url.length > 2048 || source.url.toByteArray().size > 2048 || source.httpUrl() == null
            ) continue
            remaining -= source.retainedBytes
            if (remaining < 0) break
            add(source)
            if (size == 24) break
        }
    }
}
