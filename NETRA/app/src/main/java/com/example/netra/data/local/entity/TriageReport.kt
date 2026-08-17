package com.example.netra.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "triage_reports")
data class TriageReport(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val reporterId: String,
    val triageStatus: String,     // "URGENT", "INJURED", "STABLE", "DECEASED"
    val peopleCount: Int,
    val latitude: Double,
    val longitude: Double,
    val notes: String = "",
    val smsSent: Boolean = false,  // true if THIS device sent the SMS
    val createdAt: Long = System.currentTimeMillis()
)
