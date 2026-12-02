package com.jeffarese.rexmobile.tts

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One request owns this engine. All calls (including close) belong on the inference worker. */
internal class SupertonicEngine private constructor(
    private val resources: Resources,
    private val env: OrtEnvironment,
    private val inputs: UnicodeInputs,
    private val duration: OrtSession,
    private val encoder: OrtSession,
    private val flow: OrtSession,
    private val vocoder: OrtSession,
    private val styleTtl: OnnxTensor,
    private val styleDp: OnnxTensor,
    private val totalStep: OnnxTensor,
    private val rng: Random,
) : AutoCloseable {
    override fun close() = resources.close()

    suspend fun synthesize(chunk: SpeechChunk): ShortArray? {
        val ctx = currentCoroutineContext()
        ctx.ensureActive()
        val ids = inputs.ids(chunk.text, chunk.language) ?: return null
        val t = ids.size.toLong()
        val idBuffer = direct(ids.size * 8).asLongBuffer().apply { put(ids); flip() }
        return OnnxTensor.createTensor(env, idBuffer, longArrayOf(1, t)).use { textIds ->
            env.tensor(speechMask(ids.size), 1, 1, t).use { mask ->
                val text = mapOf("text_ids" to textIds, "text_mask" to mask)
                val layout = duration.run(text + ("style_dp" to styleDp), setOf("duration")).use {
                    latentLayout(it.tensor("duration", 1).floatBuffer.get())
                }
                ctx.ensureActive()
                encoder.run(text + ("style_ttl" to styleTtl), setOf("text_emb")).use { encoded ->
                    val embedding = encoded.tensor("text_emb", 1, 256, t)
                    val l = layout.length.toLong()
                    env.tensor(layout.mask(), 1, 1, l).use { latentMask ->
                        env.tensor(layout.noise(rng::nextGaussian), 1, CHANNELS.toLong(), l).use { noise ->
                            val common = mapOf("text_emb" to embedding, "style_ttl" to styleTtl,
                                "latent_mask" to latentMask, "text_mask" to mask, "total_step" to totalStep)
                            var latent = noise
                            var owner: OrtSession.Result? = null
                            try {
                                repeat(FLOW_STEPS) { step ->
                                    ctx.ensureActive()
                                    val next = env.tensor(floatArrayOf(step.toFloat()), 1).use { current ->
                                        flow.run(common + mapOf("noisy_latent" to latent, "current_step" to current),
                                            setOf("denoised_latent"))
                                    }
                                    val previous = owner
                                    owner = next
                                    previous?.close()
                                    latent = next.tensor("denoised_latent", 1, CHANNELS.toLong(), l)
                                }
                                ctx.ensureActive()
                                vocoder.run(mapOf("latent" to latent), setOf("wav_tts")).use { result ->
                                    ctx.ensureActive()
                                    val wave = result.tensor("wav_tts", 1, l * STRIDE).floatBuffer
                                    val pcm = ShortArray(layout.frames)
                                    while (wave.hasRemaining()) {
                                        val i = wave.position()
                                        if (i % 8192 == 0) ctx.ensureActive()
                                        val sample = wave.get()
                                        check(sample.isFinite()) { "Invalid waveform" }
                                        if (i < pcm.size) pcm[i] = (sample.coerceIn(-1f, 1f) * 32767).toInt().toShort()
                                    }
                                    pcm
                                }
                            } finally {
                                owner?.close()
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        suspend fun open(root: File, rng: Random = Random()): SupertonicEngine {
            val ctx = currentCoroutineContext()
            val onnx = root.resolve("onnx")
            validateConfig(boundedJson(onnx.resolve("tts.json"), 16_384))
            val inputs = UnicodeInputs.parse(boundedJson(onnx.resolve("unicode_indexer.json"), 300_000))
            val style = VoiceStyle.parse(boundedJson(root.resolve("voice_styles/M1.json"), 320_000))
            ctx.ensureActive()
            val env = OrtEnvironment.getEnvironment()
            val resources = Resources()
            try {
                return OrtSession.SessionOptions().use { options ->
                    options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
                    options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    options.setInterOpNumThreads(1)
                    options.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
                    options.addConfigEntry("session.intra_op.allow_spinning", "0")
                    fun session(file: String, input: Map<String, Spec>, output: Pair<String, Spec>): OrtSession {
                        ctx.ensureActive()
                        return resources.own(env.createSession(onnx.resolve("$file.onnx").absolutePath, options)).also {
                            require(it.inputInfo.keys == input.keys && it.outputInfo.keys == setOf(output.first))
                            input.forEach { (name, spec) -> spec.check(it.inputInfo.getValue(name).info) }
                            output.second.check(it.outputInfo.getValue(output.first).info)
                        }
                    }
                    val mask = f(-1, 1, -1)
                    val ttl = f(-1, 50, 256)
                    val dp = f(-1, 8, 16)
                    val text = mapOf("text_ids" to Spec(OnnxJavaType.INT64, longArrayOf(-1, -1)), "text_mask" to mask)
                    val emb = f(-1, 256, -1)
                    val latent = f(-1, CHANNELS.toLong(), -1)
                    val step = f(-1)
                    SupertonicEngine(resources, env, inputs,
                        session("duration_predictor", text + ("style_dp" to dp), "duration" to f(-1)),
                        session("text_encoder", text + ("style_ttl" to ttl), "text_emb" to emb),
                        session("vector_estimator", mapOf("noisy_latent" to latent, "text_emb" to emb,
                            "style_ttl" to ttl, "latent_mask" to mask, "text_mask" to mask,
                            "current_step" to step, "total_step" to step), "denoised_latent" to latent),
                        session("vocoder", mapOf("latent" to latent), "wav_tts" to f(-1, -1)),
                        resources.own(env.tensor(style.ttl, 1, 50, 256)),
                        resources.own(env.tensor(style.dp, 1, 8, 16)),
                        resources.own(env.tensor(floatArrayOf(FLOW_STEPS.toFloat()), 1)), rng)
                }
            } catch (error: Throwable) {
                try { resources.close() } catch (close: Throwable) { error.addSuppressed(close) }
                throw error
            }
        }
    }
}

private fun direct(bytes: Int) = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
private fun OrtEnvironment.tensor(data: FloatArray, vararg shape: Long): OnnxTensor {
    val buffer = direct(data.size * 4).asFloatBuffer().apply { put(data); flip() }
    return OnnxTensor.createTensor(this, buffer, shape)
}

private fun OrtSession.Result.tensor(name: String, vararg shape: Long): OnnxTensor =
    (get(name).orElseThrow { IllegalStateException("Missing $name output") } as OnnxTensor).also {
        check(it.info.type == OnnxJavaType.FLOAT && it.info.shape.contentEquals(shape)) { "Invalid $name output" }
    }

private data class Spec(val type: OnnxJavaType, val shape: LongArray) {
    fun check(info: Any) {
        require(info is TensorInfo && info.type == type)
        val actual = info.shape
        require(actual.size == shape.size && shape.indices.all { shape[it] == -1L || actual[it] == shape[it] })
    }
}
private fun f(vararg shape: Long) = Spec(OnnxJavaType.FLOAT, shape)

private class Resources : AutoCloseable {
    private val all = ArrayDeque<AutoCloseable>()
    fun <T : AutoCloseable> own(resource: T): T = resource.also { all.addFirst(it) }
    override fun close() {
        var failure: Throwable? = null
        while (all.isNotEmpty()) {
            try { all.removeFirst().close() } catch (error: Throwable) {
                failure?.addSuppressed(error) ?: run { failure = error }
            }
        }
        failure?.let { throw it }
    }
}
