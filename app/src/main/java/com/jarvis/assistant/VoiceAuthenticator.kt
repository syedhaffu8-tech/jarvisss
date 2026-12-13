
package com.jarvis.assistant

import android.content.Context
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import org.jtransforms.fft.DoubleFFT_1D
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sqrt

class VoiceAuthenticator(context: Context) {

    companion object {
        private const val SAMPLE_RATE = 16000
        private const val FFT_SIZE = 400
        private const val HOP_SIZE = 160
        private const val MEL_BINS = 80
        private const val FREQ_BINS = 201
        private const val EMBEDDING_SIZE = 192

        private const val PREFS = "jarvis_voice_auth"
        private const val PROFILE_KEY = "voice_embedding"
    }

    private val appContext = context.applicationContext
    private val environment = OrtEnvironment.getEnvironment()

    private val preferences = appContext.getSharedPreferences(
        PREFS,
        Context.MODE_PRIVATE
    )

    private val modelFile = copyAsset(
        "voice/ecapa-speaker-v1.onnx"
    )

    private val filterbank = loadFilterbank()

    private val session: OrtSession = environment.createSession(
        modelFile.absolutePath,
        OrtSession.SessionOptions()
    )

    private val fft = DoubleFFT_1D(FFT_SIZE.toLong())

    private fun copyAsset(name: String): File {
        val output = File(
            appContext.filesDir,
            "ecapa-speaker-v1-runtime.onnx"
        )

        if (!output.exists() || output.length() == 0L) {
            appContext.assets.open(name).use { input ->
                output.outputStream().use { target ->
                    input.copyTo(target)
                }
            }
        }

        return output
    }

    private fun loadFilterbank(): FloatArray {
        val bytes = appContext.assets.open(
            "voice/fbank-80x201-f32.bin"
        ).use { it.readBytes() }

        require(bytes.size == MEL_BINS * FREQ_BINS * 4) {
            "Invalid FBANK file size: ${bytes.size}"
        }

        val buffer = ByteBuffer.wrap(bytes)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asFloatBuffer()

        return FloatArray(MEL_BINS * FREQ_BINS).also {
            buffer.get(it)
        }
    }

    private fun getInputType(name: String): OnnxJavaType {
        val node = session.inputInfo[name]
            ?: throw IllegalStateException(
                "Voice model input missing: $name"
            )

        val info = node.info as? TensorInfo
            ?: throw IllegalStateException(
                "Invalid model input information: $name"
            )

        return info.type
    }

    private fun createLengthTensor(frameCount: Int): OnnxTensor {
        return when (getInputType("feature_lens")) {

            OnnxJavaType.INT64 -> {
                OnnxTensor.createTensor(
                    environment,
                    LongBuffer.wrap(
                        longArrayOf(frameCount.toLong())
                    ),
                    longArrayOf(1L)
                )
            }

            OnnxJavaType.FLOAT -> {
                OnnxTensor.createTensor(
                    environment,
                    FloatBuffer.wrap(
                        floatArrayOf(frameCount.toFloat())
                    ),
                    longArrayOf(1L)
                )
            }

            else -> {
                throw IllegalStateException(
                    "Unsupported feature_lens input type: " +
                    getInputType("feature_lens")
                )
            }
        }
    }

    private fun makeFeatures(
        pcm: ShortArray
    ): Pair<FloatArray, Int> {

        require(pcm.size >= SAMPLE_RATE * 2) {
            "Voice recording must be at least 2 seconds"
        }

        val audio = FloatArray(pcm.size) {
            pcm[it].toFloat() / 32768f
        }

        val padded = FloatArray(audio.size + FFT_SIZE)

        System.arraycopy(
            audio,
            0,
            padded,
            FFT_SIZE / 2,
            audio.size
        )

        val frameCount =
            (padded.size - FFT_SIZE) / HOP_SIZE + 1

        val rawFeatures = Array(frameCount) {
            FloatArray(MEL_BINS)
        }

        val window = DoubleArray(FFT_SIZE) { i ->
            0.54 - 0.46 * cos(2.0 * PI * i / FFT_SIZE)
        }

        for (frame in 0 until frameCount) {
            val start = frame * HOP_SIZE
            val complex = DoubleArray(FFT_SIZE * 2)

            for (i in 0 until FFT_SIZE) {
                complex[i * 2] =
                    padded[start + i].toDouble() * window[i]
            }

            fft.complexForward(complex)

            val power = DoubleArray(FREQ_BINS)

            for (bin in 0 until FREQ_BINS) {
                val real = complex[bin * 2]
                val imaginary = complex[bin * 2 + 1]

                power[bin] = real * real + imaginary * imaginary
            }

            for (mel in 0 until MEL_BINS) {
                var energy = 0.0

                for (bin in 0 until FREQ_BINS) {
                    val weight =
                        filterbank[mel * FREQ_BINS + bin]

                    energy += power[bin] * weight
                }

                rawFeatures[frame][mel] =
                    (10.0 * log10(maxOf(energy, 1e-10))).toFloat()
            }
        }

        var maximum = Float.NEGATIVE_INFINITY

        for (frame in rawFeatures) {
            for (value in frame) {
                if (value > maximum) maximum = value
            }
        }

        val floor = maximum - 80f
        val features = FloatArray(frameCount * MEL_BINS)

        for (mel in 0 until MEL_BINS) {
            var mean = 0f

            for (frame in 0 until frameCount) {
                val value = maxOf(rawFeatures[frame][mel], floor)
                rawFeatures[frame][mel] = value
                mean += value
            }

            mean /= frameCount

            for (frame in 0 until frameCount) {
                features[frame * MEL_BINS + mel] =
                    rawFeatures[frame][mel] - mean
            }
        }

        return Pair(features, frameCount)
    }

    fun createEmbedding(pcm: ShortArray): FloatArray {
        val (features, frameCount) = makeFeatures(pcm)

        require(getInputType("features") == OnnxJavaType.FLOAT) {
            "The model's features input is not FLOAT"
        }

        val featureTensor = OnnxTensor.createTensor(
            environment,
            FloatBuffer.wrap(features),
            longArrayOf(
                1L,
                frameCount.toLong(),
                MEL_BINS.toLong()
            )
        )

        val lengthTensor = createLengthTensor(frameCount)

        try {
            val inputs: Map<String, OnnxTensor> = mapOf(
                "features" to featureTensor,
                "feature_lens" to lengthTensor
            )

            val result = session.run(inputs)

            try {
                val output = result.get(0).value as Array<FloatArray>

                require(output.isNotEmpty()) {
                    "Voice model returned no embedding"
                }

                val embedding = output[0]

                require(embedding.size == EMBEDDING_SIZE) {
                    "Unexpected embedding size: ${embedding.size}"
                }

                return normalize(embedding)
            } finally {
                result.close()
            }

        } finally {
            featureTensor.close()
            lengthTensor.close()
        }
    }

    private fun normalize(values: FloatArray): FloatArray {
        val norm = sqrt(
            values.sumOf {
                it.toDouble() * it.toDouble()
            }
        ).toFloat()

        require(norm > 0f) {
            "Invalid voice embedding"
        }

        return FloatArray(values.size) {
            values[it] / norm
        }
    }

    fun enroll(pcm: ShortArray) {
        val embedding = createEmbedding(pcm)

        val saved = embedding.joinToString(",") {
            it.toString()
        }

        preferences.edit()
            .putString(PROFILE_KEY, saved)
            .apply()
    }

    fun hasEnrollment(): Boolean {
        return preferences.contains(PROFILE_KEY)
    }

    fun similarityToEnrollment(pcm: ShortArray): Float {
        val saved = preferences.getString(PROFILE_KEY, null)
            ?: throw IllegalStateException("Voice not enrolled")

        val enrolled = saved.split(",").map {
            it.toFloat()
        }.toFloatArray()

        require(enrolled.size == EMBEDDING_SIZE) {
            "Saved voice profile is invalid"
        }

        val current = createEmbedding(pcm)

        return enrolled.indices.sumOf {
            enrolled[it].toDouble() * current[it].toDouble()
        }.toFloat()
    }

    fun enrollFromMicrophone() {
        val pcm = VoiceRecorder.record(10_000)
        enroll(pcm)
    }

    fun verifyFromMicrophone(): Float {
        val pcm = VoiceRecorder.record(4_000)
        return similarityToEnrollment(pcm)
    }

    fun close() {
        session.close()
    }
}
