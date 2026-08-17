package com.example.netra.mesh

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.netra.data.local.dao.ChatMessageDao
import com.example.netra.data.local.dao.PeerLocationDao
import com.example.netra.data.local.dao.TriageReportDao
import com.example.netra.data.local.entity.ChatMessage
import com.example.netra.data.local.entity.PeerLocation
import com.example.netra.data.local.entity.TriageReport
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
 * @param context        Application context for SMS sending and permission checks.
 * @param chatMessageDao DAO for inserting received chat messages.
 * @param peerLocationDao DAO for upserting received peer locations.
 * @param triageReportDao DAO for inserting received triage reports.
 * @param broadcastToAll  Sends a packet to every connected endpoint.
 * @param broadcastExcluding Sends a packet to every connected endpoint except one.
 */
class MeshRouter(
    private val localDeviceId: String,
    private val scope: CoroutineScope,
    private val context: Context,
    private val chatMessageDao: ChatMessageDao,
    private val peerLocationDao: PeerLocationDao,
    private val triageReportDao: TriageReportDao,
    private val broadcastToAll: (MeshPacket) -> Unit,
    private val broadcastExcluding: (MeshPacket, String) -> Unit
) {

    companion object {
        private const val TAG = "MeshRouter"
        private const val MAX_SEEN = 500
        private const val MAX_SMS_SENT = 200
        private const val SMS_DESTINATION = "9892353699"
        private const val SMS_SENT_ACTION = "com.example.netra.SMS_SENT"
        private const val EXTRA_PACKET_ID = "packet_id"
    }

    /** Rolling LRU set of recently-seen packet IDs for dedup. */
    private val seenPacketIds = LinkedHashSet<String>(MAX_SEEN + 16, 0.75f)

    /** Rolling LRU set of packet IDs that this device has successfully SMS-sent. */
    private val smsSentPacketIds = LinkedHashSet<String>(MAX_SMS_SENT + 16, 0.75f)

    /** BroadcastReceiver for SMS send results. */
    private val smsSentReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val packetId = intent.getStringExtra(EXTRA_PACKET_ID) ?: return

            when (resultCode) {
                Activity.RESULT_OK -> {
                    Log.i(TAG, "SMS sent successfully for triage packet ${packetId.take(8)}")
                    synchronized(smsSentPacketIds) {
                        if (smsSentPacketIds.size >= MAX_SMS_SENT) {
                            val oldest = smsSentPacketIds.iterator().next()
                            smsSentPacketIds.remove(oldest)
                        }
                        smsSentPacketIds.add(packetId)
                    }
                    scope.launch {
                        try {
                            triageReportDao.markSmsSent(packetId)
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to mark SMS sent in DB", e)
                        }
                    }
                }
                SmsManager.RESULT_ERROR_NO_SERVICE -> {
                    Log.w(TAG, "SMS failed for ${packetId.take(8)}: NO_SERVICE")
                }
                SmsManager.RESULT_ERROR_RADIO_OFF -> {
                    Log.w(TAG, "SMS failed for ${packetId.take(8)}: RADIO_OFF")
                }
                SmsManager.RESULT_ERROR_GENERIC_FAILURE -> {
                    Log.w(TAG, "SMS failed for ${packetId.take(8)}: GENERIC_FAILURE")
                }
                else -> {
                    Log.w(TAG, "SMS failed for ${packetId.take(8)}: code=$resultCode")
                }
            }
        }
    }

    init {
        // Register the SMS result receiver
        val filter = IntentFilter(SMS_SENT_ACTION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(smsSentReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(smsSentReceiver, filter)
        }
    }

    /**
     * Unregisters the SMS BroadcastReceiver. Call from the service's onDestroy().
     */
    fun destroy() {
        try {
            context.unregisterReceiver(smsSentReceiver)
        } catch (_: Exception) {
            // Already unregistered
        }
    }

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
            PacketType.TRIAGE_REPORT -> processTriageReport(packet)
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

    private fun processTriageReport(packet: MeshPacket) {
        scope.launch {
            try {
                val json = JSONObject(packet.payload)
                val reporterId = json.getString("reporterId")
                val triageStatus = json.getString("triageStatus")
                val peopleCount = json.getInt("peopleCount")
                val latitude = json.getDouble("latitude")
                val longitude = json.getDouble("longitude")
                val notes = json.optString("notes", "")
                val timestamp = json.optLong("timestamp", packet.timestamp)

                // 1. Store locally
                triageReportDao.insert(
                    TriageReport(
                        id = packet.id,
                        reporterId = reporterId,
                        triageStatus = triageStatus,
                        peopleCount = peopleCount,
                        latitude = latitude,
                        longitude = longitude,
                        notes = notes,
                        createdAt = timestamp
                    )
                )
                Log.d(TAG, "Stored triage report ${packet.id.take(8)} [$triageStatus]")

                // 2. Attempt SMS relay if permission granted and not already sent
                attemptSmsRelay(packet.id, triageStatus, peopleCount, latitude, longitude, reporterId, notes)

            } catch (e: Exception) {
                Log.e(TAG, "Failed to process TRIAGE_REPORT packet", e)
            }
        }
    }

    /**
     * Attempts to send a triage report as SMS. Does not pre-check signal —
     * fires the SMS and relies on the sentIntent BroadcastReceiver to detect
     * success or failure. If send fails (no service, radio off), the packet
     * stays eligible for retry from this device or another mesh node.
     */
    private fun attemptSmsRelay(
        packetId: String,
        triageStatus: String,
        peopleCount: Int,
        latitude: Double,
        longitude: Double,
        reporterId: String,
        notes: String
    ) {
        // Check SEND_SMS permission
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.d(TAG, "SEND_SMS not granted — skipping SMS relay for ${packetId.take(8)}")
            return
        }

        // Check if this device already sent this report as SMS
        synchronized(smsSentPacketIds) {
            if (smsSentPacketIds.contains(packetId)) {
                Log.d(TAG, "Already SMS-sent ${packetId.take(8)} — skipping")
                return
            }
        }

        // Format compact SMS body
        val body = buildString {
            append("TRIAGE $triageStatus | $peopleCount people | ")
            append("${String.format("%.6f", latitude)},${String.format("%.6f", longitude)}")
            append(" | reporter:${reporterId.take(8)}")
            if (notes.isNotBlank()) {
                append(" | $notes")
            }
        }

        try {
            val smsManager: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }

            val parts = smsManager.divideMessage(body)
            val sentIntents = ArrayList<PendingIntent>(parts.size)

            for (i in parts.indices) {
                val intent = Intent(SMS_SENT_ACTION).apply {
                    putExtra(EXTRA_PACKET_ID, packetId)
                    setPackage(context.packageName)
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    (packetId.hashCode() + i), // unique request code per part
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                sentIntents.add(pendingIntent)
            }

            smsManager.sendMultipartTextMessage(
                SMS_DESTINATION,
                null,
                parts,
                sentIntents,
                null // no delivery intents needed
            )

            Log.d(TAG, "SMS send attempted for triage ${packetId.take(8)} to $SMS_DESTINATION")
        } catch (e: Exception) {
            Log.e(TAG, "SMS send threw exception for ${packetId.take(8)}", e)
        }
    }
}
