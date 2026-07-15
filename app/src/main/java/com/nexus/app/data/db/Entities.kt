package com.nexus.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "content_items")
data class ContentItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceUrl: String,
    val sourceType: String,       // "youtube", "web", "screenshot", "email", "chat_session", "media_qa"
    val title: String,
    val extractedText: String,    // Raw transcript or article text
    val summaryJson: String? = null,
    val studyPlanJson: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val sessionId: Long? = null,          // chat session that produced this item
    val commandType: String? = null       // "/order", "/order-ask", or null for non-chat items
)

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val contentItemId: Long,      // Links to which content this Q&A is about
    val role: String,             // "user" or "assistant"
    val message: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "focus_sessions")
data class FocusSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val durationMinutes: Int,     // Planned session length
    val actualMinutes: Int,       // How long it actually ran
    val completed: Boolean,       // True if ran to zero
    val aiDebrief: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "subscribed_channels", indices = [Index(value = ["channelId"], unique = true, name = "idx_subscribed_channels_channelId")])
data class SubscribedChannelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val channelId: String,
    val channelName: String,
    val channelUrl: String,
    val lastSeenVideoId: String? = null,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "watchlist_items",
    indices = [Index(value = ["title", "mediaType"], unique = true, name = "idx_watchlist_title_type")]
)
data class WatchlistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val mediaType: String,
    val status: String,
    val posterUrl: String? = null,
    val year: String? = null,
    val synopsis: String? = null,
    val genres: String? = null,
    val externalId: String? = null,
    val externalSource: String? = null,
    val userRating: Int = 0,
    val userNotes: String = "",
    val addedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "global_chat")
data class GlobalChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String,
    val content: String,
    val commandType: String,
    val relatedContentItemId: Long? = null,
    val sessionId: Long = 0,                      // NEW — identifies which chat session
    val relatedContentSynopsis: String? = null,   // NEW — inline synopsis for /order cards
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "calendar_events")
data class CalendarEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val isReminder: Boolean = false,
    val notes: String = "",
    val androidEventId: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

// ── Feature 10: Health / Fitness ────────────────────────────────────────────

@Entity(tableName = "health_profile")
data class HealthProfileEntity(
    @PrimaryKey val id: Int = 1,   // singleton row
    val weightKg: Float,
    val heightCm: Float,
    val age: Int,
    val isMale: Boolean,
    val activityLevel: String,     // "sedentary" | "light" | "moderate" | "active" | "very_active"
    val goal: String,              // "cut" | "maintain" | "bulk"
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "food_log")
data class FoodLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateEpochDay: Long,        // LocalDate.toEpochDay() for grouping
    val rawInput: String,          // original voice/text description
    val itemsJson: String,         // serialized list of parsed food items
    val totalCalories: Int,
    val totalProteinG: Float,
    val totalCarbsG: Float,
    val totalFatG: Float,
    val mealLabel: String = "",    // "breakfast" | "lunch" | "dinner" | "snack"
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "exercise_log")
data class ExerciseLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateEpochDay: Long,
    val exercisesJson: String,     // serialized list of {name, duration_minutes, intensity}
    val totalCaloriesBurned: Int,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "water_log")
data class WaterLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateEpochDay: Long,
    val amountMl: Int,
    val createdAt: Long = System.currentTimeMillis()
)

// ── Privacy Shield ───────────────────────────────────────────────────────────

@Entity(tableName = "link_scans")
data class LinkScanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val finalUrl: String,
    val riskLevel: String,       // "safe" | "suspicious" | "dangerous"
    val riskScore: Int,
    val flagsJson: String,       // JSON array of flag strings
    val sslValid: Boolean,
    val redirectCount: Int,
    val domainChanged: Boolean,
    val scannedAt: Long = System.currentTimeMillis()
)

// ── AI Core Pipeline — Stealth Recall ───────────────────────────────────────

/**
 * One "Stealth Recall" capture: the transcription of a voice note paired with
 * an optional screenshot context snapshot. The 3-minute rule determines whether
 * [screenshotPath] and [screenshotContextJson] are populated.
 */
@Entity(tableName = "voice_recalls")
data class VoiceRecallEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val transcription: String,              // Whisper output
    val screenshotPath: String? = null,     // absolute path to the linked screenshot
    val screenshotContextJson: String? = null, // LFM / LLM vision JSON analysis
    val audioPath: String? = null,          // path to the original WAV (optional keep)
    val capturedAt: Long = System.currentTimeMillis()
)

// ── Focus Call Log ──────────────────────────────────────────────────────────

/**
 * Records every call handled by the Focus Mode call screening pipeline.
 * Tracks repeat-call logic (within 20 s = urgent, after 20 s = show summary),
 * voicemail path, STT transcription, and processing state.
 */
@Entity(tableName = "focus_call_log")
data class FocusCallLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val focusSessionId: Long,         // links to the active focus session epoch
    val callerNumber: String,
    val callerDisplay: String,
    val callTimestamp: Long,           // epoch ms when the call arrived
    val voicemailPath: String?,       // absolute path to recorded WAV
    val transcription: String?,       // Whisper STT output (filled after processing)
    val summary: String?,             // LLM-generated summary (optional)
    val callCount: Int = 1,           // how many times this caller called this session
    val lastCallTimestamp: Long = callTimestamp,
    val processed: Boolean = false,   // true after STT processing completes
    val smsReply: String? = null      // caller's SMS reply to the focus auto-text, if any
)