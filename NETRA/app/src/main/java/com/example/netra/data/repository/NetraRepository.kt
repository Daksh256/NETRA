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
import com.google.gson.Gson
import com.google.gson.JsonParser
import java.time.Instant

/**
 * Central repository bridging Room (offline-first) and the Retrofit API.
 *
 * [pushUnsynced] iterates all three entity tables, converts each row
 * to a [ReportPayload], POSTs it to /ingest, and marks it synced on
 * a 2xx response. The server deduplicates on the UUID [ReportPayload.id].
 */
class NetraRepository(
    private val chatDao: ChatMessageDao,
    private val bulletinDao: BulletinPostDao,
    private val peerLocationDao: PeerLocationDao,
    private val api: NetraApi,
    private val localDeviceId: String = ""
) {
    private val gson = Gson()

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
     * Pushes every unsynced row across all three tables to the server.
     * Returns the total number of rows successfully synced.
     */
    suspend fun pushUnsynced(): Int {
        var syncedCount = 0

        // Chat messages
        for (msg in chatDao.getUnsynced()) {
            val payload = ReportPayload(
                id = msg.id,
                type = "chat",
                payload = JsonParser.parseString(gson.toJson(msg)).asJsonObject,
                createdAt = msg.createdAt
            )
            if (postAndMark(payload) { chatDao.markSynced(msg.id) }) syncedCount++
        }

        // Bulletin posts
        for (post in bulletinDao.getUnsynced()) {
            val payload = ReportPayload(
                id = post.id,
                type = "bulletin",
                payload = JsonParser.parseString(gson.toJson(post)).asJsonObject,
                createdAt = post.createdAt
            )
            if (postAndMark(payload) { bulletinDao.markSynced(post.id) }) syncedCount++
        }

        // Peer locations
        for (loc in peerLocationDao.getUnsynced()) {
            val payload = ReportPayload(
                id = loc.id,
                type = "location",
                payload = JsonParser.parseString(gson.toJson(loc)).asJsonObject,
                createdAt = loc.createdAt
            )
            if (postAndMark(payload) { peerLocationDao.markSynced(loc.id) }) syncedCount++
        }

        Log.d(TAG, "Sync complete — $syncedCount rows pushed")
        return syncedCount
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

    // ── Internal helpers ─────────────────────────────────────────

    private suspend fun postAndMark(
        payload: ReportPayload,
        markSynced: suspend () -> Unit
    ): Boolean {
        return try {
            val response = api.ingestReport(payload)
            if (response.isSuccessful) {
                markSynced()
                true
            } else {
                Log.w(TAG, "Ingest returned ${response.code()} for id=${payload.id}")
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Ingest failed for id=${payload.id}", e)
            false
        }
    }
}
