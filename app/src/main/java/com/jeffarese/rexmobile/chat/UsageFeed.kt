package com.jeffarese.rexmobile.chat

import com.jeffarese.rexmobile.model.HostConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

private const val MAX_USAGE_BYTES = 1024L * 1024
private const val UNSUPPORTED_PROTOCOL = "This host's usage format is newer than the app"

private val PROVIDER_ORDER = listOf("claude", "codex", "antigravity")

private val usageJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

/** A limit window, such as the 5-hour or 7-day one: how much is used and when it resets. */
@Serializable
data class UsageWindow(
    val id: String,
    val usedPercent: Int = 0,
    val resetsAt: Long? = null,
    /** The models it covers, such as "Gemini": agy counts them apart. Null for a limit on the whole account. */
    val group: String? = null,
)

/** Monthly usage credits a Claude account may spend: Settings › Usage › Credits in the Claude app. */
@Serializable
data class UsageSpend(
    val used: Double = 0.0,
    /** Null when the spend is unlimited. */
    val limit: Double? = null,
    /** "credits", or a currency code such as "USD". */
    val unit: String = "credits",
    val percent: Int? = null,
)

/** One account under a provider, with its observed windows or agy pool state. */
@Serializable
data class UsageAccount(
    val key: String,
    val label: String = "",
    val plan: String? = null,
    val active: Boolean = false,
    val profile: String? = null,
    val seenAt: Long? = null,
    val status: String = "unknown",
    val error: String? = null,
    val windows: List<UsageWindow> = emptyList(),
    val outUntil: Long? = null,
    val spend: UsageSpend? = null,
)

/** One provider section (`claude`, `codex`, or `antigravity`) returned by `GET /v1/usage`. */
@Serializable
data class UsageProvider(
    val id: String,
    val title: String = "",
    val source: String = "none",
    val updatedAt: Long? = null,
    val error: String? = null,
    val accounts: List<UsageAccount> = emptyList(),
)

/** A harness agent on a host and the account key it currently signs in with. */
@Serializable
data class UsageAgent(
    val program: String,
    val name: String = "",
    val accountKey: String? = null,
)

/** Raw JSON response from a host sidecar's `GET /v1/usage`. */
@Serializable
data class UsageResponse(
    val protocol: Int = 1,
    val generatedAt: Long = 0L,
    val providers: List<UsageProvider> = emptyList(),
    val agents: List<UsageAgent> = emptyList(),
)

/** An agent entry tagged with the host it lives on. */
data class HostUsageAgent(
    val hostId: String,
    val hostLabel: String,
    val agent: UsageAgent,
)

/** Merged usage across all responding hosts. */
data class MergedUsage(
    val providers: List<UsageProvider>,
    val agents: List<HostUsageAgent>,
    val multiHost: Boolean,
) {
    private val accountsByKey: Map<String, UsageAccount> = buildMap {
        for (provider in providers) {
            for (account in provider.accounts) {
                put(account.key, account)
            }
        }
    }

    fun account(key: String?): UsageAccount? = key?.let(accountsByKey::get)

    fun agentsOf(account: UsageAccount): List<HostUsageAgent> =
        agents.filter { it.agent.accountKey == account.key }
}

data class UsageHostKey(
    val id: String, val chatFeedUrl: String?, val rexUrl: String = "", val tunneled: Boolean = false,
)

private fun HostConfig.usageKey(tunneled: Boolean = false) = UsageHostKey(id, chatFeedUrl, url, tunneled)

/** UI state exposed by [UsageFeed]. */
data class UsageFeedState(
    val loading: Boolean = false,
    val usage: MergedUsage? = null,
    val error: String? = null,
    val lastSuccessAt: Long? = null,
    val protocolWarning: String? = null,
    private val unavailableHosts: Set<UsageHostKey> = emptySet(),
    private val tunnelHosts: Set<UsageHostKey> = emptySet(),
) {

    fun showsUsage(hosts: List<HostConfig>): Boolean = hosts.any {
        val tunnel = it.usageKey(tunneled = true)
        if (tunnel in tunnelHosts) tunnel !in unavailableHosts
        else it.usageKey() !in unavailableHosts && usageEndpoint(it) != null
    }
}

/** Returns the `<address>/v1/usage` URL for [host], or null if it has no valid chat feed address. */
internal fun usageEndpoint(host: HostConfig, refresh: Boolean = false): HttpUrl? {
    val base = host.chatFeedUrl?.let { runCatching { validatedChatFeedBase(it) }.getOrNull() } ?: return null
    return usageEndpoint(base, refresh)
}

private fun usageEndpoint(base: HttpUrl, refresh: Boolean) = base.newBuilder()
        .addPathSegments("v1/usage")
        .apply { if (refresh) addQueryParameter("refresh", "1") }
        .build()

internal fun parseUsageResponse(json: String): UsageResponse = usageJson.decodeFromString<UsageResponse>(json)

/**
 * Merges usage snapshots from one or more hosts:
 * - Accounts are deduplicated by `key`, using the newest snapshot and combining host bindings.
 * - Antigravity pool accounts stay in `main -> sub1 -> sub2 -> sub3` order.
 * - Agents remain listed per host so multi-host setups show each host's bindings.
 */
internal fun mergeUsage(
    responses: List<Pair<HostConfig, UsageResponse>>,
    hostNotes: Map<UsageHostKey, String> = emptyMap(),
): MergedUsage {
    val multiHost = responses.size > 1
    val extraIds = responses.flatMap { (_, r) -> r.providers.map { it.id } }.filterNot { it in PROVIDER_ORDER }.distinct()
    val providerIds = PROVIDER_ORDER + extraIds

    val mergedProviders = providerIds.map { id ->
        val entries = responses.mapNotNull { (host, response) ->
            response.providers.firstOrNull { it.id == id }?.let { host to it }
        }
        val title = entries.firstNotNullOfOrNull { (_, p) -> p.title.takeIf { it.isNotBlank() } } ?: defaultProviderTitle(id)
        val updatedAt = entries.mapNotNull { (_, p) -> p.updatedAt }.maxOrNull()
        val notes = entries.flatMap { (host, provider) ->
            listOfNotNull(
                hostNotes[host.usageKey()],
                provider.error?.takeIf { it.isNotBlank() }?.let {
                    if (multiHost) "${host.label}: $it" else it
                },
            )
        }
        val error = notes.distinct().joinToString(" · ").ifEmpty { null }

        val byKey = LinkedHashMap<String, UsageAccount>()
        for ((_, provider) in entries) {
            for (account in provider.accounts) {
                val existing = byKey[account.key]
                byKey[account.key] = if (existing == null) {
                    account
                } else {
                    val newest = if (isNewer(account.seenAt, existing.seenAt)) account else existing
                    newest.copy(
                        label = existing.label.ifBlank { account.label },
                        plan = existing.plan?.takeIf { it.isNotBlank() }
                            ?: account.plan?.takeIf { it.isNotBlank() },
                        active = existing.active || account.active,
                    )
                }
            }
        }
        val accounts = if (id == "antigravity") {
            byKey.values.sortedBy { agyProfileRank(it.profile) }
        } else {
            byKey.values.toList()
        }
        UsageProvider(
            id = id,
            title = title,
            source = entries.firstOrNull { (_, p) -> p.source != "none" }?.second?.source ?: "none",
            updatedAt = updatedAt,
            error = error,
            accounts = accounts,
        )
    }

    val agents = responses.flatMap { (host, response) ->
        response.agents.map { agent -> HostUsageAgent(host.id, host.label, agent) }
    }
    return MergedUsage(providers = mergedProviders, agents = agents, multiHost = multiHost)
}

private fun isNewer(candidate: Long?, current: Long?): Boolean = when {
    candidate == null -> false
    current == null -> true
    else -> candidate > current
}

private fun agyProfileRank(profile: String?): Int = when (profile) {
    "main" -> 0
    "sub1" -> 1
    "sub2" -> 2
    "sub3" -> 3
    else -> 4
}

private fun defaultProviderTitle(id: String): String = when (id) {
    "claude" -> "Claude Code"
    "codex" -> "Codex"
    "antigravity" -> "Antigravity (agy)"
    else -> id
}

/** Fetches and merges `GET /v1/usage` from configured hosts' chat feed sidecars. */
class UsageFeed internal constructor(http: OkHttpClient, private val resolve: ResolveChat?) {
    constructor(http: OkHttpClient) : this(http, null)

    private data class Target(val host: HostConfig, val route: ChatRoute?, val key: UsageHostKey)
    private val client = http.newBuilder().followRedirects(false).callTimeout(15, TimeUnit.SECONDS).build()
    private data class CachedResponse(val response: UsageResponse, val receivedAt: Long)

    private val loadMutex = Mutex()
    private val lastGood = mutableMapOf<UsageHostKey, CachedResponse>()
    private val unavailableHosts = mutableSetOf<UsageHostKey>()
    private val _state = MutableStateFlow(UsageFeedState())
    val state: StateFlow<UsageFeedState> = _state.asStateFlow()

    private sealed interface HostFetch {
        data class Ok(val response: UsageResponse) : HostFetch
        data object NoUsage : HostFetch
        data object Unreachable : HostFetch
        data class HttpError(val code: Int) : HostFetch
        data object ParseError : HostFetch
        data object UnsupportedProtocol : HostFetch
    }

    suspend fun load(hosts: List<HostConfig>, refresh: Boolean = false): UsageFeedState = loadMutex.withLock {
        _state.value = _state.value.copy(loading = true)
        try {
            val targets = coroutineScope {
                hosts.map { host ->
                    async {
                        val route = if (resolve != null) resolve.invoke(host, refresh).route
                        else host.chatFeedUrl?.let { runCatching { validatedChatFeedBase(it) }.getOrNull() }?.let(::ChatRoute)
                        // Retain the preferred route's last good result through an outage.
                        val key = host.usageKey(tunneled = route?.tunnel != null ||
                            (route == null && host.usageKey(tunneled = true) in lastGood))
                        Target(host, route, key)
                    }
                }.awaitAll()
            }.filter { it.route != null || it.key in lastGood }
            val keys = targets.map { it.key }.toSet()
            lastGood.keys.retainAll(keys)
            unavailableHosts.retainAll(keys)
            if (targets.isEmpty()) {
                return@withLock UsageFeedState(error = "No chat feed is reachable").also { _state.value = it }
            }
            val results = coroutineScope {
                targets.map { target ->
                    async {
                        val route = target.route ?: return@async HostFetch.Unreachable
                        try {
                            fetchHost(route.usage ?: client, usageEndpoint(route.base, refresh))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            HostFetch.Unreachable
                        }
                    }
                }.awaitAll()
            }
            val hostNotes = mutableMapOf<UsageHostKey, String>()
            val unsupportedHosts = mutableListOf<String>()
            val receivedAt = System.currentTimeMillis()
            val responses = targets.zip(results).mapNotNull { (target, result) ->
                val host = target.host
                val key = target.key
                when (result) {
                    is HostFetch.Ok -> {
                        unavailableHosts.remove(key)
                        lastGood[key] = CachedResponse(result.response, receivedAt)
                    }
                    HostFetch.NoUsage -> unavailableHosts.add(key)
                    else -> Unit
                }
                val response = lastGood[key]?.response
                if (result !is HostFetch.Ok && response != null) {
                    hostNotes[host.usageKey()] = "${host.label}: not reachable"
                }
                if (result == HostFetch.UnsupportedProtocol) unsupportedHosts += host.label
                response?.let { host to it }
            }

            val anySuccess = results.any { it is HostFetch.Ok }
            val next = UsageFeedState(
                usage = responses.takeIf { it.isNotEmpty() }?.let { mergeUsage(it, hostNotes) },
                error = if (anySuccess) null else failureMessage(targets.map { it.host }, results),
                lastSuccessAt = lastGood.values.maxOfOrNull { it.receivedAt },
                protocolWarning = if (responses.isNotEmpty() && unsupportedHosts.isNotEmpty()) {
                    if (targets.size == 1) UNSUPPORTED_PROTOCOL
                    else "${unsupportedHosts.joinToString()}: $UNSUPPORTED_PROTOCOL"
                } else null,
                unavailableHosts = unavailableHosts.toSet(),
                tunnelHosts = keys.filterTo(mutableSetOf()) { it.tunneled },
            )
            _state.value = next
            next
        } finally {
            _state.value = _state.value.copy(loading = false)
        }
    }

    private fun failureMessage(hosts: List<HostConfig>, results: List<HostFetch>): String = when {
        results.any { it == HostFetch.UnsupportedProtocol } -> UNSUPPORTED_PROTOCOL
        results.any { it is HostFetch.HttpError && it.code == 403 } ->
            "The chat feed refused this phone: check its --allow-login"
        results.all { it is HostFetch.NoUsage } ->
            if (hosts.size == 1) "Usage isn't available on ${hosts.single().label}"
            else "Usage isn't available on your hosts"
        else ->
            if (hosts.size == 1) "Couldn't reach usage on ${hosts.single().label}"
            else "Couldn't reach usage on your hosts"
    }

    private suspend fun fetchHost(client: OkHttpClient, url: HttpUrl): HostFetch = coroutineScope {
        val call = client.newCall(Request.Builder().url(url).header("Accept", "application/json").build())
        val job = async(Dispatchers.IO) {
            try {
                call.execute().use { response ->
                    when {
                        response.code == 404 -> HostFetch.NoUsage
                        !response.isSuccessful -> HostFetch.HttpError(response.code)
                        else -> {
                            val body = response.body ?: return@use HostFetch.ParseError
                            if (body.contentLength() > MAX_USAGE_BYTES || body.source().request(MAX_USAGE_BYTES + 1)) {
                                return@use HostFetch.ParseError
                            }
                            // The buffered source reached EOF within the cap. Keep OkHttp's charset handling.
                            val json = usageJson.parseToJsonElement(body.string())
                            val protocol = ((json as? JsonObject)?.get("protocol") as? JsonPrimitive)?.intOrNull
                            if (protocol != null && protocol != 1) {
                                HostFetch.UnsupportedProtocol
                            } else {
                                HostFetch.Ok(usageJson.decodeFromJsonElement<UsageResponse>(json))
                            }
                        }
                    }
                }
            } catch (_: IOException) {
                HostFetch.Unreachable
            } catch (_: SerializationException) {
                HostFetch.ParseError
            } catch (_: IllegalArgumentException) {
                HostFetch.ParseError
            }
        }
        try {
            job.await()
        } finally {
            call.cancel()
        }
    }
}
