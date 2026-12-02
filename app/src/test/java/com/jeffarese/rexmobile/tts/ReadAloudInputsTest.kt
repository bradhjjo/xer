package com.jeffarese.rexmobile.tts

import org.junit.Assert.*
import org.junit.Test

class ReadAloudInputsTest {
    private val fixture = requireNotNull(javaClass.getResourceAsStream("/tts/python-inputs.txt")).bufferedReader().use { it.readLines() }
    private val indexer = LongArray(65536) { -1 }.also { output ->
        fixture.last().split(',').forEach { entry ->
            val (point, id) = entry.split(':')
            output[point.toInt(16)] = id.toLong()
        }
    }

    @Test fun cleanerKeepsLabelsAndSkipsCodeTablesAndUrls() {
        val source = """
            # 안녕 **world**

            ```sh
            secret code
            ```

            ~~~
            more code
            ~~~

                skip indented code

            - [Visit](https://example.net) ![사진](img.png)
                keep this continuation

            > 참고 <https://example.net?q=4>

            x | y
            - | -
            abc | def
        """.trimIndent()
        assertEquals("안녕 world\nVisit 사진 keep this continuation\n참고", readAloudText(source))
        assertEquals("", readAloudText("```\ncode\n```\n\nhttps://example.net\n\n👍 **!**"))
    }

    @Test fun cleanerSkipsIndentedCodeInsideAListButKeepsContinuations() {
        assertEquals("item\nAfter", readAloudText("- item\n\n      private code\n\n      more code\n\nAfter"))
        assertEquals("item continued\nnext", readAloudText("- item\n  continued\n\n  next"))
        assertEquals("one\ntwo", readAloudText("1. one\n2. two"))
    }

    @Test fun aVeryLongLinkKeepsItsLabel() {
        val long = "[docs](https://example.test/" + "a".repeat(20_000) + ")"
        assertEquals("docs", readAloudText(long))
    }

    @Test fun sentenceBoundariesAndCapsKeepCodePointsIntact() {
        val chunks = speechChunks("Dr. Park said 2.5. Next. 이어서。좋아요!").toList()
        assertEquals(listOf("Dr. Park said 2.5.", "Next.", "이어서。 좋아요!"), chunks.map { it.text })
        val nonBmp = "𐐀".repeat(401)
        val hardCuts = speechChunks(nonBmp).toList()
        assertEquals(listOf(80, 120, 120, 81), hardCuts.map { it.text.points() })
        assertEquals(nonBmp, hardCuts.joinToString("") { it.text })
        assertTrue(hardCuts.all { it.text.length == it.text.points() * 2 })
        assertEquals(listOf(80, 300, 21), speechChunks("A".repeat(401)).map { it.text.points() }.toList())
        assertEquals(listOf(80, 120, 120, 81), speechChunks("한".repeat(401)).map { it.text.points() }.toList())
    }

    @Test fun languageDoesNotTreatMixedNonLatinTextAsEnglish() {
        assertEquals(SpeechLanguage.KO, speechLanguage("Android에서 읽어요"))
        assertEquals(SpeechLanguage.KO, speechLanguage("한"))
        assertEquals(SpeechLanguage.EN, speechLanguage("Hello café"))
        assertEquals(SpeechLanguage.NA, speechLanguage("123"))
        assertEquals(SpeechLanguage.NA, speechLanguage("Long English phrase 東京"))
    }

    @Test fun inputIdsExactlyMatchPythonForKoreanAndEnglish() {
        val json = indexer.joinToString(prefix = "[", postfix = "]")
        val input = UnicodeInputs.parse(json)
        fixture.dropLast(1).chunked(2).forEach { (utterance, ids) ->
            val (tag, text) = utterance.split('\t')
            val lang = SpeechLanguage.entries.single { it.tag == tag }
            assertArrayEquals(ids.split(',').map(String::toLong).toLongArray(), input.ids(text, lang))
        }
    }

    @Test fun normalizationRemovesUnmappedCharactersAndUserTagDelimiters() {
        val model = UnicodeInputs(indexer)
        assertEquals("<ko>가.</ko>", model.normalized("가", SpeechLanguage.KO))
        assertEquals("<en>laugh a.</en>", model.normalized("＜<laugh>＞👍漢𐐀a", SpeechLanguage.EN))
        assertNull(model.ids("👍 ## ()", SpeechLanguage.NA))
        assertNull(model.ids("漢𐐀", SpeechLanguage.NA))
        assertThrows(ChunkTooLong::class.java) { model.ids("가".repeat(301), SpeechLanguage.KO) }
        assertThrows(ChunkTooLong::class.java) { model.ids("한".repeat(200), SpeechLanguage.KO) }
    }

    @Test fun validatesVoiceTypeDimensionsNestedShapeAndFiniteNumbers() {
        fun tensor(rows: Int, cols: Int, value: (Int, Int) -> String): String =
            (0 until rows).joinToString(",", "{\"dims\":[1,$rows,$cols],\"type\":\"float32\",\"data\":[[", "]]}") { row ->
                (0 until cols).joinToString(",", "[", "]") { col -> value(row, col) }
            }
        val ttl = tensor(50, 256) { row, col -> "${row * 256 + col}.25" }
        val dp = tensor(8, 16) { row, col -> "${row * 16 + col}" }
        val json = """{"style_ttl":$ttl,"style_dp":$dp,"metadata":{"name":"M1"}}"""
        val style = VoiceStyle.parse(json)
        assertEquals(12800, style.ttl.size)
        assertEquals(128, style.dp.size)
        assertEquals(256.25f, style.ttl[256], 0f)
        assertEquals(16f, style.dp[16], 0f)
        for (invalid in listOf(json.replaceFirst("1,50,256", "1,256,50"), json.replaceFirst("float32", "float64"),
            json.replaceFirst("0.25,1.25", "0.25],[1.25"), json.replaceFirst("0.25", "1e999"),
            json.replaceFirst("0.25", "\"0.25\""))) {
            assertThrows(IllegalArgumentException::class.java) { VoiceStyle.parse(invalid) }
        }
    }

    @Test fun durationSpeedFramesLatentAndMasksFollowReference() {
        val boundary = (3072.25f / SAMPLE_RATE) * SPEED
        assertEquals(LatentLayout(3072, 1), latentLayout(boundary))
        val next = latentLayout((3073.25f / SAMPLE_RATE) * SPEED)
        assertEquals(LatentLayout(3073, 2), next)
        assertArrayEquals(floatArrayOf(1f, 1f), next.mask(), 0f)
        assertArrayEquals(floatArrayOf(1f, 1f, 1f), speechMask(3), 0f)
        assertArrayEquals(FloatArray(288) { 0.25f }, next.noise { 0.25 }, 0f)
        assertEquals(LatentLayout(44100, 15), latentLayout(1.05f))
        assertThrows(IllegalArgumentException::class.java) { latentLayout(Float.NaN) }
        assertThrows(IllegalArgumentException::class.java) { latentLayout(0f) }
        assertThrows(ChunkTooLong::class.java) { latentLayout(50f) }
    }
}
