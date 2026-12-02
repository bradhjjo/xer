package com.jeffarese.rexmobile.tts

import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelDownloadTest {
    @get:Rule val folder = TemporaryFolder()
    private val path = "onnx/test.onnx"
    private val payload = "abcdef"

    private fun spec(path: String, text: String) = ModelFile(path, text.length.toLong(),
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) })

    private fun response(code: Int, text: String, range: String? = null, length: Long = text.length.toLong()) = object : ModelResponse {
        override val status = code
        override val body = ByteArrayInputStream(text.toByteArray())
        override val length = length
        override fun headers(name: String) = if (name == "Content-Range") listOfNotNull(range) else emptyList()
        override fun close() = body.close()
    }

    private fun ModelFiles.install(transport: ModelTransport, update: (Long, Boolean) -> Unit = { _, _ -> }) =
        install(transport, { Long.MAX_VALUE }, {}, update)

    private fun File.part(text: String): File = resolve("staging/${this@ModelDownloadTest.path}.part").also {
        requireNotNull(it.parentFile).mkdirs()
        it.writeText(text)
    }

    @Test fun range206AppendsOnlyMatchingSuffixAndPromotesAllFilesAtomically() {
        val root = folder.newFolder()
        root.part("abc")
        val audio = "voice_styles/M1.json"
        val files = ModelFiles(root, listOf(spec(path, payload), spec(audio, "m1")))
        var requests = 0
        files.install({ file, offset ->
            assertFalse(files.ready.exists())
            requests++
            when (file) {
                path -> { assertEquals(3L, offset); response(206, "def", "bytes 3-5/6") }
                audio -> { assertEquals(0L, offset); response(200, "m1") }
                else -> error(file)
            }
        }) { _, _ -> assertFalse(files.ready.exists()) }
        assertEquals(2, requests)
        assertTrue(files.installed())
        assertEquals(payload, files.ready.resolve(path).readText())
        assertEquals("m1", files.ready.resolve(audio).readText())
        assertFalse(root.resolve("staging").exists())
        files.delete()
        assertFalse(files.installed())
    }

    @Test fun rangeIgnoredBy200RestartsFileInsteadOfAppending() {
        val root = folder.newFolder()
        root.part("zzz")
        val files = ModelFiles(root, listOf(spec(path, payload)))
        files.install({ _, offset -> assertEquals(3L, offset); response(200, payload) })
        assertEquals(payload, files.ready.resolve(path).readText())
    }

    @Test fun range416ResetsOnlyShortFileAndCompletePartIsVerifiedWithoutRange() {
        val root = folder.newFolder()
        val part = root.part("ab")
        val files = ModelFiles(root, listOf(spec(path, payload)))
        assertThrows(DownloadProblem::class.java) {
            files.install({ _, offset -> assertEquals(2L, offset); response(416, "") })
        }
        assertFalse(part.exists())
        assertFalse(files.ready.exists())
        files.install({ _, offset -> assertEquals(0L, offset); response(200, payload) })
        assertTrue(files.installed())
        files.delete()
        root.part(payload)
        files.install({ _, _ -> error("No range request into a complete part") })
        assertTrue(files.installed())
    }

    @Test fun rejectsWrongRangeShortBodyAndExcessBytes() {
        val root = folder.newFolder()
        val part = root.part("ab")
        val files = ModelFiles(root, listOf(spec(path, payload)))
        assertThrows(DownloadProblem::class.java) {
            files.install({ _, _ -> response(206, "def", "bytes 3-5/6") })
        }
        assertEquals("ab", part.readText())
        assertThrows(DownloadProblem::class.java) {
            files.install({ _, _ -> response(206, "cd", "bytes 2-5/6", -1) })
        }
        assertEquals("abcd", part.readText())
        assertThrows(DownloadProblem::class.java) {
            files.install({ _, _ -> response(206, "efg", "bytes 4-5/6", -1) })
        }
        assertFalse(part.exists())
        assertFalse(files.ready.exists())
    }

    @Test fun hashMismatchDiscardsOnlyBadFileAndNeverPublishesReady() {
        val root = folder.newFolder()
        val other = "second"
        val files = ModelFiles(root, listOf(spec(path, payload), spec(other, "ok")))
        assertThrows(DownloadProblem::class.java) {
            files.install({ file, _ -> response(200, if (file == path) payload else "xx") })
        }
        assertFalse(files.ready.exists())
        assertEquals(payload, root.resolve("staging/$path").readText())
        assertFalse(root.resolve("staging/$other.part").exists())
        files.install({ file, offset -> assertEquals(other, file); assertEquals(0L, offset); response(200, "ok") })
        assertTrue(files.installed())
    }

    @Test fun insufficientStorageDoesNotRequestAnyFiles() {
        val files = ModelFiles(folder.newFolder(), listOf(spec(path, payload)))
        assertThrows(DownloadProblem::class.java) {
            files.install({ _, _ -> error("Unexpected transfer") }, { 0L }, {}, { _, _ -> })
        }
        assertFalse(files.installed())
    }
}
