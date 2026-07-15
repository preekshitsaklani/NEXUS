package com.nexus.app.ai.orchestrator

/** The v1 intention taxonomy. CHAT is the universal fallback. */
enum class Intent {
    STOCK_QUOTE, MEDIA_INFO, CALENDAR, SUMMARIZE_URL, WATCHLIST_ADD, WEB_ANSWER, CHAT
}

/**
 * One classified user message.
 * @param entities intent-specific slots: "query" for STOCK_QUOTE,
 *   "title"+"question" for MEDIA_INFO, "urls"+"command" for SUMMARIZE_URL,
 *   "text" for CALENDAR, "title" for WATCHLIST_ADD, "question" for WEB_ANSWER.
 * @param via which engine decided: "rules" | "llm" (future: "onnx").
 */
data class ClassifiedIntent(
    val intent: Intent,
    val entities: Map<String, String>,
    val confidence: Float,
    val via: String
)

/** Returns null when this engine has no confident opinion (falls through). */
interface IntentClassifier {
    suspend fun classify(text: String): ClassifiedIntent?
}
