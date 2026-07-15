package com.nexus.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ContentItemEntity::class,
        ChatMessageEntity::class,
        FocusSessionEntity::class,
        SubscribedChannelEntity::class,
        WatchlistItemEntity::class,
        GlobalChatMessageEntity::class,
        CalendarEventEntity::class,
        HealthProfileEntity::class,
        FoodLogEntity::class,
        ExerciseLogEntity::class,
        WaterLogEntity::class,
        LinkScanEntity::class,
        VoiceRecallEntity::class,
        FocusCallLogEntity::class,
    ],
    version = 13,
    exportSchema = false
)
abstract class NexusDatabase : RoomDatabase() {
    abstract fun contentItemDao(): ContentItemDao
    abstract fun chatMessageDao(): ChatMessageDao
    abstract fun focusSessionDao(): FocusSessionDao
    abstract fun subscribedChannelDao(): SubscribedChannelDao
    abstract fun watchlistDao(): WatchlistDao
    abstract fun globalChatDao(): GlobalChatDao
    abstract fun calendarEventDao(): CalendarEventDao
    abstract fun healthProfileDao(): HealthProfileDao
    abstract fun foodLogDao(): FoodLogDao
    abstract fun exerciseLogDao(): ExerciseLogDao
    abstract fun waterLogDao(): WaterLogDao
    abstract fun linkScanDao(): LinkScanDao
    abstract fun voiceRecallDao(): VoiceRecallDao
    abstract fun focusCallLogDao(): FocusCallLogDao

    companion object {
        @Volatile
        private var INSTANCE: NexusDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS focus_sessions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        durationMinutes INTEGER NOT NULL,
                        actualMinutes INTEGER NOT NULL,
                        completed INTEGER NOT NULL,
                        aiDebrief TEXT,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS subscribed_channels (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        channelId TEXT NOT NULL,
                        channelName TEXT NOT NULL,
                        channelUrl TEXT NOT NULL,
                        lastSeenVideoId TEXT,
                        addedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS idx_subscribed_channels_channelId ON subscribed_channels(channelId)"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS watchlist_items (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        mediaType TEXT NOT NULL,
                        status TEXT NOT NULL,
                        posterUrl TEXT,
                        year TEXT,
                        synopsis TEXT,
                        genres TEXT,
                        externalId TEXT,
                        externalSource TEXT,
                        userRating INTEGER NOT NULL DEFAULT 0,
                        userNotes TEXT NOT NULL DEFAULT '',
                        addedAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS idx_watchlist_title_type ON watchlist_items(title, mediaType)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS global_chat (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        role TEXT NOT NULL,
                        content TEXT NOT NULL,
                        commandType TEXT NOT NULL,
                        relatedContentItemId INTEGER,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE global_chat ADD COLUMN sessionId INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE global_chat ADD COLUMN relatedContentSynopsis TEXT")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS calendar_events (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        startMs INTEGER NOT NULL,
                        endMs INTEGER NOT NULL,
                        isReminder INTEGER NOT NULL DEFAULT 0,
                        notes TEXT NOT NULL DEFAULT '',
                        androidEventId INTEGER,
                        createdAt INTEGER NOT NULL
                    )
                """.trimIndent())
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE content_items ADD COLUMN sessionId INTEGER")
                db.execSQL("ALTER TABLE content_items ADD COLUMN commandType TEXT")
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS health_profile (
                        id INTEGER PRIMARY KEY NOT NULL DEFAULT 1,
                        weightKg REAL NOT NULL,
                        heightCm REAL NOT NULL,
                        age INTEGER NOT NULL,
                        isMale INTEGER NOT NULL,
                        activityLevel TEXT NOT NULL,
                        goal TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS food_log (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        dateEpochDay INTEGER NOT NULL,
                        rawInput TEXT NOT NULL,
                        itemsJson TEXT NOT NULL,
                        totalCalories INTEGER NOT NULL,
                        totalProteinG REAL NOT NULL,
                        totalCarbsG REAL NOT NULL,
                        totalFatG REAL NOT NULL,
                        mealLabel TEXT NOT NULL DEFAULT '',
                        createdAt INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS exercise_log (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        dateEpochDay INTEGER NOT NULL,
                        exercisesJson TEXT NOT NULL,
                        totalCaloriesBurned INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS water_log (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        dateEpochDay INTEGER NOT NULL,
                        amountMl INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                """.trimIndent())
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS link_scans (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        url TEXT NOT NULL,
                        finalUrl TEXT NOT NULL,
                        riskLevel TEXT NOT NULL,
                        riskScore INTEGER NOT NULL,
                        flagsJson TEXT NOT NULL,
                        sslValid INTEGER NOT NULL,
                        redirectCount INTEGER NOT NULL,
                        domainChanged INTEGER NOT NULL,
                        scannedAt INTEGER NOT NULL
                    )
                """.trimIndent())
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS voice_recalls (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        transcription TEXT NOT NULL,
                        screenshotPath TEXT,
                        screenshotContextJson TEXT,
                        audioPath TEXT,
                        capturedAt INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS live_chat_messages (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        sessionId INTEGER NOT NULL,
                        role TEXT NOT NULL,
                        content TEXT NOT NULL,
                        isSummarized INTEGER NOT NULL DEFAULT 0,
                        createdAt INTEGER NOT NULL
                    )
                """.trimIndent())
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS focus_call_log (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        focusSessionId INTEGER NOT NULL,
                        callerNumber TEXT NOT NULL,
                        callerDisplay TEXT NOT NULL,
                        callTimestamp INTEGER NOT NULL,
                        voicemailPath TEXT,
                        transcription TEXT,
                        summary TEXT,
                        callCount INTEGER NOT NULL DEFAULT 1,
                        lastCallTimestamp INTEGER NOT NULL,
                        processed INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
            }
        }

        // Live Talk-Back feature removed — drop the orphaned live_chat_messages table.
        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS live_chat_messages")
            }
        }

        // Focus Mode calls now capture the caller's SMS reply instead of a voicemail.
        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE focus_call_log ADD COLUMN smsReply TEXT")
            }
        }

        fun get(context: Context): NexusDatabase {
            return INSTANCE ?: synchronized(this) {
                Room.databaseBuilder(
                    context.applicationContext,
                    NexusDatabase::class.java,
                    "nexus.db"
                )
                    .addMigrations(
                        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
                        MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
                        MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10,
                        MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13
                    )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
