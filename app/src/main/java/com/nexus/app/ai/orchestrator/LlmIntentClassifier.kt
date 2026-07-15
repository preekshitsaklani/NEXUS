package com.nexus.app.ai.orchestrator

import org.json.JSONObject

/**
 * Tier-2 classifier: asks the loaded GGUF to pick one intent as strict JSON.
 * Never returns null — any failure degrades to CHAT so the message still gets
 * a plain-LLM answer.
 */
class LlmIntentClassifier(
    private val generate: suspend (prompt: String, maxTokens: Int) -> String
) : IntentClassifier {

    override suspend fun classify(text: String): ClassifiedIntent? {
        val raw = try {
            generate(buildPrompt(text), 128)
        } catch (_: Exception) {
            return ClassifiedIntent(Intent.CHAT, emptyMap(), 0f, "llm")
        }
        return parseClassifierJson(raw)
    }

    companion object {

        fun buildPrompt(text: String): String = buildString {
            append("Classify the user's message into exactly ONE intent.\n\n")
            append("Intents:\n")
            append("- STOCK_QUOTE: asking a stock/share/market price. entities: {\"query\": original text}\n")
            append("- MEDIA_INFO: asking about a movie/show/anime/game/book — reviews, ratings, plot, facts. entities: {\"title\": the work, \"question\": what they want to know}\n")
            append("- CALENDAR: creating events/reminders or asking their schedule. entities: {\"text\": original text}\n")
            append("- SUMMARIZE_URL: message contains a link to process. entities: {\"urls\": links, \"command\": instructions}\n")
            append("- WATCHLIST_ADD: asking to save a title to their watchlist. entities: {\"title\": the work}\n")
            append("- WEB_ANSWER: current events / live facts needing a web lookup (news, sports results, weather, releases). entities: {\"question\": original text}\n")
            append("- CHAT: everything else — explanations, opinions, coding help, conversation. entities: {}\n\n")
            append("Examples:\n")
            append("\"whats nvidia trading at\" -> {\"intent\":\"STOCK_QUOTE\",\"confidence\":0.9,\"entities\":{\"query\":\"whats nvidia trading at\"}}\n")
            append("\"review of dune part two\" -> {\"intent\":\"MEDIA_INFO\",\"confidence\":0.9,\"entities\":{\"title\":\"Dune Part Two\",\"question\":\"review\"}}\n")
            append("\"who won the f1 race\" -> {\"intent\":\"WEB_ANSWER\",\"confidence\":0.85,\"entities\":{\"question\":\"who won the f1 race\"}}\n")
            append("\"explain recursion\" -> {\"intent\":\"CHAT\",\"confidence\":0.95,\"entities\":{}}\n\n")
            append("Message: \"").append(text.replace("\"", "'")).append("\"\n\n")
            append("Output ONLY the JSON object, nothing else. JSON:")
        }

        fun parseClassifierJson(raw: String): ClassifiedIntent {
            val fallback = ClassifiedIntent(Intent.CHAT, emptyMap(), 0f, "llm")
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start < 0 || end <= start) return fallback
            return try {
                val obj = JSONObject(raw.substring(start, end + 1))
                val intent = try {
                    Intent.valueOf(obj.optString("intent").trim().uppercase())
                } catch (_: Exception) {
                    Intent.CHAT
                }
                val entities = mutableMapOf<String, String>()
                obj.optJSONObject("entities")?.let { e ->
                    e.keys().forEach { k -> entities[k] = e.optString(k) }
                }
                ClassifiedIntent(
                    intent,
                    entities,
                    obj.optDouble("confidence", 0.5).toFloat(),
                    "llm"
                )
            } catch (_: Exception) {
                fallback
            }
        }
    }
}
