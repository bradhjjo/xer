package com.jeffarese.rexmobile.model

import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps

/**
 * The phone's DNS first. A public name it can't find, such as api.github.com when Tailscale's DNS fails
 * on mobile data, is then asked of DNS over HTTPS (Cloudflare, then Google), reached by fixed addresses.
 * Tailnet and local names never leave the phone's own resolver.
 */
class PublicDns(private val system: Dns, fallbacks: () -> List<Dns>) : Dns {
    private val fallbacks by lazy(fallbacks)

    override fun lookup(hostname: String): List<InetAddress> = try {
        system.lookup(hostname)
    } catch (failure: UnknownHostException) {
        if (!isPublicName(hostname)) throw failure
        for (resolver in fallbacks) {
            try {
                return resolver.lookup(hostname).ifEmpty { continue }
            } catch (other: IOException) {
                failure.addSuppressed(other)
            }
        }
        throw failure
    }

    companion object {
        /** [base] carries the connection settings, such as a network's socket factory and timeouts. */
        fun over(base: OkHttpClient, system: Dns = Dns.SYSTEM) = PublicDns(system) {
            listOf(
                doh(base, "https://cloudflare-dns.com/dns-query", "1.1.1.1", "1.0.0.1", "2606:4700:4700::1111"),
                doh(base, "https://dns.google/dns-query", "8.8.8.8", "8.8.4.4", "2001:4860:4860::8888"),
            )
        }

        private fun doh(base: OkHttpClient, url: String, vararg addresses: String): Dns =
            DnsOverHttps.Builder().client(base.newBuilder().dns(Dns.SYSTEM).build()).url(url.toHttpUrl())
                // Literal addresses: no lookup of the resolver's own name.
                .bootstrapDnsHosts(addresses.map { InetAddress.getByName(it) })
                .build()
    }
}

private val privateSuffixes = listOf(".ts.net", ".local", ".lan", ".internal", ".localhost", ".home.arpa")

/** A dotted name on the public internet: not an address, a single label, or a tailnet or local name. */
internal fun isPublicName(host: String): Boolean {
    val name = host.lowercase().trimEnd('.')
    if ('.' !in name || ':' in name || name.all { it.isDigit() || it == '.' }) return false
    return privateSuffixes.none { name.endsWith(it) }
}
