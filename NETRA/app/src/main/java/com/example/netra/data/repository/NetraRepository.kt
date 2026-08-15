package com.example.netra.data.repository

import android.util.Log
import com.example.netra.data.local.dao.BulletinPostDao
import com.example.netra.data.local.dao.ChatMessageDao
import com.example.netra.data.local.dao.PeerLocationDao
import com.example.netra.data.local.entity.BulletinPost
import com.example.netra.data.local.entity.ChatMessage
import com.example.netra.data.local.entity.PeerLocation
import com.example.netra.data.remote.NetraApi
import com.example.netra.data.remote.dto.MeshSyncRequest
import com.example.netra.data.remote.dto.PeerSyncDto
import com.example.netra.data.remote.dto.ReportPayload
import java.time.Instant

/**
 * Central repository bridging Room (offline-first) and the Retrofit API.
 *
 * - Peer locations are synced via [syncMeshPeers] → POST /api/v1/mesh/sync.
 * - Chat messages are mesh-only and never leave the device via server sync.
 * - [pushUnsynced] is reserved for future SourceType-based disaster-report
 *   ingestion via /api/v1/reports/ingest; it currently has no active work.
 */
class NetraRepository(
    private val chatDao: ChatMessageDao,
    private val bulletinDao: BulletinPostDao,
    private val peerLocationDao: PeerLocationDao,
    private val api: NetraApi,
    private val localDeviceId: String = ""
) {

    companion object {
        private const val TAG = "NetraRepository"
    }

    // ── Reactive streams for UI ──────────────────────────────────

    fun allChatMessages() = chatDao.getAll()
    fun allBulletinPosts() = bulletinDao.getAll()
    fun allPeerLocations() = peerLocationDao.getAll()

    // ── Inserts ──────────────────────────────────────────────────

    suspend fun insertChatMessage(msg: ChatMessage) = chatDao.insert(msg)
    suspend fun insertBulletinPost(post: BulletinPost) = bulletinDao.insert(post)
    suspend fun insertPeerLocation(loc: PeerLocation) = peerLocationDao.insert(loc)

    // ── Sync logic ───────────────────────────────────────────────

    /**
     * Reserved for future disaster-report ingestion via /api/v1/reports/ingest.
     *
     * Chat messages are mesh-only (no server dependency).
     * Peer locations are synced via [syncMeshPeers] instead.
     *
     * Currently a no-op; returns 0.
     */
    suspend fun pushUnsynced(): Int {
        // No active report types to push yet.
        // When SourceType-based disaster reports are added, iterate them here
        // using the ReportPayload DTO and postAndMark().
        Log.d(TAG, "pushUnsynced: no report types active, skipping")
        return 0
    }

    /**
     * Batch-syncs the latest peer locations to the mesh backend.
     *
     * Reads the most recent location for each peer from Room, maps each
     * to a [PeerSyncDto] (with ISO 8601 UTC timestamps), and POSTs the
     * batch to POST /api/v1/mesh/sync. Failures are logged but never
     * propagated so the sync cycle continues uninterrupted.
     */
    suspend fun syncMeshPeers() {
        try {
            val peers = peerLocationDao.getLatestPerPeerSnapshot()
            if (peers.isEmpty()) {
                Log.d(TAG, "syncMeshPeers: no peers to sync")
                return
            }

            val peerDtos = peers.map { loc ->
                PeerSyncDto(
                    peerId = loc.peerId,
                    displayName = loc.displayName.ifEmpty { null },
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    lastSeen = Instant.ofEpochMilli(loc.createdAt).toString()
                )
            }

            val request = MeshSyncRequest(
                reportingDeviceId = localDeviceId,
                syncedAt = Instant.now().toString(),
                peers = peerDtos
            )

            val response = api.syncMeshPeers(request)
            Log.d(TAG, "syncMeshPeers: status=${response.status}, upserted=${response.upserted}")
        } catch (e: Exception) {
            Log.e(TAG, "syncMeshPeers failed", e)
        }
    }

    /**
     * Fetches all reports from the server.
     */
    suspend fun fetchReports(): List<ReportPayload> {
        return try {
            val response = api.getReports()
            if (response.isSuccessful) response.body().orEmpty() else emptyList()
        } catch (e: Exception) {
            Log.e(TAG, "fetchReports failed", e)
            emptyList()
        }
    }
}
