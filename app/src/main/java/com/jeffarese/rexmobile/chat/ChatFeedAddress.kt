package com.jeffarese.rexmobile.chat

import com.jeffarese.rexmobile.ui.onboarding.isPrivateHost
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI

/**
 * A blank address disables chat. Require a base URL, not credentials or a request URL, and TLS unless
 * the host is on a tailnet or this network, the same rule as a Rex server's address.
 */
internal fun validatedChatFeedBase(address: String): HttpUrl? {
    val text = address.trim().ifEmpty { return null }
    val input = if ("://" in text) text else "https://$text"
    val uri = runCatching { URI(input) }.getOrNull()
    val authority = uri?.rawAuthority
    require(authority != null && '@' !in authority && uri.rawQuery == null && uri.rawFragment == null)
    val url = input.toHttpUrlOrNull()
    require(url != null && (url.isHttps || url.scheme == "http" && isPrivateHost(url.host.lowercase())))
    // Preserve the normalized path prefix without serializing and parsing the URL again.
    val segments = url.encodedPathSegments
    if (segments.size == 1 || segments.last().isNotEmpty()) return url
    return url.newBuilder().apply {
        for (index in segments.lastIndex downTo 1) {
            if (segments[index].isNotEmpty()) break
            removePathSegment(index)
        }
    }.build()
}

internal fun normalizeChatFeedAddress(address: String): String? =
    validatedChatFeedBase(address)?.toString()?.trimEnd('/')

/** SSE and images parse stored addresses as-is for compatibility; settings and usage validate base URLs. */
internal fun parseStoredChatFeedBase(address: String?): HttpUrl? =
    address?.trim()?.trimEnd('/')?.toHttpUrlOrNull()
