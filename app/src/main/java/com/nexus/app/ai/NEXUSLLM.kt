package com.nexus.app.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.FileOutputStream

class NexusLLM(private val context: Context) {

    companion object {
        private const val TAG = "NexusLLM"

        private const val SYSTEM_PROMPT = "You are Nexus, a helpful on-device AI assistant. " +
                "Answer questions in clear, natural language. " +
                "Use bullet points or numbered lists when listing multiple items. " +
                "Only output JSON when the prompt explicitly instructs you to output JSON."
    }

    private var engine: InferenceEngine? = null

    val isReady: Boolean
        get() = engine?.state?.value is InferenceEngine.State.ModelReady

    suspend fun loadModel(modelPath: String) {
        Log.i(TAG, "Getting inference engine...")

        val eng = AiChat.getInferenceEngine(context)
        engine = eng

        // Wait for engine to initialize (native library loading)
        var waitCount = 0
        while (eng.state.value is InferenceEngine.State.Uninitialized ||
            eng.state.value is InferenceEngine.State.Initializing) {
            delay(100)
            if (++waitCount > 100) throw Exception("Engine initialization timed out")
        }

        Log.i(TAG, "Engine state: ${eng.state.value}")

        // If a model is already loaded (e.g. by another NexusLLM instance),
        // clean it up so we can load the requested model cleanly.
        if (eng.state.value is InferenceEngine.State.ModelReady ||
            eng.state.value is InferenceEngine.State.Error) {
            Log.i(TAG, "Cleaning up previous model before loading: $modelPath")
            eng.cleanUp()
            // cleanUp() transitions the engine back to Initialized, but it is
            // asynchronous — poll the same way we waited for initial startup
            // rather than assuming a fixed 600 ms is always sufficient.
            var cleanWait = 0
            while (eng.state.value !is InferenceEngine.State.Initialized) {
                delay(100)
                if (++cleanWait > 60) throw Exception(
                    "Engine did not return to Initialized after cleanUp(): ${eng.state.value}"
                )
            }
        }

        Log.i(TAG, "Engine state after cleanup: ${eng.state.value}")

        // Load the model
        Log.i(TAG, "Loading model: $modelPath")
        eng.loadModel(modelPath)

        Log.i(TAG, "Model loaded, setting system prompt...")
        // The engine's system-prompt decode occasionally fails right after a
        // load ("Failed to process system prompt: 2"). Throwing here used to
        // leave _isModelLoaded=false and take down every intent feature, even
        // though the model itself loaded fine. Retry once, then continue
        // without the system prompt — all intent prompts are self-contained.
        try {
            eng.setSystemPrompt(SYSTEM_PROMPT)
        } catch (first: Exception) {
            Log.w(TAG, "setSystemPrompt failed (${first.message}); retrying once")
            delay(500)
            try {
                eng.setSystemPrompt(SYSTEM_PROMPT)
            } catch (second: Exception) {
                Log.e(TAG, "setSystemPrompt failed twice — continuing without it", second)
            }
        }

        Log.i(TAG, "Model ready!")
    }

    fun chat(message: String, maxTokens: Int = 1024): Flow<String> {
        val eng = engine ?: throw Exception("Engine not initialized")
        return eng.sendUserPrompt(message, maxTokens)
    }

    suspend fun generate(message: String, maxTokens: Int = 1024): String {
        val sb = StringBuilder()
        chat(message, maxTokens).collect { token ->
            sb.append(token)
        }
        return sb.toString().trim()
    }

    suspend fun generateStudyPlan(
        transcript: String,
        days: Int,
        difficulty: String
    ): String {
        val prompt = buildString {
            append("Create a $days-day $difficulty study plan from this transcript.\n")
            append("Output ONLY valid JSON with this structure:\n")
            append("""{"title":"...","subject":"...","difficulty":"$difficulty",""")
            append(""""total_days":$days,"tasks":[{"day":1,"topic":"...",""")
            append(""""learning_objectives":["...","...","..."],""")
            append(""""duration_minutes":45}]}""")
            append("\n\nTranscript:\n")
            append(transcript.take(3000))
            append("\n\nJSON:")
        }
        return generate(prompt, maxTokens = 2048)
    }

    suspend fun generateSummary(text: String): String {
        val prompt = buildString {
            append("Summarize this content.\n")
            append("Output ONLY valid JSON:\n")
            append("""{"headline":"...","key_points":["...","...","..."],""")
            append(""""relevance_score":2}""")
            append("\n\nContent:\n")
            append(text.take(3000))
            append("\n\nJSON:")
        }
        return generate(prompt, maxTokens = 1024)
    }

    /**
     * Load [imagePath] from disk, resize to ≤512 px, save a temp JPEG, then
     * feed the image to the VL model together with [userPrompt].
     *
     * The <image> tag in the prompt is the standard multimodal marker understood
     * by LLaVA / Moondream / MiniCPM-V family GGUFs loaded via llama.cpp.
     * If the loaded model is text-only the tag is ignored and only the text prompt
     * is processed — which is still useful for screenshot description tasks.
     */
    suspend fun analyzeImageFromFile(imagePath: String, userPrompt: String): String {
        val eng = engine ?: throw Exception("Engine not initialized")

        val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
        var bitmap: Bitmap = BitmapFactory.decodeFile(imagePath, opts)
            ?: throw Exception("Could not decode image: $imagePath")

        if (bitmap.width > 512 || bitmap.height > 512) {
            val scale = 512f / maxOf(bitmap.width, bitmap.height)
            val scaled = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt(),
                (bitmap.height * scale).toInt(),
                true
            )
            bitmap.recycle()
            bitmap = scaled
        }

        val cacheFile = File(context.cacheDir, "vl_screenshot.jpg")
        cacheFile.parentFile?.mkdirs()
        FileOutputStream(cacheFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, fos)
        }
        bitmap.recycle()

        val fullPrompt = "<image>${cacheFile.absolutePath}</image>\n$userPrompt"
        val sb = StringBuilder()
        eng.sendUserPrompt(fullPrompt, 1024).collect { token -> sb.append(token) }

        runCatching { cacheFile.delete() }
        return sb.toString().trim()
    }

    suspend fun generateScreenshotContext(ocrText: String): String {
        val prompt = buildString {
            append("Analyze this text extracted from a screenshot and create a structured summary.\n")
            append("Output ONLY valid JSON:\n")
            append("""{"headline":"one-line description of what this screenshot shows",""")
            append(""""category":"one of: conversation, article, code, social_media, notification, settings, receipt, schedule, other",""")
            append(""""key_points":["important detail 1","important detail 2"],""")
            append(""""people_mentioned":["name1"],""")
            append(""""actionable":false,"action_summary":""}""")
            append("\n\nExtracted text:\n")
            append(ocrText.take(2000))
            append("\n\nJSON:")
        }
        return generate(prompt, maxTokens = 512)
    }

    suspend fun generateDebrief(sessionMinutes: Int): String {
        val prompt = "A focused work session of $sessionMinutes minutes just completed. " +
            "Generate a single uplifting reflection question to help the user think about what they accomplished. " +
            "Output ONLY the question itself, nothing else."
        return generate(prompt, maxTokens = 128)
    }

    suspend fun answer(context: String, question: String): String {
        val prompt = buildString {
            append("Answer the following question using only the provided context.\n")
            append("Write in clear, friendly natural language — NOT JSON, NOT code.\n")
            append("Use bullet points for lists. Keep the answer concise.\n\n")
            append("Context:\n")
            append(context.take(3000))
            append("\n\nQuestion: $question\n\nAnswer:")
        }
        return generate(prompt, maxTokens = 512)
    }

    fun unload() {
        try {
            engine?.cleanUp()
        } catch (e: Exception) {
            Log.e(TAG, "Error unloading", e)
        }
    }

    fun destroy() {
        try {
            engine?.destroy()
        } catch (e: Exception) {
            Log.e(TAG, "Error destroying", e)
        }
        engine = null
    }
}