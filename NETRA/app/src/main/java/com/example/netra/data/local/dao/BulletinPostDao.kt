package com.example.netra.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.netra.data.local.entity.BulletinPost
import kotlinx.coroutines.flow.Flow

@Dao
interface BulletinPostDao {

    @Query("SELECT * FROM bulletin_posts ORDER BY createdAt DESC")
    fun getAll(): Flow<List<BulletinPost>>

    @Query("SELECT * FROM bulletin_posts WHERE synced = 0")
    suspend fun getUnsynced(): List<BulletinPost>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(post: BulletinPost)

    @Query("UPDATE bulletin_posts SET synced = 1 WHERE id = :id")
    suspend fun markSynced(id: String)
}
