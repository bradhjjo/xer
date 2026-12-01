package com.jeffarese.rexmobile.rex

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.IOException
import java.io.InputStream
import java.util.UUID

internal const val BYTES_PROTOCOL = "rex.data.bytes.v1"
private const val UPLOAD_REVISION = 11
private const val UPLOAD_BEGIN = "$TERMINAL_CREATOR.upload_begin"
private const val CHUNK_BYTES = 64 * 1024

internal data class TerminalUploadFile(
    val name: String,
    val size: Long,
    val open: () -> InputStream,
    val id: UUID = UUID.randomUUID(),
    val image: Boolean = false,
)

internal fun terminalUploadRequest(
    session: String, block: String, batch: UUID, count: Int, index: Int, file: TerminalUploadFile,
) = buildJsonObject {
    put("session_id", session)
    put("block_id", block)
    putJsonObject("args") {
        put("batch", batch.toString())
        put("count", count)
        put("index", index)
        put("name", file.name)
        put("ref", "upload:${file.id}")
        put("size", file.size)
    }
}

/** Open revision 11 just for the upload, so ordinary terminal connections still work with older servers. */
internal suspend fun uploadTerminalFiles(
    http: OkHttpClient, baseUrl: String, session: String, block: String, files: List<TerminalUploadFile>,
    checkBeforeUpload: () -> Unit, beforeBatchCommit: () -> Unit,
) = withTimeout(120_000) {
    val ready = CompletableDeferred<Unit>()
    val control = ControlConnection(http, baseUrl, object : ControlListener {
        override fun onWelcome(welcome: Welcome) { ready.complete(Unit) }
        override fun onEvent(seq: Long, event: JsonObject) = Unit
        override fun onClosed(code: Int, reason: String) {
            ready.completeExceptionally(IOException("Upload connection unavailable (Rex API revision 11 required)."))
        }
    }, reconnectToken = null, apiRevision = UPLOAD_REVISION)
    try {
        withTimeout(10_000) { ready.await() }
        control.call("session.attach", buildJsonObject { put("session_id", session) }, 10_000)
        val batch = UUID.randomUUID()
        files.forEachIndexed { index, file ->
            checkBeforeUpload()
            val result = control.call(UPLOAD_BEGIN, terminalUploadRequest(session, block, batch, files.size, index, file), 10_000)
            val ticket = (result as? JsonObject)?.str("ticket") ?: throw IOException("Rex did not return an upload ticket.")
            sendUploadBytes(http, baseUrl, ticket, file, checkBeforeUpload) {
                if (index == files.lastIndex) beforeBatchCommit()
            }
        }
    } finally {
        control.close()
    }
}

/** Binary HELLO/WELCOME, raw binary chunks, then an empty binary frame for EOF. Rex closes with 1000 on success. */
internal suspend fun sendUploadBytes(
    http: OkHttpClient, baseUrl: String, ticket: String, file: TerminalUploadFile,
    checkBeforeUpload: () -> Unit = {}, beforeEof: () -> Unit = {},
) = withTimeout(60_000) {
    val hello = DataHandshake.hello(ticket).toByteString()
    val ready = CompletableDeferred<Unit>()
    val done = CompletableDeferred<Unit>()
    val eof = java.util.concurrent.atomic.AtomicBoolean()
    fun fail(error: Throwable) {
        ready.completeExceptionally(error)
        done.completeExceptionally(error)
    }
    val socket = http.newWebSocket(
        Request.Builder().url("${ControlConnection.toWs(baseUrl)}/api/data")
            .header("Sec-WebSocket-Protocol", BYTES_PROTOCOL).build(),
        object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (response.header("Sec-WebSocket-Protocol") != BYTES_PROTOCOL || !webSocket.send(hello)) {
                    fail(IOException("Could not open the Rex upload stream."))
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                when (val reply = DataHandshake.decode(bytes.toByteArray())) {
                    is DataHandshake.Welcome -> if (!ready.complete(Unit)) fail(IOException("Unexpected upload response."))
                    is DataHandshake.Reject -> fail(IOException("Upload rejected: ${DataHandshake.rejectReasons[reply.reason] ?: reply.reason}."))
                    null -> fail(IOException("Unexpected upload response."))
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) = fail(IOException("Unexpected upload response."))

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                if (code == 1000 && eof.get()) done.complete(Unit)
                else fail(IOException("Rex upload stream closed ($code)."))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                fail(IOException("Lost the Rex upload connection.", t))
        },
    )
    var succeeded = false
    try {
        withTimeout(10_000) { ready.await() }
        checkBeforeUpload()
        val input = runInterruptible(Dispatchers.IO) { file.open() }
        try {
            val buffer = ByteArray(CHUNK_BYTES)
            var remaining = file.size
            while (remaining > 0) {
                // OkHttp only queues send(); bound the queue independently of the file size.
                while (socket.queueSize() >= 4L * CHUNK_BYTES && !done.isCompleted) delay(10)
                if (done.isCompleted) done.await()
                val count = runInterruptible(Dispatchers.IO) { input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt()) }
                if (count <= 0) throw IOException("${file.name} changed size or couldn’t be read.")
                if (!socket.send(buffer.toByteString(0, count))) throw IOException("Could not send upload bytes.")
                remaining -= count
            }
            if (runInterruptible(Dispatchers.IO) { input.read() } != -1) throw IOException("${file.name} changed size.")
        } finally {
            input.close()
        }
        // Drain the local queue before allowing Rex to paste. Check again immediately before EOF.
        while (socket.queueSize() != 0L && !done.isCompleted) delay(10)
        if (done.isCompleted) done.await()
        checkBeforeUpload()
        beforeEof()
        eof.set(true)
        if (!socket.send(ByteString.EMPTY)) throw IOException("Could not finish the upload stream.")
        done.await()
        succeeded = true
    } finally {
        if (!succeeded) socket.cancel()
    }
}
