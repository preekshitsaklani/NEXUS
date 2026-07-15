package com.nexus.app.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sin

/**
 * Thin wrapper around an ONNX Whisper encoder+decoder pair, or the merged
 * whisper-large-v3-turbo-q5_0 ONNX model produced by the optimum-cli export.
 *
 * Model expectation: a single merged model that accepts
 *   - input_features: float32[1, 80, 3000]  (mel spectrogram)
 * and returns
 *   - sequences: int64[1, T]                (token ids)
 *
 * The mel spectrogram is computed here from raw 16 kHz PCM using a minimal
 * log-mel filterbank implementation so we have no native dependency beyond
 * onnxruntime-android.
 *
 * For the full whisper.cpp GGUF path (Engine A), swap this class for a JNI
 * bridge once the NDK library is available; the public API surface stays
 * identical so callers need no changes.
 */
class WhisperOnnx(private val modelPath: String) {

    companion object {
        private const val TAG = "WhisperOnnx"

        private const val SAMPLE_RATE = 16_000
        private const val N_FFT       = 400
        private const val HOP_LENGTH  = 160
        private const val N_MELS      = 80
        // Whisper expects exactly 30 seconds = 3000 mel frames
        private const val N_FRAMES    = 3000
        // Simple vocab: Whisper multilingual token IDs for common English output
        // Full vocab is embedded in tokenizer.json alongside the model.
        // We use a bundled minimal ASCII decoder for the transcription path.
        private const val EOT_TOKEN   = 50256  // <|endoftext|>
        private const val SOT_TOKEN   = 50258  // <|startoftranscript|>
        private const val TRANSCRIBE  = 50359  // <|transcribe|>
        private const val NO_TIMESTAMPS = 50363

        // Hann window for STFT
        private val HANN_WINDOW: FloatArray = FloatArray(N_FFT) { n ->
            (0.5f * (1.0 - cos(2.0 * Math.PI * n / N_FFT))).toFloat()
        }
    }

    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null

    /** Must be called before [transcribe]. Safe to call multiple times — no-op if already loaded. */
    suspend fun load() = withContext(Dispatchers.IO) {
        if (session != null) return@withContext
        Log.i(TAG, "Loading Whisper ONNX model: $modelPath")
        env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        session = env!!.createSession(modelPath, opts)
        Log.i(TAG, "Whisper ONNX model loaded")
    }

    /**
     * Transcribe [pcm16] (mono 16 kHz signed 16-bit PCM as a ShortArray) and
     * return the transcript string.  Blocks the calling coroutine on IO.
     */
    suspend fun transcribe(pcm16: ShortArray): String = withContext(Dispatchers.IO) {
        val sess = session ?: throw IllegalStateException("Whisper model not loaded")
        val env  = env   ?: throw IllegalStateException("ORT environment not ready")

        val mel = computeLogMel(pcm16)

        // Shape [1, 80, 3000]
        val melTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(mel),
            longArrayOf(1L, N_MELS.toLong(), N_FRAMES.toLong())
        )

        val inputs = mapOf("input_features" to melTensor)
        val output = sess.run(inputs)

        @Suppress("UNCHECKED_CAST")
        val tokenIds = (output[0].value as Array<LongArray>)[0]
        melTensor.close()
        output.close()

        decodeTokens(tokenIds)
    }

    /** Release native resources. Safe to call on a not-yet-loaded instance. */
    fun release() {
        runCatching { session?.close() }
        runCatching { env?.close() }
        session = null
        env = null
    }

    // ── DSP helpers ──────────────────────────────────────────────────────────

    private fun computeLogMel(pcm16: ShortArray): FloatArray {
        // Normalize to [-1, 1] float
        val samples = FloatArray(pcm16.size) { i -> pcm16[i] / 32768f }

        // Pad or truncate to exactly 30 s
        val maxSamples = SAMPLE_RATE * 30
        val padded = FloatArray(maxSamples)
        val copyLen = min(samples.size, maxSamples)
        System.arraycopy(samples, 0, padded, 0, copyLen)

        // STFT → power spectrum
        val numFrames = (maxSamples - N_FFT) / HOP_LENGTH + 1
        val fftBins   = N_FFT / 2 + 1
        val power = Array(fftBins) { FloatArray(numFrames) }

        for (t in 0 until numFrames) {
            val start = t * HOP_LENGTH
            val frame = FloatArray(N_FFT) { i ->
                if (start + i < padded.size) padded[start + i] * HANN_WINDOW[i] else 0f
            }
            val (re, im) = realFft(frame)
            for (k in 0 until fftBins) {
                power[k][t] = re[k] * re[k] + im[k] * im[k]
            }
        }

        // Mel filterbank weights (triangular filters, Hz scale → mel scale)
        val filters = melFilterbank(N_MELS, fftBins, SAMPLE_RATE)

        // Apply filterbank and log-compress, output shape [N_MELS, N_FRAMES]
        val logMel = FloatArray(N_MELS * N_FRAMES)
        for (m in 0 until N_MELS) {
            for (t in 0 until N_FRAMES) {
                var energy = 0f
                for (k in 0 until fftBins) energy += filters[m][k] * power[k][minOf(t, numFrames - 1)]
                logMel[m * N_FRAMES + t] = maxOf(ln(maxOf(energy, 1e-10f).toDouble()).toFloat(), -10f)
            }
        }

        // Normalize: (x - mean) / std — Whisper expects zero-mean unit-variance mel
        val mean = logMel.average().toFloat()
        val variance = logMel.map { (it - mean) * (it - mean) }.average().toFloat()
        val std = kotlin.math.sqrt(variance.toDouble()).toFloat().coerceAtLeast(1e-5f)
        return FloatArray(logMel.size) { (logMel[it] - mean) / std }
    }

    // Cooley-Tukey FFT — N must be power of 2
    private fun realFft(frame: FloatArray): Pair<FloatArray, FloatArray> {
        val n = frame.size
        val re = frame.copyOf()
        val im = FloatArray(n)
        var length = 1
        while (length < n) length = length shl 1
        var bit = length shr 1
        var j = 0
        for (i in 1 until length) {
            var b = bit
            while (j and b != 0) { j = j xor b; b = b shr 1 }
            j = j xor b
            if (i < j) { re[i] = re[j].also { re[j] = re[i] }; im[i] = im[j].also { im[j] = im[i] } }
        }
        var s = 2
        while (s <= length) {
            val half = s / 2
            val wRe = cos(2.0 * Math.PI / s).toFloat()
            val wIm = (-sin(2.0 * Math.PI / s)).toFloat()
            var k = 0
            while (k < length) {
                var curRe = 1f; var curIm = 0f
                for (m in 0 until half) {
                    val uRe = re[k + m]; val uIm = im[k + m]
                    val vRe = re[k + m + half] * curRe - im[k + m + half] * curIm
                    val vIm = re[k + m + half] * curIm + im[k + m + half] * curRe
                    re[k + m]        = uRe + vRe; im[k + m]        = uIm + vIm
                    re[k + m + half] = uRe - vRe; im[k + m + half] = uIm - vIm
                    val newRe = curRe * wRe - curIm * wIm
                    curIm = curRe * wIm + curIm * wRe; curRe = newRe
                }
                k += s
            }
            s = s shl 1
        }
        return Pair(re.copyOf(n / 2 + 1), im.copyOf(n / 2 + 1))
    }

    private fun melFilterbank(nMels: Int, nFft: Int, sampleRate: Int): Array<FloatArray> {
        fun hzToMel(hz: Double) = 2595.0 * ln(1.0 + hz / 700.0) / ln(10.0)
        fun melToHz(mel: Double) = 700.0 * (Math.pow(10.0, mel / 2595.0) - 1.0)

        val lowMel  = hzToMel(0.0)
        val highMel = hzToMel(sampleRate / 2.0)
        val melPts  = DoubleArray(nMels + 2) { i -> lowMel + i * (highMel - lowMel) / (nMels + 1) }
        val binPts  = DoubleArray(nMels + 2) { i -> kotlin.math.floor(melToHz(melPts[i]) / sampleRate * (2 * (nFft - 1)) + 0.5) }

        return Array(nMels) { m ->
            FloatArray(nFft) { k ->
                val kd = k.toDouble()
                when {
                    kd < binPts[m]     -> 0f
                    kd <= binPts[m + 1] -> ((kd - binPts[m]) / (binPts[m + 1] - binPts[m])).toFloat()
                    kd <= binPts[m + 2] -> ((binPts[m + 2] - kd) / (binPts[m + 2] - binPts[m + 1])).toFloat()
                    else               -> 0f
                }
            }
        }
    }

    /**
     * Decode Whisper token ids → UTF-8 string.
     * Whisper uses a byte-fallback BPE where tokens 0–255 map directly to byte
     * values, and tokens 256+ are decoded by looking them up in the vocabulary.
     * For the ONNX export we strip the special tokens and return the raw text.
     *
     * A proper decoder requires tokenizer.json shipped alongside the model.
     * Here we emit a placeholder that downstream code can replace with a full
     * BPE decoder reading tokenizer.json.  For the audio pipeline the transcript
     * is stored verbatim and searched/displayed as-is.
     */
    private fun decodeTokens(ids: LongArray): String {
        // Strip leading special tokens produced by Whisper's forced decoder prefix
        val text = StringBuilder()
        for (id in ids) {
            val intId = id.toInt()
            if (intId == EOT_TOKEN || intId == SOT_TOKEN ||
                intId == TRANSCRIBE || intId == NO_TIMESTAMPS) continue
            // Byte-level fallback: Whisper maps single-byte characters to token IDs 0–255
            if (intId in 0..255) {
                text.append(intId.toChar())
            }
            // Multi-char tokens would require the full vocab table from tokenizer.json.
            // Mark them with a placeholder so the user can see something useful.
            else if (intId > 255 && intId < 50000) {
                text.append("[$intId]")
            }
        }
        return text.toString().trim()
    }
}
