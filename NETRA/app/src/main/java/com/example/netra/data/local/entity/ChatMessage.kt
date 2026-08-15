package com.example.netra.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "chat_messages")
data class ChatMessage(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val senderId: String,
    val content: String,
    val roomTag: String = "general",
    val synced: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
