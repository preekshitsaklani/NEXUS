package com.nexus.app.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchlistDao {
    @Query("SELECT * FROM watchlist_items ORDER BY updatedAt DESC")
    fun getAll(): Flow<List<WatchlistItemEntity>>

    @Query("SELECT * FROM watchlist_items WHERE mediaType IN (:types) ORDER BY updatedAt DESC")
    fun getByTypes(types: List<String>): Flow<List<WatchlistItemEntity>>

    @Query("SELECT * FROM watchlist_items WHERE title = :title AND mediaType = :mediaType LIMIT 1")
    suspend fun getByTitleAndType(title: String, mediaType: String): WatchlistItemEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: WatchlistItemEntity): Long

    @Update
    suspend fun update(item: WatchlistItemEntity)

    @Delete
    suspend fun delete(item: WatchlistItemEntity)

    @Query("DELETE FROM watchlist_items")
    suspend fun deleteAll()
}
