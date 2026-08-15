package com.example.netra.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.netra.data.local.entity.ChatMessage
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatMessageDao {

    @Query("SELECT * FROM chat_messages ORDER BY createdAt DESC")
    fun getAll(): Flow<List<ChatMessage>>

    @Query("SELECT * FROM chat_messages WHERE roomTag = :roomTag ORDER BY createdAt ASC")
    fun getByRoom(roomTag: String): Flow<List<ChatMessage>>

    @Query("SELECT * FROM chat_messages WHERE synced = 0")
    suspend fun getUnsynced(): List<ChatMessage>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: ChatMessage)

    @Query("UPDATE chat_messages SET synced = 1 WHERE id = :id")
    suspend fun markSynced(id: String)
}
