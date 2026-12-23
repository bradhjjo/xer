package com.jeffarese.rexmobile.ui

import android.os.Bundle
import android.os.Looper
import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSpeechRecognizer

@RunWith(RobolectricTestRunner::class)
class InlineChatDictationTest {
    private val pane = PaneChatState()
    private val dictation = InlineChatDictation(pane)
    private lateinit var recognizer: ShadowSpeechRecognizer
    private val sent = mutableListOf<String>()

    @Before
    fun startListening() {
        pane.draft = "Before"
        dictation.listen(RuntimeEnvironment.getApplication()) { error("Unexpected fallback") }
        shadowOf(Looper.getMainLooper()).idle()
        recognizer = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
        recognizer.triggerOnPartialResults(results("cut off"))
        dictation.finish { sent += pane.draft }
    }

    @Test
    fun recognizerErrorKeepsPartialInDraftWithoutSending() {
        recognizer.triggerOnError(SpeechRecognizer.ERROR_NETWORK)
        assertEquals("Before cut off", pane.draft)
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun recognizerTimeoutKeepsPartialInDraftWithoutSending() {
        dictation.finishTimedOut()
        assertEquals("Before cut off", pane.draft)
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun confirmedResultsSendTheFinalText() {
        recognizer.triggerOnResults(results("complete sentence"))
        assertEquals(listOf("Before complete sentence"), sent)
    }

    @Test
    fun emptyResultsKeepPartialInDraftWithoutSending() {
        recognizer.triggerOnResults(Bundle())
        assertEquals("Before cut off", pane.draft)
        assertEquals(emptyList<String>(), sent)
    }

    private fun results(text: String) = Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
    }
}
