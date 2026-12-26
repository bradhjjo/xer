package com.jeffarese.rexmobile.rex

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

internal class TunnelStreamClosed(val code: Int, val reason: String) :
    IOException("Rex tunnel stream closed ($code)${if (reason.isBlank()) "" else ": $reason"}")

internal data class TunnelTicket(val baseUrl: String, val ticket: String)

internal class TunnelSocketFactory(private val create: () -> TunnelSocket) : SocketFactory() {
    override fun createSocket() = create()
    override fun createSocket(host: String, port: Int): Socket = unsupported()
    override fun createSocket(host: InetAddress, port: Int): Socket = unsupported()
    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket = unsupported()
    override fun createSocket(host: InetAddress, port: Int, localHost: InetAddress, localPort: Int): Socket = unsupported()
    private fun unsupported(): Nothing = throw SocketException("Use an unconnected Rex tunnel socket")
}

/** One HTTP/1 connection. Each binary message after WELCOME is data, with an empty message as FIN. */
internal class TunnelSocket(
    private val scope: CoroutineScope,
    private val webSockets: OkHttpClient,
    private val ticket: suspend (TunnelSocket) -> TunnelTicket,
    private val released: (TunnelSocket) -> Unit = {},
    private val writeTimeoutMs: Int = 10_000,
) : Socket() {
    private val monitor = Object()
    private var dial: Job? = null
    private var webSocket: WebSocket? = null
    private var greeting = false
    private var closed = false
    private var inputShutdown = false
    private var outputShutdown = false
    private var remoteEof = false
    private var incoming: ByteBuffer? = null
    private var failure: IOException? = null
    private var readTimeoutMs = 0

    override fun connect(endpoint: SocketAddress, timeout: Int) {
        try {
            synchronized(monitor) {
                checkOpen()
                if (dial != null) throw SocketException("Rex tunnel already connected")
                dial = scope.launch(Dispatchers.IO) {
                    try {
                        val target = ticket(this@TunnelSocket)
                        synchronized(monitor) {
                            checkOpen()
                            webSocket = openBytesWebSocket(webSockets, target.baseUrl, target.ticket, listener)
                        }
                    } catch (e: TimeoutCancellationException) {
                        fail(SocketTimeoutException("Rex tunnel ticket timed out").apply { initCause(e) })
                    } catch (e: CancellationException) {
                        fail(SocketException("Rex tunnel connection canceled").apply { initCause(e) })
                        throw e
                    } catch (e: Exception) {
                        fail(e as? IOException ?: IOException(e.message ?: "Couldn't connect to Rex", e))
                    }
                }
                val limit = deadline(timeout)
                while (!greeting) {
                    checkOpen()
                    await(limit)
                }
                // A provider close can race with WELCOME, before the first HTTP write.
                checkOpen()
            }
        } catch (e: IOException) {
            close()
            throw e
        }
    }

    override fun connect(endpoint: SocketAddress) = connect(endpoint, 0)
    override fun setSoTimeout(timeout: Int) = synchronized(monitor) { readTimeoutMs = timeout }
    override fun getSoTimeout(): Int = synchronized(monitor) { readTimeoutMs }
    override fun isConnected() = synchronized(monitor) { greeting }
    override fun isClosed() = synchronized(monitor) { closed }
    override fun isInputShutdown() = synchronized(monitor) { inputShutdown }
    override fun isOutputShutdown() = synchronized(monitor) { outputShutdown }

    override fun getInputStream(): InputStream = input
    override fun getOutputStream(): OutputStream = output

    private val listener = object : BytesListener() {
        override fun onReady() = synchronized(monitor) {
            greeting = true
            monitor.notifyAll()
        }

        override fun onBytes(bytes: ByteString) = synchronized(monitor) {
            // Hold at most one frame plus the one being delivered. When the caller stops reading,
            // stop reading WebSocket frames so TCP can apply back-pressure to Rex.
            while (incoming != null && !closed && !inputShutdown) monitor.wait()
            if (closed || inputShutdown || failure != null) return@synchronized
            if (remoteEof) {
                fail(IOException("Rex sent data after EOF"))
            } else if (bytes.size == 0) {
                remoteEof = true
            } else {
                incoming = bytes.asByteBuffer()
            }
            monitor.notifyAll()
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            synchronized(monitor) {
                if (code != 1000 || !remoteEof) fail(TunnelStreamClosed(code, reason))
            }
            webSocket.close(1000, null)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            fail(IOException("Lost the Rex tunnel stream", t))
        }
    }

    private val input = object : InputStream() {
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) == -1) -1 else one[0].toInt() and 0xff
        }

        override fun read(buffer: ByteArray, offset: Int, count: Int): Int = synchronized(monitor) {
            requireBounds(buffer, offset, count)
            if (count == 0) return 0
            val limit = deadline(readTimeoutMs)
            while (true) {
                if (closed) throw SocketException("Rex tunnel socket closed")
                if (inputShutdown) return -1
                val frame = incoming
                if (frame != null) {
                    val read = minOf(count, frame.remaining())
                    frame.get(buffer, offset, read)
                    if (!frame.hasRemaining()) {
                        incoming = null
                        monitor.notifyAll()
                    }
                    return read
                }
                failure?.let { throw it }
                if (remoteEof) return -1
                await(limit)
            }
            @Suppress("UNREACHABLE_CODE")
            -1
        }

        override fun available() = synchronized(monitor) { incoming?.remaining() ?: 0 }
        override fun close() = this@TunnelSocket.close()
    }

    private val output = object : OutputStream() {
        override fun write(byte: Int) = write(byteArrayOf(byte.toByte()), 0, 1)

        override fun write(buffer: ByteArray, offset: Int, count: Int) = synchronized(monitor) {
            requireBounds(buffer, offset, count)
            val limit = deadline(writeTimeoutMs)
            var sent = 0
            while (sent < count) {
                val size = minOf(CHUNK, count - sent)
                send(buffer.toByteString(offset + sent, size), limit)
                sent += size
            }
        }

        override fun close() = this@TunnelSocket.close()
    }

    override fun shutdownInput() = synchronized(monitor) {
        inputShutdown = true
        incoming = null
        monitor.notifyAll()
    }

    override fun shutdownOutput() = synchronized(monitor) {
        if (!outputShutdown) {
            send(ByteString.EMPTY, deadline(writeTimeoutMs))
            outputShutdown = true
        }
    }

    private fun send(bytes: ByteString, limit: Long) {
        checkOpen()
        if (outputShutdown) throw SocketException("Rex tunnel output is shut down")
        val socket = webSocket?.takeIf { greeting } ?: throw SocketException("Rex tunnel not connected")
        // OkHttp drains queueSize after the network write. Limit the queue before copying another
        // chunk. Poll only while full because OkHttp exposes no writable callback.
        while (socket.queueSize() >= 4L * CHUNK) {
            await(limit, 10)
            checkOpen()
        }
        if (!socket.send(bytes)) {
            checkOpen()
            throw SocketException("Couldn't write to the Rex tunnel")
        }
    }

    private fun checkOpen() {
        if (closed) throw SocketException("Rex tunnel socket closed")
        failure?.let { throw it }
    }

    private fun fail(error: IOException) = synchronized(monitor) {
        if (failure == null) failure = error
        monitor.notifyAll()
    }

    private fun await(limit: Long, pollMs: Long = Long.MAX_VALUE) {
        val remaining = if (limit == Long.MAX_VALUE) pollMs else {
            val nanos = limit - System.nanoTime()
            if (nanos <= 0) throw SocketTimeoutException("Rex tunnel timed out")
            minOf(pollMs, TimeUnit.NANOSECONDS.toMillis(nanos).coerceAtLeast(1))
        }
        try {
            monitor.wait(if (remaining == Long.MAX_VALUE) 0 else remaining)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Interrupted Rex tunnel").apply { initCause(e) }
        }
    }

    override fun close() {
        synchronized(monitor) {
            if (closed) return
            closed = true
            incoming = null
            dial?.cancel()
            webSocket?.let {
                if (remoteEof && outputShutdown && failure == null) it.close(1000, null)
                else it.cancel()
            }
            monitor.notifyAll()
        }
        released(this)
    }

    private companion object {
        const val CHUNK = 64 * 1024
        fun deadline(timeout: Int) = if (timeout == 0) Long.MAX_VALUE
            else System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout.toLong())

        fun requireBounds(buffer: ByteArray, offset: Int, count: Int) {
            if (offset < 0 || count < 0 || offset > buffer.size - count) throw IndexOutOfBoundsException()
        }
    }
}
