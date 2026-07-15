package com.nexus.app.ai.orchestrator

/**
 * Tier-1 classifier: instant, high-precision patterns only. Anything the rules
 * are not certain about returns null and falls through to the LLM tier.
 * Pure Kotlin — JVM unit testable.
 */
class RulesClassifier : IntentClassifier {

    private val watchlistRegex = Regex(
        """(?:add|save|put)\s+(.+?)\s+(?:to|in)\s+(?:my\s+)?watch\s*list""",
        RegexOption.IGNORE_CASE
    )

    private val calendarKeywords = listOf(
        "remind me", "schedule", "set a meeting", "add event", "add to calendar",
        "calendar", "appointment", "book time", "set reminder",
        "what's on my calendar", "what do i have", "my schedule",
        "today's events", "this week's events"
    )

    private val stockRegex = Regex(
        """\b(?:stock|share)s?\s+price\b|\bstock\s+quote\b|\bprice\s+of\s+\S+\s+(?:stock|share)s?\b""",
        RegexOption.IGNORE_CASE
    )

    override suspend fun classify(text: String): ClassifiedIntent? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null

        // URLs → summarize/study pipeline. URL tokens lead, command trails.
        val tokens = trimmed.split(Regex("\\s+"))
        val urlTokens = tokens.filter {
            it.startsWith("http://") || it.startsWith("https://") || it.contains("youtu")
        }
        if (urlTokens.isNotEmpty()) {
            val command = tokens.filterNot { it in urlTokens }.joinToString(" ").trim()
            return ClassifiedIntent(
                Intent.SUMMARIZE_URL,
                mapOf("urls" to urlTokens.joinToString("\n"), "command" to command),
                1f, "rules"
            )
        }

        watchlistRegex.find(trimmed)?.let { m ->
            return ClassifiedIntent(
                Intent.WATCHLIST_ADD,
                mapOf("title" to m.groupValues[1].trim()),
                1f, "rules"
            )
        }

        val lower = trimmed.lowercase()
        if (calendarKeywords.any { lower.contains(it) }) {
            return ClassifiedIntent(Intent.CALENDAR, mapOf("text" to trimmed), 1f, "rules")
        }

        if (stockRegex.containsMatchIn(trimmed)) {
            return ClassifiedIntent(Intent.STOCK_QUOTE, mapOf("query" to trimmed), 1f, "rules")
        }

        return null
    }
}
