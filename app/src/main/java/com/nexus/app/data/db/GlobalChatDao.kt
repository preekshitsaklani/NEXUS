package com.nexus.app.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface GlobalChatDao {
    @Query("SELECT * FROM global_chat WHERE sessionId = :sessionId ORDER BY createdAt ASC")
    fun getBySession(sessionId: Long): Flow<List<GlobalChatMessageEntity>>

    @Query("SELECT DISTINCT sessionId FROM global_chat WHERE sessionId != :currentSessionId AND sessionId != 0")
    suspend fun getOldSessionIds(currentSessionId: Long): List<Long>

    @Query("SELECT * FROM global_chat WHERE sessionId = :sessionId ORDER BY createdAt ASC")
    suspend fun getSessionMessages(sessionId: Long): List<GlobalChatMessageEntity>

    @Query("DELETE FROM global_chat WHERE sessionId = :sessionId")
    suspend fun deleteSession(sessionId: Long)

    @Insert
    suspend fun insert(message: GlobalChatMessageEntity): Long

    @Query("DELETE FROM global_chat")
    suspend fun deleteAll()
}
