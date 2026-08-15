package com.example.netra.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * DTOs for POST /api/v1/mesh/sync — batch peer-location sync with the
 * FastAPI backend.
 *
 * All timestamps are ISO 8601 UTC strings with a 'Z' suffix
 * (e.g. "2026-08-15T09:42:11Z"), which is directly parseable by
 * Python's `datetime.fromisoformat()` (3.11+) and `dateutil.parser`.
 */

data class MeshSyncRequest(
    @SerializedName("reporting_device_id") val reportingDeviceId: String,
    @SerializedName("synced_at") val syncedAt: String,
    val peers: List<PeerSyncDto>
)

data class PeerSyncDto(
    @SerializedName("peer_id") val peerId: String,
    @SerializedName("display_name") val displayName: String?,
    val latitude: Double,
    val longitude: Double,
    @SerializedName("last_seen") val lastSeen: String
)

data class MeshSyncResponse(
    val status: String,
    val upserted: Int,
    val peers: List<PeerSyncDto>
)
