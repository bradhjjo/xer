package com.jeffarese.rexmobile.chat

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class ChatImagesTest {
    @Test fun theSameImageUrlIsCachedSeparatelyForEachHostAndRexAddress() = runBlocking {
        val requests = AtomicInteger()
        val png = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+kvZkAAAAASUVORK5CYII=",
        )
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(png.toResponseBody("image/png".toMediaType())).build()
        }.build()
        val images = ChatImages(http)
        val url = "http://localhost/v1/panes/a/chat/images/id".toHttpUrl()
        val first = images.load("a", "https://first.example", url, "image/png", original = false)
        assertNotNull(first)
        assertSame(first, images.load("a", "https://first.example", url, "image/png", original = false))
        val second = images.load("b", "https://second.example", url, "image/png", original = false)
        assertNotNull(second)
        assertNotSame(first, second)
        assertNotNull(images.load("a", "https://moved.example", url, "image/png", original = false))
        assertEquals(3, requests.get())
    }
}
