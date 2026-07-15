package com.nexus.app.ai.orchestrator

import android.util.Log
import kotlinx.coroutines.withTimeoutOrNull

sealed class OrchestratorOutcome {
    /** A synthesized answer from a data tool. [source] names the tool backend. */
    data class Answer(val text: String, val intent: Intent, val source: String?) : OrchestratorOutcome()

    /** Intents whose existing flows own the UX (calendar/watchlist/URL/plain chat). */
    data class Delegate(val classified: ClassifiedIntent) : OrchestratorOutcome()
}

/**
 * The zero-friction pipeline: classify → tool → synthesize.
 * Pure logic: no DAO or Android state; the ViewModel owns persistence and maps
 * [OrchestratorOutcome.Delegate] to its existing handlers.
 */
class NexusOrchestrator(
    private val classifiers: List<IntentClassifier>,
    private val tools: Map<Intent, Tool>,
    private val generate: suspend (prompt: String, maxTokens: Int) -> String,
    private val onStatus: (String?) -> Unit
) {

    suspend fun handle(text: String): OrchestratorOutcome {
        // Keep the user informed from the first moment: classification (the LLM
        // tier can take a few seconds) → tool running → synthesis. The status
        // stays visible for the whole tool call, however long it takes.
        onStatus("Understanding your request…")
        val classified = classify(text)
        Log.i(TAG, "intent=${classified.intent} via=${classified.via} conf=${classified.confidence}")

        val tool = tools[classified.intent]
        if (tool == null) {
            onStatus(null)
            return OrchestratorOutcome.Delegate(classified)
        }

        onStatus(tool.statusLine)
        val started = System.currentTimeMillis()
        // Give the tool a generous window (up to 10 minutes) so a slow-but-
        // working lookup completes and feeds the LLM, instead of being cut off
        // early and degrading to a canned failure message.
        val result = try {
            withTimeoutOrNull(TOOL_TIMEOUT_MS) { tool.run(classified.entities) }
                ?: ToolResult(false, tool.intent.name.lowercase(), "{}", "timed out")
        } catch (e: Exception) {
            ToolResult(false, tool.intent.name.lowercase(), "{}", e.message ?: "tool failed")
        }
        Log.i(TAG, "tool=${classified.intent} success=${result.success} ms=${System.currentTimeMillis() - started}")

        // Only a genuine failure reaches here (network down, real timeout).
        // Return an honest message directly rather than asking the small model
        // to "fill in", which makes it confidently hallucinate data.
        if (!result.success) {
            onStatus(null)
            return OrchestratorOutcome.Answer(fallbackText(result), classified.intent, null)
        }

        onStatus("Composing answer…")
        val answer = try {
            generate(buildSynthesisPrompt(text, result.toPromptJson()), 512).trim()
        } catch (e: Exception) {
            Log.e(TAG, "synthesis failed", e)
            fallbackText(result)
        } finally {
            onStatus(null)
        }
        return OrchestratorOutcome.Answer(
            answer.ifBlank { fallbackText(result) },
            classified.intent,
            result.source
        )
    }

    private suspend fun classify(text: String): ClassifiedIntent {
        for (c in classifiers) {
            val r = try {
                c.classify(text)
            } catch (e: Exception) {
                Log.e(TAG, "classifier ${c.javaClass.simpleName} failed", e); null
            }
            if (r != null) return r
        }
        return ClassifiedIntent(Intent.CHAT, emptyMap(), 0f, "fallback")
    }

    private fun fallbackText(result: ToolResult): String =
        if (result.success) "I found the data but could not compose an answer. Raw result: ${result.dataJson.take(400)}"
        else "I couldn't get that live data right now — the lookup didn't go through (check your connection). Please try again in a moment."

    companion object {
        private const val TAG = "NexusOrchestrator"
        // Generous ceiling: let real tools finish rather than falling back to a
        // canned answer. Python tools have their own short network timeouts, so
        // this only bites a pathologically slow call.
        private const val TOOL_TIMEOUT_MS = 600_000L // 10 minutes

        fun buildSynthesisPrompt(userText: String, toolJson: String): String = buildString {
            append("The user asked: \"").append(userText).append("\"\n\n")
            append("A tool returned this JSON:\n").append(toolJson).append("\n\n")
            append("Answer the user's question in clear natural language using ONLY the tool data above. ")
            append("Be concise and specific (include numbers, dates and names from the data). ")
            append("Do not invent facts beyond the data. Do NOT output JSON. Answer:")
        }
    }
}
