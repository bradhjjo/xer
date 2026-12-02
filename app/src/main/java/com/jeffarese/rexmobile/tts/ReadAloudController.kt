package com.jeffarese.rexmobile.tts

import java.io.Closeable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class SpeechAnswer(val owner: Any, val id: String)
internal enum class SpeechPhase { LOADING, PLAYING, ERROR }
internal data class SpeechState(val answer: SpeechAnswer, val phase: SpeechPhase, val label: String) {
    val active get() = phase != SpeechPhase.ERROR
}
internal class SpeechProblem(message: String) : Exception(message)
internal interface SpeechOutput {
    suspend fun play(chunks: Sequence<SpeechChunk>, generation: Long, beforeSound: suspend () -> Unit, started: () -> Unit)
}
internal fun interface SpeechFocus {
    fun acquire(onLoss: () -> Unit): Closeable?
}
private class FocusDenied : Exception()

/** UI commands and focus lifecycle are confined to the scope's main dispatcher. */
internal class ReadAloudController(
    private val scope: CoroutineScope,
    private val focus: SpeechFocus,
    private val system: SpeechOutput,
    private val synthetic: SpeechOutput,
    private val preferSynthetic: () -> Boolean,
    private val textDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val _state = MutableStateFlow<SpeechState?>(null)
    val state = _state.asStateFlow()
    private val exclusive = Mutex()
    private var job: Job? = null
    private var generation = 0L

    fun stop(owner: Any? = null) {
        if (owner != null && state.value?.answer?.owner != owner) return
        generation++
        job?.cancel()
        _state.value = null
    }

    fun toggle(answer: SpeechAnswer, markdown: String) {
        val old = state.value
        stop()
        if (old?.answer == answer && old.active) return
        val request = generation
        val useSynthetic = preferSynthetic()
        _state.value = SpeechState(answer, SpeechPhase.LOADING, if (useSynthetic) "Preparing synthetic voice" else "Preparing system voice")
        job = scope.launch {
            exclusive.withLock {
                var lease: Closeable? = null
                val played = java.util.concurrent.atomic.AtomicBoolean()
                fun show(phase: SpeechPhase, label: String) {
                    if (request == generation) _state.value = SpeechState(answer, phase, label)
                }
                var fellBack = false
                suspend fun speak(output: SpeechOutput, chunks: Sequence<SpeechChunk>, label: String) {
                    output.play(chunks, request, beforeSound = {
                        withContext(scope.coroutineContext.minusKey(Job)) {
                            currentCoroutineContext().ensureActive()
                            if (request != generation) throw CancellationException()
                            if (lease == null) lease = focus.acquire {
                                scope.launch { if (request == generation) stop() }
                            } ?: throw FocusDenied()
                            show(SpeechPhase.PLAYING, label)
                        }
                    }, started = { played.set(true) })
                }
                try {
                    val plain = withContext(textDispatcher) { readAloudText(markdown) }
                    if (plain.isEmpty()) throw SpeechProblem("No text to read")
                    val chunks = speechChunks(plain)
                    if (useSynthetic) {
                        try {
                            speak(synthetic, chunks, "Supertonic 3 · synthetic voice")
                        } catch (e: Exception) {
                            if (e is CancellationException || e is FocusDenied) throw e
                            if (played.get()) throw SpeechProblem("Synthetic playback stopped. Tap Read aloud to retry.")
                            currentCoroutineContext().ensureActive()
                            fellBack = true
                        } catch (e: LinkageError) {
                            if (played.get()) throw SpeechProblem("Synthetic playback stopped. Tap Read aloud to retry.")
                            currentCoroutineContext().ensureActive()
                            fellBack = true
                        }
                    }
                    if (!useSynthetic || fellBack) {
                        val label = if (fellBack) "System voice · Supertonic unavailable" else "System voice"
                        show(SpeechPhase.LOADING, label)
                        speak(system, chunks, label)
                    }
                    if (request == generation) _state.value = null
                } catch (e: CancellationException) {
                    throw e
                } catch (_: FocusDenied) {
                    show(SpeechPhase.ERROR, "Audio focus unavailable")
                } catch (e: Exception) {
                    show(SpeechPhase.ERROR, if (e is SpeechProblem) e.message.orEmpty() else "Could not read aloud")
                } finally {
                    lease?.close()
                }
            }
        }
    }
}
