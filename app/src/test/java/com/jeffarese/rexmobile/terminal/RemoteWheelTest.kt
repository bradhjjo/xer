package com.jeffarese.rexmobile.terminal

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class RemoteWheelTest {
    private val main = Looper.getMainLooper()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val calls = mutableListOf<JsonObject>()
    private val wheel = RemoteWheel(
        scope = scope,
        main = Handler(main),
        displayAcceptsInput = { true },
        claudeMode = { false },
        emulatorRows = { 24 },
        wheelEventPayload = { it },
        sendWheelEvent = { calls += it },
    )

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun sendsPacedBatchesAndTracksDirection() {
        assertEquals(0, wheel.lastDirection)
        wheel.wheelSink.scrollLines(10, 3, 5)

        assertEquals(8, calls.size)
        assertEquals(1, wheel.lastDirection)
        shadowOf(main).idleFor(Duration.ofMillis(49))
        assertEquals(8, calls.size)
        shadowOf(main).idleFor(Duration.ofMillis(1))
        assertEquals(10, calls.size)
        assertTrue(calls.all { it.getValue("delta_y").jsonPrimitive.int == 1 })

        wheel.scrollWheel(-1, 4, 6)
        shadowOf(main).idleFor(Duration.ofMillis(50))
        assertEquals(11, calls.size)
        assertEquals(-1, wheel.lastDirection)
        assertEquals(-1, calls.last().getValue("delta_y").jsonPrimitive.int)
    }

    @Test
    fun stopReportsAnActiveScrollAndDropsPendingLines() {
        assertFalse(wheel.stopWheel())
        wheel.scrollWheel(10, 3, 5)

        assertEquals(8, calls.size)
        assertTrue(wheel.wheelSink.stopScrolling())
        shadowOf(main).idleFor(Duration.ofMillis(150))
        assertEquals(8, calls.size)
        assertFalse(wheel.stopWheel())
    }
}
