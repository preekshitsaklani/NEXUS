package com.nexus.app.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface ContentItemDao {
    @Query("SELECT * FROM content_items ORDER BY createdAt DESC")
    fun getAll(): Flow<List<ContentItemEntity>>

    @Query("SELECT * FROM content_items WHERE id = :id")
    suspend fun getById(id: Long): ContentItemEntity?

    @Query("SELECT * FROM content_items WHERE studyPlanJson IS NOT NULL ORDER BY createdAt DESC")
    fun getStudyPlans(): Flow<List<ContentItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: ContentItemEntity): Long

    @Update
    suspend fun update(item: ContentItemEntity)

    @Delete
    suspend fun delete(item: ContentItemEntity)

    @Query("SELECT * FROM content_items WHERE sourceUrl = :url LIMIT 1")
    suspend fun getBySourceUrl(url: String): ContentItemEntity?

    @Query("SELECT * FROM content_items WHERE sourceType = 'screenshot' AND summaryJson IS NULL ORDER BY createdAt DESC")
    suspend fun getUnsummarizedScreenshots(): List<ContentItemEntity>

    @Query("DELETE FROM content_items")
    suspend fun deleteAll()
}

@Dao
interface FocusSessionDao {
    @Query("SELECT * FROM focus_sessions ORDER BY createdAt DESC")
    fun getAll(): Flow<List<FocusSessionEntity>>

    @Insert
    suspend fun insert(session: FocusSessionEntity): Long

    @Query("UPDATE focus_sessions SET aiDebrief = :debrief WHERE id = :id")
    suspend fun updateDebrief(id: Long, debrief: String)

    @Query("DELETE FROM focus_sessions")
    suspend fun deleteAll()
}

@Dao
interface ChatMessageDao {
    @Query("SELECT * FROM chat_messages WHERE contentItemId = :contentId ORDER BY createdAt ASC")
    fun getMessagesForContent(contentId: Long): Flow<List<ChatMessageEntity>>

    @Insert
    suspend fun insert(message: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages WHERE contentItemId = :contentId")
    suspend fun deleteForContent(contentId: Long)

    @Query("DELETE FROM chat_messages")
    suspend fun deleteAll()
}

@Dao
interface SubscribedChannelDao {
    @Query("SELECT * FROM subscribed_channels ORDER BY channelName ASC")
    fun getAll(): Flow<List<SubscribedChannelEntity>>

    @Query("SELECT * FROM subscribed_channels WHERE channelId = :channelId LIMIT 1")
    suspend fun getByChannelId(channelId: String): SubscribedChannelEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(channel: SubscribedChannelEntity): Long

    @Delete
    suspend fun delete(channel: SubscribedChannelEntity)

    @Query("DELETE FROM subscribed_channels")
    suspend fun deleteAll()

    @Query("UPDATE subscribed_channels SET lastSeenVideoId = :videoId WHERE channelId = :channelId")
    suspend fun updateLastSeen(channelId: String, videoId: String)
}

@Dao
interface CalendarEventDao {
    @Query("SELECT * FROM calendar_events ORDER BY startMs ASC")
    fun getAll(): Flow<List<CalendarEventEntity>>

    @Insert
    suspend fun insert(event: CalendarEventEntity): Long

    @Delete
    suspend fun delete(event: CalendarEventEntity)

    @Query("DELETE FROM calendar_events")
    suspend fun deleteAll()
}

// ── Feature 10: Health / Fitness DAOs ───────────────────────────────────────

@Dao
interface HealthProfileDao {
    @Query("SELECT * FROM health_profile WHERE id = 1 LIMIT 1")
    fun get(): Flow<HealthProfileEntity?>

    @Query("SELECT * FROM health_profile WHERE id = 1 LIMIT 1")
    suspend fun getOnce(): HealthProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: HealthProfileEntity)
}

@Dao
interface FoodLogDao {
    @Query("SELECT * FROM food_log WHERE dateEpochDay = :day ORDER BY createdAt ASC")
    fun getForDay(day: Long): Flow<List<FoodLogEntity>>

    @Query("SELECT * FROM food_log WHERE dateEpochDay = :day ORDER BY createdAt ASC")
    suspend fun getForDayOnce(day: Long): List<FoodLogEntity>

    @Insert
    suspend fun insert(entry: FoodLogEntity): Long

    @Delete
    suspend fun delete(entry: FoodLogEntity)

    @Query("DELETE FROM food_log WHERE dateEpochDay < :beforeDay")
    suspend fun purgeOlderThan(beforeDay: Long)
}

@Dao
interface ExerciseLogDao {
    @Query("SELECT * FROM exercise_log WHERE dateEpochDay = :day ORDER BY createdAt ASC")
    fun getForDay(day: Long): Flow<List<ExerciseLogEntity>>

    @Query("SELECT * FROM exercise_log WHERE dateEpochDay = :day ORDER BY createdAt ASC")
    suspend fun getForDayOnce(day: Long): List<ExerciseLogEntity>

    @Insert
    suspend fun insert(entry: ExerciseLogEntity): Long

    @Delete
    suspend fun delete(entry: ExerciseLogEntity)
}

@Dao
interface WaterLogDao {
    @Query("SELECT * FROM water_log WHERE dateEpochDay = :day ORDER BY createdAt ASC")
    fun getForDay(day: Long): Flow<List<WaterLogEntity>>

    @Query("SELECT COALESCE(SUM(amountMl), 0) FROM water_log WHERE dateEpochDay = :day")
    suspend fun totalMlForDay(day: Long): Int

    @Insert
    suspend fun insert(entry: WaterLogEntity): Long

    @Delete
    suspend fun delete(entry: WaterLogEntity)
}

// ── Privacy Shield ───────────────────────────────────────────────────────────

@Dao
interface LinkScanDao {
    @Query("SELECT * FROM link_scans ORDER BY scannedAt DESC LIMIT 50")
    fun getRecent(): Flow<List<LinkScanEntity>>

    @Insert
    suspend fun insert(scan: LinkScanEntity): Long

    @Query("DELETE FROM link_scans")
    suspend fun deleteAll()
}

// ── AI Core Pipeline ─────────────────────────────────────────────────────────

@Dao
interface VoiceRecallDao {
    @Query("SELECT * FROM voice_recalls ORDER BY capturedAt DESC")
    fun getAll(): Flow<List<VoiceRecallEntity>>

    @Query("SELECT * FROM voice_recalls ORDER BY capturedAt DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<VoiceRecallEntity>

    @Insert
    suspend fun insert(recall: VoiceRecallEntity): Long

    @Delete
    suspend fun delete(recall: VoiceRecallEntity)

    @Query("DELETE FROM voice_recalls")
    suspend fun deleteAll()
}

// ── Focus Call Log ──────────────────────────────────────────────────────────

@Dao
interface FocusCallLogDao {
    @Query("SELECT * FROM focus_call_log WHERE focusSessionId = :sessionId ORDER BY callTimestamp DESC")
    fun getBySession(sessionId: Long): Flow<List<FocusCallLogEntity>>

    @Query("SELECT * FROM focus_call_log WHERE focusSessionId = :sessionId ORDER BY callTimestamp ASC")
    suspend fun getAllForSession(sessionId: Long): List<FocusCallLogEntity>

    @Query("SELECT * FROM focus_call_log WHERE callerNumber = :number AND focusSessionId = :sessionId ORDER BY callTimestamp DESC LIMIT 1")
    suspend fun getLastCallFrom(number: String, sessionId: Long): FocusCallLogEntity?

    @Insert
    suspend fun insert(log: FocusCallLogEntity): Long

    @Query("UPDATE focus_call_log SET transcription = :text, summary = :summary, processed = 1 WHERE id = :id")
    suspend fun updateTranscription(id: Long, text: String, summary: String?)

    @Query("UPDATE focus_call_log SET smsReply = :reply WHERE id = :id")
    suspend fun updateSmsReply(id: Long, reply: String)

    @Query("SELECT * FROM focus_call_log WHERE smsReply IS NULL AND callTimestamp >= :since ORDER BY callTimestamp DESC")
    suspend fun getUnansweredSince(since: Long): List<FocusCallLogEntity>

    @Query("UPDATE focus_call_log SET voicemailPath = :path WHERE id = :id")
    suspend fun updateVoicemailPath(id: Long, path: String)

    @Query("UPDATE focus_call_log SET callCount = callCount + 1, lastCallTimestamp = :timestamp WHERE id = :id")
    suspend fun incrementCallCount(id: Long, timestamp: Long)

    @Query("SELECT * FROM focus_call_log WHERE id = :id")
    suspend fun getById(id: Long): FocusCallLogEntity?

    @Query("DELETE FROM focus_call_log WHERE focusSessionId = :sessionId")
    suspend fun deleteBySession(sessionId: Long)
}