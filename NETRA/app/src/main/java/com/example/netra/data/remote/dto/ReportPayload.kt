package com.example.netra.data.remote.dto

import com.google.gson.JsonObject

/**
 * Generic report payload sent to POST /api/v1/reports/ingest.
 *
 * The [type] discriminator lets the backend route the [payload] to the
 * correct table, while the client-generated [id] enables idempotent dedup.
 */
data class ReportPayload(
    val id: String,
    val type: String,          // "chat" | "bulletin" | "location"
    val payload: JsonObject,
    val createdAt: Long
)
