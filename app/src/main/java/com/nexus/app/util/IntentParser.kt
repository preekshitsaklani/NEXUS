package com.nexus.app.util

data class ParsedCommand(
    val mode: Mode,
    val days: Int = 3,
    val difficulty: String = "introductory"
) {
    enum class Mode {
        SUMMARIZE,      // "summarize" or just a URL with no command
        STUDY,          // "study 3 days"
        DEEP_STUDY,     // "deep study 2 weeks"
        EXPLAIN,        // "explain" or "details"
        QA              // asking a question about loaded content
    }
}

object IntentParser {
    fun parse(input: String): ParsedCommand {
        val lower = input.lowercase().trim()

        // Deep study first (more specific)
        if (lower.contains("deep study") || lower.contains("deep-study")) {
            val weeks = "(\\d+)\\s*weeks?".toRegex().find(lower)
            val days = "(\\d+)\\s*days?".toRegex().find(lower)
            val totalDays = when {
                weeks != null -> (weeks.groupValues[1].toIntOrNull() ?: 2) * 7
                days != null -> days.groupValues[1].toIntOrNull() ?: 14
                else -> 14
            }
            return ParsedCommand(ParsedCommand.Mode.DEEP_STUDY, days = totalDays)
        }

        // Regular study
        if ("study" in lower) {
            val daysMatch = "(\\d+)\\s*days?".toRegex().find(lower)
            val d = daysMatch?.groupValues?.get(1)?.toIntOrNull() ?: 3
            val difficulty = if ("advanced" in lower) "advanced" else "introductory"
            return ParsedCommand(ParsedCommand.Mode.STUDY, days = d, difficulty = difficulty)
        }

        // Explain / details
        if ("explain" in lower || "detail" in lower) {
            return ParsedCommand(ParsedCommand.Mode.EXPLAIN)
        }

        // Default: summarize
        return ParsedCommand(ParsedCommand.Mode.SUMMARIZE)
    }
}