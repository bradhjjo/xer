package com.jeffarese.rexmobile.chat

import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.ui.creditsOnly
import com.jeffarese.rexmobile.ui.formatUntil
import com.jeffarese.rexmobile.ui.out
import com.jeffarese.rexmobile.ui.text
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.buffer
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS

class UsageFeedTest {
    private val http = OkHttpClient.Builder().readTimeout(5, SECONDS).build()

    @Test fun `parses full contract example and ignores unknown fields`() {
        val json = """
            {
              "protocol": 1,
              "generatedAt": 1796185776841,
              "extraRootField": { "nested": true },
              "providers": [
                {
                  "id": "claude",
                  "title": "Claude Code",
                  "source": "api",
                  "updatedAt": 1796185775949,
                  "error": null,
                  "extraProviderField": 42,
                  "accounts": [
                    {
                      "key": "3f2a9c0d11e4b7a8",
                      "label": "user@example.com",
                      "plan": "Pro",
                      "active": true,
                      "profile": null,
                      "seenAt": 1796185775949,
                      "status": "ok",
                      "error": null,
                      "extraAccountField": "ignored",
                      "windows": [
                        { "id": "5h", "usedPercent": 10, "resetsAt": 1796202599905, "extraWindowField": 1 },
                        { "id": "7d", "usedPercent": 12, "resetsAt": 1796745599905 }
                      ],
                      "outUntil": null
                    }
                  ]
                },
                {
                  "id": "codex",
                  "title": "Codex",
                  "source": "api",
                  "updatedAt": 1796185775900,
                  "error": null,
                  "accounts": []
                },
                {
                  "id": "antigravity",
                  "title": "Antigravity (agy)",
                  "source": "logs",
                  "updatedAt": 1796185775800,
                  "error": null,
                  "accounts": [
                    {
                      "key": "aa11bb22cc33dd44",
                      "label": "pool@example.com",
                      "plan": "Google",
                      "active": true,
                      "profile": "main",
                      "seenAt": 1796185775800,
                      "status": "ok",
                      "error": null,
                      "windows": [],
                      "outUntil": null
                    }
                  ]
                }
              ],
              "agents": [
                { "program": "claude", "name": "Claude Code", "accountKey": "3f2a9c0d11e4b7a8", "extra": 1 },
                { "program": "codex", "name": "Codex", "accountKey": null },
                { "program": "pi", "name": "Pi", "accountKey": null },
                { "program": "omp", "name": "OMP", "accountKey": null },
                { "program": "antigravity", "name": "agy", "accountKey": "aa11bb22cc33dd44" }
              ]
            }
        """.trimIndent()

        val parsed = parseUsageResponse(json)
        assertEquals(1, parsed.protocol)
        assertEquals(1796185776841L, parsed.generatedAt)
        assertEquals(3, parsed.providers.size)

        val claude = parsed.providers[0]
        assertEquals("claude", claude.id)
        assertEquals("Claude Code", claude.title)
        assertEquals("api", claude.source)
        assertEquals(1796185775949L, claude.updatedAt)
        assertNull(claude.error)
        assertEquals(1, claude.accounts.size)

        val account = claude.accounts.single()
        assertEquals("3f2a9c0d11e4b7a8", account.key)
        assertEquals("user@example.com", account.label)
        assertEquals("Pro", account.plan)
        assertTrue(account.active)
        assertNull(account.profile)
        assertEquals(1796185775949L, account.seenAt)
        assertEquals("ok", account.status)
        assertNull(account.error)
        assertEquals(2, account.windows.size)
        assertEquals(10, account.windows[0].usedPercent)
        assertEquals(1796202599905L, account.windows[0].resetsAt)
        assertNull(account.outUntil)

        assertEquals(5, parsed.agents.size)
        assertEquals("3f2a9c0d11e4b7a8", parsed.agents[0].accountKey)
        assertNull(parsed.agents[1].accountKey)
    }

    @Test fun `an enterprise seat's credits are its limit`() {
        val parsed = parseUsageResponse("""
            {"protocol": 1, "providers": [{"id": "claude", "accounts": [
              {"key": "a", "label": "sub@example.com", "status": "ok", "windows": [],
               "spend": {"used": 4.0, "limit": 16.0, "unit": "credits", "percent": 25}},
              {"key": "b", "label": "spent@example.com", "status": "out", "windows": [],
               "spend": {"used": 10.5, "limit": null, "unit": "USD", "percent": 100}}
            ]}]}
        """.trimIndent())
        val (seat, spent) = parsed.providers.single().accounts
        assertEquals(UsageSpend(4.0, 16.0, "credits", 25), seat.spend)
        assertEquals("4 of 16 credits spent", seat.spend!!.text())
        assertEquals("10.50 USD spent", spent.spend!!.text())
        assertTrue(seat.creditsOnly)
        assertFalse(seat.out(0))
        assertTrue(spent.out(0))
    }

    @Test fun `missing optional fields do not fail parse`() {
        val minimal = """
            {
              "providers": [
                {
                  "id": "claude",
                  "accounts": [
                    {
                      "key": "0123456789abcdef",
                      "windows": [
                        { "id": "5h", "usedPercent": 25 }
                      ]
                    }
                  ]
                }
              ],
              "agents": [
                { "program": "claude" }
              ]
            }
        """.trimIndent()

        val parsed = parseUsageResponse(minimal)
        assertEquals(1, parsed.protocol)
        assertEquals(0L, parsed.generatedAt)
        val provider = parsed.providers.single()
        assertEquals("claude", provider.id)
        assertEquals("none", provider.source)
        assertNull(provider.updatedAt)
        assertNull(provider.error)

        val account = provider.accounts.single()
        assertEquals("0123456789abcdef", account.key)
        assertEquals("", account.label)
        assertNull(account.plan)
        assertFalse(account.active)
        assertNull(account.profile)
        assertNull(account.seenAt)
        assertEquals("unknown", account.status)
        assertNull(account.error)
        assertNull(account.outUntil)
        assertEquals(25, account.windows.single().usedPercent)
        assertNull(account.windows.single().resetsAt)

        val agent = parsed.agents.single()
        assertEquals("claude", agent.program)
        assertEquals("", agent.name)
        assertNull(agent.accountKey)
    }

    @Test fun `404 returns no usage and refresh adds query parameter`() = runBlocking {
        val requests = mutableListOf<String>()
        val executor = Executors.newSingleThreadExecutor()
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            val host = HostConfig(
                id = "h1",
                label = "Studio",
                url = "https://studio.example",
                chatFeedUrl = "http://127.0.0.1:${server.localPort}/feed///",
            )
            val worker = executor.submit {
                server.accept().use { socket ->
                    val line = socket.getInputStream().bufferedReader().readLine()!!
                    requests += line
                    socket.getOutputStream().write(
                        "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(),
                    )
                }
                server.accept().use { socket ->
                    val line = socket.getInputStream().bufferedReader().readLine()!!
                    requests += line
                    val body = """{"protocol":1,"generatedAt":100,"providers":[],"agents":[]}"""
                    val response = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body"
                    socket.getOutputStream().write(response.toByteArray())
                }
            }
            try {
                val feed = UsageFeed(http)
                val first = feed.load(listOf(host), refresh = false)
                assertFalse(first.loading)
                assertNull(first.usage)
                assertNotNull(first.error)

                assertFalse(first.showsUsage(listOf(host)))
                assertTrue(first.showsUsage(listOf(host.copy(chatFeedUrl = host.chatFeedUrl + "/new"))))
                assertTrue(first.showsUsage(listOf(host, host.copy(id = "h2"))))
                val second = feed.load(listOf(host), refresh = true)
                assertFalse(second.loading)
                assertNotNull(second.usage)
                assertNull(second.error)
                assertTrue(second.showsUsage(listOf(host)))

                worker.get(5, SECONDS)
                assertEquals("GET /feed/v1/usage HTTP/1.1", requests[0])
                assertEquals("GET /feed/v1/usage?refresh=1 HTTP/1.1", requests[1])
            } finally {
                executor.shutdownNow()
            }
        }
    }

    @Test fun declaredOversizeIsRejectedWithoutReadingTheBody() = runBlocking {
        val host = testHost("Studio")
        val body = UsageReply(snapshot("studio-account"), size = 1_048_577)
        val feed = UsageFeed(usageClient { _, _ -> body })

        val result = feed.load(listOf(host))

        assertEquals("Couldn't reach usage on Studio", result.error)
        assertNull(result.usage)
        assertEquals(0, body.bytesRead)
    }

    @Test fun streamedOversizeFromTheRexRouteLeavesTheHealthyHostAvailable() = runBlocking {
        val oversized = testHost("Studio").copy(chatFeedUrl = null)
        val healthy = testHost("Linux")
        val limit = 1_048_576
        val size = limit + 128 * 1024
        val body = UsageReply(snapshot("studio-account"), size, declaredLength = -1)
        val tunnel = usageClient { _, path ->
            assertEquals("/v1/usage", path)
            body
        }
        val legacy = usageClient { _, path ->
            assertEquals("/Linux/v1/usage", path)
            snapshot("linux-account").toResponseBody()
        }
        val feed = UsageFeed(legacy) { host, _ ->
            val route = if (host.id == oversized.id) ChatRoute("http://localhost".toHttpUrl(), tunnel)
            else legacyChatRoute(host)
            ChatResolution(ChatAvailability.Ready, route)
        }

        val result = feed.load(listOf(oversized, healthy))

        assertNull(result.error)
        assertEquals(listOf(healthy.id), result.usage?.agents?.map { it.hostId })
        assertNotNull(result.usage?.account("linux-account"))
        assertNull(result.usage?.account("studio-account"))
        assertTrue(body.bytesRead in (limit + 1) until size)
    }

    @Test fun validRepliesJustUnderAndAtTheLimitAreAccepted() = runBlocking {
        val host = testHost("Studio")
        for (size in listOf(1_048_575, 1_048_576)) {
            val body = UsageReply(snapshot("studio-account"), size, declaredLength = -1)
            val result = UsageFeed(usageClient { _, _ -> body }).load(listOf(host))
            assertNull(result.error)
            assertNotNull(result.usage?.account("studio-account"))
            assertEquals(size, body.bytesRead)
        }
    }

    @Test fun `merges two hosts keeping newest seenAt per key and listing agents per host`() {
        val hostA = HostConfig(id = "a", label = "Mac", url = "https://mac.example", chatFeedUrl = "https://mac.example:8790")
        val hostB = HostConfig(id = "b", label = "Linux", url = "https://linux.example", chatFeedUrl = "https://linux.example:8790")

        val sharedKey = "1111222233334444"
        val onlyBKey = "5555666677778888"

        val responseA = UsageResponse(
            protocol = 1,
            generatedAt = 2_000L,
            providers = listOf(
                UsageProvider(
                    id = "codex",
                    title = "Codex",
                    source = "api",
                    updatedAt = 1_500L,
                    accounts = listOf(
                        UsageAccount(
                            key = sharedKey,
                            label = "shared@example.com",
                            plan = "Plus",
                            active = true,
                            seenAt = 1_000L,
                            status = "ok",
                            windows = listOf(UsageWindow("5h", usedPercent = 80, resetsAt = 9_000L)),
                        ),
                    ),
                ),
                UsageProvider(
                    id = "antigravity",
                    title = "Antigravity (agy)",
                    source = "logs",
                    updatedAt = 1_500L,
                    accounts = listOf(
                        UsageAccount(key = "agy-sub2", label = "s2@example.com", profile = "sub2", seenAt = 1_000L, status = "ok"),
                        UsageAccount(key = "agy-main", label = "main@example.com", profile = "main", seenAt = 1_000L, status = "ok"),
                    ),
                ),
            ),
            agents = listOf(
                UsageAgent(program = "codex", name = "Codex", accountKey = sharedKey),
            ),
        )

        val responseB = UsageResponse(
            protocol = 1,
            generatedAt = 3_000L,
            providers = listOf(
                UsageProvider(
                    id = "codex",
                    title = "Codex",
                    source = "files",
                    updatedAt = 2_500L,
                    accounts = listOf(
                        UsageAccount(
                            key = sharedKey,
                            label = "shared@example.com",
                            plan = "Pro",
                            active = false,
                            seenAt = 2_200L,
                            status = "ok",
                            windows = listOf(UsageWindow("5h", usedPercent = 25, resetsAt = 9_000L)),
                        ),
                        UsageAccount(
                            key = onlyBKey,
                            label = "other@example.com",
                            plan = "Pro",
                            active = true,
                            seenAt = 2_400L,
                            status = "ok",
                        ),
                    ),
                ),
                UsageProvider(
                    id = "antigravity",
                    title = "Antigravity (agy)",
                    source = "logs",
                    updatedAt = 2_500L,
                    accounts = listOf(
                        UsageAccount(key = "agy-sub1", label = "s1@example.com", profile = "sub1", seenAt = 2_000L, status = "ok"),
                        UsageAccount(key = "agy-main", label = "main@example.com", profile = "main", seenAt = 2_000L, status = "ok"),
                    ),
                ),
            ),
            agents = listOf(
                UsageAgent(program = "codex", name = "Codex", accountKey = sharedKey),
                UsageAgent(program = "pi", name = "Pi", accountKey = onlyBKey),
            ),
        )

        val merged = mergeUsage(listOf(hostA to responseA, hostB to responseB))
        assertTrue(merged.multiHost)

        val codex = merged.providers.first { it.id == "codex" }
        assertEquals(2_500L, codex.updatedAt)
        assertEquals(2, codex.accounts.size)

        val winningShared = merged.account(sharedKey)!!
        assertTrue(winningShared.active)
        assertEquals("Plus", winningShared.plan)
        assertEquals(2_200L, winningShared.seenAt)
        assertEquals(25, winningShared.windows.single().usedPercent)

        val agy = merged.providers.first { it.id == "antigravity" }
        assertEquals(listOf("main", "sub1", "sub2"), agy.accounts.map { it.profile })
        assertEquals(2_000L, agy.accounts.first().seenAt)

        assertEquals(3, merged.agents.size)
        assertEquals(listOf("Mac", "Linux", "Linux"), merged.agents.map { it.hostLabel })
        assertEquals(2, merged.agentsOf(winningShared).size)
    }

    @Test fun `hasUsageHost ignores blank and invalid addresses`() {
        val noChat = HostConfig(id = "1", label = "A", url = "https://a.example", chatFeedUrl = null)
        val blankChat = HostConfig(id = "2", label = "B", url = "https://b.example", chatFeedUrl = "  ")
        val invalidChat = HostConfig(id = "3", label = "C", url = "https://c.example", chatFeedUrl = "http://public.example.com")
        val validChat = HostConfig(id = "4", label = "D", url = "https://d.example", chatFeedUrl = "studio.ts.net:8790")

        assertFalse(UsageFeedState().showsUsage(listOf(noChat, blankChat, invalidChat)))
        assertTrue(UsageFeedState().showsUsage(listOf(noChat, validChat)))
    }
    @Test fun `failed refresh retains data and reports its failure`() = runBlocking {
        val host = testHost("Studio")
        val feed = testFeed { refreshing, _ ->
            if (refreshing) throw IOException("offline")
            snapshot("studio-account")
        }
        val first = feed.load(listOf(host))
        val failed = feed.load(listOf(host), refresh = true)
        assertEquals(first.lastSuccessAt, failed.lastSuccessAt)
        assertNotNull(failed.lastSuccessAt)
        assertNotNull(failed.usage?.account("studio-account"))
        assertEquals("Couldn't reach usage on Studio", failed.error)
        assertFalse(failed.loading)
    }

    @Test fun `partial refresh retains offline host agents and adds a provider note`() = runBlocking {
        val mac = testHost("Mac")
        val linux = testHost("Linux")
        val feed = testFeed { refreshing, path ->
            if (refreshing && path.startsWith("/Linux/")) throw IllegalStateException("offline")
            snapshot(if (path.startsWith("/Linux/")) "linux" else if (refreshing) "new-mac" else "mac")
        }
        feed.load(listOf(mac, linux))
        val refreshed = feed.load(listOf(mac, linux), refresh = true)
        val usage = checkNotNull(refreshed.usage)
        assertNull(refreshed.error)
        assertFalse(refreshed.loading)
        assertTrue(usage.multiHost)
        assertNull(usage.account("mac"))
        assertNotNull(usage.account("new-mac"))
        assertNotNull(usage.account("linux"))
        assertEquals(listOf("Mac", "Linux"), usage.agents.map { it.hostLabel })
        assertEquals("Linux: not reachable", usage.providers.first { it.id == "claude" }.error)
    }

    @Test fun `cancelled load clears loading and can be retried`() = runBlocking {
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val host = testHost("Studio")
        val feed = testFeed { refreshing, _ ->
            if (!refreshing) {
                started.countDown()
                check(finish.await(5, SECONDS))
            }
            snapshot("studio")
        }
        val load = launch { feed.load(listOf(host)) }
        try {
            withTimeout(5_000) { while (started.count > 0) yield() }
            assertTrue(feed.state.value.loading)
            load.cancel()
        } finally {
            finish.countDown()
            load.cancelAndJoin()
        }
        assertFalse(feed.state.value.loading)
        assertNull(feed.state.value.usage)
        assertNotNull(feed.load(listOf(host), refresh = true).usage?.account("studio"))
    }

    @Test fun `countdown carries rounded minutes across hours and days`() {
        assertEquals("now", formatUntil(0))
        assertEquals("1m", formatUntil(1))
        assertEquals("1h", formatUntil(59 * 60_000L + 30_000))
        assertEquals("2h", formatUntil(119 * 60_000L + 30_000))
        assertEquals("1d 0h", formatUntil(1439 * 60_000L + 30_000))
        assertEquals("1d 1h", formatUntil(1501 * 60_000L))
    }

    @Test fun `unsupported protocol reports app incompatibility even with a changed schema`() = runBlocking {
        val feed = testFeed { _, _ -> """{"protocol":2,"providers":{"renamed":[]}}""" }
        val result = feed.load(listOf(testHost("Studio")))
        assertEquals("This host's usage format is newer than the app", result.error)
        assertNull(result.usage)
        assertTrue(result.showsUsage(listOf(testHost("Studio"))))
    }

    private fun testHost(label: String) = HostConfig(
        id = label, label = label, url = "https://example.com", chatFeedUrl = "http://127.0.0.1/$label",
    )

    private fun testFeed(body: (refreshing: Boolean, path: String) -> String) =
        UsageFeed(usageClient { refreshing, path -> body(refreshing, path).toResponseBody() })

    private fun usageClient(body: (refreshing: Boolean, path: String) -> ResponseBody) =
        http.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            val responseBody = body(request.url.queryParameter("refresh") == "1", request.url.encodedPath)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(responseBody).build()
        }.build()

    private class UsageReply(json: String, private val size: Int, private val declaredLength: Long = size.toLong()) : ResponseBody() {
        private val stream = json.padEnd(size).byteInputStream()
        private val buffered = stream.source().buffer()
        val bytesRead get() = size - stream.available()

        override fun contentLength() = declaredLength
        override fun contentType() = null
        override fun source() = buffered
    }

    private fun snapshot(key: String) = """
        {"protocol":1,"providers":[{"id":"claude","accounts":[{"key":"$key"}]}],
        "agents":[{"program":"claude","accountKey":"$key"}]}
    """.trimIndent()

}
