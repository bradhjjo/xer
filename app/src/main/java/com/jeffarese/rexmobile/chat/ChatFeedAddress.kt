package com.jeffarese.rexmobile.chat

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.jeffarese.rexmobile.ui.onboarding.isPrivateHost
import java.net.URI

/**
 * A blank address disables chat. Require a base URL, not credentials or a request URL, and TLS unless
 * the host is on a tailnet or this network, the same rule as a Rex server's address.
 */
internal fun normalizeChatFeedAddress(address: String): String? {
    val text = address.trim().ifEmpty { return null }
    val input = if ("://" in text) text else "https://$text"
    val uri = runCatching { URI(input) }.getOrNull()
    val authority = uri?.rawAuthority
    require(authority != null && '@' !in authority && uri.rawQuery == null && uri.rawFragment == null)
    val url = input.toHttpUrlOrNull()
    require(url != null && (url.isHttps || url.scheme == "http" && isPrivateHost(url.host.lowercase())))
    return url.toString().trimEnd('/')
}
