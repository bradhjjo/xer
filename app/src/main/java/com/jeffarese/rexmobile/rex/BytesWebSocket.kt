package com.jeffarese.rexmobile.rex

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.IOException

internal const val BYTES_PROTOCOL = "rex.data.bytes.v1"

internal abstract class BytesListener : WebSocketListener() {
    abstract fun onReady()
    abstract fun onBytes(bytes: ByteString)

    private var welcomed = false

    internal lateinit var hello: ByteString

    final override fun onOpen(webSocket: WebSocket, response: Response) {
        if (response.header("Sec-WebSocket-Protocol") != BYTES_PROTOCOL || !webSocket.send(hello)) {
            protocolFailure(webSocket, "Could not open the Rex byte stream.")
        }
    }

    final override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
        if (welcomed) {
            onBytes(bytes)
            return
        }
        when (val reply = DataHandshake.decode(bytes.toByteArray())) {
            is DataHandshake.Welcome -> {
                welcomed = true
                onReady()
            }
            is DataHandshake.Reject -> protocolFailure(
                webSocket, "Rex byte stream rejected: ${DataHandshake.rejectReasons[reply.reason] ?: reply.reason}.",
            )
            null -> protocolFailure(webSocket, "Unexpected Rex byte stream greeting.")
        }
    }

    final override fun onMessage(webSocket: WebSocket, text: String) =
        protocolFailure(webSocket, "Unexpected text frame on a Rex byte stream.")

    private fun protocolFailure(webSocket: WebSocket, message: String) {
        onFailure(webSocket, IOException(message), null)
        webSocket.cancel()
    }
}

internal fun openBytesWebSocket(
    http: OkHttpClient, baseUrl: String, ticket: String, listener: BytesListener,
): WebSocket {
    listener.hello = DataHandshake.hello(ticket).toByteString()
    return http.newWebSocket(
        Request.Builder().url("${ControlConnection.toWs(baseUrl)}/api/data")
            .header("Sec-WebSocket-Protocol", BYTES_PROTOCOL).build(),
        listener,
    )
}
