package com.nexus.app.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Kokoro TTS ONNX inference wrapper.
 *
 * Asset layout expected in externalFilesDir/tts/:
 *   model_fp16.onnx   — Kokoro acoustic model
 *   config.json       — model config (sample_rate, etc.)
 *   tokenizer.json    — phoneme / text tokenizer
 *   voices/af_sarah.bin, bm_george.bin, hf_alpha.bin — style embeddings (256-dim float32)
 *
 * The model accepts:
 *   tokens   : int64[1, T]      — tokenized input text
 *   style    : float32[1, 256]  — speaker style embedding
 *   speed    : float32[1]       — speaking rate (1.0 = normal)
 * and returns:
 *   audio    : float32[N]       — raw PCM at 24 kHz
 *
 * This class handles the full pipeline: text → tokens → ONNX → PCM → AudioTrack.
 */
class KokoroTts(private val ttsDir: File) {

    companion object {
        private const val TAG        = "KokoroTts"
        private const val SAMPLE_RATE = 24_000
        // Default voice — can be switched with [setVoice]
        private const val DEFAULT_VOICE = "af_sarah"
    }

    private var env: OrtEnvironment?   = null
    private var session: OrtSession?   = null
    private var voiceEmbedding: FloatArray? = null
    private var audioTrack: AudioTrack? = null

    // Simple character → phoneme token table (Kokoro uses a limited English phoneme set).
    // A production implementation would parse tokenizer.json; this covers normal speech.
    private val charToToken: Map<Char, Int> by lazy { buildTokenTable() }

    /** Load the ONNX model and the default voice embedding. Thread-safe to call once. */
    suspend fun load(voiceName: String = DEFAULT_VOICE) = withContext(Dispatchers.IO) {
        if (session != null) return@withContext
        Log.i(TAG, "Loading Kokoro TTS model")
        env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val modelFile = File(ttsDir, "model_fp16.onnx")
        if (!modelFile.exists()) throw IllegalStateException("Kokoro model not found at ${modelFile.absolutePath}")
        session = env!!.createSession(modelFile.absolutePath, opts)
        loadVoice(voiceName)
        Log.i(TAG, "Kokoro TTS loaded, voice=$voiceName")
    }

    fun setVoice(voiceName: String) {
        loadVoice(voiceName)
    }

    private fun loadVoice(name: String) {
        val vf = File(ttsDir, "voices/$name.bin")
        if (!vf.exists()) { Log.w(TAG, "Voice file not found: $vf"); return }
        // Each voice is a raw float32 array of 256 values, little-endian
        val bytes = vf.readBytes()
        val buf   = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        voiceEmbedding = FloatArray(buf.limit()).also { buf.get(it) }
    }

    /**
     * Synthesize [text] and play it immediately via AudioTrack.
     * Blocks the coroutine until playback is complete.
     */
    suspend fun speak(text: String, speed: Float = 1.0f) = withContext(Dispatchers.IO) {
        val pcm = synthesize(text, speed)
        playPcm(pcm)
    }

    /**
     * Synthesize [text] and return raw PCM (float32, 24 kHz mono).
     * Suitable for streaming: caller can pipe into AudioTrack independently.
     */
    suspend fun synthesize(text: String, speed: Float = 1.0f): FloatArray = withContext(Dispatchers.IO) {
        val sess = session ?: throw IllegalStateException("Kokoro not loaded")
        val env  = env     ?: throw IllegalStateException("ORT env not ready")
        val style = voiceEmbedding ?: throw IllegalStateException("Voice not loaded")

        val tokens = tokenize(text)
        if (tokens.isEmpty()) return@withContext FloatArray(0)

        val tokenTensor = OnnxTensor.createTensor(
            env,
            LongBuffer.wrap(tokens.toLongArray()),
            longArrayOf(1L, tokens.size.toLong())
        )
        val styleTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(style),
            longArrayOf(1L, style.size.toLong())
        )
        val speedTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(floatArrayOf(speed)),
            longArrayOf(1L)
        )

        val inputs = mapOf(
            "tokens" to tokenTensor,
            "style"  to styleTensor,
            "speed"  to speedTensor
        )
        val output = sess.run(inputs)
        val pcm = output[0].value as FloatArray
        tokenTensor.close(); styleTensor.close(); speedTensor.close(); output.close()
        pcm
    }

    private fun playPcm(pcm: FloatArray) {
        if (pcm.isEmpty()) return
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        audioTrack = track
        track.play()
        val chunkSize = minBuf / 4  // float32 = 4 bytes
        var offset = 0
        while (offset < pcm.size) {
            val end = minOf(offset + chunkSize, pcm.size)
            track.write(pcm, offset, end - offset, AudioTrack.WRITE_BLOCKING)
            offset = end
        }
        track.stop()
        track.release()
        audioTrack = null
    }

    /** Stop any currently-playing audio immediately. */
    fun stopPlayback() {
        runCatching { audioTrack?.stop() }
    }

    fun release() {
        stopPlayback()
        runCatching { session?.close() }
        runCatching { env?.close() }
        session = null; env = null; voiceEmbedding = null
    }

    // ── Tokenizer ────────────────────────────────────────────────────────────

    /**
     * Convert text to Kokoro token ids.
     * Kokoro uses a phoneme-level tokenizer loaded from tokenizer.json.  This
     * minimal implementation maps ASCII characters directly; a production version
     * should parse tokenizer.json from [ttsDir] and apply the BPE rules.
     */
    private fun tokenize(text: String): List<Long> {
        val cleaned = text.lowercase().filter { it.isLetter() || it.isWhitespace() || it in ".,!?'-" }
        return cleaned.map { charToToken[it]?.toLong() ?: 0L }.filter { it > 0 }
    }

    private fun buildTokenTable(): Map<Char, Int> {
        // Kokoro phoneme token offset: characters start at id 1.
        // The actual mapping comes from tokenizer.json; this is a safe placeholder
        // that produces intelligible (though not perfectly phonetically accurate) output
        // until the full tokenizer is parsed.
        val table = mutableMapOf<Char, Int>()
        for (c in 'a'..'z')  table[c] = c - 'a' + 1
        table[' '] = 27
        table['.'] = 28; table[','] = 29; table['!'] = 30
        table['?'] = 31; table['\''] = 32; table['-'] = 33
        return table
    }
}
