package com.jeffarese.rexmobile.tts

import java.io.File
import java.text.Normalizer
import kotlinx.serialization.json.*

// Input processing adapted from Supertone Inc.'s MIT-licensed Supertonic helpers.
internal const val SAMPLE_RATE = 44100
internal const val FLOW_STEPS = 8
internal const val SPEED = 1.05f
internal const val STRIDE = 3072
internal const val CHANNELS = 144

internal class ChunkTooLong : IllegalArgumentException("Speech chunk exceeds model limits")

internal fun boundedJson(file: File, max: Int): String = file.inputStream().use {
    val bytes = it.readNBytesCompat(max + 1)
    require(bytes.size <= max)
    bytes.toString(Charsets.UTF_8)
}

private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val result = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (result.size() < max) {
        val count = read(buffer, 0, minOf(buffer.size, max - result.size()))
        if (count < 0) break
        result.write(buffer, 0, count)
    }
    return result.toByteArray()
}

internal fun validateConfig(json: String) {
    val root = Json.parseToJsonElement(json).jsonObject
    val ae = root.getValue("ae").jsonObject
    val ttl = root.getValue("ttl").jsonObject
    require(ae.getValue("sample_rate").jsonPrimitive.int == SAMPLE_RATE)
    require(ae.getValue("base_chunk_size").jsonPrimitive.int == 512)
    require(ttl.getValue("chunk_compress_factor").jsonPrimitive.int == 6)
    require(ttl.getValue("latent_dim").jsonPrimitive.int == 24)
}

internal data class VoiceStyle(val ttl: FloatArray, val dp: FloatArray) {
    companion object {
        fun parse(json: String): VoiceStyle {
            val root = Json.parseToJsonElement(json).jsonObject
            fun tensor(name: String, rows: Int, cols: Int): FloatArray {
                val node = root.getValue(name).jsonObject
                require(node.getValue("type").jsonPrimitive == JsonPrimitive("float32"))
                require(node.getValue("dims").jsonArray == JsonArray(listOf(1, rows, cols).map(::JsonPrimitive)))
                val data = node.getValue("data").jsonArray.single().jsonArray
                require(data.size == rows)
                val flat = FloatArray(rows * cols)
                data.forEachIndexed { row, values ->
                    require(values.jsonArray.size == cols)
                    values.jsonArray.forEachIndexed { col, value ->
                        val number = value.jsonPrimitive
                        require(!number.isString)
                        flat[row * cols + col] = number.float.also { require(it.isFinite()) }
                    }
                }
                return flat
            }
            return VoiceStyle(tensor("style_ttl", 50, 256), tensor("style_dp", 8, 16))
        }
    }
}

private val special = Regex("[♥☆♡©\\\\]")
private val spaces = Regex(" +")
private val beforePunctuation = Regex(" ([,.!?;:'])")
private val quotes = Regex("([\"'])\\1+")
private const val ENDINGS = ".!?;:,'\")]}…。」「』】〉》›»"

internal class UnicodeInputs(private val indexer: LongArray) {
    init {
        require(indexer.size == 65536 && indexer.all { it in -1L..8320L })
        require("<>/koena .".all { indexer[it.code] >= 0 })
    }

    fun normalized(text: String, language: SpeechLanguage): String? {
        if (text.points() > 300) throw ChunkTooLong()
        var payload = buildString {
            Normalizer.normalize(text, Normalizer.Form.NFKD).codePoints().forEachOrdered { cp ->
                when (cp) {
                    in 0x1F300..0x1F64F, in 0x1F680..0x1FAFF, in 0x2600..0x27BF, in 0x1F1E6..0x1F1FF -> Unit
                    '–'.code, '‑'.code, '‐'.code, '—'.code -> append('-')
                    '“'.code, '”'.code -> append('"')
                    '‘'.code, '’'.code, '´'.code, '`'.code -> append('\'')
                    else -> if (cp <= Char.MAX_VALUE.code && cp.toChar() in "_[]|/#→←<>") append(' ') else appendCodePoint(cp)
                }
            }
        }
        if (!payload.hasSpeech()) return null
        payload = quotes.replace(beforePunctuation.replace(special.replace(payload, "")
            .replace("@", " at ").replace("e.g.,", "for example, ").replace("i.e.,", "that is, "), "$1"), "$1")
        payload = buildString {
            payload.codePoints().forEachOrdered { cp ->
                if ((indexer.getOrNull(cp) ?: -1) < 0 || Character.isWhitespace(cp) || Character.isSpaceChar(cp)) append(' ') else appendCodePoint(cp)
            }
        }.replace(spaces, " ").trim()
        if (!payload.hasSpeech()) return null
        if (payload.last() !in ENDINGS) payload += "."
        val tag = language.tag
        val wrapped = "<$tag>$payload</$tag>"
        if (wrapped.points() > 512) throw ChunkTooLong()
        return wrapped
    }

    fun ids(text: String, language: SpeechLanguage): LongArray? = normalized(text, language)
        ?.codePoints()?.mapToLong { indexer[it] }?.toArray()

    companion object {
        fun parse(json: String) = UnicodeInputs(Json.parseToJsonElement(json).jsonArray.map { it.jsonPrimitive.long }.toLongArray())
    }
}

internal fun speechMask(length: Int) = FloatArray(length) { 1f }
internal data class LatentLayout(val frames: Int, val length: Int) {
    fun mask() = speechMask(length)
    fun noise(gaussian: () -> Double) = FloatArray(CHANNELS * length) { gaussian().toFloat() }
}

internal fun latentLayout(predictedSeconds: Float): LatentLayout {
    val seconds = predictedSeconds / SPEED
    require(seconds.isFinite() && seconds > 0f) { "Invalid predicted speech duration" }
    if (seconds > 35f) throw ChunkTooLong()
    val frames = (seconds * SAMPLE_RATE).toInt()
    require(frames > 0)
    return LatentLayout(frames, (frames + STRIDE - 1) / STRIDE)
}
