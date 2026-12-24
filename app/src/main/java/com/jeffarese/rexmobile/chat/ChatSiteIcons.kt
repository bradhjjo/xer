package com.jeffarese.rexmobile.chat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

internal fun sourceSiteName(host: String): String {
    val display = host.removeSuffix(".").removePrefix("www.")
    return if (isPublicSourceHost(display) && display.count { it == '.' } == 1) display.substringBefore('.') else display
}

private val dnsLabel = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
private val nonPublicSuffixes = setOf("localhost", "local", "internal", "test", "example", "invalid", "lan", "home", "onion", "arpa", "corp", "private", "intranet")

internal fun isPublicSourceHost(host: String): Boolean {
    val name = host.lowercase(Locale.ROOT).removeSuffix(".")
    val labels = name.split('.')
    return name.length <= 253 && labels.size >= 2 && labels.all(dnsLabel::matches) &&
        labels.last().first() in 'a'..'z' && labels.last() !in nonPublicSuffixes &&
        name != "ts.net" && !name.endsWith(".ts.net")
}

internal object ChatSiteIcons {
    private const val MAX_BYTES = 64L * 1024
    private const val MAX_EDGE = 128
    private val google = "https://www.google.com/s2/favicons".toHttpUrl()
    private val io = Dispatchers.IO.limitedParallelism(3)
    private val locks = List(3) { Mutex() }
    private val http = OkHttpClient.Builder().followRedirects(false).callTimeout(6, TimeUnit.SECONDS).build()
    private class IconResult(val bitmap: Bitmap?)
    private val icons = LruCache<String, IconResult>(64)

    suspend fun load(host: String): Bitmap? {
        val name = host.lowercase(Locale.ROOT).removeSuffix(".")
        if (!isPublicSourceHost(name)) return null
        return locks[Math.floorMod(name.hashCode(), locks.size)].withLock {
            icons.get(name)?.let { return@withLock it.bitmap }
            val url = google.newBuilder().addQueryParameter("domain", name).addQueryParameter("sz", "64").build()
            val result = request(url, allowGoogleRedirect = true)
            icons.put(name, IconResult(result))
            result
        }
    }

    private suspend fun request(url: HttpUrl, allowGoogleRedirect: Boolean): Bitmap? = coroutineScope {
        val call = http.newCall(Request.Builder().url(url).build())
        val pending = async(io) {
            try {
                call.execute().use { response ->
                    val redirect = if (allowGoogleRedirect && response.isRedirect) {
                        response.header("Location")?.let(url::resolve)?.takeIf {
                            it.isHttps && it.port == 443 && it.host.endsWith(".gstatic.com") &&
                                it.username.isEmpty() && it.password.isEmpty()
                        }
                    } else null
                    if (redirect == null) decode(response) to null else null to redirect
                }
            } catch (_: IOException) {
                null to null
            }
        }
        val (bitmap, redirect) = try {
            pending.await()
        } finally {
            call.cancel()
        }
        if (redirect == null) bitmap else request(redirect, allowGoogleRedirect = false)
    }

    private fun decode(response: Response): Bitmap? {
        val body = response.body ?: return null
        if (!response.isSuccessful || body.contentType()?.type != "image" || body.contentLength() > MAX_BYTES) return null
        val source = body.source()
        if (source.request(MAX_BYTES + 1)) return null
        val bytes = source.readByteArray()
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth !in 1..MAX_EDGE || options.outHeight !in 1..MAX_EDGE) return null
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
