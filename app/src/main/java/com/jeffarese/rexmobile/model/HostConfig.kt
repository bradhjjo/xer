package com.jeffarese.rexmobile.model

import android.content.Context
import com.jeffarese.rexmobile.BuildConfig
import com.jeffarese.rexmobile.chat.normalizeChatFeedAddress
import com.jeffarese.rexmobile.rex.ControlConnection
import com.jeffarese.rexmobile.rex.RexJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.net.URI
import java.util.UUID

@Serializable
data class HostConfig(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    /** The server's base URL, such as https://studio-rex.tail1234.ts.net. */
    val url: String,
    val icon: String? = null,
    /** The desktop chat feed's base URL, such as https://studio.tail1234.ts.net:8790, or null when not set up. */
    val chatFeedUrl: String? = null,
    val colorIndex: Int? = null,
    /** The address where the chat feed can't run, as on a Mac. A new address is tried again. */
    val chatUnsupportedUrl: String? = null,
) {
    val chatUnsupported get() = chatUnsupportedUrl?.let { sameRexAddress(it, url) } == true
}

/** The hosts this phone connects to, kept in shared preferences. */
class HostStore(context: Context) {
    private val prefs = context.getSharedPreferences("hosts", Context.MODE_PRIVATE)
    private val serializer = ListSerializer(HostConfig.serializer())
    private val _hosts = MutableStateFlow(load())
    val hosts: StateFlow<List<HostConfig>> = _hosts

    private fun load(): List<HostConfig> {
        val raw = prefs.getString("list", null)
        val saved = if (raw == null) defaults()
        else runCatching { RexJson.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
        val used = saved.mapNotNullTo(mutableSetOf()) { it.colorIndex }
        val assigned = saved.map { host ->
            if (host.colorIndex != null) host
            else host.copy(colorIndex = nextColorIndex(used).also { used.add(it) })
        }
        // Runs while _hosts is being created, so it writes the preference only.
        if (raw == null || saved != assigned) persist(assigned)
        return assigned
    }

    private fun nextColorIndex(used: Set<Int>): Int = (0..used.size).first { it !in used }

    private fun persist(list: List<HostConfig>) {
        prefs.edit().putString("list", RexJson.encodeToString(serializer, list)).apply()
    }

    private fun save(list: List<HostConfig>) {
        persist(list)
        _hosts.value = list
    }

    fun add(label: String, address: String, icon: String? = null, chatFeedUrl: String? = null): HostConfig {
        val url = normalizeRexAddress(address)
        val feed = normalizeChatFeedAddress(chatFeedUrl.orEmpty())
        duplicateHost(url, _hosts.value)?.let { throw IllegalArgumentException("Already added as ${it.label}") }
        val host = HostConfig(
            label = label.ifBlank { hostLabelFrom(url) }, url = url, icon = icon, chatFeedUrl = feed,
            colorIndex = nextColorIndex(_hosts.value.mapNotNullTo(mutableSetOf()) { it.colorIndex }),
        )
        save(_hosts.value + host)
        return host
    }

    fun update(host: HostConfig) = save(_hosts.value.map { if (it.id == host.id) host.copy(colorIndex = it.colorIndex) else it })

    fun remove(id: String) = save(_hosts.value.filterNot { it.id == id })

    fun move(id: String, delta: Int) {
        val list = _hosts.value.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = (i + delta).coerceIn(0, list.lastIndex)
        if (i < 0 || i == j) return
        list.add(j, list.removeAt(i))
        save(list)
    }

    private fun defaults(): List<HostConfig> =
        BuildConfig.DEFAULT_HOSTS.split(',').mapNotNull { entry ->
            val (label, address) = entry.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            runCatching { HostConfig(label = label.trim(), url = ControlConnection.normalizeHostUrl(address)) }.getOrNull()
        }

    companion object {
        /** "studio-rex.tail1234.ts.net" → "studio-rex". */
        fun hostLabelFrom(url: String): String {
            val uri = runCatching { URI(ControlConnection.normalizeHostUrl(url)) }.getOrNull()
            val host = uri?.host ?: return url
            val label = if (':' in host || host.all { it.isDigit() || it == '.' }) host else host.substringBefore('.')
            return if (uri.port == -1) label else "$label:${uri.port}"
        }
    }
}

/** A portless address and its possible :7297 fallback are aliases, in either order. */
internal fun sameRexAddress(first: String, second: String): Boolean =
    ControlConnection.urlsToTry(first).any { it.equals(second, ignoreCase = true) } ||
        ControlConnection.urlsToTry(second).any { it.equals(first, ignoreCase = true) }

internal fun duplicateHost(url: String, hosts: List<HostConfig>, exceptId: String? = null): HostConfig? =
    hosts.firstOrNull { it.id != exceptId && sameRexAddress(url, it.url) }

internal fun normalizeRexAddress(address: String): String {
    val text = address.trim()
    val uri = runCatching { URI(if ("://" in text) text else "https://$text") }.getOrNull()
    require(uri?.host != null) { "Enter a valid server address, such as studio-rex.tail1234.ts.net or http://192.168.1.4:7297." }
    require(uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null && uri.rawPath.all { it == '/' }) {
        "Enter the server's base address, without a path, query, or credentials."
    }
    val url = ControlConnection.normalizeHostUrl(text)
    val normalized = URI(url)
    require(normalized.scheme.equals("https", true) || normalized.scheme.equals("http", true)) {
        "Use an https:// address, or http:// for a local or tailnet address."
    }
    require(!normalized.scheme.equals("http", true) || isPrivateHost(normalized.host.removeSurrounding("[", "]").lowercase())) {
        "Plain http:// works only for a Tailscale or local address. Use https:// for this one."
    }
    return url
}
