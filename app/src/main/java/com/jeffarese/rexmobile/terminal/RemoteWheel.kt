package com.jeffarese.rexmobile.terminal

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.jeffarese.rexmobile.terminal.view.TerminalView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sign

internal class RemoteWheel(
    private val scope: CoroutineScope,
    private val main: Handler,
    private val displayAcceptsInput: () -> Boolean,
    private val claudeMode: () -> Boolean,
    private val emulatorRows: () -> Int?,
    private val wheelEventPayload: (JsonObject) -> JsonObject,
    private val sendWheelEvent: suspend (JsonObject) -> Unit,
) {
    // Scrolling a program that reads the mouse, such as Claude Code in fullscreen mode. Main thread.
    private val wheelPacer = WheelPacer()
    private var wheelColumn = 0
    private var wheelRow = 0
    private var wheelLoop: Job? = null
    /** The last wheel event sent; once it is answered, so are the ones before it, as block.event runs in order. */
    @Volatile private var lastWheelCall: Job? = null
    /** The direction of the last wheel event sent, 1 down or -1 up; 0 before any. */
    private var lastWheelDirection = 0
    internal val lastDirection: Int
        get() = lastWheelDirection
    private val scrollLag = ScrollLag()
    private val _scrollLagged = MutableStateFlow(false)
    /** Wheel scrolling here has waited long on the network (see [ScrollLag]). Stays true once seen. */
    val scrollLagged: StateFlow<Boolean> = _scrollLagged

    val wheelSink = object : TerminalView.WheelSink {
        override fun scrollLines(lines: Int, column: Int, row: Int) = scrollWheel(lines, column, row)
        override fun stopScrolling(): Boolean = stopWheel()
    }

    /**
     * Scroll the program by [lines], positive towards the end, as wheel events over cell [column],
     * [row] (from 0), sent in batches that it scrolls by about that much. See [WheelPacer].
     */
    fun scrollWheel(lines: Int, column: Int, row: Int) {
        if (lines == 0 || !displayAcceptsInput()) return
        wheelColumn = column
        wheelRow = row
        wheelPacer.claude = claudeMode()
        // A screen or so of lines can wait to be sent; beyond that the finger is far ahead anyway.
        wheelPacer.add(lines, max(20, emulatorRows() ?: 24))
        if (wheelLoop?.isActive != true) wheelLoop = scope.launch { pumpWheel() }
    }

    /** Drop wheel lines not sent yet. True if a scroll was still under way. */
    fun stopWheel(): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { stopWheel() }
            return false
        }
        val active = wheelPacer.active(SystemClock.uptimeMillis())
        wheelPacer.clear()
        return active
    }

    private suspend fun pumpWheel() {
        while (true) {
            val now = SystemClock.uptimeMillis()
            val last = lastWheelCall
            val busy = last?.isActive == true
            val events = wheelPacer.next(now, busy)
            if (events != 0) {
                sendWheel(events)
                continue
            }
            if (busy) {
                last!!.join()
                continue
            }
            val wait = wheelPacer.waitMs(now)
            if (wait < 0) return
            delay(max(1L, wait))
        }
    }

    /**
     * Send [events] wheel events, negative to scroll up, as block.event calls without waiting for
     * each answer: they run in order, so they reach the program as quickly as they were sent,
     * where awaited writes would bunch them up behind each round trip.
     */
    fun sendWheel(events: Int) {
        val payload = buildJsonObject {
            put("x", wheelColumn)
            put("y", wheelRow)
            put("delta_y", if (events < 0) -1 else 1)
            put("delta_mode", "line")
        }
        val call = wheelEventPayload(payload)
        lastWheelDirection = events.sign
        val sentAt = SystemClock.uptimeMillis()
        val count = abs(events)
        repeat(count) { i ->
            // Undispatched, so each request is queued on the connection before the next one.
            lastWheelCall = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                val answered = runCatching { sendWheelEvent(call) }.isSuccess
                // The batch's last answer says how long the batch took there and back.
                if (answered && i == count - 1 && scrollLag.add(SystemClock.uptimeMillis() - sentAt)) _scrollLagged.value = true
            }
        }
    }

    fun clear() {
        wheelPacer.clear()
    }

    fun isActive(): Boolean = wheelPacer.active(SystemClock.uptimeMillis())

    fun setTarget(column: Int, row: Int) {
        wheelColumn = column
        wheelRow = row
    }

    suspend fun awaitLastCall() {
        lastWheelCall?.join()
    }
}
