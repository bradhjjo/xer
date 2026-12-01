package com.jeffarese.rexmobile.rex

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID

class TerminalUploadTest {
    private val ticket = "AAECAwQFBgcICQoLDA0ODw"
    private val host = "http://localhost:1234"

    @Test fun uploadRequestHasBatchAndPerFileIdentity() {
        val batch = UUID.randomUUID()
        val first = TerminalUploadFile("image.png", 86, { error("not opened") })
        val second = TerminalUploadFile("a file.txt", 0, { error("not opened") })
        val request = terminalUploadRequest("session:a", "block:b", batch, 2, 1, second)
        assertEquals("session:a", request.str("session_id"))
        assertEquals("block:b", request.str("block_id"))
        val args = request.getValue("args").jsonObject
        assertEquals(batch.toString(), args.str("batch"))
        assertEquals(2L, args.long("count"))
        assertEquals(1L, args.long("index"))
        assertEquals(0L, args.long("size"))
        assertEquals("a file.txt", args.str("name"))
        assertEquals("upload:${second.id}", args.str("ref"))
        assertTrue(args.str("ref")!!.matches(Regex("upload:[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")))
        assertNotEquals(first.id, second.id)
    }

    @Test fun streamsBoundedBinaryChunksThenExplicitEof() = runBlocking {
        val original = ByteArray(200_000) { (it % 241).toByte() }
        val socket = UploadSocket(ticket)
        var closed = false
        val file = TerminalUploadFile("binary", original.size.toLong(), {
            object : ByteArrayInputStream(original) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    assertTrue(len <= 64 * 1024)
                    return super.read(b, off, minOf(len, 11_000))
                }
                override fun close() { closed = true }
            }
        })
        var committing = false
        sendUploadBytes(socket, host, ticket, file, beforeEof = {
            assertArrayEquals(original, socket.received.toByteArray())
            assertFalse(socket.eof)
            committing = true
        })
        assertTrue(committing)
        assertTrue(socket.eof)
        assertTrue(closed)
        assertFalse(socket.canceled)
    }

    @Test fun brokenConnectionAndChangedFileNeverCommit() = runBlocking {
        for (socket in listOf(UploadSocket(ticket, failAfterChunk = true), UploadSocket(ticket))) {
            val file = TerminalUploadFile("changed", 6, { ByteArrayInputStream(ByteArray(5)) })
            val failure = runCatching { sendUploadBytes(socket, host, ticket, file, beforeEof = { error("committed") }) }
            assertTrue(failure.exceptionOrNull() is IOException)
            assertFalse(socket.eof)
            assertTrue(socket.canceled)
        }
    }

    @Test fun unexpectedServerCloseAfterEofIsAnError() = runBlocking {
        val socket = UploadSocket(ticket, completionCode = 4006)
        val file = TerminalUploadFile("empty", 0, { ByteArrayInputStream(ByteArray(0)) })
        val failure = runCatching { sendUploadBytes(socket, host, ticket, file) }
        assertTrue(failure.exceptionOrNull() is IOException)
        assertTrue(socket.eof)
    }

    private class UploadSocket(
        val ticket: String,
        val failAfterChunk: Boolean = false,
        val completionCode: Int = 1000,
    ) : OkHttpClient() {
        val received = ByteArrayOutputStream()
        var eof = false
        var canceled = false
        override fun newWebSocket(request: Request, listener: WebSocketListener): WebSocket {
            assertEquals("/api/data", request.url.encodedPath)
            assertEquals(BYTES_PROTOCOL, request.header("Sec-WebSocket-Protocol"))
            val socket = object : WebSocket {
                private var hello = false
                override fun request() = request
                override fun queueSize() = 0L
                override fun cancel() { canceled = true }
                override fun close(code: Int, reason: String?) = true
                override fun send(text: String) = error("Unexpected text")
                override fun send(bytes: ByteString): Boolean {
                    when {
                        !hello -> {
                            hello = true
                            assertArrayEquals(DataHandshake.hello(ticket), bytes.toByteArray())
                            listener.onMessage(this, ByteString.of(*ByteArray(32).apply { this[0] = 0x81.toByte() }))
                        }
                        bytes.size == 0 -> {
                            eof = true
                            listener.onClosing(this, completionCode, "")
                        }
                        else -> {
                            received.write(bytes.toByteArray())
                            if (failAfterChunk) listener.onFailure(this, IOException("lost"), null)
                        }
                    }
                    return true
                }
            }
            listener.onOpen(socket, Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(101).message("Switching Protocols").header("Sec-WebSocket-Protocol", BYTES_PROTOCOL).build())
            return socket
        }
    }
}
