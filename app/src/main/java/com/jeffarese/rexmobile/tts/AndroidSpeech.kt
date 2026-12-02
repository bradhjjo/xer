package com.jeffarese.rexmobile.tts

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import java.io.Closeable
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ChannelIterator

private val speechAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

internal class AndroidSpeechFocus(private val context: Context) : SpeechFocus {
    override fun acquire(onLoss: () -> Unit): Closeable? {
        val audio = context.getSystemService(AudioManager::class.java)
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(speechAttributes).setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ if (it < 0) onLoss() }, Handler(Looper.getMainLooper())).build()
        val noisy = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) onLoss()
            }
        }
        if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return null
        try {
            ContextCompat.registerReceiver(context, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED)
        } catch (e: Exception) {
            audio.abandonAudioFocusRequest(request)
            throw e
        }
        return Closeable {
            try { context.unregisterReceiver(noisy) } finally { audio.abandonAudioFocusRequest(request) }
        }
    }
}

internal class SystemSpeech(private val context: Context) : SpeechOutput {
    override suspend fun play(chunks: Sequence<SpeechChunk>, generation: Long, beforeSound: suspend () -> Unit, started: () -> Unit) {
        val init = CompletableDeferred<Int>()
        val engine = TextToSpeech(context) { init.complete(it) }
        val pending = AtomicReference<Pair<String, CompletableDeferred<Boolean>>?>()
        fun finish(id: String, success: Boolean) {
            val current = pending.get()
            if (current?.first == id) current.second.complete(success)
        }
        try {
            if (withTimeoutOrNull(8000) { init.await() } != TextToSpeech.SUCCESS ||
                engine.setAudioAttributes(speechAttributes) != TextToSpeech.SUCCESS ||
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String) { if (pending.get()?.first == utteranceId) started() }
                    override fun onDone(utteranceId: String) = finish(utteranceId, true)
                    @Deprecated("Platform callback") override fun onError(utteranceId: String) = finish(utteranceId, false)
                    override fun onError(utteranceId: String, errorCode: Int) = finish(utteranceId, false)
                    override fun onStop(utteranceId: String, interrupted: Boolean) = finish(utteranceId, false)
                }) != TextToSpeech.SUCCESS) throw SpeechProblem("System voice unavailable. Check Android text-to-speech settings.")
            val match = engine.voices.orEmpty().filter {
                !it.isNetworkConnectionRequired && "notInstalled" !in it.features.orEmpty()
            }
            val defaultLocale = engine.defaultVoice?.locale ?: Locale.getDefault()
            var index = 0
            for (chunk in chunks) {
                val locale = when (chunk.language) {
                    SpeechLanguage.KO -> Locale.KOREAN
                    SpeechLanguage.EN -> Locale.ENGLISH
                    SpeechLanguage.NA -> defaultLocale
                }
                val voice = match.filter { it.locale.language == locale.language }
                    .sortedWith(compareByDescending<android.speech.tts.Voice> { it.locale == locale }.thenByDescending { it.quality })
                    .firstOrNull() ?: match.maxByOrNull { it.quality }.takeIf { chunk.language == SpeechLanguage.NA }
                if (voice == null || engine.setVoice(voice) != TextToSpeech.SUCCESS)
                    throw SpeechProblem("Install an offline voice in Android text-to-speech settings.")
                if (index == 0) beforeSound()
                var text = chunk.text
                while (text.isNotEmpty()) {
                    currentCoroutineContext().ensureActive()
                    val max = TextToSpeech.getMaxSpeechInputLength()
                    var end = minOf(max, text.length)
                    if (end < text.length && Character.isHighSurrogate(text[end - 1])) end--
                    val id = "$generation:${index++}"
                    val done = CompletableDeferred<Boolean>()
                    pending.set(id to done)
                    if (engine.speak(text.substring(0, end), TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS ||
                        withTimeoutOrNull(60_000) { done.await() } != true)
                        throw SpeechProblem("System voice could not read this text. Check Android text-to-speech settings.")
                    pending.set(null)
                    text = text.substring(end)
                }
            }
            if (index == 0) throw SpeechProblem("No text to read")
        } finally {
            pending.set(null)
            try { engine.stop() } finally { engine.shutdown() }
        }
    }
}

internal class SupertonicSpeech(private val context: Context, private val store: SupertonicStore) : SpeechOutput {
    private val inference = Dispatchers.IO.limitedParallelism(1)
    private val audio = Dispatchers.IO.limitedParallelism(1)

    override suspend fun play(chunks: Sequence<SpeechChunk>, generation: Long, beforeSound: suspend () -> Unit,
                              started: () -> Unit) = coroutineScope {
        val queue = Channel<ShortArray>(1)
        // A synthesis failure closes the queue with its cause instead of failing this scope, so the player
        // finishes the parts it already has before reporting it. Stop, replace and focus loss still cancel.
        launch(inference) {
            var failure: Throwable? = null
            try {
                val manager = context.getSystemService(ActivityManager::class.java)
                val info = ActivityManager.MemoryInfo().apply { manager.getMemoryInfo(this) }
                if (manager.isLowRamDevice || info.lowMemory) throw SpeechProblem("Not enough memory for Supertonic")
                store.useInstalled { root ->
                    SupertonicEngine.open(root).use { engine ->
                        suspend fun produce(chunk: SpeechChunk) {
                            try {
                                engine.synthesize(chunk)?.let { queue.send(it) }
                            } catch (e: ChunkTooLong) {
                                val size = chunk.text.points()
                                if (size < 2) throw e
                                val split = cutAt(chunk.text, size / 2)
                                produce(chunk.copy(text = chunk.text.substring(0, split).trim()))
                                produce(chunk.copy(text = chunk.text.substring(split).trim()))
                            }
                        }
                        for (chunk in chunks) produce(chunk)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                failure = e
            } finally {
                queue.close(failure)
            }
        }
        try {
            withContext(audio) { playPcm(queue.iterator(), beforeSound, started) }
        } finally {
            queue.cancel()
        }
    }
}

private suspend fun playPcm(chunks: ChannelIterator<ShortArray>, beforeSound: suspend () -> Unit, started: () -> Unit) {
    if (!chunks.hasNext()) throw SpeechProblem("No text to read")
    val first = chunks.next()
    val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .setSampleRate(SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
    val bytes = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
    check(bytes > 0) { "PCM playback is unavailable" }
    val track = AudioTrack.Builder().setAudioAttributes(speechAttributes).setAudioFormat(format)
        .setBufferSizeInBytes(bytes).setTransferMode(AudioTrack.MODE_STREAM).build()
    var playing = false
    var submitted = 0L
    var lastHead = 0L
    var wraps = 0L
    var audible = false
    fun head(): Long {
        val position = track.playbackHeadPosition.toLong() and 0xffffffffL
        if (position < lastHead && lastHead - position > 0x80000000L) {
            wraps++
            lastHead = position
        } else {
            lastHead = maxOf(lastHead, position)
        }
        val absolute = (wraps shl 32) + lastHead
        if (!audible && absolute > 0) { audible = true; started() }
        return absolute
    }
    suspend fun write(samples: ShortArray, from: Int = 0) {
        var index = from
        var stall = 0
        while (index < samples.size) {
            currentCoroutineContext().ensureActive()
            if (playing) head()
            val count = track.write(samples, index, minOf(2048, samples.size - index), AudioTrack.WRITE_NON_BLOCKING)
            check(count >= 0) { "PCM write failed" }
            if (count == 0) {
                check(++stall < 500) { "PCM write stalled" }
                delay(10)
            } else {
                index += count
                submitted += count
                stall = 0
            }
        }
    }
    try {
        check(track.state == AudioTrack.STATE_INITIALIZED)
        val capacity = track.bufferSizeInFrames.coerceAtLeast(1)
        // Older Android versions may require a full initial buffer. Newer versions let us
        // lower the threshold to start short clips and resume quickly after an underrun.
        val threshold = if (Build.VERSION.SDK_INT >= 31) track.setStartThresholdInFrames(1) else capacity
        val prime = if (first.size < threshold) first.copyOf(threshold) else first
        val primed = track.write(prime, 0, minOf(capacity, prime.size), AudioTrack.WRITE_NON_BLOCKING)
        check(primed >= 0)
        submitted += primed
        beforeSound()
        currentCoroutineContext().ensureActive()
        track.play()
        playing = true
        write(prime, primed)
        val gap = ShortArray(SAMPLE_RATE * 3 / 10)
        // A failed later part ends the queue with its cause: play out what was written, then report it.
        var failure: Throwable? = null
        while (try { chunks.hasNext() } catch (e: CancellationException) { throw e } catch (e: Throwable) { failure = e; false }) {
            write(gap)
            write(chunks.next())
        }
        val remaining = (submitted - head()).coerceAtLeast(0)
        check(withTimeoutOrNull(2000 + remaining * 1000 / SAMPLE_RATE) {
            while (head() < submitted) delay(10)
            true
        } == true) { "PCM playback did not complete" }
        failure?.let { throw it }
    } finally {
        try {
            if (playing) { head(); track.pause(); track.flush() }
        } finally { track.release() }
    }
}
