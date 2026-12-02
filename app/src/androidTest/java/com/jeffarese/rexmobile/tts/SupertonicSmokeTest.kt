package com.jeffarese.rexmobile.tts

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.runner.RunWith
import org.junit.Test

/** Optional real-model test. See NOTICE.md for the fixture path. It never downloads anything. */
@RunWith(AndroidJUnit4::class)
class SupertonicSmokeTest {
    @Test fun synthesizesKoreanAndEnglishOnCpu() = runBlocking(Dispatchers.IO) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        // A non-debuggable test build can't be reached with run-as, so `adb push` to the app's external files dir
        // works as well: /sdcard/Android/data/<package>/files/tts-smoke/supertonic3.
        val root = listOfNotNull(app.noBackupFilesDir, app.getExternalFilesDir(null))
            .map { it.resolve("tts-smoke/supertonic3") }.firstOrNull { it.exists() }
            ?: app.noBackupFilesDir.resolve("tts-smoke/supertonic3")
        assumeFalse("No smoke model at $root", !root.exists())
        assertTrue("Smoke path must be a directory", root.isDirectory)
        for (spec in modelFiles) {
            val file = root.resolve(spec.path)
            assertEquals(spec.path, spec.bytes, file.length())
            assertEquals(spec.path, spec.sha256, sha256(file))
        }
        assertEquals(44100, SAMPLE_RATE)
        SupertonicEngine.open(root, Random(1234)).use { engine ->
            for (chunk in listOf(SpeechChunk("안녕하세요.", SpeechLanguage.KO), SpeechChunk("Hello world.", SpeechLanguage.EN))) {
                val samples = requireNotNull(engine.synthesize(chunk))
                assertTrue("Unexpected clip length: ${samples.size}", samples.size in SAMPLE_RATE / 4..SAMPLE_RATE * 10)
                assertTrue("Silent output", samples.any { it.toInt() !in -10..10 })
            }
        }
    }
}
