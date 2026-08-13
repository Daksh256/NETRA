package com.example.netra.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "bulletin_posts")
data class BulletinPost(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val body: String,
    val authorId: String,
    val synced: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
