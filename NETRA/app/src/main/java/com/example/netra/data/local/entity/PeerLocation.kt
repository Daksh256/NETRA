package com.example.netra.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "peer_locations",
    indices = [Index(value = ["peerId"], unique = true)]
)
data class PeerLocation(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val peerId: String,
    val displayName: String = "",
    val latitude: Double,
    val longitude: Double,
    val synced: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
