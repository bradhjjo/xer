package com.jeffarese.rexmobile.tts

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest

internal const val MODEL_REVISION = "aafc6e32416a594460b32413efc49d7fe4ce6d46"
internal const val MODEL_URL = "https://huggingface.co/supertone-oss-archive/supertonic-3/resolve/$MODEL_REVISION/"
internal const val MODEL_LICENSE_ASSET = "tts-supertonic3-license.txt"
internal data class ModelFile(val path: String, val bytes: Long, val sha256: String)
internal val modelFiles = listOf(
    ModelFile("onnx/duration_predictor.onnx", 3700147, "c3eb91414d5ff8a7a239b7fe9e34e7e2bf8a8140d8375ffb14718b1c639325db"),
    ModelFile("onnx/text_encoder.onnx", 36416150, "c7befd5ea8c3119769e8a6c1486c4edc6a3bc8365c67621c881bbb774b9902ff"),
    ModelFile("onnx/vector_estimator.onnx", 256534781, "883ac868ea0275ef0e991524dc64f16b3c0376efd7c320af6b53f5b780d7c61c"),
    ModelFile("onnx/vocoder.onnx", 101424195, "085de76dd8e8d5836d6ca66826601f615939218f90e519f70ee8a36ed2a4c4ba"),
    ModelFile("onnx/tts.json", 8253, "42078d3aef1cd43ab43021f3c54f47d2d75ceb4e75f627f118890128b06a0d09"),
    ModelFile("onnx/unicode_indexer.json", 277676, "9bf7346e43883a81f8645c81224f786d43c5b57f3641f6e7671a7d6c493cb24f"),
    ModelFile("voice_styles/M1.json", 291748, "e35604687f5d23694b8e91593a93eec0e4eca6c0b02bb8ed69139ab2ea6b0a5b"),
)

internal val modelBytes = modelFiles.sumOf { it.bytes }
internal class DownloadProblem(message: String) : IOException(message)
internal interface ModelResponse : Closeable {
    val status: Int
    val body: InputStream
    val length: Long
    fun headers(name: String): List<String>
}
internal fun interface ModelTransport {
    fun open(path: String, offset: Long): ModelResponse
}

/** Caller serializes install/delete/use and supplies a cancellation check for blocking IO. */
internal class ModelFiles(private val root: File, private val files: List<ModelFile> = modelFiles) {
    private val staging = root.resolve("staging")
    val ready = root.resolve("ready")
    private fun part(file: ModelFile) = staging.resolve("${file.path}.part")
    private fun complete(file: File, spec: ModelFile) = file.isFile && file.length() == spec.bytes
    private val marker = ".revision"

    fun installed(): Boolean = ready.resolve(marker).let { it.isFile && it.length() == MODEL_REVISION.length.toLong() && it.readText() == MODEL_REVISION } &&
        files.all { complete(ready.resolve(it.path), it) } &&
        ready.walkTopDown().filter { it.isFile }.map { it.relativeTo(ready).invariantSeparatorsPath }.toSet() ==
        files.map { it.path }.toSet() + marker

    fun progress(): Long = files.sumOf { spec ->
        if (complete(staging.resolve(spec.path), spec)) spec.bytes else part(spec).length().takeIf { it <= spec.bytes } ?: 0L
    }
    fun hasStaging() = staging.exists()

    fun install(transport: ModelTransport, freeBytes: (File) -> Long, check: () -> Unit, update: (Long, Boolean) -> Unit) {
        check()
        if (installed()) return
        if (ready.exists() && !ready.deleteRecursively()) throw DownloadProblem("Could not remove the damaged model")
        if (!staging.isDirectory && !staging.mkdirs()) throw DownloadProblem("Could not create model storage")
        val required = files.sumOf { it.bytes } - progress() + 32L * 1024 * 1024
        if (freeBytes(staging) < required) throw DownloadProblem("Not enough storage. Free up at least ${(required + 999999) / 1000000} MB.")
        var verified = 0L
        for (spec in files) {
            check()
            val target = staging.resolve(spec.path)
            val part = part(spec)
            val parent = requireNotNull(target.parentFile)
            if (!parent.isDirectory && !parent.mkdirs()) throw DownloadProblem("Could not create model storage")
            if (target.exists() && !complete(target, spec)) remove(target)
            if (!target.exists()) {
                if (part.length() > spec.bytes) remove(part)
                val offset = part.length()
                if (offset != spec.bytes) {
                    transfer(transport, spec, part, offset, check) { update(verified + it, false) }
                }
            }
            val candidate = if (target.exists()) target else part
            update(verified + spec.bytes, true)
            if (!complete(candidate, spec) || sha256(candidate, check) != spec.sha256) {
                remove(candidate)
                throw DownloadProblem("Model file failed verification. Resume to retry.")
            }
            if (candidate == part) {
                RandomAccessFile(part, "rw").use { it.fd.sync() }
                Files.move(part.toPath(), target.toPath(), ATOMIC_MOVE)
            }
            verified += spec.bytes
        }
        FileOutputStream(staging.resolve(marker)).use { it.write(MODEL_REVISION.toByteArray()); it.fd.sync() }
        check()
        Files.move(staging.toPath(), ready.toPath(), ATOMIC_MOVE)
    }

    fun delete() {
        if (!staging.deleteRecursively() || !ready.deleteRecursively()) throw DownloadProblem("Could not delete the model")
    }

    private fun transfer(transport: ModelTransport, spec: ModelFile, part: File, offset: Long,
                         check: () -> Unit, progress: (Long) -> Unit) {
        check()
        transport.open(spec.path, offset).use { response ->
            if (response.status == 416 && offset > 0) {
                remove(part)
                throw DownloadProblem("Server refused the saved range. Resume to retry this file.")
            }
            val append = when (response.status) {
                200 -> false
                206 -> {
                    if (response.headers("Content-Range") != listOf("bytes $offset-${spec.bytes - 1}/${spec.bytes}"))
                        throw DownloadProblem("Unexpected download range")
                    true
                }
                else -> throw DownloadProblem("Download server returned HTTP ${response.status}")
            }
            val encoding = response.headers("Content-Encoding")
            if (encoding.isNotEmpty() && (encoding.size != 1 || !encoding[0].equals("identity", ignoreCase = true)))
                throw DownloadProblem("Unexpected download encoding")
            val start = if (append) offset else 0
            if (response.length >= 0 && response.length != spec.bytes - start)
                throw DownloadProblem("Unexpected download length")
            try {
                FileOutputStream(part, append).use { output ->
                    var total = start
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        check()
                        val size = response.body.read(buffer)
                        if (size < 0) break
                        if (total + size > spec.bytes) throw ExcessBytes()
                        check()
                        output.write(buffer, 0, size)
                        total += size
                        progress(total)
                    }
                    if (total != spec.bytes) throw DownloadProblem("Download ended early. Resume to continue.")
                }
            } catch (_: ExcessBytes) {
                remove(part)
                throw DownloadProblem("Download exceeded the expected length")
            }
        }
    }

    private class ExcessBytes : IOException()
    private fun remove(file: File) {
        if (file.exists() && !file.delete()) throw DownloadProblem("Could not clear an invalid model file")
    }
}

internal fun sha256(file: File, check: () -> Unit = {}): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(128 * 1024)
        while (true) {
            check()
            val size = input.read(buffer)
            if (size < 0) break
            digest.update(buffer, 0, size)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
