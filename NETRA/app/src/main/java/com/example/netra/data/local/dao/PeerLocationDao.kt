package com.example.netra.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.netra.data.local.entity.PeerLocation
import kotlinx.coroutines.flow.Flow

@Dao
interface PeerLocationDao {

    @Query("SELECT * FROM peer_locations ORDER BY createdAt DESC")
    fun getAll(): Flow<List<PeerLocation>>

    @Query("SELECT * FROM peer_locations WHERE synced = 0")
    suspend fun getUnsynced(): List<PeerLocation>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(location: PeerLocation)

    @Query("UPDATE peer_locations SET synced = 1 WHERE id = :id")
    suspend fun markSynced(id: String)
}
