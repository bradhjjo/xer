package com.jeffarese.rexmobile.chat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

private val mimeTypes = setOf("image/png", "image/jpeg", "image/webp", "image/gif")
private val imageId = Regex("[a-f0-9]{32}")

internal data class ChatImageSource(val pane: HttpUrl, private val hostId: String, private val hostUrl: String, private val loader: ChatImages) {
    suspend fun load(image: ChatImage, original: Boolean, square: Boolean = false): Bitmap? {
        if (!imageId.matches(image.id) || image.mediaType !in mimeTypes) return null
        val url = pane.newBuilder().addPathSegments("chat/images").addPathSegment(image.id).apply {
            if (original) addQueryParameter("original", "1")
            else if (square) addQueryParameter("square", "1")
        }.build()
        return loader.load(hostId, hostUrl, url, image.mediaType, original, square)
    }
}

internal class ChatImages(http: OkHttpClient) {
    private val http = http.newBuilder().followRedirects(false).callTimeout(15, TimeUnit.SECONDS).build()
    private val io = Dispatchers.IO.limitedParallelism(2)
    private data class CacheKey(val hostId: String, val hostUrl: String, val url: HttpUrl)
    private val thumbnails = object : LruCache<CacheKey, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: CacheKey, value: Bitmap) = value.allocationByteCount
    }

    suspend fun load(hostId: String, hostUrl: String, url: HttpUrl, mimeType: String, original: Boolean, square: Boolean = false): Bitmap? = coroutineScope {
        val key = CacheKey(hostId, hostUrl, url)
        if (!original) thumbnails.get(key)?.let { return@coroutineScope it }
        // A feed without Pillow returns the original even for a thumbnail request.
        val acceptedTypes = if (original || mimeType == "image/png") mimeType else "image/png, $mimeType"
        val cap = 8L * 1024 * 1024
        val edge = if (original || square) 2048 else 512
        val call = http.newCall(Request.Builder().url(url).header("Accept", acceptedTypes).build())
        val read = async(io) {
            try {
                call.execute().use { response ->
                    val body = response.body ?: return@use null
                    val media = body.contentType() ?: return@use null
                    val type = "${media.type}/${media.subtype}"
                    if (!response.isSuccessful || (type != mimeType && (original || type != "image/png")) ||
                        body.contentLength() > cap
                    ) {
                        return@use null
                    }
                    val source = body.source()
                    if (source.request(cap + 1)) return@use null
                    val decoded = decode(source.readByteArray(), edge) ?: return@use null
                    val thumbnail = if (square) squareThumbnail(decoded) else decoded
                    if (!original) thumbnails.put(key, thumbnail)
                    thumbnail
                }
            } catch (_: IOException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        try {
            read.await()
        } finally {
            call.cancel()
        }
    }

    private fun decode(bytes: ByteArray, edge: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                val width = info.size.width
                val height = info.size.height
                require(safeDimensions(width, height))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val largest = maxOf(width, height)
                if (largest > edge) decoder.setTargetSize(
                    (width * edge.toLong() / largest).toInt().coerceAtLeast(1),
                    (height * edge.toLong() / largest).toInt().coerceAtLeast(1),
                )
            }
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (!safeDimensions(options.outWidth, options.outHeight)) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) > edge * options.inSampleSize) options.inSampleSize *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private fun squareThumbnail(bitmap: Bitmap): Bitmap {
        val edge = minOf(bitmap.width, bitmap.height)
        val crop = Bitmap.createBitmap(bitmap, (bitmap.width - edge) / 2, (bitmap.height - edge) / 2, edge, edge)
        return if (edge <= 512) crop else Bitmap.createScaledBitmap(crop, 512, 512, true)
    }

    private fun safeDimensions(width: Int, height: Int) =
        width > 0 && height > 0 && width.toLong() * height <= 16L * 1024 * 1024
}
