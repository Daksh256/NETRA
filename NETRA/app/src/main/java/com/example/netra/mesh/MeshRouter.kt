package com.example.netra.mesh

import android.util.Log
import com.example.netra.data.local.dao.ChatMessageDao
import com.example.netra.data.local.dao.PeerLocationDao
import com.example.netra.data.local.entity.ChatMessage
import com.example.netra.data.local.entity.PeerLocation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Core mesh routing logic: deduplication, local processing, and rebroadcast.
 *
 * This class is deliberately decoupled from Nearby Connections so it can be
 * tested in isolation. The service injects its send functions.
 *
 * @param localDeviceId  This device's stable mesh identity.
 * @param scope          CoroutineScope for database I/O (tied to the service lifecycle).
 * @param chatMessageDao DAO for inserting received chat messages.
 * @param peerLocationDao DAO for upserting received peer locations.
 * @param broadcastToAll  Sends a packet to every connected endpoint.
 * @param broadcastExcluding Sends a packet to every connected endpoint except one.
 */
class MeshRouter(
    private val localDeviceId: String,
    private val scope: CoroutineScope,
    private val chatMessageDao: ChatMessageDao,
    private val peerLocationDao: PeerLocationDao,
    private val broadcastToAll: (MeshPacket) -> Unit,
    private val broadcastExcluding: (MeshPacket, String) -> Unit
) {

    companion object {
        private const val TAG = "MeshRouter"
        private const val MAX_SEEN = 500
    }

    /** Rolling LRU set of recently-seen packet IDs for dedup. */
    private val seenPacketIds = LinkedHashSet<String>(MAX_SEEN + 16, 0.75f)

    // -- Public API -----------------------------------------------------------

    /**
     * Called by the transport service when a packet arrives from a connected peer.
     * Deduplicates, processes locally, and rebroadcasts if TTL allows.
     */
    fun onPacketReceived(fromEndpointId: String, packet: MeshPacket) {
        // 1. Dedup
        if (!markSeen(packet.id)) {
            Log.v(TAG, "Dropping duplicate packet ${packet.id}")
            return
        }

        // 2. Process locally
        processLocally(packet)

        // 3. Rebroadcast with decremented TTL
        val nextTtl = packet.ttl - 1
        if (nextTtl > 0) {
            val relayed = packet.copy(
                senderId = localDeviceId,
                ttl = nextTtl
            )
            broadcastExcluding(relayed, fromEndpointId)
            Log.d(TAG, "Rebroadcast ${packet.id} (ttl=$nextTtl) excluding $fromEndpointId")
        }
    }

    /**
     * Creates a new packet originating from this device, processes it locally,
     * marks it as seen, and broadcasts to all connected peers.
     */
    fun originatePacket(type: PacketType, payloadJson: String) {
        val packet = MeshPacket(
            type = type,
            senderId = localDeviceId,
            originId = localDeviceId,
            payload = payloadJson
        )
        markSeen(packet.id)
        processLocally(packet)
        broadcastToAll(packet)
        Log.d(TAG, "Originated ${packet.type} packet ${packet.id}")
    }

    // -- Internal -------------------------------------------------------------

    /**
     * Returns true if the id was NOT previously seen (i.e. it's new).
     * Returns false if it was already in the set (duplicate).
     */
    private fun markSeen(id: String): Boolean {
        synchronized(seenPacketIds) {
            if (seenPacketIds.contains(id)) return false
            if (seenPacketIds.size >= MAX_SEEN) {
                // Remove the oldest entry (first inserted)
                val oldest = seenPacketIds.iterator().next()
                seenPacketIds.remove(oldest)
            }
            seenPacketIds.add(id)
            return true
        }
    }

    private fun processLocally(packet: MeshPacket) {
        when (packet.type) {
            PacketType.LOCATION -> processLocation(packet)
            PacketType.CHAT_MESSAGE -> processChatMessage(packet)
        }
    }

    private fun processLocation(packet: MeshPacket) {
        scope.launch {
            try {
                val json = JSONObject(packet.payload)
                val lat = json.getDouble("latitude")
                val lng = json.getDouble("longitude")
                val name = json.optString("displayName", packet.originId.take(8))

                peerLocationDao.insert(
                    PeerLocation(
                        id = packet.originId, // stable per-peer, enables REPLACE upsert
                        peerId = packet.originId,
                        displayName = name,
                        latitude = lat,
                        longitude = lng,
                        createdAt = packet.timestamp
                    )
                )
                Log.d(TAG, "Updated location for peer ${packet.originId.take(8)}")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to process LOCATION packet", e)
            }
        }
    }

    private fun processChatMessage(packet: MeshPacket) {
        scope.launch {
            try {
                val json = JSONObject(packet.payload)
                val content = json.getString("content")
                val roomTag = json.optString("roomTag", "general")

                chatMessageDao.insert(
                    ChatMessage(
                        id = packet.id, // dedup on the packet UUID
                        senderId = packet.originId,
                        content = content,
                        roomTag = roomTag,
                        createdAt = packet.timestamp
                    )
                )
                Log.d(TAG, "Inserted chat from ${packet.originId.take(8)} in #$roomTag")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to process CHAT_MESSAGE packet", e)
            }
        }
    }
}
