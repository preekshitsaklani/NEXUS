package com.nexus.app.data.model

import kotlinx.serialization.Serializable

@Serializable
data class StudyTask(
    val day: Int,
    val topic: String,
    val learning_objectives: List<String>,
    val duration_minutes: Int
)

@Serializable
data class StudyPlan(
    val title: String,
    val subject: String,
    val difficulty: String,
    val total_days: Int,
    val tasks: List<StudyTask>
)

@Serializable
data class ContentSummary(
    val headline: String,
    val key_points: List<String>,
    val relevance_score: Int = 1
)

data class VoicemailInfo(
    val filePath: String,
    val callerLabel: String,   // parsed from filename or "Unknown"
    val timestamp: Long
)

data class WatchlistMetadataPreview(
    val title: String,
    val mediaType: String,
    val year: String?,
    val synopsis: String?,
    val posterUrl: String?,
    val usedFallback: Boolean,
    val fallbackReason: String?
)

data class LinkScanResult(
    val originalUrl: String,
    val finalUrl: String,
    val redirectChain: List<String>,
    val riskLevel: String,           // "safe" | "suspicious" | "dangerous"
    val riskScore: Int,
    val flags: List<String>,
    val sslValid: Boolean,
    val redirectCount: Int,
    val isUrlShortener: Boolean,
    val typosquattingWarning: String?,
    val homographWarning: Boolean,
    val ipInUrl: Boolean,
    val suspiciousPort: Boolean,
    val domainChanged: Boolean,
    val phishingKeywords: List<String>,
    val error: String?,
)

// ── AI Core Pipeline ─────────────────────────────────────────────────────────

enum class StealthRecallStatus {
    IDLE,
    RECORDING,
    TRANSCRIBING,   // Whisper running
    ANALYZING,      // Vision LLM running (only if screenshot within 3 min)
    SAVING,
    DONE,
    ERROR
}