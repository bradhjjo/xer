package com.jeffarese.rexmobile.model

/**
 * A tailnet name, a MagicDNS short name, or an address on a tailnet or this network: 100.64.0.0/10
 * and fd7a:115c:a1e0::/48 are Tailscale's.
 */
internal fun isPrivateHost(host: String): Boolean {
    if (host.endsWith(".ts.net")) return true
    if (':' in host) return host == "::1" || host.startsWith("fd") || host.startsWith("fc") || host.startsWith("fe8")
    val ip = Regex("""(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})""").matchEntire(host)
        ?: return '.' !in host
    val (a, b) = ip.destructured.toList().map { it.toInt() }
    return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) ||
        (a == 169 && b == 254) || (a == 100 && b in 64..127)
}
