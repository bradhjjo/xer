package com.jeffarese.rexmobile.rex

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private const val UPLOAD_REVISION = 23
private const val FS_CREATOR = "com.superlogical.fs"
private const val CHUNK_BYTES = 64 * 1024
private const val TAR_BLOCK = 512
/** A large upload on a slow link takes as long as it needs, but not this long without getting anywhere. */
private const val STALL_MS = 60_000L

internal data class TerminalUploadFile(val name: String, val size: Long, val open: () -> InputStream, val image: Boolean = false)
internal data class UploadedChatFile(val path: String, val image: Boolean)

// ASCII, no whitespace/shell syntax, basename only; leave room for a collision suffix and USTAR paths.
internal fun uploadNames(names: List<String>): List<String> {
    val used = mutableSetOf<String>()
    return names.map { original ->
        val clean = original.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_").trim('.').ifEmpty { "attachment" }
        val ext = clean.substringAfterLast('.', "").take(12).let { if (it.isEmpty()) "" else ".$it" }
        val stem = clean.substringBeforeLast('.').take(54)
        var name = stem + ext
        var suffix = 2
        while (!used.add(name.lowercase())) name = "$stem-${suffix++}$ext"
        name
    }
}

internal class ChatUploadArchive(files: List<TerminalUploadFile>, batch: UUID = UUID.randomUUID()) {
    val directory = ".cache/xer-uploads/$batch"
    private val dirs = listOf(".cache", ".cache/xer-uploads", directory)
    private val entries = uploadNames(files.map { it.name }).zip(files)

    fun request(session: String, block: String) = buildJsonObject {
        put("session_id", session)
        put("block_id", block)
        putJsonObject("args") {
            put("path", "~/")
            put("ref", "upload:${UUID.randomUUID()}")
            put("roots", 1)
            put("entries", dirs.size + entries.size)
            put("size", entries.sumOf { it.second.size })
        }
    }

    fun uploaded(home: String): List<UploadedChatFile> {
        if (!home.startsWith('/') || home.any(Char::isISOControl)) throw IOException("Rex did not return a supported absolute path.")
        return entries.map { (name, file) -> UploadedChatFile("${home.trimEnd('/')}/$directory/$name", file.image) }
    }

    // Send the parents as directory entries, so they need not exist. Rex merges existing parent
    // directories without changing their permissions, and commits only after receiving the whole tar.
    suspend fun write(send: suspend (ByteArray, Int) -> Unit) {
        val buffer = ByteArray(CHUNK_BYTES)
        val padding = ByteArray(2 * TAR_BLOCK)
        for (dir in dirs) send(tarHeader("$dir/", 0, true), TAR_BLOCK)
        for ((name, file) in entries) {
            send(tarHeader("$directory/$name", file.size, false), TAR_BLOCK)
            file.open().use { input -> // Called on IO, including close on failure/cancellation.
                var remaining = file.size
                while (remaining > 0) {
                    val count = runInterruptible { input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt()) }
                    if (count <= 0) throw IOException("${file.name} changed size or couldn’t be read.")
                    send(buffer, count)
                    remaining -= count
                }
                if (runInterruptible { input.read() } != -1) throw IOException("${file.name} changed size.")
            }
            val pad = ((TAR_BLOCK - file.size % TAR_BLOCK) % TAR_BLOCK).toInt()
            if (pad != 0) send(padding, pad)
        }
        send(padding, padding.size)
    }
}

private fun tarHeader(path: String, size: Long, directory: Boolean): ByteArray = ByteArray(TAR_BLOCK).apply {
    fun text(at: Int, text: String) { text.toByteArray(Charsets.US_ASCII).copyInto(this, at) }
    fun octal(at: Int, width: Int, number: Long) = text(at, number.toString(8).padStart(width - 1, '0'))
    // The file name and its parent may exceed 100 bytes together, so use the USTAR prefix field.
    text(0, path.trimEnd('/').substringAfterLast('/') + if (directory) "/" else "")
    text(345, path.trimEnd('/').substringBeforeLast('/', ""))
    octal(100, 8, if (directory) 448 else 384) // 0700 / 0600
    octal(108, 8, 0)
    octal(116, 8, 0)
    octal(124, 12, size)
    octal(136, 12, System.currentTimeMillis() / 1000)
    fill(' '.code.toByte(), 148, 156)
    this[156] = (if (directory) '5' else '0').code.toByte()
    text(257, "ustar\u000000")
    octal(148, 7, sumOf { (it.toInt() and 255) }.toLong())
    this[154] = 0
}

/** Use a detached fs block, like rex cp. This connection never sends input to the terminal. */
internal suspend fun uploadTerminalFiles(
    http: OkHttpClient, baseUrl: String, session: String, files: List<TerminalUploadFile>,
): List<UploadedChatFile> = withContext(Dispatchers.IO) {
    val archive = ChatUploadArchive(files)
    val ready = CompletableDeferred<Unit>()
    val control = ControlConnection(http, baseUrl, object : ControlListener {
        override fun onWelcome(welcome: Welcome) { ready.complete(Unit) }
        override fun onEvent(seq: Long, event: JsonObject) = Unit
        override fun onClosed(code: Int, reason: String) {
            ready.completeExceptionally(IOException("Upload connection unavailable (Rex API revision $UPLOAD_REVISION required)."))
        }
    }, reconnectToken = null, apiRevision = UPLOAD_REVISION)
    var block: String? = null
    try {
        withTimeout(10_000) { ready.await() }
        control.call("session.attach", buildJsonObject { put("session_id", session) }, 10_000)
        val created = control.call("session.new_block", buildJsonObject {
            put("session_id", session)
            put("flavor", "$FS_CREATOR.fs")
        }, 10_000) as? JsonObject
        val id = created?.str("block_id") ?: throw IOException("Rex did not create a filesystem block.")
        block = id
        val result = control.call("$FS_CREATOR.upload_begin", archive.request(session, id), 10_000) as? JsonObject
        val ticket = result?.str("ticket") ?: throw IOException("Rex did not return an upload ticket.")
        val home = result.str("path") ?: throw IOException("Rex did not return an upload path.")
        val paths = archive.uploaded(home)
        // On a slow link a pong waits behind the data on its way, so a ping would end the upload, and one
        // write can take longer than OkHttp's usual 10 s.
        val dataHttp = http.newBuilder().pingInterval(0, MILLISECONDS).writeTimeout(STALL_MS, MILLISECONDS).build()
        sendUploadBytes(dataHttp, baseUrl, ticket, write = archive::write)
        paths
    } finally {
        withContext(NonCancellable) {
            try {
                block?.let { id ->
                    runCatching { control.call("block.close", buildJsonObject {
                        put("session_id", session)
                        put("block_id", id)
                    }, 5_000) }
                }
            } finally {
                control.close()
            }
        }
    }
}

/** Binary HELLO/WELCOME, raw tar chunks, then empty binary EOF in each direction and a normal close. */
internal suspend fun sendUploadBytes(
    http: OkHttpClient, baseUrl: String, ticket: String, stallMs: Long = STALL_MS,
    write: suspend (suspend (ByteArray, Int) -> Unit) -> Unit,
) = coroutineScope {
    val ready = CompletableDeferred<Unit>()
    val done = CompletableDeferred<Unit>()
    val eof = AtomicBoolean()
    val serverEof = AtomicBoolean()
    fun fail(error: Throwable) {
        ready.completeExceptionally(error)
        done.completeExceptionally(error)
    }
    val socket = openBytesWebSocket(http, baseUrl, ticket, object : BytesListener() {
        override fun onReady() { ready.complete(Unit) }

        override fun onBytes(bytes: ByteString) {
            // Rex can finish its output first, e.g. if it rejects the tar early. The following
            // close reports the actual outcome; the server's EOF alone isn't success.
            if (bytes.size == 0 && serverEof.compareAndSet(false, true)) return
            fail(IOException("Unexpected Rex upload frame (${bytes.size} bytes)."))
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            if (code == 1000 && eof.get() && serverEof.get()) done.complete(Unit)
            else fail(IOException("Rex upload stream closed ($code)${if (reason.isBlank()) "." else ": $reason"}"))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
            fail(IOException("Lost the Rex upload connection.", t))
    })
    var succeeded = false
    val queued = AtomicLong()
    // Failing this scope also ends a write waiting on a file that gives nothing.
    val watchdog = launch {
        while (true) {
            val sent = queued.get() - socket.queueSize()
            withTimeoutOrNull(stallMs) {
                while (queued.get() - socket.queueSize() == sent) delay(minOf(250, stallMs / 10))
            } ?: throw IOException("The upload stopped getting through. Check the connection and try again.")
        }
    }
    try {
        withTimeout(10_000) { ready.await() }
        write { bytes, count ->
            while (socket.queueSize() >= 4L * CHUNK_BYTES && !done.isCompleted) delay(10)
            if (done.isCompleted) done.await()
            if (!socket.send(bytes.toByteString(0, count))) throw IOException("Could not send upload bytes.")
            queued.addAndGet(count.toLong())
        }
        if (done.isCompleted) done.await()
        eof.set(true)
        if (!socket.send(ByteString.EMPTY)) throw IOException("Could not finish the upload stream.")
        done.await()
        succeeded = true
    } finally {
        watchdog.cancel()
        if (!succeeded) socket.cancel()
    }
}
