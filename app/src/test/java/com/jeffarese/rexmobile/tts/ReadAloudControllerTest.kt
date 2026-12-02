package com.jeffarese.rexmobile.tts

import java.io.Closeable
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class ReadAloudControllerTest {
    private val first = SpeechAnswer(Any(), "first")
    private val second = SpeechAnswer(Any(), "second")

    private class Focus(var grant: Boolean = true) : SpeechFocus {
        var acquired = 0
        var released = 0
        var loss: (() -> Unit)? = null
        override fun acquire(onLoss: () -> Unit): Closeable? {
            acquired++
            if (!grant) return null
            loss = onLoss
            return Closeable { released++ }
        }
    }

    private class Output(var failure: String? = null) : SpeechOutput {
        val events = Channel<String>(Channel.UNLIMITED)
        var runs = 0
        override suspend fun play(chunks: Sequence<SpeechChunk>, generation: Long,
                                  beforeSound: suspend () -> Unit, started: () -> Unit) {
            val phrase = chunks.first().text
            runs++
            events.send("load:$phrase")
            try {
                if (failure == "before") error("Could not load")
                beforeSound()
                started()
                events.send("play:$phrase")
                if (failure == "after") error("Output broken")
                awaitCancellation()
            } finally {
                events.trySend("end:$phrase")
            }
        }
    }

    private class Rig(scope: CoroutineScope, prefer: Boolean = true) {
        val focus = Focus()
        val system = Output()
        val local = Output()
        val controller = ReadAloudController(scope, focus, system, local, { prefer }, Dispatchers.Unconfined)
    }

    @Test fun sameAnswerStopsAndAnOldOwnerCannotStopAReplacement() = runBlocking {
        withTimeout(5_000) {
            val r = Rig(this)
            r.controller.toggle(first, "One")
            assertEquals(SpeechPhase.LOADING, r.controller.state.value?.phase)
            assertEquals("load:One", r.local.events.receive())
            assertEquals("play:One", r.local.events.receive())
            assertEquals(SpeechPhase.PLAYING, r.controller.state.value?.phase)
            val oldLoss = r.focus.loss
            r.controller.toggle(second, "Two")
            assertEquals("end:One", r.local.events.receive())
            assertEquals("load:Two", r.local.events.receive())
            assertEquals("play:Two", r.local.events.receive())
            r.controller.stop(first.owner)
            oldLoss?.invoke()
            yield()
            assertEquals(second, r.controller.state.value?.answer)
            r.controller.toggle(second, "Two")
            assertNull(r.controller.state.value)
            assertEquals("end:Two", r.local.events.receive())
            yield()
            assertEquals(2, r.focus.released)
            assertEquals(0, r.system.runs)
        }
    }

    @Test fun focusDeniedDoesNotStartOrFallBack() = runBlocking {
        withTimeout(5_000) {
            val r = Rig(this)
            r.focus.grant = false
            r.controller.toggle(first, "One")
            val state = r.controller.state.filter { it?.phase == SpeechPhase.ERROR }.first()
            assertEquals("Audio focus unavailable", state?.label)
            assertEquals("load:One", r.local.events.receive())
            assertEquals("end:One", r.local.events.receive())
            assertEquals(0, r.system.runs)
        }
    }

    @Test fun failureBeforeFirstSoundFallsBackOnceAndLossStopsSystem() = runBlocking {
        withTimeout(5_000) {
            val r = Rig(this)
            r.local.failure = "before"
            r.controller.toggle(first, "One")
            assertEquals("load:One", r.system.events.receive())
            assertEquals("play:One", r.system.events.receive())
            assertTrue(r.controller.state.value?.label.orEmpty().contains("unavailable"))
            r.focus.loss?.invoke()
            assertEquals("end:One", r.system.events.receive())
            assertNull(r.controller.state.value)
            assertEquals(1, r.system.runs)
            assertEquals(1, r.local.runs)
        }
    }

    @Test fun failureAfterSoundDoesNotReplayAndUnavailableModelStartsSystemDirectly() = runBlocking {
        withTimeout(5_000) {
            val r = Rig(this)
            r.local.failure = "after"
            r.controller.toggle(first, "One")
            val state = r.controller.state.filter { it?.phase == SpeechPhase.ERROR }.first()
            assertTrue(state?.label.orEmpty().contains("stopped"))
            assertEquals(0, r.system.runs)
            val fallback = Rig(this, prefer = false)
            fallback.controller.toggle(second, "Two")
            assertEquals("load:Two", fallback.system.events.receive())
            assertEquals("play:Two", fallback.system.events.receive())
            fallback.controller.stop(second.owner)
            assertEquals("end:Two", fallback.system.events.receive())
            assertEquals(0, fallback.local.runs)
        }
    }

    @Test fun cleanedEmptyInputDoesNotAcquireFocusOrRunEitherEngine() = runBlocking {
        withTimeout(5_000) {
            val r = Rig(this)
            r.controller.toggle(first, "```\ncode\n```\n\nhttps://example.net")
            val state = r.controller.state.filter { it?.phase == SpeechPhase.ERROR }.first()
            assertEquals("No text to read", state?.label)
            assertEquals(0, r.focus.acquired)
            assertEquals(0, r.local.runs)
            assertEquals(0, r.system.runs)
        }
    }
}
